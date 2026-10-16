package com.jetbrains.rider.plugins.robustyaml.quickfix

import com.intellij.codeInspection.LocalQuickFixAndIntentionActionOnPsiElement
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

/**
 * Replaces a whole `enum.Type.Member`. The carrier is either a scalar or a key-value, and both are
 * rewritten through their manipulator: for a key-value that is `YAMLKeyValueKeyManipulator`, whose
 * content is the text of the **key** — exactly where a reference used as a mapping key stands.
 */
class ChangeEnumReferenceFix(
    element: PsiElement,
    private val newText: String,
    override val rank: Int = 0,
) : LocalQuickFixAndIntentionActionOnPsiElement(element), RankedFix {

    override fun getText(): String = "Change to '$newText'"

    override fun getFamilyName(): String = "Change enum reference"

    override fun invoke(
        project: Project,
        file: PsiFile,
        editor: Editor?,
        startElement: PsiElement,
        endElement: PsiElement,
    ) {
        rewriteContent(startElement, newText, editor)
    }
}
