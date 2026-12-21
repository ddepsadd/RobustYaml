package com.jetbrains.rider.plugins.robustyaml

import com.intellij.platform.syntax.psi.ElementTypeConverters
import com.intellij.platform.syntax.psi.LanguageSyntaxDefinitions
import com.intellij.psi.util.ReadActionCache
import com.intellij.testFramework.ParsingTestCase
import com.intellij.util.ProcessingContext
import com.intellij.yaml.syntax.YamlSyntaxDefinitionExtension
import org.jetbrains.yaml.YAMLLanguage
import org.jetbrains.yaml.YAMLParserDefinition
import org.jetbrains.yaml.YamlElementTypeConverterFactory
import org.jetbrains.yaml.YamlFileElementTypeConverterFactory

/**
 * A bare parsing environment for YAML. A light project is out of reach — `BasePlatformTestCase`
 * brings up Rider whole, and Rider refuses to register its components without a solution — and
 * everything tested on top of this is a walk over PSI, so a parser and a file are all it needs.
 *
 * Three things the mock application does not register by itself:
 * - `ReadActionCache`: reading the text of a scalar goes through this application service;
 * - since 2026.3, the lexer and parser of YAML sit behind `LanguageSyntaxDefinitions` (the parser
 *   definition alone stops at `syntaxLanguageDefinition … createLexer()` on a null), and the tokens
 *   they produce become `IElementType` through two converters — one for the tree, one for the file.
 *   The guidebook test does the same for XML, which went through this a release earlier.
 */
abstract class YamlParsingTestCase : ParsingTestCase("", "yml", YAMLParserDefinition()) {
    override fun getTestDataPath(): String = "src/rider/test/data"

    override fun skipSpaces(): Boolean = false

    override fun setUp() {
        super.setUp()
        application.registerService(ReadActionCache::class.java, NoReadActionCache())
        addExplicitExtension(LanguageSyntaxDefinitions.INSTANCE, YAMLLanguage.INSTANCE, YamlSyntaxDefinitionExtension())
        addExplicitExtension(ElementTypeConverters.instance, YAMLLanguage.INSTANCE, YamlElementTypeConverterFactory())
        addExplicitExtension(ElementTypeConverters.instance, YAMLLanguage.INSTANCE, YamlFileElementTypeConverterFactory())
    }

    private class NoReadActionCache : ReadActionCache {
        override val processingContext: ProcessingContext? get() = null

        override fun <T> allowInWriteAction(action: () -> T): T = action()

        override fun allowInWriteAction(action: Runnable) = action.run()

        override fun disable() = Unit
    }
}
