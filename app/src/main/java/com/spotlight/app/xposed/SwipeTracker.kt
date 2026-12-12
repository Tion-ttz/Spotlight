package com.spotlight.app.xposed

import kotlin.math.abs

/**
 * 单指下滑的一次完整生命周期。MOVE、UP 和启动器自身的下拉回调共用同一份状态。
 * 输入使用 MotionEvent.eventTime / SystemClock.uptimeMillis，避免系统校时造成误判。
 */
internal class SwipeTracker(
    private val downTime: Long,
    private val threshold: Float,
    private val slop: Float,
) {
    enum class Decision { TRACK, TRIGGER, HOLD, CANCEL }

    private var active = true
    private var progressTime = downTime
    private var progressY = 0f
    private var firstMove: Long? = null
    private var lastSample = downTime
    private var lastDy = 0f
    private var lastDx = 0f

    fun sample(time: Long, dy: Float, dx: Float, up: Boolean = false): Decision {
        if (!active || time < lastSample || !dy.isFinite() || !dx.isFinite()) return stop(Decision.CANCEL)
        // 第一帧就跨过半程或直接抬起，也必须先检查此前的停顿。
        if (held(time)) return stop(Decision.HOLD)
        if (dy < -slop || abs(dx) > threshold / 2 && abs(dx) > dy) return stop(Decision.CANCEL)
        lastSample = time
        lastDy = dy
        lastDx = dx
        if (dy - progressY > slop) {
            progressTime = time
            progressY = dy
            if (firstMove == null) firstMove = time
        }
        if (matches(time, threshold)) return stop(Decision.TRIGGER)
        if (up) return stop(Decision.CANCEL)
        return Decision.TRACK
    }

    /** 仅限启动器正在处理一次有效下滑时接管；普通搜索按钮、长按或延迟回调一律放过。 */
    fun canHandleLauncherRequest(time: Long): Boolean =
        active && time - lastSample in 0..150L && !held(time) && matches(time, threshold * 0.5f)

    private fun held(time: Long): Boolean =
        GestureRules.becameLongPress(time - progressTime) || GestureRules.tooLateToStart(time - downTime)

    private fun matches(time: Long, distance: Float): Boolean {
        val first = firstMove ?: return false
        // 极快甩动可能从 DOWN 直接到 UP，此时只能用本次手势的总时长。
        val movingFor = if (first == lastSample) time - downTime else time - first
        return GestureRules.startsInTime(first, downTime) && GestureRules.shouldTrigger(
            lastDy, lastDx, distance, startedBelowTop = true,
            elapsed = time - downTime, movingFor = movingFor,
        )
    }

    private fun stop(result: Decision): Decision {
        active = false
        return result
    }
}
