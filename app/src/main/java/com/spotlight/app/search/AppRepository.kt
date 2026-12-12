package com.spotlight.app.search

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.charset.Charset

/** 由 Application 持有，多个搜索窗口共享索引。安装、卸载、更新或切换语言时失效。 */
class AppRepository(private val context: Context) {
    private val mutex = Mutex()
    private val icons = LruCache<String, ImageBitmap>(80)
    private val revision = MutableStateFlow(0)
    val changes = revision.asStateFlow()

    private var cached: List<AppEntry>? = null

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = invalidate()
        }
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, packages, ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_LOCALE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** 先显示应用名称和包名。较慢的 ICU 拼音初始化不会阻塞首页或中文搜索。 */
    suspend fun apps(onNamesReady: (List<AppEntry>) -> Unit): List<AppEntry> = mutex.withLock {
        cached?.let { return it }
        val version = revision.value
        val names = withContext(Dispatchers.IO) { loadApps() }
        onNamesReady(names)
        val entries = withContext(Dispatchers.Default) {
            names.map { entry ->
                ensureActive()
                val pinyin = Pinyin.of(entry.label)
                if (pinyin.isEmpty()) entry else entry.copy(pinyin = pinyin)
            }
        }
        if (version == revision.value) cached = entries
        entries
    }

    fun invalidate() {
        cached = null
        icons.evictAll()
        revision.update { it + 1 }
    }

    /** 由界面的异步图片加载器在 IO 线程调用。 */
    fun icon(packageName: String): ImageBitmap? {
        val key = revision.value.toString() + packageName
        icons.get(key)?.let { return it }
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = drawable.toBitmap(width = 144, height = 144).asImageBitmap()
            icons.put(key, bitmap)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    private fun loadApps(): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved.asSequence()
            .filter { it.activityInfo?.exported == true && it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { info ->
                val packageName = info.activityInfo.packageName
                val label = runCatching { info.loadLabel(pm)?.toString()?.trim() }.getOrNull()
                    ?.takeIf(String::isNotBlank)?.take(128) ?: packageName
                AppEntry(packageName, label)
            }
            .sortedBy(AppEntry::normalized)
            .toList()
    }

    fun launch(packageName: String): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}

object Pinyin {
    private val separator = Regex("[^a-z0-9]+")
    private val transliterator by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII") }.getOrNull()
        } else null
    }

    fun of(text: String): String {
        if (!text.any { it.code in 0x4E00..0x9FFF }) return ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val converted = runCatching { transliterator?.transliterate(text) }.getOrNull()
            if (!converted.isNullOrBlank()) return converted.lowercase().replace(separator, " ").trim()
        }
        return initials(text)
    }

    // Android 8 / 9 没有公开的 Transliterator。GB2312 一级汉字按拼音排序，可得到常用字首字母。
    private val gb2312 by lazy { Charset.forName("GB2312") }
    private const val LETTERS = "abcdefghjklmnopqrstwxyz"
    private val starts = intArrayOf(
        1601, 1637, 1833, 2078, 2274, 2302, 2433, 2594, 2787, 3106, 3212, 3472,
        3635, 3722, 3730, 3858, 4027, 4086, 4390, 4558, 4684, 4925, 5249,
    )

    internal fun initials(text: String): String = text.mapNotNull { char ->
        if (char.lowercaseChar() in 'a'..'z' || char.isDigit()) return@mapNotNull char.lowercaseChar()
        val bytes = char.toString().toByteArray(gb2312)
        if (bytes.size != 2) return@mapNotNull null
        val code = (bytes[0].toInt() + 96) * 100 + (bytes[1].toInt() + 96)
        if (code !in 1601..5589) return@mapNotNull null
        LETTERS[starts.indexOfLast { it <= code }]
    }.joinToString(" ")
}
