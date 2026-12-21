package com.jetbrains.rider.plugins.robustyaml

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.jetbrains.rider.plugins.robustyaml.lookup.RobustDictionaryKeys
import org.jetbrains.yaml.psi.YAMLKeyValue
import org.jetbrains.yaml.psi.YAMLScalar

/**
 * The PSI shape keys of a dictionary are read from. Both facts here were assumed wrong once: the key
 * is not a scalar, and the field a position belongs to is the nearest one whose **value** holds it.
 */
class RobustDictionaryKeyPositionTest : YamlParsingTestCase() {
    /**
     * `YAMLKeyValueImpl.getKey` hands back the token before the colon. The check of typed dictionary
     * keys cast it to `YAMLScalar` and so never ran; this pins why it now carries the key-value.
     */
    fun testTheKeyOfAKeyValueIsNotAScalar() {
        val file = createPsiFile("test", "weights:\n  Zombie: 0.05\n")
        val zombie = PsiTreeUtil.findChildrenOfType(file, YAMLKeyValue::class.java).single { it.keyText == "Zombie" }

        assertNotNull(zombie.key)
        assertFalse(zombie.key is YAMLScalar)
    }

    fun testAKeyOfTheMappingBelongsToTheDictionary() {
        assertEquals("weights", fieldAt(
            """
            weights:
              Zom<caret>bie: 0.05
            """,
        ))
    }

    fun testAValueBelongsToItsOwnKey() {
        assertEquals("Zombie", fieldAt(
            """
            weights:
              Zombie: 0.0<caret>5
            """,
        ))
    }

    private fun fieldAt(text: String): String? {
        val marked = text.trimIndent()
        val caret = marked.indexOf(CARET)
        assertTrue("no <caret> in the text", caret >= 0)

        val file = createPsiFile("test", marked.replace(CARET, ""))
        val element: PsiElement? = file.findElementAt(caret)
        assertNotNull("no element at caret", element)
        return RobustDictionaryKeys.fieldAt(element!!)?.keyText
    }

    private companion object {
        const val CARET = "<caret>"
    }
}
