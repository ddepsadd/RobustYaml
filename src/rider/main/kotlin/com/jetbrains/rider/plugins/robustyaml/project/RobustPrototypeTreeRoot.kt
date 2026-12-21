package com.jetbrains.rider.plugins.robustyaml.project

import com.intellij.icons.AllIcons
import com.intellij.ide.projectView.PresentationData
import com.intellij.ide.util.treeView.AbstractTreeNode
import com.intellij.openapi.diagnostic.ControlFlowException
import com.intellij.openapi.diagnostic.debug
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.SimpleTextAttributes
import com.jetbrains.rider.projectView.views.SolutionViewNode
import com.jetbrains.rider.projectView.views.solutionExplorer.SolutionExplorerRootProvider
import com.jetbrains.rider.projectView.views.solutionExplorer.SolutionExplorerViewSettings
import com.jetbrains.rider.projectView.views.solutionExplorer.nodes.SolutionExplorerFileNode

private const val NODE_NAME = "Robust Prototypes"

private val logger = logger<RobustPrototypeTreeRoot>()

class RobustPrototypeTreeRoot(private val project: Project) : SolutionExplorerRootProvider {
    override fun getRoots(settings: SolutionExplorerViewSettings): List<AbstractTreeNode<*>> {
        if (!RobustYamlSettings.getInstance(project).state.showPrototypeRoot) return emptyList()

        val roots = RobustPrototypeRootsProvider.findPrototypeRoots(project)
        if (roots.isEmpty() || !FileNodes.available) return emptyList()

        logger.debug { "Solution view root with ${roots.size} directories" }
        return listOf(RobustPrototypeNode(project, roots, settings))
    }
}

class RobustPrototypeNode(
    project: Project,
    private val roots: List<VirtualFile>,
    private val settings: SolutionExplorerViewSettings,
) : SolutionViewNode<List<VirtualFile>>(project, roots) {
    override fun calculateChildren(): MutableList<AbstractTreeNode<*>> =
        roots.mapNotNullTo(mutableListOf()) { FileNodes.create(myProject, it, settings) }

    override fun update(presentation: PresentationData) {
        presentation.setIcon(AllIcons.Nodes.PpLib)

        val problems = RobustProblemFiles.getInstance(myProject)
        problems.schedule()
        val severity =
            if (!RobustYamlSettings.getInstance(myProject).state.highlightProblemFiles) null
            else roots.mapNotNull { problems.severityOf(it) }.maxOrNull()

        val regular = SimpleTextAttributes.REGULAR_ATTRIBUTES
        presentation.addText(
            NODE_NAME,
            if (severity == null) regular else RobustProblemFiles.waved(regular, severity),
        )
    }

    override fun contains(file: VirtualFile): Boolean =
        roots.any { VfsUtilCore.isAncestor(it, file, false) }

    override fun getName(): String = NODE_NAME
}

/**
 * Rider's own file node, built through reflection because its constructor is not stable inside a
 * release line. It is a Kotlin constructor with default arguments: 2026.3.0 (263.7307) takes six
 * parameters, 2026.3.2 (263.9005) eight — a `Set<VirtualFile>` and a `ProjectModelEntityReference?`
 * were appended with defaults. A call compiled against either build binds that exact descriptor, and
 * on the other one it is a `NoSuchMethodError` thrown while the tree computes our children, which
 * leaves the whole Solution Explorer spinning, not just this node.
 *
 * The six leading parameters are what we know; whatever follows them is left to Kotlin's own defaults
 * through the synthetic `(…, int mask, DefaultConstructorMarker)` constructor, so nothing is guessed.
 * Without either form the root is not offered at all.
 */
private object FileNodes {
    private val leading: List<Class<*>> = listOf(
        Project::class.java, VirtualFile::class.java, List::class.java,
        SolutionExplorerViewSettings::class.java, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE,
    )

    private val factory: ((Array<Any?>) -> Any)? by lazy { find() }

    val available: Boolean get() = factory != null

    fun create(project: Project, root: VirtualFile, settings: SolutionExplorerViewSettings): AbstractTreeNode<*>? {
        val make = factory ?: return null
        return try {
            make(arrayOf(project, root, emptyList<Any>(), settings, true, false)) as AbstractTreeNode<*>
        } catch (e: Exception) {
            if (e is ControlFlowException) throw e
            logger.warn("Cannot build the node of $root", e)
            null
        }
    }

    private fun find(): ((Array<Any?>) -> Any)? {
        val constructors = SolutionExplorerFileNode::class.java.constructors
        constructors.firstOrNull { !it.isSynthetic && it.parameterTypes.toList() == leading }?.let { exact ->
            return { args -> exact.newInstance(*args) }
        }
        val defaulted = constructors.firstOrNull { candidate ->
            val types = candidate.parameterTypes
            types.size in leading.size + 2..leading.size + 2 + 31 &&
                types.take(leading.size) == leading &&
                types[types.size - 2] == Integer.TYPE &&
                types.last().name == "kotlin.jvm.internal.DefaultConstructorMarker"
        }
        if (defaulted == null) {
            logger.warn(
                "No known constructor of SolutionExplorerFileNode; the prototype root is off. Found: " +
                    constructors.joinToString { c -> c.parameterTypes.joinToString(prefix = "(", postfix = ")") { it.simpleName } }
            )
            return null
        }
        val types = defaulted.parameterTypes
        val trailing = types.copyOfRange(leading.size, types.size - 2)
        // Bit i of the mask asks for the default of parameter i; the values passed there are ignored,
        // but a primitive still needs one of its own type to get through reflection.
        val mask = trailing.indices.fold(0) { bits, i -> bits or (1 shl (leading.size + i)) }
        val placeholders = trailing.map(::zeroOf).toTypedArray()
        logger.debug { "SolutionExplorerFileNode through Kotlin defaults for ${trailing.map { it.simpleName }}" }
        return { args -> defaulted.newInstance(*args, *placeholders, mask, null) }
    }

    private fun zeroOf(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Byte.TYPE -> 0.toByte()
        Character.TYPE -> '\u0000'
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
    }
}
