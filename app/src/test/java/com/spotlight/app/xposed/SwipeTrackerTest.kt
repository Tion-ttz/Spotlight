package com.spotlight.app.xposed

import com.spotlight.app.xposed.SwipeTracker.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeTrackerTest {
    private val tracker = SwipeTracker(downTime = 1000, threshold = 120f, slop = 18f)

    @Test fun firstEventAfterLongPressCannotSkipTheHoldCheck() {
        assertEquals(Decision.HOLD, tracker.sample(1401, 500f, 0f))
        assertEquals(Decision.CANCEL, tracker.sample(1420, 700f, 5f, up = true))
        assertFalse(tracker.canHandleLauncherRequest(1420))
    }

    @Test fun driftThenPauseThenLargeMoveOrUpIsRejected() {
        for (up in listOf(false, true)) {
            val gesture = SwipeTracker(1000, 120f, 18f)
            assertEquals(Decision.TRACK, gesture.sample(1080, 26f, 0f))
            assertEquals(Decision.HOLD, gesture.sample(1510, 240f, 0f, up))
        }
    }

    @Test fun sidewaysJitterDoesNotResetProgress() {
        assertEquals(Decision.TRACK, tracker.sample(1200, 0f, 24f))
        assertEquals(Decision.TRACK, tracker.sample(1350, 0f, 27f))
        assertEquals(Decision.HOLD, tracker.sample(1420, 180f, 28f))
    }

    @Test fun ordinaryFlickAndSparseUpCanOnlyTriggerOnce() {
        assertEquals(Decision.TRACK, tracker.sample(1030, 21f, 4f))
        assertEquals(Decision.TRIGGER, tracker.sample(1120, 160f, 18f))
        assertEquals(Decision.CANCEL, tracker.sample(1130, 200f, 20f, up = true))
        assertFalse(tracker.canHandleLauncherRequest(1140))
        val sparse = SwipeTracker(1000, 120f, 18f)
        assertEquals(Decision.TRIGGER, sparse.sample(1150, 180f, 1f, up = true))
    }

    @Test fun onlyAnActiveVerticalSwipeCanRedirectALauncherAction() {
        assertFalse(tracker.canHandleLauncherRequest(1005))
        tracker.sample(1010, 8f, 1f)
        assertFalse(tracker.canHandleLauncherRequest(1015))
        tracker.sample(1100, 90f, 20f)
        assertTrue(tracker.canHandleLauncherRequest(1110))
        assertFalse(tracker.canHandleLauncherRequest(1251))
        assertEquals(Decision.CANCEL, tracker.sample(1300, 90f, 20f, up = true))
        assertFalse(tracker.canHandleLauncherRequest(1305))
    }

    @Test fun horizontalSwipeAndClockReversalCancelTheGesture() {
        assertEquals(Decision.CANCEL, tracker.sample(1040, 4f, 200f))
        assertEquals(Decision.CANCEL, tracker.sample(1050, 800f, 0f))
        val reversed = SwipeTracker(1000, 120f, 18f)
        assertEquals(Decision.CANCEL, reversed.sample(950, 200f, 0f))
    }
}
