package com.jetbrains.rider.plugins.robustyaml.lookup

import com.intellij.openapi.project.Project
import com.intellij.psi.search.ProjectScope
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.indexing.FileBasedIndex
import com.jetbrains.rider.plugins.robustyaml.index.RobustEnumIndex

/**
 * `enum.<Type>.<Member>` as the engine reads it, and the enums of the checkout it is read against.
 *
 * The parse is `ReflectionManager.TryParseEnumReference` step for step: the prefix `enum.` is cut,
 * the member is what follows the **last** dot, and a type written with a dot of its own loses its
 * first segment — `enum.Trigger.TriggerVisuals.VisualState` names `TriggerVisuals`. Nine references
 * of ss14-wega are written that way; the other 4375 are `enum.<Type>.<Member>`.
 */
object RobustEnums {
    const val PREFIX = "enum."

    /** A reference split into the type to look up and the member, which is null while unfinished. */
    data class Reference(val type: String, val member: String?)

    @JvmStatic
    fun parse(text: String): Reference? {
        if (!text.startsWith(PREFIX)) return null
        val rest = text.substring(PREFIX.length)
        val dot = rest.lastIndexOf('.')
        if (dot < 0) return Reference(rest, null)
        var type = rest.substring(0, dot)
        val firstDot = type.indexOf('.')
        if (firstDot >= 0) type = type.substring(firstDot + 1)
        return Reference(type, rest.substring(dot + 1))
    }

    /** The name the index is keyed by: the short name of the enum, the last segment of what was written. */
    @JvmStatic
    fun shortName(type: String): String = type.substringAfterLast('.').substringAfterLast('+')

    /**
     * Every enum name of the checkout. Memoised for one pass of the daemon like the other lists of the
     * plugin: completion asks for it on every keystroke of a reference, and the answer is thousands long.
     */
    fun names(project: Project): Set<String> =
        CachedValuesManager.getManager(project).getCachedValue(project) {
            // `getAllKeys` may still hold a key whose file is gone; such a name offers no members,
            // which costs one dead row in the list and is cheaper than asking every key for its files.
            val names = FileBasedIndex.getInstance().getAllKeys(RobustEnumIndex.NAME, project).toSortedSet()
            CachedValueProvider.Result.create<Set<String>>(names, PsiModificationTracker.MODIFICATION_COUNT)
        }

    /**
     * The members of every enum called [type], merged. The engine does not merge: it parses against
     * the **first** type whose name matches (`foreach` in `TryParseEnumReference` returns or throws on
     * it) and which one is first depends on the order assemblies are loaded, which the checkout does
     * not tell. So the union is the honest answer for the question this serves — a member of none of
     * them is certainly an error, a member of some may work or not, and the check stays silent there
     * rather than guess. 16 short names are shared in ss14-wega; no reference in the content depends
     * on the difference.
     */
    fun members(project: Project, type: String): Set<String> {
        val members = linkedSetOf<String>()
        FileBasedIndex.getInstance().processValues(
            RobustEnumIndex.NAME,
            shortName(type),
            null,
            { _, value ->
                members += RobustEnumIndex.members(value)
                true
            },
            ProjectScope.getAllScope(project),
        )
        return members
    }
}
