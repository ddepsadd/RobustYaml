package com.jetbrains.rider.plugins.robustyaml

import com.jetbrains.rider.plugins.robustyaml.index.RobustDataFieldIndex
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which YAML keys name a prototype, read off C# without a parser. The rule behind them is global by
 * key name while the truth is per owning type, so a name declared as anything else anywhere has to
 * fall out — a rename reads these keys and writes into the content through them.
 */
class RobustDataFieldIndexTest {
    private fun prototypeFields(text: String): Map<String, String> =
        RobustDataFieldIndex.index(text)
            .filterKeys { it.startsWith(RobustDataFieldIndex.PROTOTYPE_FIELD_KEY) }
            .mapKeys { it.key.removePrefix(RobustDataFieldIndex.PROTOTYPE_FIELD_KEY) }

    private fun valueFields(text: String): Map<String, String> =
        RobustDataFieldIndex.index(text)
            .filterKeys { it.startsWith(RobustDataFieldIndex.PROTOTYPE_VALUE_FIELD_KEY) }
            .mapKeys { it.key.removePrefix(RobustDataFieldIndex.PROTOTYPE_VALUE_FIELD_KEY) }

    private fun plainFields(text: String): Set<String> =
        RobustDataFieldIndex.index(text).keys
            .filter { it.startsWith(RobustDataFieldIndex.PLAIN_FIELD_KEY) }
            .mapTo(mutableSetOf()) { it.removePrefix(RobustDataFieldIndex.PLAIN_FIELD_KEY) }

    @Test
    fun `a ProtoId field names the prototype of its argument`() {
        val fields = prototypeFields(
            """
            public sealed partial class LatheRecipePrototype
            {
                [DataField("result")] public ProtoId<EntityPrototype> Result;
            }
            """.trimIndent(),
        )

        assertEquals(mapOf("result" to "EntityPrototype"), fields)
    }

    /** In YAML a list of ids and a single id are written the same way, so the collection is transparent. */
    @Test
    fun `a collection of ProtoId names the same prototype`() {
        val fields = prototypeFields(
            """
            public sealed partial class RandomSpawnerComponent
            {
                [DataField] public List<EntProtoId> Prototypes = new();
            }
            """.trimIndent(),
        )

        assertEquals(mapOf("prototypes" to "EntityPrototype"), fields)
    }

    /**
     * The serializer overrides the type: the field is a plain string and the prototype is named
     * nowhere else. Its argument is the last one — the dictionary serializers carry the value type
     * in front of it.
     */
    @Test
    fun `a serializer names the prototype the field type does not`() {
        val fields = prototypeFields(
            """
            public sealed partial class ConstructionComponent
            {
                [DataField("graph", required: true,
                    customTypeSerializer: typeof(PrototypeIdSerializer<ConstructionGraphPrototype>))]
                public string Graph = default!;

                [DataField(customTypeSerializer:
                    typeof(PrototypeIdDictionarySerializer<int, StackPrototype>))]
                public Dictionary<string, int> Stacks = new();
            }
            """.trimIndent(),
        )

        assertEquals(
            mapOf("graph" to "ConstructionGraphPrototype", "stacks" to "StackPrototype"),
            fields,
        )
    }

    @Test
    fun `a field of any other type is written down as plain`() {
        val text =
            """
            public sealed partial class SpriteComponent
            {
                [DataField("sprite")] public string? Sprite;
                [DataField] public bool Visible = true;
            }
            """.trimIndent()

        assertEquals(emptyMap<String, String>(), prototypeFields(text))
        assertEquals(setOf("sprite", "visible"), plainFields(text))
    }

    /**
     * The name is what both sides are keyed by, and this is the whole reason the plain half exists:
     * `name` is a `ProtoId` in one class of the checkout and a string in a hundred others, and 249
     * values of ss14-wega written under it are ids of something else entirely.
     */
    @Test
    fun `a name declared both ways is written down both ways`() {
        val text =
            """
            public sealed partial class AntagPrototype
            {
                [DataField] public string Name = string.Empty;
            }

            public sealed partial class StartingGearPrototype
            {
                [DataField] public ProtoId<EntityPrototype> Name;
            }
            """.trimIndent()

        assertEquals(mapOf("name" to "EntityPrototype"), prototypeFields(text))
        assertEquals(setOf("name"), plainFields(text))
    }

    /**
     * The ids of a dictionary stand in the values of the mapping, one per line under a key the
     * author invents — `mask: ClothingMaskBreath` under `equipment:`, where `mask` is a datafield of
     * nothing. Without this key the value is reachable by no rule at all.
     */
    @Test
    fun `a dictionary of ids is written down by its value side`() {
        val text =
            """
            public sealed partial class ChameleonOutfitPrototype
            {
                [DataField] public Dictionary<string, EntProtoId> Equipment { get; set; } = new();
            }
            """.trimIndent()

        assertEquals(mapOf("equipment" to "EntityPrototype"), valueFields(text))
    }

    /** A collection is transparent on the value side too: in YAML both are written under one key. */
    @Test
    fun `a dictionary of lists of ids names the same prototype`() {
        val fields = valueFields(
            """
            public sealed partial class LoadoutPrototype
            {
                [DataField] public Dictionary<string, List<ProtoId<EntityPrototype>>> Items = new();
            }
            """.trimIndent(),
        )

        assertEquals(mapOf("items" to "EntityPrototype"), fields)
    }

    /**
     * `Dictionary<ProtoId<X>, int>` carries its ids in the keys of the mapping, and a key is not
     * where a reference of ours can live: taking it for the value side would put a rename over the
     * amounts written to the right of it.
     */
    @Test
    fun `a dictionary keyed by ids is not a dictionary of ids`() {
        val text =
            """
            public sealed partial class LatheRecipePrototype
            {
                [DataField] public Dictionary<ProtoId<MaterialPrototype>, int> Materials = new();
            }
            """.trimIndent()

        assertEquals(emptyMap<String, String>(), valueFields(text))
        assertEquals(mapOf("materials" to "MaterialPrototype"), prototypeFields(text))
    }

    /** The two dictionary serializers differ by one word, and only one of them checks values. */
    @Test
    fun `only the value dictionary serializer names the value side`() {
        val text =
            """
            public sealed partial class ConstructionComponent
            {
                [DataField(customTypeSerializer:
                    typeof(PrototypeIdValueDictionarySerializer<string, EntityPrototype>))]
                public Dictionary<string, string> Spawns = new();

                [DataField(customTypeSerializer:
                    typeof(PrototypeIdDictionarySerializer<int, StackPrototype>))]
                public Dictionary<string, int> Stacks = new();
            }
            """.trimIndent()

        assertEquals(mapOf("spawns" to "EntityPrototype"), valueFields(text))
    }

    @Test
    fun `path fields are told from everything else by their type`() {
        val keys = RobustDataFieldIndex.index(
            """
            [RegisterComponent]
            public sealed partial class MapLoaderComponent : Component
            {
                [DataField] public ResPath MapPath;
                [DataField] public ResPath? GridPath;
                [DataField] public List<ResPath> Extra = new();
                [DataField] public SoundSpecifier UseSound = default!;
                [DataField] public float Delay;
                [DataField(customTypeSerializer: typeof(ResPathSerializer))] public ResPath ShuttlePath = new("/Maps/a.yml");
                [DataField(customTypeSerializer: typeof(TimeOffsetSerializer))] public ResPath Raw = default;
            }
            """.trimIndent(),
        ).keys

        for (name in listOf("mapPath", "gridPath", "extra", "useSound", "shuttlePath")) {
            org.junit.Assert.assertTrue(name, RobustDataFieldIndex.PATH_FIELD_KEY + name in keys)
        }
        for (name in listOf("delay", "raw")) {
            org.junit.Assert.assertTrue(name, RobustDataFieldIndex.NOT_PATH_FIELD_KEY + name in keys)
        }
    }

    private fun dictionaryKeys(text: String): Map<String, String> =
        RobustDataFieldIndex.index(text)
            .filterKeys { it.startsWith(RobustDataFieldIndex.DICTIONARY_KEY_FIELD_KEY) }
            .mapKeys { it.key.removePrefix(RobustDataFieldIndex.DICTIONARY_KEY_FIELD_KEY) }

    /**
     * The keys of a dictionary are recorded per owning class: `weights:` is keyed by strings in one
     * class and by ids in its siblings, and the name alone cannot tell them apart.
     */
    @Test
    fun `the keys of a dictionary are recorded per owner`() {
        val keys = dictionaryKeys(
            """
            [Prototype]
            public sealed partial class WeightedRandomPrototype : IWeightedRandomPrototype
            {
                [DataField(required: true)]
                public Dictionary<string, float> Weights { get; private set; } = new();
            }

            [Prototype]
            public sealed partial class WeightedRandomOrePrototype : IWeightedRandomPrototype<OrePrototype>
            {
                [DataField(required: true)]
                public Dictionary<ProtoId<OrePrototype>, float> Weights { get; private set; } = new();
            }
            """.trimIndent(),
        )

        assertEquals(
            mapOf(
                "WeightedRandomPrototype.weights" to RobustDataFieldIndex.STRING_KEYS,
                "WeightedRandomOrePrototype.weights" to "OrePrototype",
            ),
            keys,
        )
    }

    /**
     * The serializer over keys names their prototype, its twin over values does not; any other
     * serializer of its own reads the mapping its own way, and the type beside it says nothing.
     */
    @Test
    fun `the keys of a dictionary follow its serializer`() {
        val keys = dictionaryKeys(
            """
            public sealed partial class DamageSpecifier
            {
                [DataField("types", customTypeSerializer: typeof(PrototypeIdDictionarySerializer<FixedPoint2, DamageTypePrototype>))]
                public Dictionary<string, FixedPoint2> DamageDict = new();

                [DataField(customTypeSerializer: typeof(PrototypeIdValueDictionarySerializer<string, EntityPrototype>))]
                public Dictionary<string, string> Slots = new();

                [DataField(customTypeSerializer: typeof(SomeOtherSerializer))]
                public Dictionary<string, int> Odd = new();

                [DataField] public Dictionary<EntProtoId, int> Counts = new();
                [DataField] public Dictionary<Gas, float> Moles = new();
                [DataField] public float NotADictionary;
            }
            """.trimIndent(),
        )

        assertEquals(
            mapOf(
                "DamageSpecifier.types" to "DamageTypePrototype",
                "DamageSpecifier.counts" to "EntityPrototype",
            ),
            keys,
        )
    }
}
