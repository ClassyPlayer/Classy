package com.themoon.y1.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class TextPoolTest {
    @Test
    fun equalTextsGiveTheFirstString() {
        val pool = TextPool()
        val first = String(charArrayOf('M', 'u', 's', 'e'))
        val second = String(charArrayOf('M', 'u', 's', 'e'))
        assertNotSame(first, second)

        assertSame(first, pool.of(first))
        assertSame(first, pool.of(second))
    }

    @Test
    fun differentTextsStayDifferent() {
        val pool = TextPool()
        assertEquals("a", pool.of("a"))
        assertEquals("A", pool.of("A"))
        assertEquals("", pool.of(""))
    }
}
