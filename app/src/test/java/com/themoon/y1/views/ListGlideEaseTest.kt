package com.themoon.y1.views

import org.junit.Assert.assertEquals
import org.junit.Test

class ListGlideEaseTest {
    @Test
    fun endsExactlyAtTheProgress() {
        for (height in listOf(36f, 38f, 48f)) for (n in 0..60) {
            val progress = n / 60f
            var eased = 0f
            repeat(60) { eased = ListGlide.ease(eased, progress, height, 0.016f) }
            assertEquals(progress, eased, 0f)
        }
    }
}
