package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.index.RobustEnumIndex
import com.jetbrains.rider.plugins.robustyaml.inspection.RobustValidation
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustEnums
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `enum.Type.Member`: the split is the one `ReflectionManager.TryParseEnumReference` makes, and the
 * declarations are read from C# text with comments and literals out of the way.
 */
class RobustEnumsTest {
    @Test
    fun `a reference splits at the last dot`() {
        assertEquals(RobustEnums.Reference("HumanoidVisualLayers", "Hair"), RobustEnums.parse("enum.HumanoidVisualLayers.Hair"))
    }

    @Test
    fun `a qualified type loses its first segment`() {
        // `enum.Trigger.TriggerVisuals.VisualState` names `TriggerVisuals`, as the engine reads it.
        assertEquals(RobustEnums.Reference("TriggerVisuals", "VisualState"), RobustEnums.parse("enum.Trigger.TriggerVisuals.VisualState"))
    }

    @Test
    fun `an unfinished reference has no member yet`() {
        assertEquals(RobustEnums.Reference("Humanoid", null), RobustEnums.parse("enum.Humanoid"))
        assertEquals(RobustEnums.Reference("HumanoidVisualLayers", ""), RobustEnums.parse("enum.HumanoidVisualLayers."))
        assertNull(RobustEnums.parse("HumanoidVisualLayers.Hair"))
    }

    @Test
    fun `members are read past attributes, values and comments`() {
        val enums = RobustEnumIndex.enums(
            """
            /// <summary> enum Prose { NotAMember } </summary>
            [Serializable, NetSerializable]
            public enum HumanoidVisualLayers : byte
            {
                [Obsolete] Hair = 1,
                FacialHair, // the beard
                // Removed,
                /* Gone, */
                Snout,
            }
            var text = "enum Fake { Member }";
            """.trimIndent(),
        )

        assertEquals(mapOf("HumanoidVisualLayers" to setOf("Hair", "FacialHair", "Snout")), enums)
    }

    private val layers = setOf("Hair", "FacialHair", "RHand", "LHand", "RArm", "LArm")
    private fun check(text: String) =
        RobustValidation.enumReference(text, { if (it == "HumanoidVisualLayers") layers else emptySet() }, { listOf("HumanoidVisualLayers", "GunVisualLayers") })

    @Test
    fun `a member the enum lacks is an error on the member, with the nearest one offered`() {
        val text = "enum.HumanoidVisualLayers.RightHand"
        val problem = check(text)!!

        assertEquals("RightHand", text.substring(problem.start, problem.end))
        assertEquals("enum.HumanoidVisualLayers.RHand", problem.replacements.first())
    }

    @Test
    fun `an unknown enum is an error on the type`() {
        val text = "enum.HumanoidVisualLayer.Hair"
        val problem = check(text)!!

        assertEquals("HumanoidVisualLayer", text.substring(problem.start, problem.end))
        assertEquals("enum.HumanoidVisualLayers.Hair", problem.replacements.first())
    }

    @Test
    fun `case matters, as Enum Parse is called without ignoreCase`() {
        val problem = check("enum.HumanoidVisualLayers.hair")!!

        assertEquals("enum.HumanoidVisualLayers.Hair", problem.replacements.first())
    }

    @Test
    fun `silent on what resolves, on numbers, on unfinished text and without an index`() {
        assertNull(check("enum.HumanoidVisualLayers.RHand"))
        assertNull(check("enum.HumanoidVisualLayers.3"))
        assertNull(check("enum.HumanoidVisualLayers."))
        assertNull(check("enum.Humanoid"))
        assertNull(RobustValidation.enumReference("enum.Anything.Hair", { emptySet() }, { emptyList() }))
    }

    @Test
    fun `a member after a preprocessor line is kept`() {
        val enums = RobustEnumIndex.enums(
            """
            public enum DrawDepth
            {
                LowFloors = -18,
                #region SubfloorEntities
                ThickPipe = -17,
                #endregion
                BelowFloor = -10,
            #if DEBUG
                Debug,
            #endif
            }
            """.trimIndent(),
        )

        assertEquals(setOf("LowFloors", "ThickPipe", "BelowFloor", "Debug"), enums["DrawDepth"])
    }
}
