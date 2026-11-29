package com.themoon.y1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceModelTest {

    @Test
    fun models_matchOnlyTheirOwnName() {
        assertTrue(DeviceModel.isY1("Y1"))
        assertTrue(DeviceModel.isY1("Y1 "))
        assertFalse(DeviceModel.isY1("Y2"))
        assertFalse(DeviceModel.isY1(null))
        assertTrue(DeviceModel.isY2("Y2"))
        assertFalse(DeviceModel.isY2("Y1"))
    }

    @Test
    fun names_areThoseOfThePlayer_andTheY2WhenTheModelIsUnknown() {
        assertEquals("Y1", DeviceModel.name("Y1"))
        assertEquals("Y2", DeviceModel.name("Y2"))
        assertEquals("Y2", DeviceModel.name(null))
        assertEquals("Innioasis Y1", DeviceModel.productName("Y1"))
        assertEquals("Innioasis Y2", DeviceModel.productName("Y2"))
    }
}
