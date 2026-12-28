package com.jjswigut.oopsallprs.ui.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TimedDurationControlsTest {
    @Test
    fun presetsAndOpenTimerDisplay() {
        assertEquals(listOf(1, 2, 5, 10), timedTargetPresets)
        assertEquals(25_000L, timedDisplayMs(25_000L, null))
        assertEquals(35_000L, timedDisplayMs(25_000L, 60_000L))
        assertEquals(1_000L, timedDisplayMs(59_999L, 60_000L))
        assertEquals(60_000L, timedDisplayMs(60_000L, 60_000L))
        assertEquals(72_000L, timedDisplayMs(72_000L, 60_000L))
    }

    @Test
    fun targetAdjustmentsHaveMinimumThirtySeconds() {
        assertEquals(90_000L, adjustTimedTarget(60_000L, 30_000L))
        assertEquals(30_000L, adjustTimedTarget(60_000L, -30_000L))
        assertEquals(30_000L, adjustTimedTarget(30_000L, -30_000L))
    }

    @Test
    fun manualSecondsRejectInvalidAndOverflowingValues() {
        assertEquals(300_000L, parseTimedSeconds("300"))
        assertEquals(1_000L, parseTimedSeconds(" 1 "))
        listOf("", "0", "-1", "1.5", "abc", Long.MAX_VALUE.toString()).forEach {
            assertNull(parseTimedSeconds(it))
        }
    }
}
