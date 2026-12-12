package com.spotlight.app.ui

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spotlight.app.settings.SettingsActivity
import com.spotlight.app.ui.theme.SpotlightTheme

/** 保持透明窗口，但不越过系统锁屏。所有外部输入先经过本地搜索。 */
class SpotlightActivity : ComponentActivity() {
    private val viewModel: SpotlightViewModel by viewModels()
    private var focusRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        enableBackdropBlur()
        // 外部传入的文本只消费一次。旋转时保留 ViewModel，进程重建时不重放旧查询。
        if (savedInstanceState == null) receive(intent, newIntent = false) else viewModel.open(null)
        setIntent(intent.cloneFilter())
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            SpotlightTheme(themeMode = state.theme) {
                SpotlightScreen(
                    viewModel = viewModel,
                    state = state,
                    focusRequest = focusRequest,
                    onDismiss = { finish() },
                    onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent, newIntent = true)
        focusRequest++
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDynamic()
    }

    override fun onPause() {
        viewModel.pause()
        super.onPause()
    }

    private fun receive(intent: Intent, newIntent: Boolean) {
        if (intent.action == Intent.ACTION_SEND) {
            // 分享内容必须先由用户确认收藏。不可作为普通搜索词交给其它处理器。
            viewModel.open(null, newIntent, sharedDraft(intent))
        } else {
            viewModel.open(extractQuery(intent), newIntent)
        }
    }

    private fun enableBackdropBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching {
            if (!windowManager.isCrossWindowBlurEnabled) return
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = 60 }
        }
    }

    private fun extractQuery(intent: Intent): String? = runCatching {
        val text = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            Intent.ACTION_SEARCH, Intent.ACTION_WEB_SEARCH,
            "android.search.action.GLOBAL_SEARCH", "android.intent.action.SEARCH_LONG_PRESS",
            -> intent.getCharSequenceExtra(SearchManager.QUERY) ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: intent.getCharSequenceExtra(EXTRA_QUERY)
        text?.toString()?.trim()?.takeIf(String::isNotEmpty)
    }.getOrNull()

    companion object {
        const val EXTRA_QUERY = "com.spotlight.app.extra.QUERY"

        fun intent(context: Context, query: String? = null) =
            Intent(context, SpotlightActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (!query.isNullOrBlank()) putExtra(EXTRA_QUERY, query)
            }
    }
}
