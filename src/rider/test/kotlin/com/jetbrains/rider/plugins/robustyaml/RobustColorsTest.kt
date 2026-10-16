package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.highlighting.RobustColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color

/** What the picker writes back: six digits stay six, case is kept, alpha only where it was or is needed. */
class RobustColorsTest {
    @Test
    fun `an opaque pick keeps six digits and the case`() {
        assertEquals("#593410", RobustColors.format(Color(0x59, 0x34, 0x10), "#eb943d"))
        assertEquals("#EB943D", RobustColors.format(Color(0xEB, 0x94, 0x3D), "#5A3F2D"))
    }

    @Test
    fun `alpha is written when it was there or the colour is not opaque`() {
        assertEquals("#eb943dff", RobustColors.format(Color(0xEB, 0x94, 0x3D), "#ab0000ff"))
        assertEquals("#eb943d80", RobustColors.format(Color(0xEB, 0x94, 0x3D, 0x80), "#eb943d"))
    }

    @Test
    fun `the picker gets alpha only for the forms that carry it`() {
        assertFalse(RobustColors.hasAlpha("#eb943d"))
        assertFalse(RobustColors.hasAlpha("#fff"))
        assertTrue(RobustColors.hasAlpha("#ffff"))
        assertTrue(RobustColors.hasAlpha("#eb943dff"))
    }

    @Test
    fun `only the four hex forms are colours`() {
        assertEquals(Color(0xEB, 0x94, 0x3D), RobustColors.parse("#eb943d"))
        assertNull(RobustColors.parse("#eb943"))
        assertNull(RobustColors.parse("eb943d"))
    }
}
