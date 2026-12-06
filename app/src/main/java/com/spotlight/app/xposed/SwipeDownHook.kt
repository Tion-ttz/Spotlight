package com.spotlight.app.xposed

import android.content.Context
import android.content.Intent
import android.view.MotionEvent
import android.view.View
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
 * 判定为下滑后：先给窗口补发 ACTION_CANCEL 终止桌面/锁屏自己的下拉手势，
 * 再启动 Spotlight 并吞掉本次手势剩余事件。
 */
internal object SwipeDownHook {

    private const val TARGET_PACKAGE = "com.spotlight.app"
    private const val TARGET_ACTIVITY = "com.spotlight.app.ui.SpotlightActivity"
    private const val DIAG_ACTION = "com.spotlight.app.HOOK_DIAG"

    enum class Scope { SYSTEM_UI, LAUNCHER }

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

    /** 需要特殊处理：这些窗口类型（桌面窗口）允许接管。 */
    fun installInProcess(tag: String, scope: Scope) {
        val state = GestureState(scope, tag)
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                // 只处理窗口根布局：它的 parent 是 ViewRootImpl（不是 View），
                // 子 View 的 parent 都是 ViewGroup，直接放过。
                if (view.parent is View) return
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

        if (scope == Scope.LAUNCHER) {
            hookLauncherShadeExpansion(state, tag)
            hookLauncherSearchIntents(state, tag)
        }
    }

    /**
     * 很多桌面在下滑时调用 `StatusBarManager.expandNotificationsPanel()` 让系统展开通知栏。
     * 拦下这次调用，改开 Spotlight。
     */
    private fun hookLauncherShadeExpansion(state: GestureState, tag: String) {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (state.onShadeExpansionRequested()) {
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
                if (state.launchFromCache()) {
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

    private class GestureState(private val scope: Scope, private val tag: String) {

        private var downX = 0f
        private var downY = 0f
        private var downTime = 0L
        private var armed = false
        private var fired = false
        private var swallowing = false
        private var cancelling = false

        private var statusBarHeight = -1
        private var threshold = 0f
        private var edgeMargin = 0f
        private var screenWidth = 0
        private var screenHeight = 0
        private var edgeGuard = 0f
        private var bottomGuard = 0f

        private var lastDiagAt = 0L
        private var lastDiagKind = ""

        private var lastDy = 0f
        private var lastMoveTime = 0L
        private var lastStartedBelowTop = false
        private var cachedContext: Context? = null

        /** 手指真正开始移动的时刻（越过 touch slop），用于区分「快速下滑」和「长按后拖动」。 */
        private var dragStartTime = -1L

        /** 最后一次「有实质下滑进展」的时刻与位置，用来发现手指中途停住了。 */
        private var lastProgressTime = 0L
        private var progressY = 0f

        /** 这次手势已经因为「停住 = 长按」作废，后面滑多快都不再接管。 */
        private var longPress = false

        /** 越过多少像素才算开始移动（6dp，在 ensureMetrics 里按密度算）。 */
        private var slop = 0f

        fun onTouch(event: MotionEvent, root: View): Boolean {
            if (cancelling) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    ensureMetrics(root)
                    val accepted = event.pointerCount == 1 &&
                        isGestureSurface(root) &&
                        !isNearSystemGestureEdge(event.x, event.y)
                    armed = accepted
                    fired = false
                    swallowing = false
                    lastDy = 0f
                    lastStartedBelowTop = false
                    dragStartTime = -1L
                    lastProgressTime = event.eventTime
                    progressY = 0f
                    longPress = false
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                    cachedContext = root.context
                    val detail = "root=${root.javaClass.simpleName} views=${describeWindow(root)}"
                    diagnose(root.context, kindFor(accepted), detail)
                    return false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (swallowing) return true
                    if (!armed || fired) return fired
                    val dy = event.y - downY
                    val dx = kotlin.math.abs(event.x - downX)
                    val startedBelowStatusBar = downY > statusBarHeight + edgeMargin
                    lastDy = dy
                    lastMoveTime = System.currentTimeMillis()
                    lastStartedBelowTop = startedBelowStatusBar

                    // 兜底：按下太久还没触发，就当成慢拖/长按，整次作废
                    val elapsed = event.eventTime - downTime
                    if (GestureRules.tooLateToStart(elapsed)) {
                        armed = false
                        longPress = true
                        diagnose(root.context, "longpress", "elapsed=${elapsed}ms dy=$dy from=$tag")
                        XposedBridge.log("Spotlight: [$tag] 长按兜底放弃，已按 ${elapsed}ms dy=$dy")
                        return false
                    }

                    // 长按保护：手指停住超过阈值就整次作废。
                    // 必须放在「记录进展」之前判断——长按之后的快速拖动，它第一帧的
                    // 停顿间隔就已经超标了，这样才不会把拖图标当成快速下滑。
                    //
                    // 只在「还没真正滑起来」（位移不到阈值一半）时用这条：有些 ROM 把触摸事件
                    // 合并得很稀疏，正常快速滑动也可能隔 300ms 才来一帧，不能因此误杀。
                    // 已经滑出半程之后还停住的情况，交给下面的 600ms 绝对兜底。
                    val hold = event.eventTime - lastProgressTime
                    val committed = dy > threshold * 0.5f
                    if (armed && !committed && GestureRules.becameLongPress(hold)) {
                        armed = false
                        longPress = true
                        diagnose(root.context, "longpress", "hold=${hold}ms dy=$dy from=$tag")
                        XposedBridge.log("Spotlight: [$tag] 长按保护放弃，停住 ${hold}ms dy=$dy")
                        return false
                    }

                    // 只有真正往下/往上推进了超过 slop 才算「有进展」，手指轻微抖动不算
                    if (kotlin.math.abs(dy - progressY) > slop || dx > slop) {
                        progressY = dy
                        lastProgressTime = event.eventTime
                        if (dragStartTime < 0) dragStartTime = event.eventTime
                    }
                    val movingFor = if (dragStartTime > 0) event.eventTime - dragStartTime else 0L

                    // 严格的判定，减少误触：
                    // 1) 必须明显是竖直方向（横向分量很小）；
                    // 2) 滑动距离、速度都要够；
                    // 3) 起点不能贴左右边缘/底部（避开返回手势和上滑手势）。
                    if (GestureRules.shouldTrigger(
                            dy = dy,
                            dx = dx,
                            threshold = threshold,
                            startedBelowTop = startedBelowStatusBar,
                            elapsed = event.eventTime - downTime,
                            movingFor = movingFor,
                        )
                    ) {
                        val speed = if (movingFor > 0) dy / movingFor else 0f
                        fired = true
                        swallowing = true
                        cancelOngoingGesture(root, event)
                        diagnose(root.context, "trigger", "from=$tag dy=$dy dx=$dx speed=$speed")
                        launchWith(root.context)
                        XposedBridge.log("Spotlight: [$tag] 触发下滑 dy=$dy dx=$dx speed=$speed")
                        return true
                    }
                    return false
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // 有些 ROM / 快速滑动时 MOVE 事件很稀疏，最后一次 MOVE 可能还没到阈值，
                    // 但手指抬起时位移已经够了。这里用 ACTION_UP 的坐标做最终判定。
                    if (event.actionMasked == MotionEvent.ACTION_UP && armed && !fired) {
                        val dyUp = event.y - downY
                        val dxUp = kotlin.math.abs(event.x - downX)
                        // 长按后拖动时 dragStartTime 要么为 -1（一直没动），要么晚于长按阈值
                        val startedQuickly = GestureRules.startsInTime(dragStartTime, downTime)
                        val movingFor = if (dragStartTime > 0) event.eventTime - dragStartTime else 0L
                        val speedUp = if (movingFor > 0) dyUp / movingFor else 0f
                        if (startedQuickly && !GestureRules.tooLateToStart(event.eventTime - downTime) && GestureRules.shouldTrigger(
                                dy = dyUp,
                                dx = dxUp,
                                threshold = threshold,
                                startedBelowTop = lastStartedBelowTop,
                                elapsed = event.eventTime - downTime,
                                movingFor = movingFor,
                            )
                        ) {
                            fired = true
                            swallowing = true
                            lastDy = dyUp
                            diagnose(root.context, "trigger", "up from=$tag dy=$dyUp dx=$dxUp speed=$speedUp")
                            launchWith(cachedContext ?: root.context)
                            XposedBridge.log("Spotlight: [$tag] 抬起时触发 dy=$dyUp speed=$speedUp")
                            return true
                        }
                    }
                    val consume = fired || swallowing
                    armed = false
                    fired = false
                    swallowing = false
                    return consume
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    armed = false
                    return false
                }
            }
            return false
        }

        /** 用最近一次触摸缓存下来的 Context 打开 Spotlight（供搜索跳转拦截使用）。 */
        fun launchFromCache(): Boolean {
            val context = cachedContext ?: return false
            diagnose(context, "trigger", "via=search from=$tag")
            launchWith(context)
            return true
        }

        /** 桌面请求展开通知栏/控制中心时调用（只在桌面主屏幕上的下拉才接管）。 */
        fun onShadeExpansionRequested(): Boolean {
            if (!armed || longPress) return false
            // 必须先是一次「快速起步」的滑动，长按后拖动不算
            if (!GestureRules.startsInTime(dragStartTime, downTime)) return false
            val context = cachedContext ?: return false
            val recent = System.currentTimeMillis() - lastMoveTime < 1500L
            if (!lastStartedBelowTop || !recent || lastDy < threshold * 0.5f) return false
            fired = true
            swallowing = true
            diagnose(context, "trigger", "via=expansion from=$tag")
            launchWith(context)
            return true
        }

        private fun kindFor(accepted: Boolean): String = when {
            !accepted -> "ignored"
            scope == Scope.SYSTEM_UI -> "systemui"
            else -> "launcher"
        }

        private fun isGestureSurface(root: View): Boolean {
            if (containsSecureClass(root, 0)) return false
            return when (scope) {
                // 只支持桌面（主屏幕）。系统界面（通知栏、控制中心、锁屏）一律不接管，
                // 否则在控制中心里下滑也会把 Spotlight 拉起来。
                Scope.SYSTEM_UI -> false
                // 桌面：只要不是「正在展开的文件夹 / 应用抽屉 / 最近任务」就接受。
                // 不再强制要求 Workspace 类名（MIUI 的层级和 AOSP 不同，容易误杀主屏幕）。
                Scope.LAUNCHER -> !containsBlockedLauncherView(root)
            }
        }

        /** 起点贴近屏幕左右边缘或底部手势区时不接管，避免和系统返回/上滑手势冲突。 */
        private fun isNearSystemGestureEdge(x: Float, y: Float): Boolean {
            if (screenWidth <= 0 || screenHeight <= 0) return false
            if (x < edgeGuard || x > screenWidth - edgeGuard) return true
            return y > screenHeight - bottomGuard
        }

        private fun containsSecureClass(view: View, depth: Int): Boolean =
            containsClassMatching(view, depth, SECURE_WINDOW_NAME)

        /** 只有「可见」的文件夹/抽屉/最近任务才算阻塞，避免主屏幕上常驻但隐藏的容器误判。 */
        private fun containsBlockedLauncherView(view: View, depth: Int = 0): Boolean {
            if (depth > 8) return false
            if (view.isShown && BLOCKED_LAUNCHER_VIEW.containsMatchIn(view.javaClass.simpleName)) {
                return true
            }
            val group = view as? android.view.ViewGroup ?: return false
            for (i in 0 until group.childCount) {
                if (containsBlockedLauncherView(group.getChildAt(i), depth + 1)) return true
            }
            return false
        }

        /** 诊断用：列出根布局下前几层有意义的视图类名，方便判断当前处于哪个界面。 */
        private fun describeWindow(root: View): String {
            val names = LinkedHashSet<String>()
            fun walk(view: View, depth: Int) {
                if (depth > 8 || names.size >= 12) return
                val simple = view.javaClass.simpleName
                if (simple.isNotEmpty() && simple != "FrameLayout" && simple != "LinearLayout" &&
                    simple != "View" && simple != "ViewGroup"
                ) {
                    names.add(if (view.isShown) "$simple*" else simple)
                }
                val group = view as? android.view.ViewGroup ?: return
                for (i in 0 until group.childCount) walk(group.getChildAt(i), depth + 1)
            }
            walk(root, 0)
            return names.joinToString(",")
        }

        private fun containsClassMatching(
            view: View,
            depth: Int,
            pattern: Regex,
            maxDepth: Int = 6,
        ): Boolean {
            if (depth > maxDepth) return false
            if (pattern.containsMatchIn(view.javaClass.simpleName)) return true
            val group = view as? android.view.ViewGroup ?: return false
            for (i in 0 until group.childCount) {
                if (containsClassMatching(group.getChildAt(i), depth + 1, pattern, maxDepth)) return true
            }
            return false
        }

        private fun ensureMetrics(root: View) {
            if (statusBarHeight >= 0) return
            val resources = root.context.resources
            val metrics = resources.displayMetrics
            val density = metrics.density
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            statusBarHeight = if (id > 0) resources.getDimensionPixelSize(id) else (24 * density).toInt()
            threshold = 40 * density
        slop = 6 * density
            edgeMargin = 6 * density
            edgeGuard = 28 * density
            bottomGuard = 56 * density
        }

        /** 给窗口补发 ACTION_CANCEL，终止桌面/锁屏已经开始的拖拽。 */
        private fun cancelOngoingGesture(root: View, event: MotionEvent) {
            try {
                val cancel = MotionEvent.obtain(
                    event.downTime,
                    event.eventTime,
                    MotionEvent.ACTION_CANCEL,
                    event.x,
                    event.y,
                    event.metaState,
                )
                cancelling = true
                try {
                    root.dispatchTouchEvent(cancel)
                } finally {
                    cancelling = false
                }
                cancel.recycle()
            } catch (t: Throwable) {
                cancelling = false
                XposedBridge.log("Spotlight: 取消原手势失败 ${t.message}")
            }
        }

        private fun launchWith(context: Context) {
            try {
                val intent = Intent().apply {
                    setClassName(TARGET_PACKAGE, TARGET_ACTIVITY)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
                context.startActivity(intent)
            } catch (t: Throwable) {
                XposedBridge.log("Spotlight: 启动失败 ${t.message}")
            }
        }

        private fun diagnose(context: Context, kind: String, detail: String) {
            val now = System.currentTimeMillis()
            if (kind == lastDiagKind && now - lastDiagAt < 3000L) return
            lastDiagKind = kind
            lastDiagAt = now
            try {
                val intent = Intent(DIAG_ACTION).apply {
                    setPackage(TARGET_PACKAGE)
                    addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    putExtra("kind", kind)
                    putExtra("detail", detail)
                    putExtra("time", now)
                }
                context.sendBroadcast(intent)
            } catch (_: Throwable) {
                // 诊断失败不影响主流程
            }
        }
    }
}
