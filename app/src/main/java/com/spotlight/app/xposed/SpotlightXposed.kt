package com.spotlight.app.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * LSPosed 入口。
 *
 * 只在「桌面（主屏幕）」生效：
 * - 会注入各类桌面/启动器，但只有主屏幕（Workspace/CellLayout）上的下滑才触发；
 * - 文件夹、应用抽屉、最近任务、弹出菜单、通知栏/控制中心/锁屏一律不触发。
 *
 * 手势逻辑见 [SwipeDownHook]。
 */
class SpotlightXposed : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pkg = lpparam.packageName
        when {
            // 系统界面不再注入：控制中心、通知栏、锁屏里下滑不应该拉起 Spotlight
            pkg == SYSTEM_UI_PACKAGE -> {
                XposedBridge.log("Spotlight: 跳过系统界面（只在桌面主屏幕触发）")
            }

            isLauncherPackage(pkg) -> {
                XposedBridge.log("Spotlight: 注入桌面 $pkg")
                SwipeDownHook.installInProcess(pkg, SwipeDownHook.Scope.LAUNCHER)
            }
        }
    }

    private fun isLauncherPackage(pkg: String): Boolean {
        if (pkg in KNOWN_LAUNCHERS) return true
        // 兜底：绝大多数桌面包名里带 launcher，或以 .home 结尾
        val lower = pkg.lowercase()
        return lower.contains("launcher") || lower.endsWith(".home")
    }

    companion object {
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

        /** 常见桌面，LSPosed 只会加载已安装的包。 */
        private val KNOWN_LAUNCHERS = setOf(
            "com.android.launcher3",
            "com.android.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.miui.home",
            "com.huawei.android.launcher",
            "com.oppo.launcher",
            "com.coloros.launcher",
            "com.bbk.launcher2",
            "com.sec.android.app.launcher",
            "com.teslacoilsw.launcher",
            "com.microsoft.launcher",
            "com.transsion.XOSLauncher",
            "com.ape.launcher3",
            "com.zui.launcher",
            "com.android.launcher3u",
        )
    }
}
