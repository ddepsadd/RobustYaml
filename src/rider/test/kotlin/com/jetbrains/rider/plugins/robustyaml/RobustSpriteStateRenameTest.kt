package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.lookup.RobustSpriteStateUsages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The `meta.json` half of renaming a sprite state. The file is hand-written JSON with its own spacing,
 * and the rename must be a one-word diff, so the text is edited in place rather than reserialized.
 */
class RobustSpriteStateRenameTest {
    private val meta =
        """
        {
          "version": 1,
          "license": "CC-BY-SA-3.0",
          "copyright": "name: icon, taken from tgstation",
          "size": { "x": 32, "y": 32 },
          "states": [
            { "name": "icon" },
            { "name": "icon-open", "directions": 4 },
            {"name":"equipped-BELT","directions":4}
          ]
        }
        """.trimIndent()

    @Test
    fun `only the declared name is rewritten`() {
        val renamed = RobustSpriteStateUsages.renamedMeta(meta, "icon", "base")!!

        assertEquals(meta.replace("\"name\": \"icon\"", "\"name\": \"base\""), renamed)
    }

    @Test
    fun `text before the states is not a declaration`() {
        // `name: icon` in the copyright line is prose, and a match there would corrupt the licence.
        val renamed = RobustSpriteStateUsages.renamedMeta(meta, "icon", "base")!!

        assertEquals(true, renamed.contains("\"copyright\": \"name: icon, taken from tgstation\""))
    }

    @Test
    fun `compact spacing is kept`() {
        val renamed = RobustSpriteStateUsages.renamedMeta(meta, "equipped-BELT", "equipped-POCKET")!!

        assertEquals(true, renamed.contains("{\"name\":\"equipped-POCKET\",\"directions\":4}"))
    }

    @Test
    fun `a state that is not declared exactly once is refused`() {
        assertNull(RobustSpriteStateUsages.renamedMeta(meta, "missing", "x"))
        val twice = meta.replace("\"icon-open\"", "\"icon\"")
        assertNull(RobustSpriteStateUsages.renamedMeta(twice, "icon", "x"))
    }
}
