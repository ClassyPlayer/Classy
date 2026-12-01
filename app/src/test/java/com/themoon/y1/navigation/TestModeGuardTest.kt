package com.themoon.y1.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestModeGuardTest {
    @Test
    fun aStepKeyWithNoPadBeforeItIsARealStep() {
        // The controller is back to steps: the mask stayed 0, the last pad was long ago
        assertTrue(TestModeGuard.isRealStep(keyMs = 10_000, lastPadMs = 0))
        assertTrue(TestModeGuard.isRealStep(keyMs = 10_000, lastPadMs = 10_000 - TestModeGuard.REAL_STEP_MS - 1))
    }

    @Test
    fun aRepeatOfTheTestModeIsNotARealStep() {
        // A repeat at a mask change: a pad just before it, or after it (the poll reads the mask after the key)
        assertFalse(TestModeGuard.isRealStep(keyMs = 10_000, lastPadMs = 9_990))
        assertFalse(TestModeGuard.isRealStep(keyMs = 10_000, lastPadMs = 10_020))
        // The repeat at the lift: no pad after it, but one just before it
        assertFalse(TestModeGuard.isRealStep(keyMs = 10_000, lastPadMs = 10_000 - TestModeGuard.REAL_STEP_MS))
    }

    @Test
    fun armsAtMostOnceInTheMinimumTime() {
        assertTrue(TestModeGuard.mayArm(nowMs = 10_000, lastArmMs = 0))
        assertFalse(TestModeGuard.mayArm(nowMs = 10_000, lastArmMs = 10_000 - TestModeGuard.REARM_MIN_MS + 1))
        assertTrue(TestModeGuard.mayArm(nowMs = 10_000, lastArmMs = 10_000 - TestModeGuard.REARM_MIN_MS))
    }

    @Test
    fun noPadUseInTheWaitAfterAScreenOn() {
        assertFalse(TestModeGuard.screenOnWaitDone(nowMs = 10_000, screenOnMs = 10_000))
        assertFalse(TestModeGuard.screenOnWaitDone(nowMs = 10_000 + TestModeGuard.SCREEN_ON_WAIT_MS - 1, screenOnMs = 10_000))
        assertTrue(TestModeGuard.screenOnWaitDone(nowMs = 10_000 + TestModeGuard.SCREEN_ON_WAIT_MS, screenOnMs = 10_000))
        // Before the first screen-on (app start with the screen on): no wait
        assertTrue(TestModeGuard.screenOnWaitDone(nowMs = 10_000, screenOnMs = 0))
    }

    @Test
    fun onlyAMaskWithAPadCountsAsTheThumb() {
        TestModeGuard.onMask(0x0180, nowMs = 50_000)
        assertEquals(50_000L, TestModeGuard.lastPadMs)
        // No pad, and a failed read (-1): the time stays
        TestModeGuard.onMask(0, nowMs = 51_000)
        TestModeGuard.onMask(-1, nowMs = 52_000)
        assertEquals(50_000L, TestModeGuard.lastPadMs)
    }

    @Test
    fun checkStepIsTrueForARealStepAndArmsItOnce() {
        // No wheel files on the test machine: the arm fails, but it counts as the last arm
        TestModeGuard.onMask(1, nowMs = 100_000)
        assertFalse(TestModeGuard.checkStep(keyMs = 100_010, nowMs = 100_070))
        assertTrue(TestModeGuard.checkStep(keyMs = 101_000, nowMs = 101_060))
        assertEquals(101_060L, TestModeGuard.lastArmMs)
        // A second real step soon after: still real, no second arm
        assertTrue(TestModeGuard.checkStep(keyMs = 101_200, nowMs = 101_260))
        assertEquals(101_060L, TestModeGuard.lastArmMs)
    }

    @Test
    fun holdersCountUpAndDown() {
        assertFalse(TestModeGuard.isHeld)
        TestModeGuard.hold()
        TestModeGuard.hold()
        TestModeGuard.unhold()
        assertTrue(TestModeGuard.isHeld)
        TestModeGuard.unhold()
        TestModeGuard.unhold() // one too many: stays at none
        assertFalse(TestModeGuard.isHeld)
    }
}
