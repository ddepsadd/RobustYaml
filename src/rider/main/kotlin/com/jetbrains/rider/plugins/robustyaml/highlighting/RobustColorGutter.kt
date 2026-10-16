package com.jetbrains.rider.plugins.robustyaml.highlighting

import com.intellij.codeInsight.daemon.GutterIconNavigationHandler
import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.ide.IdeBundle
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.util.registry.Registry
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.ui.ColorChooserService
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.picker.ColorListener
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.FunctionUtil
import com.intellij.util.ui.ColorIcon
import org.jetbrains.yaml.psi.YAMLScalar
import java.awt.Color

/**
 * The swatch in the gutter beside a hex colour of Robust, and the picker behind it.
 *
 * This used to be an `ElementColorProvider`, and the platform drew the swatch itself — but
 * `ColorLineMarkerProvider$MyInfo` opens the picker as `showPopup(project, color, listener, point,
 * true)`, alpha always on, and with alpha on `ColorValuePanel.updateTextField` appends `%02X` of the
 * alpha to the hex field. A `"#eb943d"` then reads `EB943DFF` in a field sized for six digits, which
 * shows as `943DFF` — the value in the file was never touched, but the picker looked as if it had
 * invented a channel and cut the colour. The platform offers no way to pass the flag through the
 * provider, so the swatch is ours: the picker is opened with alpha exactly when the value carries
 * one (`#RGBA`, `#RRGGBBAA`), which is also the only case in which the engine reads an alpha at all.
 */
class RobustColorGutter : LineMarkerProvider {
    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? {
        // On a leaf, as the platform wants a marker: one hung on the scalar would be recomputed for
        // everything under it.
        if (element.firstChild != null) return null
        val scalar = element.parent as? YAMLScalar ?: return null
        val text = scalar.textValue
        val color = RobustColors.parse(text) ?: return null
        val withAlpha = RobustColors.hasAlpha(text)

        val pointer = SmartPointerManager.createPointer(scalar)
        return LineMarkerInfo(
            element,
            element.textRange,
            JBUIScale.scaleIcon(ColorIcon(ICON_SIZE, color)),
            FunctionUtil.nullConstant(),
            GutterIconNavigationHandler { event, _ ->
                val target = pointer.element ?: return@GutterIconNavigationHandler
                if (!target.isWritable) return@GutterIconNavigationHandler
                val project = target.project
                val write = { picked: Color ->
                    val current = pointer.element
                    if (current != null && RobustColors.parse(current.textValue) != null) {
                        // One group for the whole drag, so that Ctrl+Z undoes the pick and not each
                        // step the mouse made across the square.
                        WriteCommandAction.runWriteCommandAction(project, COMMAND, GROUP, {
                            current.updateText(RobustColors.format(picked, current.textValue))
                        }, current.containingFile)
                    }
                }
                if (Registry.`is`("ide.new.color.picker")) {
                    ColorChooserService.getInstance().showPopup(
                        project,
                        color,
                        ColorListener { picked, _ -> write(picked) },
                        RelativePoint(event.component, event.point),
                        withAlpha,
                    )
                } else {
                    val title = IdeBundle.message("dialog.title.choose.color")
                    ColorChooserService.getInstance().showDialog(project, event.component, title, color, withAlpha)
                        ?.let(write)
                }
            },
            GutterIconRenderer.Alignment.LEFT,
        ) { COMMAND }
    }

    private companion object {
        /** Twelve, the size `ColorLineMarkerProvider$MyInfo` draws its swatch at (`bipush 12`). */
        const val ICON_SIZE = 12
        const val COMMAND = "Choose Color"
        const val GROUP = "robustyaml.color"
    }
}

/** The four hex forms of Robust (`Color.TryFromHex`): string length 4, 5, 7 or 9, alpha last. */
object RobustColors {
    private val DIGIT_COUNTS = setOf(3, 4, 6, 8)

    @JvmStatic
    fun parse(text: String): Color? {
        if (text.firstOrNull() != '#') return null
        val digits = text.substring(1)
        if (digits.length !in DIGIT_COUNTS) return null
        if (digits.any { Character.digit(it, 16) < 0 }) return null

        val wide = digits.length > 4
        val channels = IntArray(if (wide) digits.length / 2 else digits.length) { index ->
            if (wide) digits.substring(index * 2, index * 2 + 2).toInt(16)
            else Character.digit(digits[index], 16) * 17
        }
        return Color(channels[0], channels[1], channels[2], channels.getOrElse(3) { 255 })
    }

    /** Whether the value writes an alpha channel: `#RGBA` or `#RRGGBBAA`. */
    @JvmStatic
    fun hasAlpha(text: String): Boolean = text.length == 5 || text.length == 9

    /**
     * [color] written the way [old] was: the same case — 2185 values of the content are lower case
     * against 943 upper — and an alpha only where there was one or the new colour is not opaque.
     */
    @JvmStatic
    fun format(color: Color, old: String): String {
        val pattern = if (old.any { it in 'a'..'f' }) "%02x" else "%02X"
        val keepAlpha = color.alpha != 255 || hasAlpha(old)
        return buildString {
            append('#')
            append(pattern.format(color.red))
            append(pattern.format(color.green))
            append(pattern.format(color.blue))
            if (keepAlpha) append(pattern.format(color.alpha))
        }
    }
}
