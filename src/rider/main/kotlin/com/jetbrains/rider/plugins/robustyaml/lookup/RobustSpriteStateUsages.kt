package com.jetbrains.rider.plugins.robustyaml.lookup

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.debug
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceBase
import com.intellij.psi.util.PsiTreeUtil
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.index.CodeLinkKind
import com.jetbrains.rider.plugins.robustyaml.index.RobustCodeLinks
import com.jetbrains.rider.plugins.robustyaml.index.RobustYamlValueIndex
import com.jetbrains.rider.plugins.robustyaml.reference.SpriteStateReference
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLScalar

private val logger = logger<RobustSpriteStateUsages>()

/** A state of one `.rsi`: the directory, and the name its `meta.json` declares. */
data class SpriteState(val rsi: VirtualFile, val name: String)

/**
 * Where a state is written, split by how sure the walk is. [references] are the values whose sprite
 * resolves to this very `.rsi` and may be rewritten. [unattributed] carry the same text but no sprite
 * the walk can tell — an abstract prototype whose `sprite:` comes from a descendant, a `state:`
 * under a visualizer — and a rename must neither touch them nor pretend they are not there.
 */
class StateUsages(val references: List<PsiReference>, val unattributed: List<YAMLScalar>)

/**
 * The usages of a sprite state, for a rename that has to move three things at once: the `.png`, the
 * `"name"` in `meta.json` and every value that names the state.
 *
 * The text of a value says nothing about which `.rsi` it belongs to — `icon` is a state of most of
 * them — so the index only narrows the files and the sprite is decided per value, by the same walk
 * the check of `state:` uses: [RobustSprites.pathFor] follows the chain of parents the way the engine
 * merges components. Where it answers nothing, the `sprite:` beside or above the value still counts,
 * because a local sprite is unambiguous even in an abstract prototype.
 */
object RobustSpriteStateUsages {
    private const val PNG = "png"
    private const val RSI_SUFFIX = ".rsi"
    private const val META = "meta.json"
    private const val STATE_KEY = "state"

    /** The state [file] is the frame of: a `.png` directly inside an `.rsi` that declares it. */
    fun stateOf(file: VirtualFile): SpriteState? {
        if (file.isDirectory || !file.extension.equals(PNG, ignoreCase = true)) return null
        val rsi = file.parent?.takeIf { it.name.endsWith(RSI_SUFFIX, ignoreCase = true) } ?: return null
        val name = file.nameWithoutExtension
        if (name !in RobustSprites.states(rsi)) return null
        return SpriteState(rsi, name)
    }

    fun meta(rsi: VirtualFile): VirtualFile? = rsi.findChild(META)

    /**
     * [meta] with the state [old] renamed to [new], or null when [old] is not declared exactly once.
     * Only `"name"` inside `"states"` is touched — the same boundary [RobustSprites.states] reads by —
     * and everything around it is kept byte for byte, so the diff is one word.
     */
    @JvmStatic
    fun renamedMeta(meta: CharSequence, old: String, new: String): String? {
        val text = meta.toString()
        val states = text.indexOf(STATES)
        if (states < 0) return null
        val name = Regex(""""name"\s*:\s*"(${Regex.escape(old)})"""")
        val matches = name.findAll(text, states).toList()
        val match = matches.singleOrNull() ?: return null
        val range = match.groups[1]!!.range
        return text.replaceRange(range, new)
    }

    fun usages(project: Project, state: SpriteState): StateUsages {
        val references = mutableListOf<PsiReference>()
        val unattributed = mutableListOf<YAMLScalar>()

        val candidates = ReadAction.compute<Collection<VirtualFile>, RuntimeException> {
            RobustYamlValueIndex.files(project, RobustYamlValueIndex.stateKey(state.name))
        }
        logger.debug { "Usages of state '${state.name}' of ${state.rsi.path}: ${candidates.size} candidate files" }

        val manager = PsiManager.getInstance(project)
        for (file in candidates) {
            ProgressManager.checkCanceled()
            // A read action per file, as in every walk of the plugin: one held across the checkout
            // would block every write the IDE wants to make meanwhile.
            ReadAction.run<RuntimeException> {
                val psiFile = manager.findFile(file) ?: return@run
                if (file.extension.equals(RobustCodeLinks.EXTENSION, ignoreCase = true)) {
                    collectCode(project, psiFile, state, references)
                } else {
                    collectYaml(project, psiFile, state, references, unattributed)
                }
            }
        }
        logger.debug {
            "State '${state.name}': ${references.size} references, ${unattributed.size} unattributed"
        }
        return StateUsages(references, unattributed)
    }

    private fun collectYaml(
        project: Project,
        file: PsiFile,
        state: SpriteState,
        references: MutableList<PsiReference>,
        unattributed: MutableList<YAMLScalar>,
    ) {
        val frame = state.rsi.findChild("${state.name}.$PNG")
        for (keyValue in PsiTreeUtil.findChildrenOfType(file, YAMLKeyValue::class.java)) {
            val scalar = keyValue.value as? YAMLScalar ?: continue
            val text = scalar.textValue

            // A path straight to the frame — `/Textures/Decals/dirty.rsi/damaged.png`, 7 of them in
            // the prototypes. Only its last segment is the state, and only that segment is rewritten.
            if (frame != null && RobustYamlValueIndex.stateInPath(text) == state.name &&
                RobustResources.resolve(project, text) == frame
            ) {
                val at = text.lastIndexOf("${state.name}.$PNG")
                val content = ElementManipulators.getValueTextRange(scalar)
                references += StateInPathReference(
                    scalar,
                    TextRange.from(content.startOffset + at, state.name.length),
                    state,
                )
                continue
            }

            if (text != state.name) continue
            // `stateDoorOpen: generic_open`, `magState:`, `dirtState:`: the name of a state under a
            // key that is not `state`. Which sprite it belongs to is the business of the visualizer
            // that reads it, so the rename can neither attribute nor rewrite it — but it must not pass
            // it by unseen either.
            if (keyValue.keyText != STATE_KEY) {
                if (STATE_LIKE.matches(keyValue.keyText)) unattributed += scalar
                continue
            }

            val path = RobustSprites.pathFor(keyValue) ?: RobustYamlContext.enclosingSpritePath(scalar)
            if (path == null) {
                unattributed += scalar
                continue
            }
            // Another `.rsi` with a state of the same name is the common case, not a conflict.
            val rsi = RobustResources.resolve(project, path)
            if (rsi == state.rsi) references += SpriteStateReference(scalar, path)
        }
    }

    private fun collectCode(
        project: Project,
        file: PsiFile,
        state: SpriteState,
        references: MutableList<PsiReference>,
    ) {
        val frame = state.rsi.findChild("${state.name}.$PNG")
        for (link in RobustCodeLinks.links(file.viewProvider.contents)) {
            if (link.kind == CodeLinkKind.PATH && frame != null &&
                RobustYamlValueIndex.stateInPath(link.value) == state.name &&
                RobustResources.resolve(project, link.value) == frame
            ) {
                val at = link.value.lastIndexOf("${state.name}.$PNG")
                references += SpriteStateCodeReference(file, TextRange.from(link.start + at, state.name.length), state)
                continue
            }
            if (link.kind != CodeLinkKind.SPRITE_STATE || link.value != state.name) continue
            val path = link.spritePath ?: continue
            if (RobustResources.resolve(project, path) != state.rsi) continue
            references += SpriteStateCodeReference(file, TextRange(link.start, link.end), state)
        }
    }

    private const val STATES = "\"states\""

    /** A key that names a state without being `state` itself: `stateDoorOpen`, `magState`, `dirtState`. */
    private val STATE_LIKE = Regex("""[A-Za-z]*[sS]tate[A-Za-z]*""")
}

/**
 * The state as the last segment of a path to its frame, in YAML. The range covers the name alone, so
 * the rewrite through the manipulator leaves the directory and the extension as they are.
 */
class StateInPathReference(
    scalar: YAMLScalar,
    range: TextRange,
    private val target: SpriteState,
) : PsiReferenceBase<YAMLScalar>(scalar, range, true) {
    override fun resolve(): PsiElement? =
        target.rsi.findChild("${target.name}.png")?.let { PsiManager.getInstance(element.project).findFile(it) }
}

/**
 * A state written as a string literal in C#, beside the `.rsi` it belongs to. Rewritten through the
 * document for the reason [PrototypeIdCodeReference] is: the range was taken from the text, and a
 * stale one is refused rather than written over whatever stands there now.
 */
class SpriteStateCodeReference(
    file: PsiFile,
    range: TextRange,
    private val target: SpriteState,
) : PsiReferenceBase<PsiFile>(file, range, true) {
    private val state = target.name

    override fun resolve(): PsiElement? =
        target.rsi.findChild("$state.png")?.let { PsiManager.getInstance(element.project).findFile(it) }

    override fun handleElementRename(newElementName: String): PsiElement {
        val file = element
        val documents = PsiDocumentManager.getInstance(file.project)
        val document = documents.getDocument(file) ?: return file
        val range = rangeInElement
        if (range.endOffset > document.textLength || document.getText(range) != state) {
            logger.debug { "Stale usage of state '$state' in ${file.name} at ${range.startOffset}" }
            return file
        }
        document.replaceString(range.startOffset, range.endOffset, newElementName)
        documents.commitDocument(document)
        return file
    }
}
