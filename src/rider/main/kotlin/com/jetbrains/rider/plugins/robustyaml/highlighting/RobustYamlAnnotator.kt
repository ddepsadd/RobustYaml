package com.jetbrains.rider.plugins.robustyaml.highlighting

import com.intellij.codeInsight.daemon.impl.analysis.HighlightingLevelManager
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiElement
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.inspection.RobustValidation
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustComponentIndex
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustPrototypeIndex
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustRequiredFields
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustResources
import com.jetbrains.rider.plugins.robustyaml.quickfix.AddRequiredFieldsFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangeComponentNameFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangeEnumValueFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangeFieldNameFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangeLocalizationIdFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangePrototypeIdFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangeTypeTagFix
import com.jetbrains.rider.plugins.robustyaml.quickfix.ChangeEnumReferenceFix
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustEnums
import com.intellij.openapi.util.TextRange
import com.intellij.psi.ElementManipulators
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLMapping
import org.jetbrains.yaml.psi.YAMLScalar
import org.jetbrains.yaml.psi.YAMLSequenceItem

class RobustYamlAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        when (element) {
            is YAMLKeyValue -> {
                annotateTypeKey(element, holder)
                reportEnumReferenceKey(element, holder)
                reportUnknownTag(element, holder)
                if (!inspectionsRun(element)) {
                    reportMissingRequired(element, holder)
                    reportUnknownField(element, holder)
                    reportDuplicateId(element, holder)
                    reportPrototypeIdValues(element, holder)
                    reportEnumValues(element, holder)
                    reportSpriteStates(element, holder)
                    reportScalarValues(element, holder)
                    reportLocalizationIds(element, holder)
                }
            }
            is YAMLScalar -> {
                annotateScalar(element, holder)
                reportEnumReferenceValue(element, holder)
                if (!inspectionsRun(element)) reportUnknownPrototypeId(element, holder)
            }
            is YAMLSequenceItem -> reportUnknownTag(element, holder)
            // Read off the whole mapping at once: the rule is about neighbours, and asking it per
            // key would walk the same crowd of ids over and over.
            is YAMLMapping -> {
                reportSiblingLocalizationIds(element, holder)
                if (!inspectionsRun(element)) reportDuplicateKeys(element, holder)
            }
        }
    }

    /**
     * `enum.Type.Member` is checked outside the `inspectionsRun` guard: no inspection carries this
     * rule, so there is nothing to duplicate, and the rule reads nothing but the text and the index.
     */
    private fun reportEnumReferenceKey(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        val key = keyValue.key ?: return
        val text = keyValue.keyText
        // The key may be quoted; the reference is the text inside the quotes.
        val start = key.textRange.startOffset + key.text.indexOf(text).coerceAtLeast(0)
        reportEnumReference(keyValue, text, start, holder)
    }

    private fun reportEnumReferenceValue(scalar: YAMLScalar, holder: AnnotationHolder) {
        val text = scalar.textValue
        val start = scalar.textRange.startOffset + ElementManipulators.getValueTextRange(scalar).startOffset
        reportEnumReference(scalar, text, start, holder)
    }

    private fun reportEnumReference(carrier: PsiElement, text: String, start: Int, holder: AnnotationHolder) {
        if (!text.startsWith(RobustEnums.PREFIX)) return
        val problem = RobustValidation.enumReference(carrier.project, text) ?: return
        var builder = holder.newAnnotation(HighlightSeverity.ERROR, problem.message)
            .range(TextRange(start + problem.start, start + problem.end))
        for ((rank, replacement) in problem.replacements.withIndex()) {
            builder = builder.withFix(ChangeEnumReferenceFix(carrier, replacement, rank))
        }
        builder.create()
    }

    /**
     * The stock `YAMLDuplicatedKeysInspection` says the same, but an inspection never runs on the
     * prototypes — they are a synthetic library outside the content — so the annotator does it there,
     * and only there, to avoid two errors on one key where the inspection does run.
     */
    private fun reportDuplicateKeys(mapping: YAMLMapping, holder: AnnotationHolder) {
        for (repeat in RobustYamlContext.duplicateKeys(mapping)) {
            val key = repeat.key ?: continue
            holder.newAnnotation(
                HighlightSeverity.ERROR,
                "Duplicate key '${repeat.keyText}': the engine refuses the whole file",
            ).range(key).create()
        }
    }

    private fun inspectionsRun(element: PsiElement): Boolean =
        HighlightingLevelManager.getInstance(element.project).shouldInspect(element)

    private fun reportUnknownField(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        val problem = RobustValidation.unknownField(keyValue) ?: return
        var builder = holder.newAnnotation(HighlightSeverity.WEAK_WARNING, problem.message)
            .range(keyValue.key ?: keyValue)
        for ((rank, suggestion) in problem.suggestions.withIndex()) {
            builder = builder.withFix(ChangeFieldNameFix(keyValue, suggestion, rank))
        }
        builder.create()
    }

    private fun reportUnknownTag(carrier: PsiElement, holder: AnnotationHolder) {
        val problem = RobustValidation.unknownTag(carrier) ?: return
        val tag = ChangeTypeTagFix.tagOf(carrier) ?: return

        var builder = holder.newAnnotation(HighlightSeverity.ERROR, problem.message).range(tag)
        for ((rank, suggestion) in problem.suggestions.withIndex()) {
            builder = builder.withFix(ChangeTypeTagFix(carrier, suggestion, rank))
        }
        builder.create()
    }

    private fun reportDuplicateId(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        val message = RobustValidation.duplicateId(keyValue) ?: return
        holder.newAnnotation(HighlightSeverity.ERROR, message)
            .range(keyValue.value ?: keyValue)
            .create()
    }

    private fun reportPrototypeIdValues(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        for (problem in RobustValidation.prototypeIdValues(keyValue)) {
            val severity = if (problem.critical) HighlightSeverity.ERROR else HighlightSeverity.WARNING
            var builder = holder.newAnnotation(severity, problem.message)
                .range(problem.element)
            if (!problem.critical) builder = builder.enforcedTextAttributes(RobustYamlColors.waveAttributes(false))
            for ((rank, suggestion) in problem.suggestions.withIndex()) {
                builder = builder.withFix(ChangePrototypeIdFix(problem.element, suggestion, rank))
            }
            builder.create()
        }
    }

    private fun reportEnumValues(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        for (problem in RobustValidation.enumValues(keyValue)) {
            var builder = holder.newAnnotation(HighlightSeverity.ERROR, problem.message)
                .range(problem.element)
            for ((rank, suggestion) in problem.suggestions.withIndex()) {
                builder = builder.withFix(ChangeEnumValueFix(problem.element, suggestion, rank))
            }
            builder.create()
        }
    }

    private fun reportSpriteStates(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        for (problem in RobustValidation.spriteStates(keyValue)) {
            var builder = holder.newAnnotation(HighlightSeverity.ERROR, problem.message)
                .range(problem.element)
            for ((rank, suggestion) in problem.suggestions.withIndex()) {
                builder = builder.withFix(ChangeEnumValueFix(problem.element, suggestion, rank))
            }
            builder.create()
        }
    }

    private fun reportMissingRequired(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        val missing = RobustRequiredFields.missing(keyValue)
        if (missing.isEmpty()) return

        holder.newAnnotation(HighlightSeverity.ERROR, RobustRequiredFields.message(keyValue, missing))
            .range(keyValue.value ?: keyValue)
            .withFix(AddRequiredFieldsFix(keyValue, missing))
            .create()
    }

    private fun reportScalarValues(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        for (problem in RobustValidation.scalarValues(keyValue)) {
            holder.newAnnotation(HighlightSeverity.ERROR, problem.message)
                .range(problem.element)
                .create()
        }
    }

    private fun reportLocalizationIds(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        for (problem in RobustValidation.localizationIds(keyValue)) {
            var builder = holder.newAnnotation(HighlightSeverity.WARNING, problem.message)
                .range(problem.element)
                .enforcedTextAttributes(RobustYamlColors.waveAttributes(false))
            for ((rank, suggestion) in problem.suggestions.withIndex()) {
                builder = builder.withFix(ChangeLocalizationIdFix(problem.element, suggestion, rank))
            }
            builder.create()
        }
    }

    private fun reportSiblingLocalizationIds(mapping: YAMLMapping, holder: AnnotationHolder) {
        for (problem in RobustValidation.siblingLocalizationIds(mapping)) {
            var builder = holder.newAnnotation(HighlightSeverity.WARNING, problem.message)
                .range(problem.element)
                .enforcedTextAttributes(RobustYamlColors.waveAttributes(false))
            // The offender may be a key of the mapping, and only a scalar can be rewritten in place.
            val scalar = problem.element as? YAMLScalar
            if (scalar != null) {
                for ((rank, suggestion) in problem.suggestions.withIndex()) {
                    builder = builder.withFix(ChangeLocalizationIdFix(scalar, suggestion, rank))
                }
            }
            builder.create()
        }
    }

    private fun reportUnknownPrototypeId(scalar: YAMLScalar, holder: AnnotationHolder) {
        val problem = RobustValidation.unknownPrototypeId(scalar) ?: return
        val severity = if (problem.critical) HighlightSeverity.ERROR else HighlightSeverity.WARNING

        var builder = holder.newAnnotation(severity, problem.message).range(scalar)
        if (!problem.critical) {
            builder = builder.enforcedTextAttributes(RobustYamlColors.waveAttributes(false))
        }
        for ((rank, suggestion) in problem.suggestions.withIndex()) {
            builder = builder.withFix(ChangePrototypeIdFix(scalar, suggestion, rank))
        }
        builder.create()
    }

    private fun annotateScalar(scalar: YAMLScalar, holder: AnnotationHolder) {
        if (RobustYamlContext.isPrototypeId(scalar)) {
            paint(holder, scalar, RobustYamlColors.PROTOTYPE_ID)
            return
        }
        annotateResourcePath(scalar, holder)
    }

    private fun annotateTypeKey(keyValue: YAMLKeyValue, holder: AnnotationHolder) {
        val value = keyValue.value ?: return

        when {
            RobustYamlContext.isPrototypeKindKey(keyValue) -> {
                paint(holder, value, RobustYamlColors.PROTOTYPE_KIND)
                reportUnknownKind(value, holder)
            }
            RobustYamlContext.isComponentTypeKey(keyValue) -> {
                paint(holder, value, RobustYamlColors.COMPONENT_NAME)
                reportUnknownComponent(value, holder)
            }
        }
    }

    private fun reportUnknownComponent(value: PsiElement, holder: AnnotationHolder) {
        val scalar = value as? YAMLScalar ?: return
        val name = scalar.textValue
        if (name.isEmpty()) return

        val project = scalar.project
        if (!RobustComponentIndex.hasAnyComponent(project)) return
        if (RobustComponentIndex.isKnownComponent(project, name)) return

        var builder = holder.newAnnotation(HighlightSeverity.ERROR, "Unknown component '$name'")
            .range(scalar)
        for ((rank, suggestion) in ChangeComponentNameFix.suggest(project, name).withIndex()) {
            builder = builder.withFix(ChangeComponentNameFix(scalar, suggestion, rank))
        }
        builder.create()
    }

    private fun reportUnknownKind(value: PsiElement, holder: AnnotationHolder) {
        val scalar = value as? YAMLScalar ?: return
        val kind = scalar.textValue
        if (kind.isEmpty()) return

        val project = scalar.project
        if (!RobustPrototypeIndex.hasAnyKind(project)) return
        if (RobustPrototypeIndex.isKnownKind(project, kind)) return

        holder.newAnnotation(HighlightSeverity.ERROR, "Unknown prototype kind '$kind'")
            .range(scalar)
            .create()
    }

    private fun annotateResourcePath(scalar: YAMLScalar, holder: AnnotationHolder) {
        if (RobustResources.isPathValue(scalar)) {
            paint(holder, scalar, RobustYamlColors.RESOURCE_PATH)
            reportMissingResource(scalar, holder)
            return
        }

        val text = scalar.textValue
        if (!text.contains('/') || text.any { it.isWhitespace() }) return
        paint(holder, scalar, RobustYamlColors.RESOURCE_PATH)
    }

    private fun reportMissingResource(scalar: YAMLScalar, holder: AnnotationHolder) {
        val path = scalar.textValue
        if (!RobustResources.looksLikePath(path)) return

        val project = scalar.project
        if (RobustResources.roots(project).isEmpty()) return
        if (RobustResources.resolve(project, path) != null) return

        holder.newAnnotation(HighlightSeverity.ERROR, "Resource not found: '$path'")
            .range(scalar)
            .create()
    }

    private fun paint(holder: AnnotationHolder, element: PsiElement, key: TextAttributesKey) {
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
            .range(element)
            .textAttributes(key)
            .create()
    }
}
