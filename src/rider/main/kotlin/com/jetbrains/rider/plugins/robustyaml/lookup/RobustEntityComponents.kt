package com.jetbrains.rider.plugins.robustyaml.lookup

import com.intellij.openapi.project.Project
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import org.jetbrains.yaml.psi.YAMLMapping
import org.jetbrains.yaml.psi.YAMLScalar
import org.jetbrains.yaml.psi.YAMLSequence
import java.util.concurrent.ConcurrentHashMap

/**
 * The components an entity prototype ends up with once its parents are merged in — the set
 * `EntProtoIdSerializer<T>.Validate` looks in. It reads `_kinds[kind].Results`, and `Results` is the
 * mapping after `PushCompositionWithGenericNode` over the parents, so a component written on an
 * ancestor counts, abstract ancestors included: `BaseItem` is abstract and gives `Item` to thousands.
 */
object RobustEntityComponents {
    /** Every component name on [id] and its ancestors. Memoised for one pass of the daemon. */
    fun of(project: Project, id: String): Set<String> =
        cache(project).computeIfAbsent(id) { collect(project, it, mutableSetOf()) }

    private fun collect(project: Project, id: String, visited: MutableSet<String>): Set<String> {
        if (!visited.add(id) || visited.size > MAX_CHAIN) return emptySet()

        val found = mutableSetOf<String>()
        for (declaration in RobustPrototypeIndex.findDeclarations(project, id, ENTITY_KIND)) {
            val prototype = PsiTreeUtil.getParentOfType(declaration, YAMLMapping::class.java, true) ?: continue
            val components = prototype.getKeyValueByKey(COMPONENTS_KEY)?.value as? YAMLSequence
            for (item in components?.items.orEmpty()) {
                val name = ((item.value as? YAMLMapping)?.getKeyValueByKey(TYPE_KEY)?.value as? YAMLScalar)?.textValue
                if (name != null) found += name
            }
            for (parent in RobustYamlContext.parentIds(prototype)) found += collect(project, parent, visited)
        }
        return found
    }

    private fun cache(project: Project): ConcurrentHashMap<String, Set<String>> =
        CachedValuesManager.getManager(project).getCachedValue(project) {
            CachedValueProvider.Result.create(
                ConcurrentHashMap<String, Set<String>>(),
                PsiModificationTracker.MODIFICATION_COUNT,
            )
        }

    private const val ENTITY_KIND = "entity"
    private const val COMPONENTS_KEY = "components"
    private const val TYPE_KEY = "type"
    private const val MAX_CHAIN = 64
}
