package com.jetbrains.rider.plugins.robustyaml.index

import com.intellij.openapi.project.Project
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.indexing.DataIndexer
import com.intellij.util.indexing.FileBasedIndex
import com.intellij.util.indexing.FileContent
import com.intellij.util.indexing.ID
import com.intellij.util.indexing.ScalarIndexExtension
import com.intellij.util.io.EnumeratorStringDescriptor
import com.intellij.util.io.KeyDescriptor

/**
 * Names the content gives to sprite layers: every string in a `map:` of a layer. A datafield whose
 * value the code hands to `SpriteSystem.Layer*(…, key, …)` names one of these —
 * `layer: maskUnderHair` of `ClothingLayerBookmark` is looked up on the wearer, whose
 * `species_appearance.yml` declares `map: [ "maskUnderHair" ]`.
 *
 * Enum references (`enum.HumanoidVisualLayers.Chest`) are left out: a string field cannot hold one,
 * and the 1196 enums of the checkout have their own index. What is left on ss14-wega is about 240
 * names, written as a flow list in 3049 places and as a block list in 6.
 */
class RobustSpriteLayerIndex : ScalarIndexExtension<String>() {
    override fun getName(): ID<String, Void> = NAME

    override fun getVersion(): Int = 1

    override fun dependsOnFileContent(): Boolean = true

    override fun getKeyDescriptor(): KeyDescriptor<String> = EnumeratorStringDescriptor.INSTANCE

    override fun getInputFilter(): FileBasedIndex.InputFilter =
        FileBasedIndex.InputFilter { it.extension.equals("yml", ignoreCase = true) }

    override fun getIndexer(): DataIndexer<String, Void, FileContent> =
        DataIndexer { content -> layerNames(content.contentAsText).associateWith { null } }

    companion object {
        val NAME: ID<String, Void> = ID.create("robustyaml.sprite.layers")

        private val FLOW = Regex("""(?m)^[ \t]*(?:-[ \t]+)?map[ \t]*:[ \t]*\[([^\]\r\n]*)\]""")
        private val BLOCK = Regex("""(?m)^([ \t]*)(?:-[ \t]+)?map[ \t]*:[ \t]*(?:#.*)?\r?$""")
        private val ITEM = Regex("""^[ \t]*-[ \t]+(.+?)[ \t]*(?:#.*)?$""")

        /** The names a file gives to sprite layers, enum references excluded. */
        fun layerNames(text: CharSequence): Set<String> {
            val names = mutableSetOf<String>()
            for (match in FLOW.findAll(text)) {
                for (item in match.groupValues[1].split(',')) addName(item, names)
            }
            for (match in BLOCK.findAll(text)) {
                val indent = match.groupValues[1].length
                val rest = text.subSequence(match.range.last + 1, text.length)
                for (line in rest.lineSequence().drop(1)) {
                    if (line.isBlank()) continue
                    val item = ITEM.find(line) ?: break
                    if (line.length - line.trimStart().length < indent) break
                    addName(item.groupValues[1], names)
                }
            }
            return names
        }

        private fun addName(raw: String, into: MutableSet<String>) {
            val name = raw.trim().removeSurrounding("\"").removeSurrounding("'").trim()
            if (name.isEmpty() || name.startsWith(ENUM_PREFIX) || name.any { it.isWhitespace() }) return
            into += name
        }

        private const val ENUM_PREFIX = "enum."

        /** Every layer name of the checkout, sorted, kept for as long as no PSI changes. */
        fun names(project: Project): List<String> =
            CachedValuesManager.getManager(project).getCachedValue(project) {
                val names = FileBasedIndex.getInstance().getAllKeys(NAME, project).sorted()
                CachedValueProvider.Result.create(names, PsiModificationTracker.MODIFICATION_COUNT)
            }
    }
}
