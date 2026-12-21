package com.jetbrains.rider.plugins.robustyaml.lookup

import com.intellij.codeInsight.completion.CompletionUtilCore
import com.intellij.psi.PsiElement
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.index.RobustDataFieldIndex
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLMapping

/**
 * Keys of a dictionary that name prototypes. The keys of a mapping were never references: only
 * values were, so `materials: { Steel: 100 }` had no Ctrl+click and, worse, a rename of `Steel` left
 * every recipe keyed by the old name.
 *
 * Two sources decide it, both read from indexes so that the answer is the same for a file nobody has
 * opened — the situation Find Usages and rename work in:
 * - the type of the keys, when it says so: `Dictionary<ProtoId<X>, Y>`, `Dictionary<EntProtoId, Y>`,
 *   `PrototypeIdDictionarySerializer<Y, X>`;
 * - the keys themselves, when the type is `string`. `WeightedRandomPrototype.Weights` is a
 *   `Dictionary<string, float>` and means game presets in `secret_weights.yml`, objective groups in
 *   `objectiveGroups.yml` and lawsets in `silicon-laws.yml`: the meaning is decided by whoever calls
 *   `Index<GamePresetPrototype>(weights.Pick())`, a data flow no index follows. What the mapping does
 *   say is what its keys are — and when they are all ids of one and the same kind, they are that.
 *
 * Only a direct field of a class the index knows is answered — of the declaration, of a component,
 * or of the class a `!type:` tag names. Deeper down the owning type is something only the backend can
 * tell, and a reference must not wait for it.
 */
object RobustDictionaryKeys {
    /** The kind the keys of [field]'s mapping name, or null when they name no prototype. */
    fun kindOf(field: YAMLKeyValue): String? {
        val mapping = field.value as? YAMLMapping ?: return null
        return CachedValuesManager.getCachedValue(mapping) {
            CachedValueProvider.Result.create(compute(mapping), PsiModificationTracker.MODIFICATION_COUNT)
        }
    }

    /** The kind [key] names as a key of a dictionary, or null when it is no such key. */
    fun kindOfKey(key: YAMLKeyValue): String? {
        if (key.key == null) return null
        // The two structural keys never name a prototype as a key: `type:` names a kind or a
        // component, and a nested `id:` is a declaration or the name of an animation. Turning them
        // away here also keeps every caller from touching an index on the commonest keys there are.
        if (key.keyText == ID_KEY || key.keyText == TYPE_KEY) return null
        return kindOf(RobustYamlContext.mappingOwner(key) ?: return null)
    }

    /**
     * Whether the kind of [field]'s keys was read off the keys themselves: the type said `string`. The
     * typed side is checked from the backend's answer already, so only this one needs a check of its
     * own.
     */
    fun isStringKeyed(field: YAMLKeyValue): Boolean = sideOf(field) == RobustDataFieldIndex.STRING_KEYS

    /**
     * The field whose mapping [position] stands in as a key: the nearest key-value above it whose
     * **value** holds the position. Standing in the value of `Zombie:`, that is `Zombie` itself, whose
     * value is no mapping and so answers nothing.
     */
    fun fieldAt(position: PsiElement): YAMLKeyValue? {
        var current = PsiTreeUtil.getParentOfType(position, YAMLKeyValue::class.java, false)
        while (current != null) {
            val value = current.value
            if (value != null && PsiTreeUtil.isAncestor(value, position, false)) return current
            current = PsiTreeUtil.getParentOfType(current, YAMLKeyValue::class.java, true)
        }
        return null
    }

    private fun compute(mapping: YAMLMapping): String? {
        val field = mapping.parent as? YAMLKeyValue ?: return null
        val side = sideOf(field) ?: return null
        val project = field.project
        if (side != RobustDataFieldIndex.STRING_KEYS) return RobustPrototypeIndex.kindOfClass(project, side)

        // The copy completion works on carries its dummy identifier as a key of its own; it must not vote.
        val keys = mapping.keyValues.map { it.keyText }.filterNot { CompletionUtilCore.DUMMY_IDENTIFIER_TRIMMED in it }
        return consensus(keys) { id -> RobustPrototypeIndex.sites(project, id).mapTo(mutableSetOf()) { it.kind } }
    }

    /** What the index says about the keys of [field]: a prototype class, [RobustDataFieldIndex.STRING_KEYS] or null. */
    private fun sideOf(field: YAMLKeyValue): String? {
        val declaration = RobustYamlContext.declarationAround(field) ?: return null
        val origin = RobustYamlContext.originTo(declaration, field) ?: return null
        if (origin.path.isNotEmpty()) return null
        val project = field.project
        val owner = origin.root ?: RobustDataFields.rootClass(project, declaration) ?: return null
        return RobustDataFields.dictionaryKeys(project, owner, field.keyText)
    }

    /**
     * The one kind every declared key of a string-keyed dictionary is an id of, or null.
     *
     * Strict on purpose, because rename writes through what this answers:
     * - every key has to look like an id — a number or `enum.X.Y` means the mapping is something else;
     * - at least [MIN_DECLARED] keys are declared: a lone `default:` under `coloring:` is an id of
     *   three kinds by accident, and one key is no crowd;
     * - at most [MAX_UNKNOWN] is not — the dead one is what the warning is for, and two of them mean the
     *   crowd is not what it looks like;
     * - the kinds the declared keys share come down to exactly one. `VeilCult` and `BloodCult` are
     *   both a game preset, an entity, a faction, an achievement and a guide entry; `Extended` beside
     *   them is only a preset, and that settles it. Where nothing settles it the keys stay plain text:
     *   renaming the entity `BloodCult` must not rewrite a table of presets.
     */
    fun consensus(keys: List<String>, kindsOf: (String) -> Set<String>): String? {
        var common: MutableSet<String>? = null
        var declared = 0
        var unknown = 0
        for (key in keys) {
            if (!ID_SHAPE.matches(key)) return null
            val kinds = kindsOf(key)
            if (kinds.isEmpty()) {
                if (++unknown > MAX_UNKNOWN) return null
                continue
            }
            declared++
            common = common?.apply { retainAll(kinds) } ?: kinds.toMutableSet()
            if (common.isEmpty()) return null
        }
        if (declared < MIN_DECLARED) return null
        return common?.singleOrNull()
    }

    private val ID_SHAPE = Regex("""[A-Za-z][A-Za-z0-9_\-]*""")
    private const val MIN_DECLARED = 2
    private const val MAX_UNKNOWN = 1
    private const val ID_KEY = "id"
    private const val TYPE_KEY = "type"
}
