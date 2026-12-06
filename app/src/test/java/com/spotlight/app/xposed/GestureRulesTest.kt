package com.spotlight.app.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 下滑手势的判定规则，重点是「长按拖动不能误触发」。 */
class GestureRulesTest {

    private val threshold = 120f // 约 40dp @3x

    @Test
    fun fastFlickTriggers() {
        // 200ms 内下滑 400px、横向几乎为 0
        assertTrue(
            GestureRules.shouldTrigger(
                dy = 400f,
                dx = 0f,
                threshold = threshold,
                startedBelowTop = true,
                elapsed = 200L,
                movingFor = 190L,
            ),
        )
    }

    @Test
    fun longPressDragDoesNotTrigger() {
        // 长按 800ms 后才开始移动，虽然距离和方向都够，也不应该触发
        assertFalse(GestureRules.startsInTime(dragStartTime = 800L, downTime = 0L))
        assertFalse(GestureRules.startsInTime(dragStartTime = 401L, downTime = 0L))
    }

    @Test
    fun quickStartIsAccepted() {
        assertTrue(GestureRules.startsInTime(dragStartTime = 60L, downTime = 0L))
        assertFalse(GestureRules.startsInTime(dragStartTime = -1L, downTime = 0L))
    }

    @Test
    fun slowDragDoesNotTrigger() {
        // 1000px / 1000ms = 1px/ms 速度够，但总时长超过 900ms，仍然不触发
        assertFalse(
            GestureRules.shouldTrigger(
                dy = 1000f,
                dx = 0f,
                threshold = threshold,
                startedBelowTop = true,
                elapsed = 1000L,
                movingFor = 900L,
            ),
        )
    }

    @Test
    fun verySlowMoveDoesNotTrigger() {
        // 300px / 800ms = 0.375 刚好过线，换成 200px / 900ms 就太慢（且时长超限）
        assertFalse(
            GestureRules.shouldTrigger(
                dy = 200f,
                dx = 0f,
                threshold = threshold,
                startedBelowTop = true,
                elapsed = 880L,
                movingFor = 870L,
            ),
        )
        // 400px / 800ms = 0.5px/ms，速度够，但距离不够阈值
        assertFalse(
            GestureRules.shouldTrigger(
                dy = 100f,
                dx = 0f,
                threshold = threshold,
                startedBelowTop = true,
                elapsed = 300L,
                movingFor = 280L,
            ),
        )
    }

    @Test
    fun horizontalOrTopStartDoesNotTrigger() {
        // 斜着划：横向分量太大
        assertFalse(
            GestureRules.shouldTrigger(
                dy = 200f,
                dx = 150f,
                threshold = threshold,
                startedBelowTop = true,
                elapsed = 300L,
                movingFor = 280L,
            ),
        )
        // 从状态栏开始（不接管）
        assertFalse(
            GestureRules.shouldTrigger(
                dy = 400f,
                dx = 0f,
                threshold = threshold,
                startedBelowTop = false,
                elapsed = 200L,
                movingFor = 190L,
            ),
        )
    }

    @Test
    fun noMovementDoesNotTrigger() {
        // 只是按住：从来没动过（movingFor = 0）
        assertFalse(
            GestureRules.shouldTrigger(
                dy = 0f,
                dx = 0f,
                threshold = threshold,
                startedBelowTop = true,
                elapsed = 300L,
                movingFor = 0L,
            ),
        )
    }

    @Test
    fun holdBecomesLongPressRightAtThreshold() {
        // 400ms 以内还算正常滑动
        assertFalse(GestureRules.becameLongPress(0L))
        assertFalse(GestureRules.becameLongPress(200L))
        assertFalse(GestureRules.becameLongPress(GestureRules.HOLD_TOLERANCE_MS))
        // 一旦停住超过阈值，立刻按长按处理
        assertTrue(GestureRules.becameLongPress(GestureRules.HOLD_TOLERANCE_MS + 1))
        assertTrue(GestureRules.becameLongPress(500L))
    }

    @Test
    fun holdToleranceMatchesLongPressTimeout() {
        // 两个阈值必须一致，否则「停住」的判定会晚于系统长按
        assertEquals(GestureRules.LONG_PRESS_MS, GestureRules.HOLD_TOLERANCE_MS)
    }

    /**
     * 复现用户遇到的误触：手指先轻微漂移（越过 slop，于是旧逻辑认为「已经开始滑动」），
     * 然后按住等长按菜单出现，最后再快速拖动。旧逻辑只看「按下到首次移动」的间隔，
     * 所以会漏判；新逻辑看「距上次有进展」的间隔，能拦住。
     */
    @Test
    fun driftThenHoldThenDragIsRejected() {
        val downTime = 0L
        val drift = 80L // 早期轻微漂移，旧逻辑会在这里记下 dragStartTime
        val holdEnd = drift + 500L // 按住 500ms 等长按菜单
        assertTrue(GestureRules.startsInTime(drift, downTime)) // 旧逻辑认为起步很快
        assertTrue(GestureRules.becameLongPress(holdEnd - drift)) // 新逻辑发现停住了
    }

    /** 连续滑动（每帧都有进展）不应该被判成长按。 */
    @Test
    fun continuousSwipeNeverLooksLikeLongPress() {
        var lastProgress = 0L
        for (t in longArrayOf(16, 32, 48, 64, 80, 200, 400, 600, 800)) {
            assertFalse("t=$t", GestureRules.becameLongPress(t - lastProgress))
            lastProgress = t
        }
    }

    @Test
    fun absoluteHoldWindowIsBounded() {
        // 600ms 内触发都还算下滑；再晚就放弃（兜底，防止抖动重置停顿计时）
        assertFalse(GestureRules.tooLateToStart(0L))
        assertFalse(GestureRules.tooLateToStart(400L))
        assertFalse(GestureRules.tooLateToStart(GestureRules.MAX_HOLD_MS))
        assertTrue(GestureRules.tooLateToStart(GestureRules.MAX_HOLD_MS + 1))
        // 兜底窗口必须比「停顿判定」宽，否则正常滑动会被提前掐掉
        assertTrue(GestureRules.MAX_HOLD_MS > GestureRules.HOLD_TOLERANCE_MS)
        // 也要比最低速度走完阈值所需的时间宽：40dp≈110px / 0.35px/ms ≈ 314ms
        assertTrue(GestureRules.MAX_HOLD_MS > 400L)
    }
}
