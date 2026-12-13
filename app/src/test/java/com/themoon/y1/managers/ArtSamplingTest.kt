package com.themoon.y1.managers

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtSamplingTest {
    @Test
    fun aPictureThatFitsIsNotScaled() {
        assertEquals(1, ArtSampling.sampleToFit(512, 300, 512))
        assertEquals(1, ArtSampling.sampleToFit(512, 512, 512))
    }

    @Test
    fun theDecoderRoundsUpAScaledSide() {
        // 1025 / 2 decodes to 513 px: more than 512
        assertEquals(4, ArtSampling.sampleToFit(1025, 600, 512))
        assertEquals(2, ArtSampling.sampleToFit(1024, 600, 512))
    }

    @Test
    fun theLongerSideSetsTheScale() {
        assertEquals(2, ArtSampling.sampleToFit(1000, 600, 512))
        assertEquals(4, ArtSampling.sampleToFit(600, 1500, 512))
    }

    @Test
    fun sameAsHalvingTheSidesUntilTheyFit() {
        for (w in listOf(1, 511, 513, 1023, 1024, 1025, 3000, 4097)) {
            var s = 1
            var a = w
            var b = w / 3 + 1
            while (a > 500 || b > 500) { s *= 2; a = (a + 1) / 2; b = (b + 1) / 2 }
            assertEquals("w=$w", s, ArtSampling.sampleToFit(w, w / 3 + 1, 500))
        }
    }

    @Test
    fun anUnknownSizeIsNotScaled() {
        assertEquals(1, ArtSampling.sampleToFit(-1, -1, 512))
        assertEquals(1, ArtSampling.sampleToFit(0, 400, 512))
    }

    @Test
    fun theCentreSquareIsTheMiddleOfTheLongerSide() {
        assertEquals(ArtSampling.Square(0, 0, 500), ArtSampling.centreSquare(500, 500))
        assertEquals(ArtSampling.Square(100, 0, 300), ArtSampling.centreSquare(500, 300))
        assertEquals(ArtSampling.Square(0, 150, 300), ArtSampling.centreSquare(300, 600))
        // An odd rest: the square is one pixel nearer to the left or the top
        assertEquals(ArtSampling.Square(1, 0, 300), ArtSampling.centreSquare(303, 300))
    }
}
