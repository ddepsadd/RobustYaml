package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDictionaryKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * When the keys of a string-keyed dictionary are taken for ids of one kind. Rename writes through the
 * answer, so every rule here is a reason **not** to claim a key: a wrong yes rewrites content, a wrong
 * no only costs a Ctrl+click.
 */
class RobustDictionaryConsensusTest {
    /** The kinds declaring each id, as in ss14-wega. */
    private val declared = mapOf(
        "Extended" to setOf("gamePreset"),
        "VeilCult" to setOf("achievement", "gamePreset", "npcFaction", "entity", "guideEntry"),
        "BloodCult" to setOf("achievement", "npcFaction", "gamePreset", "guideEntry", "entity"),
        "Zombie" to setOf("gamePreset", "npcFaction", "damageModifierSet", "entity", "antag", "emoteSounds"),
        "Traitor" to setOf("gamePreset", "lobbyBackground", "codewordFaction", "entity", "antag", "antagSpecifier"),
        "default" to setOf("ghostRoleRaffleDecider", "ghostRoleRaffleSettings", "typingIndicator"),
        "Steel" to setOf("material", "stack"),
    )

    private fun consensus(vararg keys: String): String? =
        RobustDictionaryKeys.consensus(keys.toList()) { declared[it].orEmpty() }

    @Test
    fun `keys sharing one kind are ids of it`() {
        assertEquals("gamePreset", consensus("Extended", "VeilCult", "BloodCult", "Zombie", "Traitor"))
    }

    /** One dead key is what the warning is for, and it must not cost the others their reference. */
    @Test
    fun `one unknown key does not break the crowd`() {
        assertEquals("gamePreset", consensus("Extended", "Zombie", "Xenoborgz"))
    }

    @Test
    fun `two unknown keys do`() {
        assertNull(consensus("Extended", "Zombie", "Xenoborgz", "Survivall"))
    }

    /** `VeilCult` and `BloodCult` alone are five kinds at once; nothing says which one is meant. */
    @Test
    fun `kinds that do not narrow to one decide nothing`() {
        assertNull(consensus("VeilCult", "BloodCult"))
    }

    /** `coloring: { default: … }` is three kinds of id by accident, and one key is no crowd. */
    @Test
    fun `a single declared key is not enough`() {
        assertNull(consensus("default"))
        assertNull(consensus("Extended", "Xenoborgz"))
    }

    @Test
    fun `keys of no common kind are no ids`() {
        assertNull(consensus("Extended", "Steel"))
    }

    /** A number or an enum reference means the mapping is something else entirely. */
    @Test
    fun `a key that is not shaped like an id stops the rule`() {
        assertNull(consensus("Extended", "Zombie", "52"))
        assertNull(consensus("Extended", "Zombie", "enum.DoorVisuals.State"))
    }
}
