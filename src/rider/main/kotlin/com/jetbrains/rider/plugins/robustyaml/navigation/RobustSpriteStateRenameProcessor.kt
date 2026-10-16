package com.jetbrains.rider.plugins.robustyaml.navigation

import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.diagnostic.debug
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiReference
import com.intellij.psi.search.SearchScope
import com.intellij.refactoring.listeners.RefactoringElementListener
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.refactoring.rename.UnresolvableCollisionUsageInfo
import com.intellij.usageView.UsageInfo
import com.intellij.util.IncorrectOperationException
import org.jetbrains.yaml.psi.YAMLKeyValue
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustSpriteStateUsages
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustSprites
import com.jetbrains.rider.plugins.robustyaml.lookup.SpriteState
import com.jetbrains.rider.plugins.robustyaml.lookup.SpriteStateCodeReference
import com.jetbrains.rider.plugins.robustyaml.lookup.StateInPathReference
import com.jetbrains.rider.plugins.robustyaml.reference.SpriteStateReference

private val logger = logger<RobustSpriteStateRenameProcessor>()

/**
 * Shift+F6 on a sprite state. The reference of `state:` resolves to the frame, so what the platform
 * hands over is the `.png` inside the `.rsi` — and the stock file rename would move the file alone:
 * `meta.json` would keep declaring the old name, and every `state:` in the prototypes, attached as a
 * synthetic library and so outside the project, would be skipped with a warning. Three things have to
 * move together, and this processor moves them: the values, the `"name"` in `meta.json`, the file.
 *
 * Declared `order="first"`: Rider's own `RiderRenamePsiFileProcessor` and the platform's
 * `RenamePsiFileProcessor` both claim any file and sit last, but `RenamePsiFileDumbProcessor` has no
 * order at all, and the first processor that says yes is the one that runs.
 */
class RobustSpriteStateRenameProcessor : RenamePsiElementProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean = stateOf(element) != null

    /**
     * Off, and not a default a user may forget to untick: `icon` or `open` as text occurs in
     * thousands of places that have nothing to do with this `.rsi`, and a text rename would rewrite
     * them all.
     */
    override fun isToSearchInComments(element: PsiElement): Boolean = false

    override fun setToSearchInComments(element: PsiElement, enabled: Boolean) = Unit

    override fun isToSearchForTextOccurrences(element: PsiElement): Boolean = false

    override fun setToSearchForTextOccurrences(element: PsiElement, enabled: Boolean) = Unit

    override fun findReferences(
        element: PsiElement,
        searchScope: SearchScope,
        searchInCommentsAndStrings: Boolean,
    ): Collection<PsiReference> {
        val state = stateOf(element) ?: return emptyList()
        return RobustSpriteStateUsages.usages(element.project, state).references
    }

    /**
     * Two things stop the rename from being clean, and both are shown rather than decided. A name the
     * `.rsi` already declares would leave two states behind one frame. A value that carries the old
     * text but whose sprite the walk cannot tell stays as it is — it may belong to this `.rsi` through
     * a descendant, or to another one entirely — and the user is the only one who can say which.
     */
    override fun findCollisions(
        element: PsiElement,
        newName: String,
        allRenames: MutableMap<out PsiElement, String>,
        result: MutableList<UsageInfo>,
    ) {
        val state = stateOf(element) ?: return
        val renamed = stateName(newName)

        if (renamed != state.name && renamed in RobustSprites.states(state.rsi)) {
            result += collision(element, element, "State '$renamed' is already declared in ${state.rsi.name}")
        }
        for (scalar in RobustSpriteStateUsages.usages(element.project, state).unattributed) {
            val key = (scalar.parent as? YAMLKeyValue)?.keyText ?: "state"
            result += collision(
                scalar,
                element,
                "'$key: ${state.name}' in ${scalar.containingFile.name} cannot be attributed to this " +
                    "sprite, and is left as it is",
            )
        }
    }

    override fun renameElement(
        element: PsiElement,
        newName: String,
        usages: Array<UsageInfo>,
        listener: RefactoringElementListener?,
    ) {
        val file = element as PsiFile
        val state = stateOf(file) ?: return
        val renamed = stateName(newName)
        val project = file.project

        // Refused before anything is written. The conflict dialog offers Continue on a name the
        // `.rsi` already declares, and past it every value and `meta.json` would be rewritten and the
        // file rename last of all would fail on the existing frame — a half-applied rename, with the
        // old state gone from `meta.json` and two entries of the new one.
        if (renamed != state.name &&
            (renamed in RobustSprites.states(state.rsi) || state.rsi.findChild("$renamed.$PNG") != null)
        ) {
            throw IncorrectOperationException("State '$renamed' is already declared in ${state.rsi.name}")
        }

        // Undo spans every file the rename touches, as for the other two renames of the plugin.
        val commands = CommandProcessor.getInstance()
        commands.markCurrentCommandAsGlobal(project)

        val touched = mutableListOf<VirtualFile>()
        var rewritten = 0
        for (usage in usages) {
            val reference = usage.reference ?: continue
            if (reference !is SpriteStateReference && reference !is SpriteStateCodeReference &&
                reference !is StateInPathReference
            ) {
                continue
            }
            reference.element.containingFile?.virtualFile?.let { touched += it }
            reference.handleElementRename(renamed)
            rewritten++
        }

        RobustSpriteStateUsages.meta(state.rsi)?.let { meta ->
            if (renameInMeta(meta, state.name, renamed)) touched += meta
        }
        if (touched.isNotEmpty()) commands.addAffectedFiles(project, *touched.distinct().toTypedArray())

        // The file goes last: until here every reference still resolves to it by its old name.
        file.name = "$renamed.$PNG"
        logger.debug { "Renamed state '${state.name}' to '$renamed': $rewritten references rewritten" }
        listener?.elementRenamed(file)
    }

    private fun renameInMeta(meta: VirtualFile, old: String, new: String): Boolean {
        val document = FileDocumentManager.getInstance().getDocument(meta)
        val text = document?.charsSequence ?: VfsUtilCore.loadText(meta)
        val updated = RobustSpriteStateUsages.renamedMeta(text, old, new)
        if (updated == null) {
            logger.warn("State '$old' is not declared exactly once in ${meta.path}; meta.json left as it is")
            return false
        }
        // Through the document when there is one, so that the edit is part of the undoable command;
        // `meta.json` is rarely open, and then the file is written directly.
        if (document != null) document.setText(updated) else VfsUtil.saveText(meta, updated)
        return true
    }

    private fun stateOf(element: PsiElement): SpriteState? =
        (element as? PsiFile)?.virtualFile?.let(RobustSpriteStateUsages::stateOf)

    /**
     * The dialog offers the name of the file, so what comes back usually still ends in `.png`; a bare
     * state name is taken as it is. Either way it is the state that is renamed, never the extension.
     */
    private fun stateName(newName: String): String =
        if (newName.endsWith(".$PNG", ignoreCase = true)) newName.dropLast(PNG.length + 1) else newName

    private fun collision(element: PsiElement, target: PsiElement, text: String): UsageInfo =
        object : UnresolvableCollisionUsageInfo(element, target) {
            override fun getDescription(): String = text
        }

    private companion object {
        const val PNG = "png"
    }
}
