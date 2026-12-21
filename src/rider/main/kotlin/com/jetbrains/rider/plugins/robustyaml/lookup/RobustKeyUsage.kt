package com.jetbrains.rider.plugins.robustyaml.lookup

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.indexing.FileBasedIndex
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.index.RobustPrototypeIdsByKindIndex
import com.jetbrains.rider.plugins.robustyaml.index.RobustYamlReferenceIndex
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLMapping
import java.util.concurrent.ConcurrentHashMap

/**
 * How often each key already stands under the same field of the same owner elsewhere: the order of
 * dictionary-key completion. Every game preset is a valid key of `weights:`, but a secret rotation
 * is built from the dozen the other tables already weigh, not from `Sandbox` or `Deathmatch`; the
 * materials of a lathe recipe are mostly the same handful. Ranking, never filtering — an id nobody
 * has used yet stays in the list, below.
 *
 * The owner is a prototype kind or a component, and the candidates come from the index without
 * opening anything: files declaring that kind, or files naming that component. Only the field
 * directly under the owner is counted — the shape [RobustDictionaryKeys] answers for too. The walk is
 * PSI and is redone after an edit; owners whose files run past [MAX_FILES] are not ranked at all
 * (on ss14-wega `weightedRandom` lives in 12 files, `latheRecipe` in 48, `Construction` in 237).
 */
object RobustKeyUsage {
    private const val MAX_FILES = 150

    /** Key → how many mappings of [field] across the content hold it; empty when there is no telling. */
    fun counts(field: YAMLKeyValue): Map<String, Int> {
        val declaration = RobustYamlContext.declarationAround(field) ?: return emptyMap()
        if (field.parentMapping !== declaration.mapping) return emptyMap()
        val project = field.project
        val cache = CachedValuesManager.getManager(project).getCachedValue(project) {
            CachedValueProvider.Result.create(
                ConcurrentHashMap<String, Map<String, Int>>(),
                PsiModificationTracker.MODIFICATION_COUNT,
            )
        }
        val key = "${declaration.isComponent}:${declaration.name}:${field.keyText}"
        return cache.getOrPut(key) { compute(project, declaration.isComponent, declaration.name, field.keyText) }
    }

    private fun compute(project: Project, isComponent: Boolean, owner: String, field: String): Map<String, Int> {
        val scope = RobustPrototypeIndex.prototypeScope(project)
        val index = FileBasedIndex.getInstance()
        val files =
            if (isComponent) index.getContainingFiles(RobustYamlReferenceIndex.NAME, RobustYamlReferenceIndex.COMPONENT_PREFIX + owner, scope)
            else index.getContainingFiles(RobustPrototypeIdsByKindIndex.NAME, owner, scope)
        if (files.size > MAX_FILES) return emptyMap()

        val counts = HashMap<String, Int>()
        val manager = PsiManager.getInstance(project)
        for (file in files) {
            ProgressManager.checkCanceled()
            val psi = manager.findFile(file) ?: continue
            for (keyValue in PsiTreeUtil.findChildrenOfType(psi, YAMLKeyValue::class.java)) {
                if (keyValue.keyText != field) continue
                val declaration = RobustYamlContext.declarationAround(keyValue) ?: continue
                if (declaration.isComponent != isComponent || declaration.name != owner) continue
                if (keyValue.parentMapping !== declaration.mapping) continue
                val mapping = keyValue.value as? YAMLMapping ?: continue
                for (entry in mapping.keyValues) {
                    val name = entry.keyText.takeIf { it.isNotEmpty() } ?: continue
                    counts.merge(name, 1, Int::plus)
                }
            }
        }
        return counts
    }
}
