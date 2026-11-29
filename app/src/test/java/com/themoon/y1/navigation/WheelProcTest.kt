package com.themoon.y1.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class WheelProcTest {
    private fun parse(text: String): Int {
        val bytes = text.toByteArray()
        return WheelProc.parse(bytes, bytes.size)
    }

    @Test
    fun readsTheNumberWithWhiteSpace() {
        assertEquals(0, parse("0\n"))
        assertEquals(123, parse("123\n"))
        assertEquals(12345, parse("12345\n"))
        assertEquals(7, parse("  7 \r\n"))
    }

    @Test
    fun anythingElseIsMinusOne() {
        // The angle with no thumb, the mask out of test mode, and broken text
        assertEquals(-1, parse("-1\n"))
        assertEquals(-1, parse(""))
        assertEquals(-1, parse("Not in test mode\n"))
        assertEquals(-1, parse("12 34"))
        assertEquals(-1, parse("12a\n"))
        assertEquals(-1, parse("99999999999"))
    }

    @Test
    fun readsOnlyTheGivenLength() {
        val bytes = "42\nXYZ".toByteArray()
        assertEquals(42, WheelProc.parse(bytes, 3))
    }
}
