package com.spotlight.app.search

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * 欧路词典（Eudic）本机集成。
 *
 * 尽量在不切走 Spotlight 的前提下把单词交给欧路：
 * 1. 欧路官方的「取词浮窗」LightPeek（colordict 协议），会在当前界面之上弹一个小窗显示释义；
 * 2. 退一步用 eudic:// 深链直接查词；
 * 3. 再不行就打开欧路首页。
 */
object Eudic {

    const val PACKAGE = "com.eusoft.eudic"

    private const val LIGHTPEEK_ACTIVITY = "com.eusoft.dict.activity.dict.LightpeekActivity"
    private const val ACTION_COLORDICT_SEARCH = "colordict.intent.action.SEARCH"
    private const val EXTRA_QUERY = "EXTRA_QUERY"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }

    /** 把 [text] 交给欧路查词，返回是否成功把 Intent 发出去。 */
    fun peek(context: Context, text: String): Boolean {
        val query = text.trim()
        if (query.isEmpty() || query.length > 60) return false
        if (!isInstalled(context)) return false

        // 1. 取词浮窗：停留在当前界面，欧路在顶层弹一个小窗
        if (fire(
                context,
                Intent(ACTION_COLORDICT_SEARCH).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    type = "text/plain"
                    component = ComponentName(PACKAGE, LIGHTPEEK_ACTIVITY)
                    putExtra(Intent.EXTRA_TEXT, query)
                    putExtra(EXTRA_QUERY, query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        ) {
            return true
        }

        // 2. eudic:// 深链
        if (fire(
                context,
                Intent(Intent.ACTION_VIEW, Uri.parse("eudic://dict/" + Uri.encode(query)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        ) {
            return true
        }

        // 3. 实在不行就打开欧路，用户自己粘贴
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return fire(context, launch)
    }

    private fun fire(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
