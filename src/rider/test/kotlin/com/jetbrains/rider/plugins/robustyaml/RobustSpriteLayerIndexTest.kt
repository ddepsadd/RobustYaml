package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.index.RobustSpriteLayerIndex
import org.junit.Assert.assertEquals
import org.junit.Test

/** Names given to sprite layers by `map:` — what a field holding a layer key may name. */
class RobustSpriteLayerIndexTest {
    @Test
    fun `a flow map gives its strings and drops enum references`() {
        val names = RobustSpriteLayerIndex.layerNames(
            """
            - type: Sprite
              layers:
              - map: [ "enum.HumanoidVisualLayers.Chest" ]
              - map: [ "maskUnderHair" ] # Corvax-Wega-NeckGaiter-Layer
              - state: base
                map: [ light, 'unshaded', "empty-icon" ]
            """.trimIndent(),
        )

        assertEquals(setOf("maskUnderHair", "light", "unshaded", "empty-icon"), names)
    }

    @Test
    fun `a block map gives its items and stops at the next key`() {
        val names = RobustSpriteLayerIndex.layerNames(
            """
              layers:
              - map:
                - foldedLayer
                - "openLayer" # comment
                state: icon
            """.trimIndent(),
        )

        assertEquals(setOf("foldedLayer", "openLayer"), names)
    }
}
