package com.spotlight.app.xposed

/**
 * 下滑手势的判定规则，独立成纯函数方便单元测试。
 *
 * 防误触的核心是两条：
 * 1. 手指只要「停住」过（超过 [HOLD_TOLERANCE_MS] 没有继续往下滑），整次手势立即作废。
 *    桌面长按图标时，手指必然先停住等长按菜单出现，所以第一下停顿就已经能区分开，
 *    「先轻微漂移 → 按住 → 再拖」这种也能拦住。
 * 2. 就算一直在动，速度太慢或总时长太长（拖图标）也不接管。
 */
object GestureRules {

    /** 长按判定：按下到开始移动超过这个时间，就当成长按，不再接管。 */
    const val LONG_PRESS_MS = 400L

    /**
     * 手指最多允许「原地不动」这么久。
     *
     * 和 [LONG_PRESS_MS] 用同一个阈值：系统的长按超时也在 400~500ms 这一档，
     * 手指停够这么久，桌面已经开始认长按了，我们就不该再抢这次手势。
     */
    const val HOLD_TOLERANCE_MS = LONG_PRESS_MS

    /** 整个手势必须在这么长时间内完成。 */
    const val MAX_DURATION_MS = 900L

    /**
     * 按下到触发的绝对上限，兜底用。
     *
     * 正常下滑在 40dp 内触发，按最低速度 0.35px/ms 算也就 300ms 左右，600ms 已经很宽松；
     * 就算手指一直在轻微抖动、把 [becameLongPress] 的停顿计时不断重置，到这里也一定放弃。
     */
    const val MAX_HOLD_MS = 600L

    /** 竖直分量至少是横向的这么多倍，才算「下滑」。 */
    const val VERTICAL_RATIO = 2.2f

    /** 最低下滑速度（像素/毫秒）。 */
    const val MIN_SPEED = 0.35f

    /** 手指开始移动的时刻是否在长按阈值之内。dragStart < 0 表示一直没动过。 */
    fun startsInTime(dragStartTime: Long, downTime: Long): Boolean =
        dragStartTime > 0 && dragStartTime - downTime in 0..LONG_PRESS_MS

    /**
     * 距离上次「有实质下滑进展」已经过去 [gapMs]，是不是久到该按长按处理了。
     *
     * 判定放在记录进展之前：一次长按后的快速拖动，它的第一个 MOVE 就已经带着
     * 足够长的停顿间隔，所以会在这一帧被拦掉，而不是被当成一次快速下滑。
     */
    fun becameLongPress(gapMs: Long): Boolean = gapMs > HOLD_TOLERANCE_MS

    /** 按下到现在是不是已经太晚，不该再当成下滑（长按/慢拖的兜底）。 */
    fun tooLateToStart(elapsed: Long): Boolean = elapsed > MAX_HOLD_MS

    /** 是否应该触发 Spotlight。 */
    fun shouldTrigger(
        dy: Float,
        dx: Float,
        threshold: Float,
        startedBelowTop: Boolean,
        elapsed: Long,
        movingFor: Long,
    ): Boolean {
        if (!startedBelowTop) return false
        if (elapsed !in 1 until MAX_DURATION_MS || tooLateToStart(elapsed)) return false
        if (!dy.isFinite() || !dx.isFinite() || threshold <= 0f || !threshold.isFinite()) return false
        if (dy <= threshold) return false
        if (dy <= kotlin.math.abs(dx) * VERTICAL_RATIO) return false
        if (movingFor <= 0L) return false
        return dy / movingFor >= MIN_SPEED
    }
}
