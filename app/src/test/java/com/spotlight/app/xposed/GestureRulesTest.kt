package com.spotlight.app.xposed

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
}
