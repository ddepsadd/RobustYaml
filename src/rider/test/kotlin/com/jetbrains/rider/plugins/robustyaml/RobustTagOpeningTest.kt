package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.completion.tagOpening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a `!type:` tag is being opened: after the colon of a key, or after the dash of an item. */
class RobustTagOpeningTest {
    @Test
    fun `a tag opened in a sequence item is recognised`() {
        assertEquals("!t", tagOpening("      - !t"))
        assertEquals("", tagOpening("      - "))
    }

    @Test
    fun `a tag opened after a key is recognised`() {
        assertEquals("!ty", tagOpening("    shape: !ty"))
        assertEquals("", tagOpening("    shape: "))
        assertEquals("!", tagOpening("  - effect: !"))
    }

    @Test
    fun `a value that is not a tag is not`() {
        assertNull(tagOpening("    damage: 5"))
        assertNull(tagOpening("      - Heat"))
        assertNull(tagOpening("    name: some text"))
        // An empty line of a list is not the start of a value: a new item needs its dash first.
        assertNull(tagOpening("      "))
    }
}
