package com.spotlight.app.xposed

/**
 * 下滑手势的判定规则，独立成纯函数方便单元测试。
 *
 * 之所以要「按下后 400ms 内开始移动」「移动速度 ≥0.35px/ms」这两条：
 * 桌面长按图标会先停住不动，随后拖动速度也不快，如果没有这两条，
 * 长按拖动很容易被当成下滑，把 Spotlight 拉起来。
 */
object GestureRules {

    /** 长按判定：按下到开始移动超过这个时间，就当成长按，不再接管。 */
    const val LONG_PRESS_MS = 400L

    /** 整个手势必须在这么长时间内完成。 */
    const val MAX_DURATION_MS = 900L

    /** 竖直分量至少是横向的这么多倍，才算「下滑」。 */
    const val VERTICAL_RATIO = 2.2f

    /** 最低下滑速度（像素/毫秒）。 */
    const val MIN_SPEED = 0.35f

    /** 手指开始移动的时刻是否在长按阈值之内。dragStart < 0 表示一直没动过。 */
    fun startsInTime(dragStartTime: Long, downTime: Long): Boolean =
        dragStartTime > 0 && dragStartTime - downTime <= LONG_PRESS_MS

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
        if (elapsed >= MAX_DURATION_MS) return false
        if (dy <= threshold) return false
        if (dy <= kotlin.math.abs(dx) * VERTICAL_RATIO) return false
        if (movingFor <= 0L) return false
        return dy / movingFor >= MIN_SPEED
    }
}
