package com.jetbrains.rider.plugins.robustyaml.completion

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustSprites
import com.jetbrains.rider.plugins.robustyaml.documentation.RobustSpritePreview
import com.intellij.util.ui.JBImageIcon
import com.intellij.codeInsight.lookup.LookupElementRenderer
import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.codeInsight.lookup.LookupElementDecorator
import com.intellij.openapi.diagnostic.debug
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.ProcessingContext
import com.jetbrains.rd.ide.model.RobustDataField
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.backend.RobustBackend
import com.jetbrains.rider.plugins.robustyaml.inspection.RobustValidation
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustComponentIndex
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDataFields
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDictionaryKeys
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustKeyUsage
import com.jetbrains.rider.plugins.robustyaml.index.RobustSpriteLayerIndex
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustEnums
import com.jetbrains.rider.plugins.robustyaml.project.RobustPrototypeRootsProvider
import com.intellij.openapi.vfs.VfsUtilCore
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustLocalization
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustPrototypeIndex
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLMapping
import org.jetbrains.yaml.psi.YAMLScalar
import org.jetbrains.yaml.psi.YAMLSequenceItem

private val logger = logger<RobustComponentCompletionContributor>()

private class KeyInsertHandler(private val popup: Boolean, private val inline: Boolean) :
    InsertHandler<LookupElement> {

    override fun handleInsert(context: InsertionContext, item: LookupElement) {
        val document = context.document
        val offset = context.tailOffset
        val lineEnd = document.getLineEndOffset(document.getLineNumber(offset))
        if (document.charsSequence.subSequence(offset, lineEnd).contains(':')) return

        val suffix = if (inline) ": " else ":"
        document.insertString(offset, suffix)
        context.setTailOffset(offset + suffix.length)
        context.editor.caretModel.moveToOffset(offset + suffix.length)
        context.commitDocument()
        if (popup) AutoPopupController.getInstance(context.project).scheduleAutoPopup(context.editor)
    }

    companion object {
        private val HANDLERS = List(4) { KeyInsertHandler(it and 1 != 0, it and 2 != 0) }

        fun of(popup: Boolean, inline: Boolean): KeyInsertHandler =
            HANDLERS[(if (popup) 1 else 0) or (if (inline) 2 else 0)]
    }
}

private fun atKeyPosition(parameters: CompletionParameters): Boolean {
    val document = parameters.editor.document
    val offset = parameters.offset
    val lineStart = document.getLineStartOffset(document.getLineNumber(offset))
    return !document.charsSequence.subSequence(lineStart, offset).contains(':')
}

/**
 * Whether the caret stands where a value goes, and not where a key does.
 *
 * [atKeyPosition] alone answers this by the colon left of the caret, which is right for a mapping
 * and wrong for every item of a block sequence: `- Impassable` has no colon either, so an empty
 * `- ` under `visMask:` was read as a key and the members of the enum were never offered — one
 * typed letter did not help, the position is the same. Walking up says it plainly: whichever comes
 * first, a mapping means a key may be written here, a sequence item means a value.
 *
 * The empty item under `components:` stays a key position by the same walk being ambiguous only in
 * text: `- ` there parses as a scalar item too, but the field behind it has no values to offer, so
 * the key branch is the one that answers.
 */
internal fun atSequenceItemValue(position: PsiElement): Boolean {
    var current: PsiElement? = position
    while (current != null) {
        when (current) {
            is YAMLMapping -> return false
            is YAMLSequenceItem -> return true
            else -> current = current.parent
        }
    }
    return false
}

/** A key of a mapping, as opposed to an item of a sequence that merely looks like one. */
private fun atMappingKey(parameters: CompletionParameters, position: PsiElement): Boolean =
    atKeyPosition(parameters) && !atSequenceItemValue(position)

class RobustComponentCompletionContributor : CompletionContributor() {
    init {
        // First, because it answers by the text alone and stops everyone after it: inside
        // `enum.Type.Member` the keys of the mapping and the values of the field mean nothing.
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), EnumReferenceProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), DeclarationStartProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), TypeTagProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), ComponentNameProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), PrototypeKindProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), PrototypeIdProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), EnumValueProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), LocalizationIdProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), ColorNameProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), SpriteLayerProvider)
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(), DataFieldProvider)
    }
}

/**
 * Names of sprite layers, for a string field the code hands to `SpriteSystem.Layer*` as its `key`.
 * `layer:` of `ClothingLayerBookmark` is declared `string`, and nothing in the type says what it
 * holds: only `_sprite.LayerMapTryGet(equipee, bookmark.Layer, …)` in the client does, so the backend
 * is asked what the readers of the field do with it (`fieldRoles`), and the names come from the
 * `map:` lists of the content ([RobustSpriteLayerIndex]).
 *
 * The answer is cached like every other backend one: on a cold cache the first Ctrl+Space finds
 * nothing and starts the search, and the next typed letter asks again.
 */
private object SpriteLayerProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val position = parameters.position
        if (atMappingKey(parameters, position)) return
        val scalar = PsiTreeUtil.getParentOfType(position, YAMLScalar::class.java, false) ?: return
        val keyValue = RobustYamlContext.owningKey(scalar) ?: return

        val field = RobustValidation.field(keyValue) ?: return
        if (!isStringType(field.type)) return

        val project = position.project
        val declaration = RobustYamlContext.declarationAround(keyValue) ?: return
        val origin = RobustYamlContext.originTo(declaration, keyValue) ?: return
        val root = origin.root ?: RobustDataFields.rootClass(project, declaration) ?: return
        val roles = RobustBackend.getInstance(project).cachedRoles(root, origin.path + keyValue.keyText)
        if (roles == null) {
            result.restartCompletionOnAnyPrefixChange()
            return
        }
        if (SPRITE_LAYER_ROLE !in roles) return

        val names = RobustSpriteLayerIndex.names(project)
        logger.debug { "Sprite layers for '${keyValue.keyText}': ${names.size}" }
        for (name in names) {
            result.addElement(LookupElementBuilder.create(name).withTypeText("sprite layer", true))
        }
        if (names.isNotEmpty()) result.stopHere()
    }

    /** `string`, `string?`, and a collection of them: a list of keys is written item by item. */
    private fun isStringType(type: String): Boolean {
        var element = type.trim().removeSuffix("?").removeSuffix("[]")
        STRING_COLLECTION.matchEntire(element)?.let { element = it.groupValues[1] }
        return element.removeSuffix("?") == STRING_TYPE
    }

    private val STRING_COLLECTION = Regex("""\w+<(\w+\??)>""")
    private const val STRING_TYPE = "string"
    private const val SPRITE_LAYER_ROLE = "spriteLayer"
}

private object DataFieldProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        if (!atKeyPosition(parameters)) return

        val position = parameters.position
        val declaration = RobustYamlContext.declarationAround(position) ?: return
        val project = position.project
        val origin = RobustYamlContext.originAt(declaration, position) ?: return
        val path = origin.path

        val fields = fieldsAt(project, declaration, origin)
        logger.debug { "Fields at ${origin.root ?: declaration.name}/${path.joinToString("/")}: ${fields.size}" }
        if (fields.isEmpty()) {
            if (isDictionaryLevel(project, declaration, origin)) {
                completeFreeKeys(parameters, result, inline = !hasNestedKeys(project, declaration, origin))
            }
            return
        }

        val taken = takenAt(declaration, position, path)
        val typeText =
            if (isComponentEntry(declaration, origin)) "component"
            else if (path.isNotEmpty()) path.last()
            else if (origin.root != null) origin.root
            else if (declaration.isComponent) declaration.name
            else "${declaration.name} prototype"
        var offered = 0
        for (field in fields) {
            if (field in taken) continue
            val declared = RobustValidation.fieldAt(project, declaration, origin, field)
            val handler = KeyInsertHandler.of(
                popup = hasSuggestions(declaration, origin, field, declared),
                inline = declared == null || !(declared.sequence || declared.dictionary),
            )
            result.addElement(
                LookupElementBuilder.create(field)
                    .withTypeText(typeText, true)
                    .withInsertHandler(handler),
            )
            offered++
        }
        if (offered > 0) result.stopHere()
    }

    /**
     * Keys of a dictionary are written by the author, so the stock YAML contributor — which offers
     * keys already seen in the document — is the only useful source here. It inserts the bare name,
     * hence the decoration: the colon is ours either way.
     */
    private fun completeFreeKeys(
        parameters: CompletionParameters,
        result: CompletionResultSet,
        inline: Boolean,
    ) {
        val handler = KeyInsertHandler.of(popup = false, inline = inline)
        result.runRemainingContributors(parameters) { completion ->
            result.addElement(
                LookupElementDecorator.withInsertHandler(completion.lookupElement) { context, item ->
                    item.delegate.handleInsert(context)
                    handler.handleInsert(context, item)
                },
            )
        }
        result.stopHere()
    }

    /**
     * Values of a dictionary carry keys of their own when the value type has datafields — the entry
     * then opens a block mapping, and a trailing space after the colon would be dead text.
     */
    private fun hasNestedKeys(
        project: Project,
        declaration: RobustYamlContext.DeclarationContext,
        origin: RobustYamlContext.Origin,
    ): Boolean {
        val root = origin.root ?: RobustDataFields.rootClass(project, declaration) ?: return false
        return RobustBackend.getInstance(project).cachedFields(root, origin.path)?.isNotEmpty() == true
    }

    private fun isDictionaryLevel(
        project: Project,
        declaration: RobustYamlContext.DeclarationContext,
        origin: RobustYamlContext.Origin,
    ): Boolean {
        if (origin.path.isEmpty()) return false
        val owner = RobustValidation.fieldAt(project, declaration, origin.parent(), origin.path.last())
        return owner?.dictionary == true
    }

    private fun fieldsAt(
        project: Project,
        declaration: RobustYamlContext.DeclarationContext,
        origin: RobustYamlContext.Origin,
    ): List<String> {
        val path = origin.path
        if (origin.root == null && path.isEmpty()) {
            return if (declaration.isComponent) RobustDataFields.forComponent(project, declaration.name)
            else RobustDataFields.forPrototype(project, declaration.name)
        }
        if (isComponentEntry(declaration, origin)) return listOf(TYPE_KEY)

        if (path.isNotEmpty()) {
            val owner = RobustValidation.fieldAt(project, declaration, origin.parent(), path.last())
            if (owner?.dictionary == true) return emptyList()
        }

        val root = origin.root ?: RobustDataFields.rootClass(project, declaration) ?: return emptyList()
        return RobustBackend.getInstance(project).cachedFields(root, path)?.map { it.name } ?: emptyList()
    }

    private fun hasSuggestions(
        declaration: RobustYamlContext.DeclarationContext,
        origin: RobustYamlContext.Origin,
        field: String,
        declared: RobustDataField?,
    ): Boolean {
        if (isComponentEntry(declaration, origin)) return true
        if (RobustYamlContext.isResourcePathKey(field)) return true

        if (declared == null) return false
        return declared.polymorphic ||
            declared.values.isNotEmpty() ||
            declared.keyValues.isNotEmpty() ||
            declared.localized ||
            RobustValidation.isColorField(declared) ||
            declared.prototypeKind != null ||
            declared.keyPrototypeKind != null
    }

    private fun isComponentEntry(
        declaration: RobustYamlContext.DeclarationContext,
        origin: RobustYamlContext.Origin,
    ): Boolean = origin.root == null &&
        !declaration.isComponent &&
        declaration.name == ENTITY_KIND &&
        origin.path == listOf(COMPONENTS_KEY)

    private const val TYPE_KEY = "type"
    private const val COMPONENTS_KEY = "components"
    private const val ENTITY_KIND = "entity"
}

/**
 * What stands where a value begins while the tag is still being opened: nothing at all, or a
 * prefix of `!type:` such as `!` or `!ty`. Anything else is a value being written, not a tag.
 *
 * A value begins after the colon of a key **or** after the dash of a sequence item. Only the
 * first was looked for, so `- !t` under `effects:` — where most tags of the content are written,
 * as items of `EntityEffect[]` — had no colon on its line and was never offered anything.
 */
internal fun tagOpening(typed: CharSequence): String? {
    val after = TAG_VALUE_START.find(typed)?.groupValues?.get(1) ?: return null
    return after.takeIf { "!type:".startsWith(it) }
}

private val TAG_VALUE_START = Regex("""(?::|^[ \t]*-)[ \t]*(\S*)$""")

/**
 * Names a `!type:` tag may carry. The tag is a single token rather than a value with a reference,
 * so the position is recognised by the text left of the caret; the carrier of the tag — the key or
 * the sequence item — is what tells the backend which field to look at.
 */
private object TypeTagProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val document = parameters.editor.document
        val offset = parameters.offset
        val lineStart = document.getLineStartOffset(document.getLineNumber(offset))
        val typed = document.charsSequence.subSequence(lineStart, offset)
        val tagStart = typed.lastIndexOf(TYPE_TAG)
        val started = tagStart >= 0
        if (started && typed.subSequence(tagStart + TYPE_TAG.length, typed.length).any { it.isWhitespace() }) return

        val opening = if (started) "" else tagOpening(typed) ?: return

        val position = parameters.position
        val carrier = generateSequence(position as PsiElement) { it.parent }
            .firstOrNull { it is YAMLKeyValue || it is YAMLSequenceItem }
            ?: return

        // Without a tag typed yet the field itself has to ask for it, and only an abstract field
        // does: inheritors are a solution-wide search, too expensive to run on every empty value.
        if (!started && RobustValidation.fieldOf(carrier)?.polymorphic != true) return

        // Null is "asked, not answered yet": the inheritors are a search on the backend, and the first
        // request only starts it. Returning quietly left the list empty for good — the lookup is not
        // recomputed when the answer lands — so the next keystroke is made to ask again instead.
        val names = RobustValidation.tagTypes(carrier)
        if (names == null) {
            logger.debug { "Tag types for '${carrier.text.lineSequence().first()}': not answered yet" }
            result.restartCompletionOnAnyPrefixChange()
            return
        }
        logger.debug { "Tag types for '${carrier.text.lineSequence().first()}': ${names.size}" }
        if (names.isEmpty()) return

        val prefixed = result.withPrefixMatcher(
            if (started) typed.substring(tagStart + TYPE_TAG.length) else opening,
        )
        for (name in names) {
            val text = if (started) name else TYPE_TAG + name
            prefixed.addElement(LookupElementBuilder.create(text).withTypeText(TAG_TYPE, true))
        }
        prefixed.stopHere()
    }


    private const val TYPE_TAG = "!type:"
    private const val TAG_TYPE = "type"
}

private object EnumValueProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val position = parameters.position
        val field = RobustValidation.fieldAround(position) ?: return
        val values = if (atMappingKey(parameters, position)) field.keyValues else field.values
        logger.debug { "Enum values for '${field.name}: ${field.type}': ${values.size}" }
        if (values.isEmpty()) return

        for (value in values) {
            result.addElement(LookupElementBuilder.create(value).withTypeText(field.type, true))
        }
        result.stopHere()
    }
}

private object ColorNameProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val position = parameters.position
        if (atMappingKey(parameters, position)) return

        val field = RobustValidation.fieldAround(position) ?: return
        if (!RobustValidation.isColorField(field)) return

        for (name in RobustValidation.colorNames()) {
            result.addElement(LookupElementBuilder.create(name).withTypeText(field.type, true))
        }
        result.stopHere()
    }
}

private object LocalizationIdProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val position = parameters.position
        if (atMappingKey(parameters, position)) return

        val field = RobustValidation.fieldAround(position) ?: return
        if (!field.localized) return

        val keys = RobustLocalization.keys(position.project)
        logger.debug { "Localization ids for '${field.name}': ${keys.size}" }
        if (keys.isEmpty()) return

        for (key in keys) {
            result.addElement(LookupElementBuilder.create(key).withTypeText(LOC_ID_TYPE, true))
        }
        result.stopHere()
    }

    private const val LOC_ID_TYPE = "LocId"
}

/**
 * Keys already written in the mapping the position stands in — the nearest one whose path is the path of
 * the position, because on an empty line the PSI gives no mapping of its own yet.
 */
internal fun takenAt(
    declaration: RobustYamlContext.DeclarationContext,
    position: PsiElement,
    path: List<String>,
): Set<String> {
    var mapping = PsiTreeUtil.getParentOfType(position, YAMLMapping::class.java, false)
    while (mapping != null && RobustYamlContext.pathAt(declaration, mapping) != path) {
        mapping = PsiTreeUtil.getParentOfType(mapping, YAMLMapping::class.java, true)
    }
    val target = mapping ?: declaration.mapping.takeIf { path.isEmpty() } ?: return emptySet()
    return target.keyValues.mapNotNull { it.keyText }.toSet()
}

private fun takenKeys(position: PsiElement): Set<String> {
    val declaration = RobustYamlContext.declarationAround(position) ?: return emptySet()
    val origin = RobustYamlContext.originAt(declaration, position) ?: return emptySet()
    return takenAt(declaration, position, origin.path)
}

/**
 * How an id chosen as a key of a dictionary is closed: a key is only a key with its colon. Whether
 * a space follows is the question [completeFreeKeys] answers for keys the author invents — by whether
 * the value has fields of its own. `Chemicals` under `satiations:` opens a block of `Satiation`
 * (`prototype:` below it), a material under `materials:` takes a number on the same line.
 */
private fun dictionaryKeyHandler(position: PsiElement): KeyInsertHandler {
    val project = position.project
    val declaration = RobustYamlContext.declarationAround(position)
    val origin = declaration?.let { RobustYamlContext.originAt(it, position) }
    val root = origin?.root ?: declaration?.let { RobustDataFields.rootClass(project, it) }
    val nested = root != null && origin != null &&
        RobustBackend.getInstance(project).cachedFields(root, origin.path)?.isNotEmpty() == true
    return KeyInsertHandler.of(popup = false, inline = !nested)
}

/**
 * The kind the keys of a dictionary name when the backend has nothing to say about them: the type
 * says `string` and the keys already written say the rest — `weights:` of a `weightedRandom` lists
 * game presets in one file and objective groups in another — or the type is an id the backend has not
 * been asked about yet. The same answer the reference on those keys is built from, so what is offered
 * here is what Ctrl+click and the warning agree with.
 */
private fun dictionaryKeyKind(parameters: CompletionParameters, position: PsiElement): String? {
    if (!atMappingKey(parameters, position)) return null
    val field = RobustDictionaryKeys.fieldAt(position) ?: return null
    return RobustDictionaryKeys.kindOf(field)
}

private object PrototypeIdProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val position = parameters.position
        val project = position.project
        val scalar = PsiTreeUtil.getParentOfType(position, YAMLScalar::class.java, false)

        val valueKind = scalar?.let { RobustValidation.expectedKind(it) }
        val keyKind =
            if (valueKind == null) RobustValidation.keyKindAt(position) ?: dictionaryKeyKind(parameters, position)
            else null
        val kind = valueKind ?: keyKind
        val ids = when {
            kind != null -> RobustPrototypeIndex.idsOfKind(project, kind)
            scalar != null && RobustYamlContext.isPrototypeIdReference(scalar) ->
                RobustPrototypeIndex.ids(project)
            else -> return
        }
        logger.debug { "Ids for kind '${kind ?: "any"}': ${ids.size}" }

        val typeText = kind ?: "prototype id"
        // Only entities get a picture, and it is drawn by a renderer rather than by `withIcon`:
        // the list is 14274 ids long for `entity`, and the platform calls a renderer only for the
        // rows on screen. Building an icon for every element would walk a chain of parents and
        // read a PNG fourteen thousand times to show twelve.
        val renderer = if (kind == ENTITY_KIND) EntitySpriteRenderer(project, typeText) else null
        // A key of a dictionary written twice is a duplicate the engine refuses the whole file on, so
        // the ids already standing as keys here — `Hunger:` and `Thirst:` under `satiations:` — are
        // not offered again.
        val taken = if (keyKind != null) takenKeys(position) else emptySet()
        val keyHandler = if (keyKind != null) dictionaryKeyHandler(position) else null
        // A key of a dictionary is ranked by how often the same field elsewhere already holds it —
        // the presets the other `weights:` tables weigh come before `Sandbox` and `Deathmatch`. The
        // count stands beside the id, so the order explains itself.
        val usage = if (keyKind != null) RobustDictionaryKeys.fieldAt(position)?.let { RobustKeyUsage.counts(it) }.orEmpty() else emptyMap()
        for (id in ids) {
            if (id in taken) continue
            var element = LookupElementBuilder.create(id).withTypeText(typeText, true)
            if (keyHandler != null) element = element.withInsertHandler(keyHandler)
            val used = usage[id] ?: 0
            if (used > 0) element = element.withTailText("  ×$used", true)
            val shown = if (renderer == null) element else element.withRenderer(renderer)
            result.addElement(if (used > 0) PrioritizedLookupElement.withPriority(shown, used.toDouble()) else shown)
        }
        if (kind != null && ids.isNotEmpty()) result.stopHere()
    }
}

/**
 * The sprite of an entity beside its id. The frame is the one the gutter draws, at the same size:
 * a lookup row is a line tall, so anything bigger would be scaled down by the list anyway.
 */
private class EntitySpriteRenderer(
    private val project: Project,
    private val typeText: String,
) : LookupElementRenderer<LookupElement>() {
    override fun renderElement(element: LookupElement, presentation: LookupElementPresentation) {
        presentation.itemText = element.lookupString
        presentation.typeText = typeText
        presentation.isTypeGrayed = true

        val png = RobustSprites.iconOf(project, element.lookupString) ?: return
        RobustSpritePreview.fitted(png, ICON_SIZE)?.let { presentation.icon = JBImageIcon(it) }
    }

    private companion object {
        const val ICON_SIZE = 16
    }
}

private const val ENTITY_KIND = "entity"

private object PrototypeKindProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val keyValue =
            PsiTreeUtil.getParentOfType(parameters.position, YAMLKeyValue::class.java, false) ?: return
        if (!RobustYamlContext.isPrototypeKindKey(keyValue)) return

        for (kind in RobustPrototypeIndex.kinds(parameters.position.project)) {
            result.addElement(LookupElementBuilder.create(kind).withTypeText("prototype", true))
        }
    }
}

private object ComponentNameProvider : CompletionProvider<CompletionParameters>() {
    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val keyValue =
            PsiTreeUtil.getParentOfType(parameters.position, YAMLKeyValue::class.java, false) ?: return
        if (!RobustYamlContext.isComponentTypeKey(keyValue)) return

        for (name in RobustComponentIndex.componentNames(parameters.position.project)) {
            result.addElement(LookupElementBuilder.create(name).withTypeText("component", true))
        }
    }
}

/**
 * `enum.HumanoidVisualLayers.Hair` — a reference the engine resolves against every enum of the game
 * rather than against the type of a field: 4384 of them in ss14-wega, as keys of `limits:` and of
 * visualizer layers, inside `map: [...]` and under `key:`. No field type says which enum is meant —
 * `MarkingsGroupPrototype.Limits` is a `Dictionary<Enum, MarkingsLimits>` — so the branch starts from
 * the text: once `enum.` is written, the enum names come first and, past the next dot, its members.
 *
 * Read from the line left of the caret rather than from the PSI, because the same text stands in
 * three different places of the tree — a key, a plain value, a quoted item of a flow sequence — and
 * the prefix the platform computes stops at the dots.
 */
private object EnumReferenceProvider : CompletionProvider<CompletionParameters>() {
    private val TYPED = Regex("""enum\.[\w.+]*$""")

    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val document = parameters.editor.document
        val offset = parameters.offset
        val lineStart = document.getLineStartOffset(document.getLineNumber(offset))
        val typed = TYPED.find(document.charsSequence.subSequence(lineStart, offset))?.value ?: return
        val reference = RobustEnums.parse(typed) ?: return
        val project = parameters.position.project
        val matcher = result.withPrefixMatcher(typed)

        val member = reference.member
        if (member == null) {
            for (name in RobustEnums.names(project)) {
                matcher.addElement(
                    LookupElementBuilder.create("${RobustEnums.PREFIX}$name.")
                        .withPresentableText(name)
                        .withTypeText("enum", true)
                        .withInsertHandler { insertion, _ ->
                            AutoPopupController.getInstance(insertion.project).scheduleAutoPopup(insertion.editor)
                        },
                )
            }
        } else {
            val written = typed.substring(0, typed.length - member.length)
            val members = RobustEnums.members(project, reference.type)
            logger.debug { "Enum reference '$typed': ${members.size} members of '${reference.type}'" }
            for (name in members) {
                matcher.addElement(
                    LookupElementBuilder.create("$written$name")
                        .withPresentableText(name)
                        .withTypeText(RobustEnums.shortName(reference.type), true),
                )
            }
        }
        result.stopHere()
    }
}

/**
 * The first column of a prototype file, where the only thing that may be written is the start of a
 * new declaration: `- type: `. Every declaration of the content is an item of the top-level sequence,
 * so a bare key there — `type:` without the dash — is a mapping the loader rejects, and that is what
 * the stock YAML contributor offered: it proposes the keys already seen in the document, and `type`
 * is the most frequent of them. The branch offers the whole opening instead, opens the list of kinds
 * right after it, and stops the others; the templates `ent`/`proto` are not touched, because their
 * contributor runs before this one.
 */
private object DeclarationStartProvider : CompletionProvider<CompletionParameters>() {
    private val FIRST_COLUMN = Regex("""[A-Za-z]*""")
    private const val OPENING = "- type: "

    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet,
    ) {
        val document = parameters.editor.document
        val offset = parameters.offset
        val lineStart = document.getLineStartOffset(document.getLineNumber(offset))
        val typed = document.charsSequence.subSequence(lineStart, offset).toString()
        if (!FIRST_COLUMN.matches(typed)) return
        if (!inPrototypeRoots(parameters)) return

        result.withPrefixMatcher(typed).addElement(
            LookupElementBuilder.create("type")
                .withPresentableText(OPENING.trimEnd())
                .withTypeText("new prototype", true)
                .withInsertHandler { insertion, _ ->
                    insertion.document.replaceString(insertion.startOffset, insertion.tailOffset, OPENING)
                    insertion.editor.caretModel.moveToOffset(insertion.startOffset + OPENING.length)
                    insertion.commitDocument()
                    AutoPopupController.getInstance(insertion.project).scheduleAutoPopup(insertion.editor)
                },
        )
        result.stopHere()
    }

    /** Asked of the original file: the copy completion works on lies under no root at all. */
    private fun inPrototypeRoots(parameters: CompletionParameters): Boolean {
        val file = parameters.originalFile.virtualFile ?: return false
        val roots = RobustPrototypeRootsProvider.findPrototypeRoots(parameters.originalFile.project)
        return roots.any { VfsUtilCore.isAncestor(it, file, false) }
    }
}
