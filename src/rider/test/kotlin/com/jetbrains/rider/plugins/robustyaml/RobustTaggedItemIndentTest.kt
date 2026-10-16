package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.editor.tagItemContentIndent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where the keys of a `- !type:X` item stand: two columns past its dash. */
class RobustTaggedItemIndentTest {
    @Test
    fun `a tagged item puts its keys two past the dash`() {
        assertEquals(8, tagItemContentIndent("      - !type:HealthChange"))
        assertEquals(2, tagItemContentIndent("- !type:Flammable # burns"))
    }

    @Test
    fun `anything else is not a tagged item`() {
        assertNull(tagItemContentIndent("      - Heat"))
        assertNull(tagItemContentIndent("      - !type:HealthChange { damage: 5 }"))
        assertNull(tagItemContentIndent("    shape: !type:PolygonShape"))
    }
}
