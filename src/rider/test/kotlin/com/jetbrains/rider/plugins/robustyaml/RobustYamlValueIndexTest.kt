package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.index.RobustYamlValueIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Candidate files for Find Usages. Precision comes from resolving the reference afterwards, so the
 * index only has to be generous enough not to lose a mention and cheap enough to hold: it keys on
 * the two shapes a reference takes in the content — a prototype id and a localization key.
 */
class RobustYamlValueIndexTest {
    @Test
    fun `values of keys are indexed`() {
        val keys = values(
            """
            - type: entity
              parent: BaseItem
              id: Crowbar
              name: crowbar-name
            """,
        )

        assertTrue(keys.containsAll(listOf("BaseItem", "Crowbar", "crowbar-name")))
    }

    @Test
    fun `sequence items are indexed`() {
        val keys = values(
            """
              parent:
              - BaseItem
              - BaseTool
            """,
        )

        assertTrue(keys.containsAll(listOf("BaseItem", "BaseTool")))
    }

    @Test
    fun `inline sequences are split`() {
        val keys = values("""  categories: [ HideSpawnMenu, Cargo ]""")

        assertTrue(keys.containsAll(listOf("HideSpawnMenu", "Cargo")))
    }

    /** `sequences:` of variants nests a list per variant; the line used to match nothing. */
    @Test
    fun `nested inline sequences are split`() {
        val keys = values("""    sequences: [ [AirSensorVoxBase, GasVentPump], [AirSensorVoxBase, GasVentPumpAlt1] ] # vents""")

        assertTrue(keys.containsAll(listOf("AirSensorVoxBase", "GasVentPump", "GasVentPumpAlt1")))
    }

    /**
     * An anchor stands between the colon and the value, and reading it as the value cost the whole
     * line: 46 values of ss14-wega are written this way, and `door-remote-open-close-text` was not
     * findable at all.
     */
    @Test
    fun `an anchored value is indexed`() {
        val keys = values("""      tooltip: &TextOpenClose door-remote-open-close-text""")

        assertTrue(keys.contains("door-remote-open-close-text"))
    }

    @Test
    fun `an anchor is not indexed as a value of its own`() {
        val keys = values("""      tooltip: &TextOpenClose door-remote-open-close-text""")

        assertFalse(keys.contains("TextOpenClose"))
    }

    /** Both sides here are messages, and a dashed key must not swallow the value after it. */
    @Test
    fun `a key with dashes keeps its value`() {
        val keys = values(
            """
              words:
                accent-cowboy-words-1: accent-cowboy-replacement-1
            """,
        )

        assertTrue(keys.contains("accent-cowboy-replacement-1"))
    }

    @Test
    fun `quotes are stripped`() {
        assertTrue(values("""  parent: "BaseItem"""").contains("BaseItem"))
    }

    @Test
    fun `values that cannot be references are left out`() {
        val keys = values(
            """
            - type: entity
              sprite: Objects/Tools/crowbar.rsi
              amount: 12
              enabled: true
              color: '#4a90d9'
            """,
        )

        assertFalse(keys.contains("true"))
        assertFalse(keys.contains("12"))
        assertFalse(keys.any { it.contains('/') })
    }

    /** A comment is not a reference: the annotator never sees one, so neither should the index. */
    @Test
    fun `commented lines are ignored`() {
        val keys = values(
            """
            - type: entity
              parent: BaseItem # was BaseTool
            """,
        )

        assertTrue(keys.contains("BaseItem"))
        assertFalse(keys.contains("BaseTool"))
    }

    @Test
    fun `a byte order mark does not hide the first line`() {
        assertTrue(values("﻿  parent: BaseItem").contains("BaseItem"))
    }

    @Test
    fun `keys themselves are not values`() {
        val keys = values(
            """
            - type: entity
              components:
              - type: Sprite
            """,
        )

        assertEquals(setOf("Sprite"), keys - "entity")
    }

    @Test
    fun `sprite states are keyed apart from ids and messages`() {
        val keys = values(
            """
            - type: Sprite
              sprite: Objects/Tools/crowbar.rsi
              state: icon
              layers:
              - state: equipped-BELT
            """,
        )

        assertTrue(keys.containsAll(listOf(RobustYamlValueIndex.stateKey("icon"), RobustYamlValueIndex.stateKey("equipped-BELT"))))
        // A plain lower-case word is neither an id nor a message; only the state key carries it.
        assertFalse("icon" in keys)
    }

    @Test
    fun `a state in csharp is keyed beside the path that owns it`() {
        val keys = RobustYamlValueIndex.values(
            """new SpriteSpecifier.Rsi(new ResPath("/Textures/Interface/Misc/job_icons.rsi"), "Syndicate");""",
            "cs",
        ).keys

        assertEquals(setOf(RobustYamlValueIndex.stateKey("Syndicate")), keys)
    }

    @Test
    fun `a state inside a flow mapping is keyed too`() {
        val keys = values("  icon: { sprite: Objects/Tools/wrench.rsi, state: icon }")

        assertTrue(RobustYamlValueIndex.stateKey("icon") in keys)
    }

    @Test
    fun `other keys that name a state and paths to a frame are keyed as states`() {
        val keys = values(
            """
            - type: EntityStorageVisuals
              stateDoorOpen: generic_open
              magState: mag
            - type: Parallax
              path: "/Textures/Decals/dirty.rsi/damaged.png"
            """,
        )

        for (state in listOf("generic_open", "mag", "damaged")) {
            assertTrue(state, RobustYamlValueIndex.stateKey(state) in keys)
        }
    }

    @Test
    fun `a path to a frame in csharp is keyed by its state`() {
        val keys = RobustYamlValueIndex.values(
            """var icon = new SpriteSpecifier.Texture(new ResPath("/Textures/Decals/dirty.rsi/damaged.png"));""",
            "cs",
        ).keys

        assertTrue(RobustYamlValueIndex.stateKey("damaged") in keys)
    }

    private fun values(text: String): Set<String> =
        RobustYamlValueIndex.values(text.trimIndent()).keys

    /** A dictionary keyed by ids names a prototype in every key: `Zombie:` under `weights:`. */
    @Test
    fun `names of keys shaped like ids are indexed`() {
        val keys = values(
            """
            - type: weightedRandom
              id: WegaSecretLarge
              weights:
                Extended: 0.01 # fallback
                Zombie: 0.05
            """.trimIndent(),
        )

        assertTrue("Extended" in keys)
        assertTrue("Zombie" in keys)
    }

    /**
     * The name of a key does not depend on the value parsing: a flow mapping with a space inside it
     * matched nothing as a value and used to take its key along.
     */
    @Test
    fun `a key is indexed whatever its value looks like`() {
        val keys = values("""      swappable-instrument-style-aah: {52: 0}""")

        assertTrue("swappable-instrument-style-aah" in keys)
    }

    @Test
    fun `keys of a flow mapping are indexed`() {
        val keys = values("""    cost: { Telecrystal: 4, Gold: 1 }""")

        assertTrue("Telecrystal" in keys)
        assertTrue("Gold" in keys)
    }
}
