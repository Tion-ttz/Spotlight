package com.spotlight.app

import android.app.Application
import com.spotlight.app.content.PersonalLibrary
import com.spotlight.app.core.Prefs
import com.spotlight.app.core.SearchIntegration
import com.spotlight.app.search.AppRepository
import com.spotlight.app.search.DictionaryPacks
import com.spotlight.app.trigger.HookDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SpotlightApp : Application() {
    val apps by lazy { AppRepository(this) }
    val dictionaries by lazy { DictionaryPacks(this) }
    internal val diagnostics by lazy { HookDiagnostics(this) }
    internal val library by lazy { PersonalLibrary(this) }

    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        SearchIntegration.apply(this, prefs.searchAliasEnabled)
        // 1.0.x 的译文和手势记录曾写入磁盘。升级后清理旧缓存，新结果只进入内存。
        CoroutineScope(Dispatchers.IO).launch {
            deleteSharedPreferences("spotlight_translation_cache")
            deleteSharedPreferences("spotlight_hook_diag")
        }
    }
}
