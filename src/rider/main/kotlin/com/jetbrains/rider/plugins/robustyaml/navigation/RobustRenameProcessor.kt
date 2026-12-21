package com.jetbrains.rider.plugins.robustyaml.navigation

import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.diagnostic.debug
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.impl.source.PostprocessReformattingAspect
import com.intellij.psi.search.SearchScope
import com.intellij.refactoring.listeners.RefactoringElementListener
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.refactoring.rename.UnresolvableCollisionUsageInfo
import com.intellij.usageView.UsageInfo
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.lookup.PrototypeIdCodeReference
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDictionaryKeys
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustPrototypeIndex
import com.jetbrains.rider.plugins.robustyaml.reference.PrototypeIdReference
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLScalar

private val logger = logger<RobustRenameProcessor>()

/**
 * Shift+F6 on a prototype id. The declaration is a key-value named by its value rather than by its
 * key, so neither half of the stock rename fits: `setName` would rewrite the key `id`, and
 * `ReferencesSearch` would look for usages of the word `id`. Both are replaced here.
 */
class RobustRenameProcessor : RenamePsiElementProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean {
        val target = searchedTarget(element)
        logger.debug {
            val text: String? = element.text
            "canProcessElement(${element.javaClass.simpleName} " +
                "'${text?.lineSequence()?.firstOrNull().orEmpty()}') -> $target"
        }
        return target != null && !target.localization
    }

    /**
     * The caret is more often on a reference than on the declaration, and renaming the reference
     * alone would leave the id it points at untouched. An id declared more than once belongs to
     * several kinds at once — `Syndicate` is an antag, a department and more — and there is no way
     * to tell which of them the caret meant, so the refactoring steps aside instead of guessing.
     */
    override fun substituteElementToRename(element: PsiElement, editor: Editor?): PsiElement? {
        // A value handed over as itself is an item of a sequence; the declaration is found by its
        // text either way. Renaming the item would rewrite the one line under the caret and leave
        // the declaration and every other reference behind.
        // A key of a dictionary knows the kind it names, so the declaration is picked among the
        // kinds rather than refused for having several: `Zombie` is declared six times, once as the
        // game preset `weights:` means.
        if (element is YAMLKeyValue && !RobustYamlContext.isPrototypeIdDeclaration(element)) {
            RobustDictionaryKeys.kindOfKey(element)?.let { kind ->
                val id = element.keyText
                val declaration = RobustPrototypeIndex.findDeclarations(element.project, id, kind).singleOrNull()
                    ?: return null
                return RobustYamlContext.variantItem(declaration, id) ?: declaration
            }
        }

        val id = when {
            // An item of `values` is itself the declaration of one variant.
            element is YAMLScalar && RobustYamlContext.variantDeclarationOf(element) != null -> return element
            element is YAMLScalar -> element.textValue
            element is YAMLKeyValue && !RobustYamlContext.isPrototypeIdDeclaration(element) ->
                (element.value as? YAMLScalar)?.textValue
            else -> return element
        } ?: return null

        val declarations = RobustPrototypeIndex.findDeclarations(element.project, id)
        logger.debug { "Renaming from a reference to '$id': ${declarations.size} declarations" }
        // A variant is renamed at its item of `values`: the `id:` above it declares all of them,
        // and its value is a mapping no manipulator would write a name into.
        val declaration = declarations.singleOrNull() ?: return null
        return RobustYamlContext.variantItem(declaration, id) ?: declaration
    }

    override fun findReferences(
        element: PsiElement,
        searchScope: SearchScope,
        searchInCommentsAndStrings: Boolean,
    ): Collection<PsiReference> {
        val target = searchedTarget(element) ?: return emptyList()

        val references = mutableListOf<PsiReference>()
        var uncertain = 0
        processReferences(element.project, target, { references += it; true }) { uncertain++ }
        logger.debug { "Renaming '${target.name}' (${target.kind}): ${references.size} references, $uncertain left out" }
        return references
    }

    /**
     * The references whose kind the index cannot tell, while the id is declared by more than one kind
     * — `proto: Zombie` when `Zombie` is a game preset and an entity at once. Rewriting them would be
     * a guess either way, so they are shown in the conflicts dialog and left as they are; the walk runs
     * again only for such ids, which is what keeps it off the common path.
     */
    override fun findCollisions(
        element: PsiElement,
        newName: String,
        allRenames: MutableMap<out PsiElement, String>,
        result: MutableList<UsageInfo>,
    ) {
        val target = searchedTarget(element) ?: return
        val kind = target.kind ?: return
        val others = RobustPrototypeIndex.sites(element.project, target.name).map { it.kind }.toSortedSet() - kind
        if (others.isEmpty()) return

        processReferences(element.project, target, { true }) { reference ->
            val carrier = reference.element
            val file = carrier.containingFile
            val line = file?.viewProvider?.document?.getLineNumber(carrier.textRange.startOffset + reference.rangeInElement.startOffset)
            val where = "${file?.name}${line?.let { ":${it + 1}" }.orEmpty()}"
            result += object : UnresolvableCollisionUsageInfo(carrier, element) {
                override fun getDescription(): String =
                    "'${target.name}' in $where may name the ${others.joinToString("/")} rather than the $kind, " +
                        "and is left as it is"
            }
        }
    }

    /**
     * The platform skips usages it finds in files outside the project — it says as much before the
     * refactoring starts — and prototypes are attached as a synthetic library, so every reference
     * would be left behind. They are rewritten here instead, through the same manipulators the
     * platform would have used; a reference already carrying the new text is written again to no
     * effect. The declaration comes last: its new text goes into the value of the key, because
     * `setName` on a key-value renames the key.
     */
    override fun renameElement(
        element: PsiElement,
        newName: String,
        usages: Array<UsageInfo>,
        listener: RefactoringElementListener?,
    ) {
        // Undo is per document unless the command says otherwise, and a rename spans as many files
        // as it has references: without this, Ctrl+Z in one file would leave the others rewritten.
        val project = element.project
        CommandProcessor.getInstance().markCurrentCommandAsGlobal(project)

        // A write through the manipulator is a PSI change, and the platform reformats every changed
        // range when the command ends: the first rename in the sandbox turned
        // `[ [AirSensorFreezerBase, GasVentPump], …` into `[ [ AirSensorFreezerBase, s ], …` and dropped
        // a whitespace-only line in `atmos_unary.yml`. A rename changes one word and nothing else.
        PostprocessReformattingAspect.getInstance(project).disablePostprocessFormattingInside {
            rewrite(project, element, newName, usages)
        }
        listener?.elementRenamed(element)
    }

    private fun rewrite(project: Project, element: PsiElement, newName: String, usages: Array<UsageInfo>) {
        var rewritten = 0
        val touched = mutableListOf<VirtualFile>()
        for (usage in usages) {
            val reference = usage.reference ?: continue
            // The second kind is a string literal of C#, which carries no PSI of its own and writes
            // through the document. Leaving it out would rewrite the content and leave the code
            // naming an id nobody declares — and the code would still compile.
            if (reference !is PrototypeIdReference && reference !is PrototypeIdCodeReference) continue

            reference.element.containingFile?.virtualFile?.let { touched += it }
            reference.handleElementRename(newName)
            rewritten++
        }
        if (touched.isNotEmpty()) {
            CommandProcessor.getInstance().addAffectedFiles(project, *touched.distinct().toTypedArray())
        }
        logger.debug { "Renamed to '$newName': $rewritten references rewritten" }

        // `id: *BackgammonBoard` keeps its text at the anchor, so that is where the new name goes:
        // an alias is not a `YAMLScalar` and has no manipulator of its own — the platform registers
        // exactly two, for `YAMLScalarImpl` and `YAMLKeyValue` — so writing at the declaration would
        // silently do nothing while every reference was rewritten, leaving them all dangling. One
        // edit at the anchor is also all that is needed: the aliases pointing at it follow by
        // themselves, the way they do for the engine.
        val value = element as? YAMLScalar ?: RobustYamlContext.resolvedScalar((element as? YAMLKeyValue)?.value)
        if (value != null) {
            value.containingFile?.virtualFile?.let {
                CommandProcessor.getInstance().addAffectedFiles(project, it)
            }
            ElementManipulators.getManipulator(value)?.handleContentChange(value, newName)
        }
    }
}
