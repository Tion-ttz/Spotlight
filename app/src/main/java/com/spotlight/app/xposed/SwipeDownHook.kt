package com.spotlight.app.xposed

import android.app.Activity
import android.app.BroadcastOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import java.lang.ref.WeakReference
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

/**
 * iOS 式下滑呼出：
 * - 手指从「顶部状态栏以下」的任意位置向下滑 → 呼出 Spotlight；
 * - 从最顶部状态栏区域向下滑 → 交回系统，正常打开通知栏/控制中心；
 * - 点击、横滑、上滑、长按、多指都不拦截。
 *
 * 实现说明：
 * 小米（HyperOS/MIUI）的系统界面里，`ViewRootImpl` 被 ROM 换成了自己的实现，
 * 直接 hook `ViewRootImpl.dispatchInputEvent/dispatchTouchEvent` 收不到事件，
 * 因此改为 hook `android.view.View.dispatchTouchEvent`，只处理「没有父 View 的根布局」
 * （也就是每个窗口的 DecorView），每个触摸事件只会命中一次。
 *
 * 只有启动 Spotlight 成功后才给原窗口补发 ACTION_CANCEL。
 */
internal object SwipeDownHook {

    private const val TARGET_PACKAGE = "com.spotlight.app"
    private const val TARGET_ACTIVITY = "com.spotlight.app.ui.SpotlightActivity"
    private const val DIAG_ACTION = "com.spotlight.app.HOOK_DIAG"

    /** 需要 hook 的触摸分发实现类（不同 ROM 的根布局会覆写其中一个）。 */
    private val TOUCH_HOOK_CLASSES = listOf(
        "android.view.ViewGroup",
        "android.view.View",
    )

    /** 安全窗口（密码键盘等）的类名特征，命中就不接管。 */
    private val SECURE_WINDOW_NAME = Regex(
        "(?i)(Bouncer|Password|Pattern|PinKeyboard|KeyguardPin|SimPin|VolumeDialog|UsbDialog|GlobalActions)",
    )

    /** 通知栏 / 状态栏 / 控制中心 / 锁屏的根布局类名（仅用于日志与诊断，不再接管）。 */
    private val SHADE_WINDOW_NAME = Regex(
        "(?i)(NotificationShade|StatusBarWindow|ControlCenter|ControlPanel|KeyguardRoot|KeyguardView)",
    )

    /** 桌面主屏幕的特征视图：出现这些才认为是「桌面」。 */
    private val LAUNCHER_HOME_VIEW = Regex("(?i)(Workspace|CellLayout|DragLayer)")

    /**
     * 这些场景即使根布局是桌面也不能触发：文件夹、应用抽屉、最近任务、选择器。
     * 注意不要收「Popup/Dialog/Menu/SearchBar」这类在主屏幕布局里也常驻（但不可见）的类，
     * 否则整个桌面都会被误判成弹窗。
     */
    private val BLOCKED_LAUNCHER_VIEW = Regex(
        // FolderIcon 是桌面上的文件夹图标，必须放行；只拦真正展开的文件夹容器。
        "(?i)(Folder(?!Icon)|AllApps|AppDrawer|AppsView|Drawer|RecentsView|RecentsContainer|WidgetPicker)",
    )

    /** 仅在启动器进程安装，事件只在主线程处理。 */
    fun installInProcess(tag: String) {
        val state = GestureState(tag)
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                // 只处理窗口根布局：它的 parent 是 ViewRootImpl（不是 View），
                // 子 View 的 parent 都是 ViewGroup，直接放过。
                if (view.parent is View || Looper.myLooper() != Looper.getMainLooper()) return
                val event = param.args.getOrNull(0) as? MotionEvent ?: return
                if (state.onTouch(event, view)) {
                    param.result = true
                }
            }
        }
        for (className in TOUCH_HOOK_CLASSES) {
            try {
                val clazz = XposedHelpers.findClass(className, null)
                val methods = XposedBridge.hookAllMethods(clazz, "dispatchTouchEvent", hook)
                XposedBridge.log("Spotlight: $tag hook $className.dispatchTouchEvent -> ${methods.size}")
            } catch (t: Throwable) {
                XposedBridge.log("Spotlight: $tag hook $className 失败 ${t.message}")
            }
        }

        hookLauncherShadeExpansion(state, tag)
        hookLauncherSearchIntents(state, tag)
    }

    /**
     * 很多桌面在下滑时调用 `StatusBarManager.expandNotificationsPanel()` 让系统展开通知栏。
     * 拦下这次调用，改开 Spotlight。
     */
    private fun hookLauncherShadeExpansion(state: GestureState, tag: String) {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (state.onLauncherRequest("expansion")) {
                    param.result = null
                    XposedBridge.log("Spotlight: $tag 拦截了桌面展开通知栏的请求")
                }
            }
        }
        try {
            val managerClass = XposedHelpers.findClass("android.app.StatusBarManager", null)
            XposedBridge.hookAllMethods(managerClass, "expandNotificationsPanel", hook)
            XposedBridge.hookAllMethods(managerClass, "expandSettingsPanel", hook)
        } catch (t: Throwable) {
            XposedBridge.log("Spotlight: $tag 通知栏拦截不可用 ${t.message}")
        }
    }

    /**
     * 有些 ROM 的「桌面下拉 → 搜索」会启动一个搜索 Activity（小米全局搜索、Google 搜索等）。
     * 把这些搜索跳转改成打开 Spotlight。
     */
    private fun hookLauncherSearchIntents(state: GestureState, tag: String) {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val intent = param.args.getOrNull(0) as? Intent ?: return
                if (!isSearchIntent(intent)) return
                if (state.onLauncherRequest("search")) {
                    param.result = null
                    XposedBridge.log("Spotlight: $tag 已把搜索跳转改成 Spotlight")
                }
            }
        }
        try {
            val contextImpl = XposedHelpers.findClass("android.app.ContextImpl", null)
            XposedBridge.hookAllMethods(contextImpl, "startActivity", hook)
        } catch (t: Throwable) {
            XposedBridge.log("Spotlight: $tag 搜索跳转拦截不可用 ${t.message}")
        }
    }

    private fun isSearchIntent(intent: Intent): Boolean {
        val component = intent.component
        if (component?.packageName == TARGET_PACKAGE) return false
        if (intent.action in SEARCH_ACTIONS) return true
        val className = component?.className?.lowercase().orEmpty()
        val packageName = component?.packageName?.lowercase().orEmpty()
        return className.contains("search") ||
            packageName.contains("globalsearch") ||
            packageName.contains("quicksearch")
    }

    private val SEARCH_ACTIONS = setOf(
        Intent.ACTION_SEARCH,
        Intent.ACTION_WEB_SEARCH,
        "android.search.action.GLOBAL_SEARCH",
        "android.intent.action.SEARCH_LONG_PRESS",
    )

    private class GestureState(private val tag: String) {
        private var rootRef: WeakReference<View>? = null
        private var tracker: SwipeTracker? = null
        private var downX = 0f
        private var downY = 0f
        private var swallowing = false
        private var needsCancel = false
        private var cancelling = false
        private val lastDiagnostic = mutableMapOf<String, Long>()

        fun onTouch(event: MotionEvent, root: View): Boolean {
            if (cancelling) return false
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                finish()
                if (event.pointerCount != 1 || !inSwipeArea(root, event)) return false
                val accepted = isHome(root)
                diagnose(root.context, if (accepted) "launcher" else "ignored") {
                    "root=${root.javaClass.simpleName} views=${describeWindow(root)}"
                }
                if (!accepted) return false
                val density = root.resources.displayMetrics.density
                rootRef = WeakReference(root)
                tracker = SwipeTracker(event.eventTime, 40 * density, 6 * density)
                downX = event.x
                downY = event.y
                return false
            }
            if (rootRef?.get() !== root) return false
            val up = action == MotionEvent.ACTION_UP
            if (swallowing) {
                if (needsCancel) {
                    needsCancel = false
                    cancelOngoingGesture(root, event)
                }
                if (up || action == MotionEvent.ACTION_CANCEL) finish()
                return true
            }
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN ||
                event.pointerCount != 1
            ) {
                finish()
                return false
            }
            if (action != MotionEvent.ACTION_MOVE && !up) return false
            val active = tracker ?: return false
            val dy = event.y - downY
            val dx = event.x - downX
            return when (active.sample(event.eventTime, dy, dx, up)) {
                SwipeTracker.Decision.HOLD -> {
                    diagnose(root.context, "longpress") { "elapsed=${event.eventTime - event.downTime}ms from=$tag" }
                    finish()
                    false
                }
                SwipeTracker.Decision.CANCEL -> {
                    finish()
                    false
                }
                SwipeTracker.Decision.TRIGGER -> {
                    val launched = launch(root.context, if (up) "up" else "move")
                    if (launched) cancelOngoingGesture(root, event)
                    if (up || !launched) finish()
                    launched
                }
                SwipeTracker.Decision.TRACK -> false
            }
        }

        fun onLauncherRequest(source: String): Boolean {
            if (Looper.myLooper() != Looper.getMainLooper() || cancelling || swallowing) return false
            val root = rootRef?.get() ?: return false
            if (tracker?.canHandleLauncherRequest(SystemClock.uptimeMillis()) != true) return false
            // 桌面在分发触摸事件时调用，不递归取消正在处理的事件。
            // 等到下一次 MOVE / UP / CANCEL 时再收尾，避免图标停留在按压状态。
            needsCancel = launch(root.context, source)
            return needsCancel
        }

        private fun finish() {
            rootRef = null
            tracker = null
            swallowing = false
            needsCancel = false
        }

        /** 每次按下都读取当前窗口尺寸与系统 Insets，旋转和分屏后无需重启桌面。 */
        private fun inSwipeArea(root: View, event: MotionEvent): Boolean {
            val density = root.resources.displayMetrics.density
            val insets = root.rootWindowInsets
            val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top
            } else {
                @Suppress("DEPRECATION")
                insets?.stableInsetTop
            }
            val top = status?.takeIf { it > 0 }?.toFloat() ?: 24 * density
            return event.x in (28 * density)..(root.width - 28 * density) &&
                event.y > top + 6 * density && event.y < root.height - 56 * density
        }

        private fun isHomeContext(context: Context): Boolean {
            // 部分 ROM 会把 Activity 包在主题或窗口 Context 里。
            var current = context
            repeat(8) {
                if (current is Activity) return (current as Activity).intent?.hasCategory(Intent.CATEGORY_HOME) == true
                current = (current as? ContextWrapper)?.baseContext ?: return false
            }
            return false
        }

        /** 单次遍历可见层级。部分 ROM 没有 Workspace，允许由桌面的 HOME Intent 确认。 */
        private fun isHome(root: View): Boolean {
            if (!root.isAttachedToWindow || !root.hasWindowFocus()) return false
            var home = isHomeContext(root.context)
            fun blocked(view: View, depth: Int): Boolean {
                if (depth > 10 || view.visibility != View.VISIBLE || view.alpha <= 0f) return false
                val name = view.javaClass.simpleName
                if (name.contains("FolderIcon", ignoreCase = true)) return false
                if (SECURE_WINDOW_NAME.containsMatchIn(name) || SHADE_WINDOW_NAME.containsMatchIn(name) ||
                    BLOCKED_LAUNCHER_VIEW.containsMatchIn(name)
                ) return true
                if (!home && LAUNCHER_HOME_VIEW.containsMatchIn(name)) home = true
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) {
                        if (blocked(view.getChildAt(i) ?: continue, depth + 1)) return true
                    }
                }
                return false
            }
            return !blocked(root, 0) && home
        }

        private fun describeWindow(root: View): String {
            val names = LinkedHashSet<String>()
            fun walk(view: View, depth: Int) {
                if (depth > 6 || names.size >= 8 || view.visibility != View.VISIBLE) return
                val name = view.javaClass.simpleName
                if (name.isNotBlank() && name != "FrameLayout" && name != "LinearLayout" && name != "View") {
                    names.add(name)
                }
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) {
                        if (names.size >= 8) break
                        walk(view.getChildAt(i) ?: continue, depth + 1)
                    }
                }
            }
            walk(root, 0)
            return names.joinToString(",")
        }

        private fun cancelOngoingGesture(root: View, event: MotionEvent) {
            val cancel = MotionEvent.obtain(event)
            try {
                cancel.action = MotionEvent.ACTION_CANCEL
                cancelling = true
                root.dispatchTouchEvent(cancel)
            } catch (t: Throwable) {
                XposedBridge.log("Spotlight: 取消原手势失败 ${t.message}")
            } finally {
                cancelling = false
                cancel.recycle()
            }
        }

        private fun launch(context: Context, source: String): Boolean {
            val intent = Intent().apply {
                setClassName(TARGET_PACKAGE, TARGET_ACTIVITY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            return try {
                context.startActivity(intent)
                swallowing = true
                tracker = null
                diagnose(context, "trigger") { "via=$source from=$tag" }
                true
            } catch (t: Throwable) {
                XposedBridge.log("Spotlight: 启动失败 ${t.message}")
                finish()
                false
            }
        }

        /** 先限频，只有确实要发送时才遍历视图生成诊断摘要。 */
        private inline fun diagnose(context: Context, kind: String, detail: () -> String) {
            val now = SystemClock.uptimeMillis()
            val last = lastDiagnostic[kind]
            if (last != null && now - last < 3000L) return
            lastDiagnostic[kind] = now
            try {
                val intent = Intent(DIAG_ACTION).apply {
                    setPackage(TARGET_PACKAGE)
                    addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                    putExtra("kind", kind)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    intent.putExtra("detail", detail().take(240))
                    val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
                    context.sendBroadcast(intent, null, options.toBundle())
                } else {
                    context.sendBroadcast(intent)
                }
            } catch (_: Throwable) {
                // 诊断失败不影响主流程
            }
        }
    }
}
