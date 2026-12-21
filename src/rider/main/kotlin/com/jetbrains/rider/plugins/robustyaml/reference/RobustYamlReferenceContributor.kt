package com.jetbrains.rider.plugins.robustyaml.reference

import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFileSystemItem
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceBase
import com.intellij.psi.PsiReferenceContributor
import com.intellij.psi.PsiReferenceProvider
import com.intellij.psi.PsiReferenceRegistrar
import com.intellij.psi.impl.source.resolve.reference.impl.providers.FileReferenceSet
import com.intellij.psi.xml.XmlAttributeValue
import com.intellij.util.ProcessingContext
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.inspection.RobustValidation
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustComponentIndex
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDataFields
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDictionaryKeys
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustGuidebook
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustLocalization
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustPrototypeIndex
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustResources
import com.jetbrains.rider.plugins.robustyaml.navigation.RobustDeclarationTarget
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLScalar
import org.jetbrains.yaml.psi.YAMLSequenceItem

class RobustYamlReferenceContributor : PsiReferenceContributor() {
    override fun registerReferenceProviders(registrar: PsiReferenceRegistrar) {
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLScalar::class.java),
            ComponentReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLScalar::class.java),
            ResourcePathReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLScalar::class.java),
            SpriteStateReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLScalar::class.java),
            PrototypeKindReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLScalar::class.java),
            PrototypeIdReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLScalar::class.java),
            LocalizationIdReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLKeyValue::class.java),
            TypeTagReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLKeyValue::class.java),
            PrototypeKeyReferenceProvider,
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(YAMLSequenceItem::class.java),
            TypeTagReferenceProvider,
        )
    }
}

/**
 * The tag is a lexer token, and references are collected from elements that own them, so the
 * provider sits on the carrier and points a range inside it. The range covers the whole tag,
 * `!type:` included: leaving the prefix out only earned a "Cannot find declaration" popup on it.
 */
private object TypeTagReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val tag = RobustYamlContext.tagToken(element) ?: return PsiReference.EMPTY_ARRAY
        if (tag.textLength <= TYPE_TAG.length) return PsiReference.EMPTY_ARRAY

        val start = tag.textRange.startOffset - element.textRange.startOffset
        return arrayOf(TypeTagReference(element, TextRange(start, start + tag.textLength)))
    }
}

class TypeTagReference(carrier: PsiElement, range: TextRange) :
    PsiReferenceBase<PsiElement>(carrier, range, true) {

    private val className: String get() = value.removePrefix(TYPE_TAG)

    override fun resolve(): PsiElement? {
        val name = className.takeIf { it.isNotEmpty() } ?: return null
        val file = RobustDataFields.declaringFiles(element.project, name).firstOrNull() ?: return null
        val psi = PsiManager.getInstance(element.project).findFile(file) ?: return null
        return RobustDeclarationTarget.of(psi, name)
    }
}

private const val TYPE_TAG = "!type:"

private object LocalizationIdReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val scalar = element as? YAMLScalar ?: return PsiReference.EMPTY_ARRAY
        if (!isLocalizationValue(scalar)) return PsiReference.EMPTY_ARRAY
        return arrayOf(LocalizationIdReference(scalar))
    }
}

/**
 * A value that names a message. The type of the field says so first, and when it does not the
 * index does: `AntagPrototype.Name` is declared `string`, the content calls `Loc.GetString` on it
 * at the call site, and by the type alone `name: roles-antag-heretic-name` is not a reference at
 * all — Ctrl+click did nothing and Alt+F7 answered with the two declarations and no usage. Of the
 * messages named from prototypes 11224 are reached this way against 2668 through a typed `LocId`.
 *
 * The same rule the hover already uses, and safe for the same reason: a dash is required and the
 * text has to be a message somebody declares, which no prototype id and no component name is.
 * Guessing wrong costs a soft reference nobody follows; the validator is not widened with it —
 * warning about an unknown id where the field is a plain `string` would light up half the content.
 *
 * It lives beside its only caller and not in `RobustYamlContext`, where it used to: everything
 * else there is a walk of the tree that needs neither project nor index, which is what lets the
 * whole file be tested under a bare `ParsingTestCase`. This one asks the backend for the type of
 * the field and the `.ftl` index for the message, so kept in that company it would have cost the
 * shared vocabulary both its testability and its place under every other package.
 */
private fun isLocalizationValue(scalar: YAMLScalar): Boolean {
    val keyValue = RobustYamlContext.owningKey(scalar) ?: return false
    if (RobustValidation.field(keyValue)?.localized == true) return true

    val id = RobustLocalization.messageId(scalar.textValue)
    if ('-' !in id || !RobustLocalization.looksLikeMessageId(id)) return false
    return RobustLocalization.hasMessage(scalar.project, id)
}

class LocalizationIdReference(scalar: YAMLScalar) :
    PsiReferenceBase<YAMLScalar>(scalar, ElementManipulators.getValueTextRange(scalar), true) {

    override fun resolve(): PsiElement? =
        RobustLocalization.declaration(element.project, RobustLocalization.messageId(value))

    /**
     * The declaration stands for a line of a `.ftl`, which has no PSI of its own, so a fresh
     * instance is built on every resolve and identity comparison never holds.
     */
    override fun isReferenceTo(element: PsiElement): Boolean =
        RobustLocalization.declaredMessageId(element) == RobustLocalization.messageId(value)

    /**
     * The reference spans the whole value, but what is being renamed is the message alone: what
     * follows a dot is a Fluent attribute of it, and rewriting the range wholesale would drop the
     * attribute — 29 values of ss14-wega are written that way.
     */
    override fun handleElementRename(newElementName: String): PsiElement {
        val attribute = value.substringAfter('.', "")
        val replacement = if (attribute.isEmpty()) newElementName else "$newElementName.$attribute"
        return super.handleElementRename(replacement)
    }
}

private object PrototypeIdReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val scalar = element as? YAMLScalar ?: return PsiReference.EMPTY_ARRAY
        if (!namesPrototypeId(scalar)) return PsiReference.EMPTY_ARRAY
        return arrayOf(PrototypeIdReference(scalar))
    }

    /**
     * Five key names have always been read as references, and the typed fields the backend knows
     * about were left out — `prototypes:` under a spawner, `result:` of a recipe, `graph:` of a
     * construction. Ctrl+click missed them, and worse, so did rename: the declaration and the five
     * names were rewritten while 17132 values of ss14-wega kept the old id, with nothing to say so
     * until the validator caught up on a warm backend.
     *
     * The kind is not asked for here, and asking the backend would be wrong rather than slow: it
     * answers about types somebody has already requested, so the same rename would rewrite a
     * different set of files depending on what the daemon happened to have warmed. The index
     * answers the weaker question the same way every time — see [RobustDataFields.namesPrototype].
     */
    private fun namesPrototypeId(scalar: YAMLScalar): Boolean {
        if (RobustYamlContext.isPrototypeIdReference(scalar)) return true

        val keyValue = RobustYamlContext.owningKey(scalar) ?: return false
        return RobustDataFields.namesPrototype(keyValue)
    }
}

/**
 * A value naming a prototype by id. The element it sits on is not always a YAML scalar: a guidebook
 * document names prototypes from `<GuideEntityEmbed Entity="…"/>`, and an attribute value has a
 * manipulator of its own, so the same reference serves both — Ctrl+click, Find Usages and rename
 * included.
 */
open class PrototypeIdReference(element: PsiElement) :
    PsiReferenceBase<PsiElement>(element, ElementManipulators.getValueTextRange(element), true) {

    /**
     * A variant resolves to its item of `values`: the declaration found by the index is the `id:`
     * that lists all of them, and landing there would leave the caret a list away from the name.
     */
    override fun resolve(): PsiElement? {
        val project = element.project
        // One id may name prototypes of several kinds — `GasVentPump` is an entity and the
        // `construction` that builds it — and the first declaration the index hands out is a guess.
        // The kind the value stands for picks among them; without it the first one still answers.
        val declaration = expectedKind()?.let { RobustPrototypeIndex.findDeclarations(project, value, it).firstOrNull() }
            ?: RobustPrototypeIndex.findDeclarations(project, value).firstOrNull()
            ?: return null
        return RobustYamlContext.variantItem(declaration, value) ?: declaration
    }

    /**
     * The kind this value names: the declaration's own for its `parent:` (inheritance never crosses
     * kinds), the attribute's for a guidebook embed, and the type of the field otherwise — the last
     * one only when the backend has already answered, since resolving must not wait for it.
     */
    protected open fun expectedKind(): String? {
        (element as? XmlAttributeValue)?.let { return RobustGuidebook.kindOf(it) }
        val scalar = element as? YAMLScalar ?: return null
        return ownParentKind(scalar) ?: RobustValidation.expectedKind(scalar)
    }

    /**
     * The kind as the index alone can tell it — what a search with a kind filters by. The backend is
     * left out on purpose: a rename has to rewrite the same set of files whatever it has warmed up,
     * so the type of the field comes from the name of its key, the way [RobustDataFields.namesPrototype]
     * decides the reference exists at all. Null when the index cannot say: `proto:` and its kin mean
     * an id by convention and name any kind, and a name its declarations disagree on names none.
     */
    open fun indexedKind(): String? {
        (element as? XmlAttributeValue)?.let { return RobustGuidebook.kindOf(it) }
        val scalar = element as? YAMLScalar ?: return null
        ownParentKind(scalar)?.let { return it }
        val key = RobustYamlContext.owningKey(scalar) ?: return null
        // The owner first: it is exact where the name is only a consensus, and it answers for the
        // names the consensus gives up on (`rules:` of a game preset).
        RobustDataFields.ownedKind(key)?.let { return it }
        RobustDataFields.indexedKind(scalar.project, key.keyText)?.let { return it }
        val owner = RobustYamlContext.mappingOwner(key) ?: return null
        return RobustDataFields.indexedValueKind(scalar.project, owner.keyText)
    }

    /** `parent:` of a declaration names its own kind: inheritance never crosses kinds. */
    private fun ownParentKind(scalar: YAMLScalar): String? {
        val key = RobustYamlContext.owningKey(scalar) ?: return null
        val declaration = RobustYamlContext.declarationAround(scalar)?.takeIf { !it.isComponent } ?: return null
        return declaration.name.takeIf { key.keyText == PARENT_KEY && key.parentMapping === declaration.mapping }
    }

    /**
     * One id may be declared by several kinds — `Syndicate` is an antag, a department and more —
     * and [resolve] answers with the first of them. Comparing against that one would drop the
     * usages of every other declaration, so the target is recognised by what it declares.
     */
    override fun isReferenceTo(element: PsiElement): Boolean = RobustYamlContext.declaresId(element, value)
}

/**
 * The key of a dictionary whose keys name prototypes — see [RobustDictionaryKeys] for when they do.
 * The carrier is the key-value: a key is a bare token with no PSI of its own, and the manipulator of
 * a key-value (`YAMLKeyValueKeyManipulator`) is the one that reads and writes the key, so the range,
 * the value and the rename all come from the base class unchanged.
 */
private object PrototypeKeyReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val keyValue = element as? YAMLKeyValue ?: return PsiReference.EMPTY_ARRAY
        val kind = RobustDictionaryKeys.kindOfKey(keyValue) ?: return PsiReference.EMPTY_ARRAY
        return arrayOf(PrototypeKeyReference(keyValue, kind))
    }
}

/**
 * A key naming a prototype of [kind]. Unlike a value it knows its kind for certain — that is the
 * condition it exists under — so it claims only declarations of that kind: renaming the entity
 * `Zombie` must leave the game preset `Zombie:` under `weights:` alone.
 */
class PrototypeKeyReference(keyValue: YAMLKeyValue, val kind: String) : PrototypeIdReference(keyValue) {
    override fun expectedKind(): String = kind

    override fun indexedKind(): String = kind

    override fun isReferenceTo(element: PsiElement): Boolean =
        super.isReferenceTo(element) && RobustYamlContext.declarationAround(element)?.name == kind
}

private object PrototypeKindReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val scalar = element as? YAMLScalar ?: return PsiReference.EMPTY_ARRAY
        val keyValue = scalar.parent as? YAMLKeyValue ?: return PsiReference.EMPTY_ARRAY
        if (keyValue.value !== scalar) return PsiReference.EMPTY_ARRAY
        if (!RobustYamlContext.isPrototypeKindKey(keyValue)) return PsiReference.EMPTY_ARRAY
        return arrayOf(PrototypeKindReference(scalar))
    }
}

class PrototypeKindReference(scalar: YAMLScalar) :
    PsiReferenceBase<YAMLScalar>(scalar, ElementManipulators.getValueTextRange(scalar), true) {

    override fun resolve(): PsiElement? {
        val project = element.project
        val file = RobustPrototypeIndex.findKindFile(project, value) ?: return null
        return PsiManager.getInstance(project).findFile(file)
    }
}

private object SpriteStateReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val scalar = element as? YAMLScalar ?: return PsiReference.EMPTY_ARRAY
        val sprite = RobustYamlContext.enclosingSpritePath(scalar) ?: return PsiReference.EMPTY_ARRAY
        return arrayOf(SpriteStateReference(scalar, sprite))
    }
}

/**
 * Takes any element with a manipulator, not a [YAMLScalar]: the same state is written in C# as the
 * argument after the `.rsi` of `new SpriteSpecifier.Rsi(…)`, and there the carrier is a
 * `CSharpStringLiteralExpression`.
 */
class SpriteStateReference(element: PsiElement, private val spritePath: String) :
    PsiReferenceBase<PsiElement>(element, ElementManipulators.getValueTextRange(element), true) {

    override fun resolve(): PsiElement? {
        val rsi = rsiDirectory() ?: return null
        val png = rsi.findChild("$value.png") ?: return null
        return PsiManager.getInstance(element.project).findFile(png)
    }

    override fun getVariants(): Array<Any> {
        val rsi = rsiDirectory() ?: return emptyArray()
        return rsi.children
            .filter { !it.isDirectory && it.extension.equals("png", ignoreCase = true) }
            .map { LookupElementBuilder.create(it.nameWithoutExtension).withTypeText("state", true) }
            .toTypedArray()
    }

    private fun rsiDirectory(): VirtualFile? =
        RobustResources.resolve(element.project, spritePath)?.takeIf { it.isDirectory }
}

private object ResourcePathReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val scalar = element as? YAMLScalar ?: return PsiReference.EMPTY_ARRAY
        if (!RobustResources.isPathValue(scalar)) return PsiReference.EMPTY_ARRAY

        val text = scalar.textValue
        if (text.contains('\\') || text.any { it.isWhitespace() }) return PsiReference.EMPTY_ARRAY

        val valueRange = ElementManipulators.getValueTextRange(scalar)
        val absolute = text.startsWith("/")
        val path = if (absolute) text.substring(1) else text
        val start = valueRange.startOffset + if (absolute) 1 else 0

        return ResourcePathReferenceSet(path, scalar, start, this, absolute).allReferences
            .let { @Suppress("UNCHECKED_CAST") (it as Array<PsiReference>) }
    }
}

class ResourcePathReferenceSet(
    path: String,
    element: PsiElement,
    startInElement: Int,
    provider: PsiReferenceProvider,
    private val absolute: Boolean,
) : FileReferenceSet(path, element, startInElement, provider, true) {

    override fun computeDefaultContexts(): Collection<PsiFileSystemItem> {
        val project = element.project
        val manager = PsiManager.getInstance(project)
        val roots = RobustResources.roots(project)
        val directories = if (absolute) roots else roots.mapNotNull { it.findChild(TEXTURES_DIR) }
        return directories.mapNotNull { manager.findDirectory(it) }
    }

    override fun isSoft(): Boolean = true

    private companion object {
        const val TEXTURES_DIR = "Textures"
    }
}

private object ComponentReferenceProvider : PsiReferenceProvider() {
    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext,
    ): Array<PsiReference> {
        val scalar = element as? YAMLScalar ?: return PsiReference.EMPTY_ARRAY
        val keyValue = scalar.parent as? YAMLKeyValue ?: return PsiReference.EMPTY_ARRAY
        if (!RobustYamlContext.isComponentTypeKey(keyValue)) return PsiReference.EMPTY_ARRAY
        return arrayOf(ComponentReference(scalar))
    }
}

class ComponentReference(scalar: YAMLScalar) :
    PsiReferenceBase<YAMLScalar>(scalar, ElementManipulators.getValueTextRange(scalar), true) {

    override fun resolve(): PsiElement? {
        val name = value
        if (name.isEmpty()) return null
        return findComponentFile(element.project, name)
    }

    companion object {
        fun findComponentFile(project: Project, componentName: String): PsiElement? {
            val file = RobustComponentIndex.findComponentFile(project, componentName) ?: return null
            return PsiManager.getInstance(project).findFile(file)
        }
    }
}

private const val PARENT_KEY = "parent"
