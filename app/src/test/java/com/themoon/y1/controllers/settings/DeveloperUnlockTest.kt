package com.themoon.y1.controllers.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class DeveloperUnlockTest {
    private fun pushes(unlock: DeveloperUnlock, times: List<Long>) = times.map { unlock.push(it) }

    @Test
    fun sevenQuickPushesTurnItOn() {
        val result = pushes(DeveloperUnlock(), (1..7).map { it * 300L })
        assertEquals(listOf(false, false, false, false, false, false, true), result)
    }

    @Test
    fun aLongPauseStartsTheCountAgain() {
        val u = DeveloperUnlock()
        assertEquals(List(5) { false }, pushes(u, (1..5).map { it * 300L }))
        // 2 s after the fifth push: this push is the first again
        assertEquals(List(6) { false } + true, pushes(u, (0..6).map { 3500L + it * 300L }))
    }

    @Test
    fun theCountStartsAgainAfterItIsOn() {
        val u = DeveloperUnlock(taps = 3)
        assertEquals(listOf(false, false, true, false, false, true), pushes(u, (1..6).map { it * 100L }))
    }
}
