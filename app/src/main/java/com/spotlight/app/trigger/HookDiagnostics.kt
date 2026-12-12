package com.spotlight.app.trigger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 用户主动开始自检时才接收桌面事件。只在内存保留每类最后一条记录，
 * 以便从桌面返回设置时查看。两分钟后或手动结束时注销接收器。
 */
internal class HookDiagnostics(private val app: Context) {
    data class Event(val time: Long, val detail: String)

    data class Snapshot(
        val running: Boolean = false,
        val launcher: Event? = null,
        val lastTrigger: Event? = null,
        val lastIgnored: Event? = null,
        val lastLongPress: Event? = null,
    )

    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop() }
    private val state = MutableStateFlow(Snapshot())
    val snapshot = state.asStateFlow()
    private val receivedAt = mutableMapOf<String, Long>()
    private var deadline = 0L
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!state.value.running || intent.action != ACTION) return
            val now = SystemClock.elapsedRealtime()
            if (now >= deadline) {
                stop()
                return
            }
            // 来自桌面进程的事件只用于展示，不能修改设置、启动应用或发起网络请求。
            runCatching {
                val kind = intent.getStringExtra("kind") ?: return
                if (kind !in KINDS) return
                val previous = receivedAt[kind]
                if (previous != null && now - previous < 1000L) return
                val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val home = app.packageManager.resolveActivity(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                        PackageManager.MATCH_DEFAULT_ONLY,
                    )?.activityInfo ?: return
                    if (sentFromPackage != home.packageName || sentFromUid != home.applicationInfo.uid) return
                    intent.getStringExtra("detail").orEmpty().take(240)
                        .filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
                } else {
                    // 旧系统无法核验发送者，不显示外部提供的文本。
                    ""
                }
                receivedAt[kind] = now
                val event = Event(System.currentTimeMillis(), detail)
                val current = state.value
                state.value = when (kind) {
                    "launcher" -> current.copy(launcher = event)
                    "trigger" -> current.copy(lastTrigger = event)
                    "ignored" -> current.copy(lastIgnored = event)
                    "longpress" -> current.copy(lastLongPress = event)
                    else -> current
                }
            }
        }
    }

    fun start(): Boolean {
        if (state.value.running) return true
        try {
            // 模块在另一个 UID 的桌面进程内运行。接收器仅在本次自检期间存在。
            ContextCompat.registerReceiver(app, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED)
        } catch (_: RuntimeException) {
            return false
        }
        deadline = SystemClock.elapsedRealtime() + DURATION_MS
        state.value = Snapshot(running = true)
        handler.postDelayed(timeout, DURATION_MS)
        return true
    }

    fun stop() {
        if (!state.value.running) return
        handler.removeCallbacks(timeout)
        app.unregisterReceiver(receiver)
        receivedAt.clear()
        state.value = state.value.copy(running = false)
    }

    fun clear() {
        stop()
        state.value = Snapshot()
    }

    companion object {
        const val ACTION = "com.spotlight.app.HOOK_DIAG"
        private const val DURATION_MS = 120_000L
        private val KINDS = setOf("launcher", "trigger", "ignored", "longpress")
    }
}
