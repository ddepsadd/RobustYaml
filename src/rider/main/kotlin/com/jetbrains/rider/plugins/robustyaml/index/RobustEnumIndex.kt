package com.jetbrains.rider.plugins.robustyaml.index

import com.intellij.util.indexing.DataIndexer
import com.intellij.util.indexing.FileBasedIndex
import com.intellij.util.indexing.FileBasedIndexExtension
import com.intellij.util.indexing.FileContent
import com.intellij.util.indexing.ID
import com.intellij.util.io.DataExternalizer
import com.intellij.util.io.EnumeratorStringDescriptor
import com.intellij.util.io.KeyDescriptor

/**
 * Every enum declared in the C# of the checkout: short name → members, joined by commas.
 *
 * This is what `enum.HumanoidVisualLayers.Hair` is resolved against. The engine does not read it
 * through a serializer of a known type — `ReflectionManager.TryParseEnumReference` looks the name up
 * among **all** enums of the game's assemblies (`_allEnumCache`, filled from `type.IsEnum` over every
 * loaded type), so the only thing that says what may stand there is the list of enums itself. Those
 * assemblies are built from the sources of the checkout — content and `RobustToolbox` — so the
 * sources are enough, and the base class library is rightly out of it: its assemblies are not loaded
 * into the reflection manager at all.
 */
class RobustEnumIndex : FileBasedIndexExtension<String, String>() {
    override fun getName(): ID<String, String> = NAME

    override fun getVersion(): Int = 2

    override fun dependsOnFileContent(): Boolean = true

    override fun getKeyDescriptor(): KeyDescriptor<String> = EnumeratorStringDescriptor.INSTANCE

    override fun getValueExternalizer(): DataExternalizer<String> = EnumeratorStringDescriptor.INSTANCE

    override fun getInputFilter(): FileBasedIndex.InputFilter =
        FileBasedIndex.InputFilter { it.extension.equals(RobustCodeLinks.EXTENSION, ignoreCase = true) }

    override fun getIndexer(): DataIndexer<String, String, FileContent> =
        DataIndexer { content -> enums(content.contentAsText).mapValues { it.value.joinToString(",") } }

    companion object {
        val NAME: ID<String, String> = ID.create("robustyaml.enums")

        private const val MARKER = "enum"

        /** A declaration, with the underlying type allowed: `public enum Gas : byte { … }`. */
        private val DECLARATION = Regex("""\benum\s+(\w+)\s*(?::\s*[\w.]+\s*)?\{([^}]*)\}""")

        private val MEMBER = Regex("""^\s*(?:\[[^\]]*\]\s*)*([A-Za-z_]\w*)""")

        /**
         * The enums of one file. Comments and the contents of string literals are blanked first, with
         * offsets kept: `/// enum Foo { … }` in a doc comment is prose, and a member list is the one
         * place where a commented-out member is common — `// Obsolete = 3,`.
         */
        @JvmStatic
        fun enums(text: CharSequence): Map<String, Set<String>> {
            if (!text.contains(MARKER)) return emptyMap()
            val code = blank(text)
            val found = mutableMapOf<String, MutableSet<String>>()
            for (match in DECLARATION.findAll(code)) {
                val members = match.groupValues[2].split(',').mapNotNull { MEMBER.find(it)?.groupValues?.get(1) }
                // Two enums of one name in one file are nested in different types; the engine
                // registers both under the short name, so both answer for it here too.
                found.getOrPut(match.groupValues[1]) { linkedSetOf() } += members
            }
            return found
        }

        @JvmStatic
        fun members(value: String): List<String> = value.split(',').filter { it.isNotEmpty() }

        private fun blank(text: CharSequence): String {
            val chars = text.toString().toCharArray()
            for ((start, end) in RobustLocaleUsageIndex.stringRanges(text)) {
                for (i in start until end) chars[i] = ' '
            }
            // Preprocessor lines go too: `#region SubfloorEntities` right before `ThickPipe` in
            // `DrawDepth` left the chunk after the comma starting with `#`, and the member was lost —
            // four of them in ss14-wega (`ThickPipe`, `BelowFloor`, `Announcement`, `Subtle`).
            var lineStart = true
            for (j in chars.indices) {
                when {
                    chars[j] == '\n' -> lineStart = true
                    lineStart && chars[j] == '#' -> {
                        var k = j
                        while (k < chars.size && chars[k] != '\n') chars[k++] = ' '
                        lineStart = false
                    }
                    lineStart && !chars[j].isWhitespace() -> lineStart = false
                }
            }
            var i = 0
            while (i < chars.size - 1) {
                when {
                    chars[i] == '/' && chars[i + 1] == '/' -> {
                        while (i < chars.size && chars[i] != '\n') chars[i++] = ' '
                    }
                    chars[i] == '/' && chars[i + 1] == '*' -> {
                        while (i < chars.size && !(chars[i] == '*' && i + 1 < chars.size && chars[i + 1] == '/')) {
                            if (chars[i] != '\n') chars[i] = ' '
                            i++
                        }
                        if (i < chars.size - 1) {
                            chars[i] = ' '
                            chars[i + 1] = ' '
                            i += 2
                        }
                    }
                    else -> i++
                }
            }
            return String(chars)
        }
    }
}
