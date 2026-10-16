package com.jetbrains.rider.plugins.robustyaml.lookup

import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.jetbrains.rider.plugins.robustyaml.RobustYamlContext
import com.jetbrains.rider.plugins.robustyaml.project.RobustPrototypeRootsProvider
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLScalar
import org.jetbrains.yaml.psi.YAMLSequenceItem

object RobustResources {
    fun roots(project: Project): List<VirtualFile> =
        CachedValuesManager.getManager(project).getCachedValue(project) {
            CachedValueProvider.Result.create(
                collectRoots(project),
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
            )
        }

    /**
     * Whether [scalar] is a path the engine resolves in the resources. The five key names the plugin
     * started with stay — `sprite`, `rsiPath`, `path`, `sound`, `texturePath` — and to them come the
     * names every datafield declares as a path and nothing declares otherwise
     * ([RobustDataFields.pathKeys]): 386 of them in ss14-wega, 53 written in the content with 740
     * values, every one of which resolves. A collection of paths is written as items, so an item of a
     * sequence under such a key counts too.
     */
    fun isPathValue(scalar: YAMLScalar): Boolean {
        if (RobustYamlContext.isResourcePathValue(scalar)) return true
        val keyValue = when (val parent = scalar.parent) {
            is YAMLKeyValue -> parent.takeIf { it.value === scalar }
            is YAMLSequenceItem -> parent.parent?.parent as? YAMLKeyValue
            else -> null
        } ?: return false
        return keyValue.keyText in RobustDataFields.pathKeys(scalar.project)
    }

    fun resolve(project: Project, path: String): VirtualFile? {
        if (!looksLikePath(path)) return null
        // `ResPathSerializer` roots a relative path at `/Textures` unless its first segment already is
        // `Textures` (compared without case) — prefixing it twice would send `Textures/x.png` nowhere.
        val relative = when {
            path.startsWith("/") -> path.substring(1)
            path.substringBefore('/').equals(TEXTURES_DIR, ignoreCase = true) -> path
            else -> "$TEXTURES_DIR/$path"
        }
        return roots(project).firstNotNullOfOrNull { it.findFileByRelativePath(relative) }
    }

    fun looksLikePath(value: String): Boolean {
        if (value.isEmpty() || value == "null") return false
        if (value.contains('\\') || value.any { it.isWhitespace() }) return false
        return value.contains('/') ||
            value.substringAfterLast('.', "").lowercase() in KNOWN_EXTENSIONS
    }

    fun resourceRoots(base: VirtualFile): List<VirtualFile> {
        val roots = mutableListOf<VirtualFile>()
        base.findChild(RESOURCES_DIR)?.let { roots += it }
        base.children.filter { it.isDirectory }
            .mapNotNullTo(roots) { it.findChild(RESOURCES_DIR) }
        return roots.filter { it.isValid && it.isDirectory }.distinct()
    }

    private fun collectRoots(project: Project): List<VirtualFile> {
        val base = project.guessProjectDir() ?: return emptyList()
        val roots = mutableListOf<VirtualFile>()
        RobustPrototypeRootsProvider.findPrototypeRoots(project).mapNotNullTo(roots) { it.parent }
        roots += resourceRoots(base)
        return roots.filter { it.isValid && it.isDirectory }.distinct()
    }

    private const val RESOURCES_DIR = "Resources"
    private const val TEXTURES_DIR = "Textures"

    private val KNOWN_EXTENSIONS =
        setOf("rsi", "png", "ogg", "wav", "ttf", "otf", "swsl", "json", "yml", "toml")
}
