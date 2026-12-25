package com.mytvb.core.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** 读取运行时实际引用的资源与继承关系，焦点半透明色按页面底色合成。 */
class ThemeContrastTest {
    private val values = File("src/main/res/values")
    private fun elements(file: File, tag: String): List<Element> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file).getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private val colors = listOf("colors.xml", "theme_palette.xml").flatMap {
        elements(File(values, it), "color")
    }.associate { it.getAttribute("name") to it.textContent.trim() }
    private val styles = elements(File(values, "styles.xml"), "style").associateBy { it.getAttribute("name") }

    private fun color(ref: String): Long {
        if (ref.startsWith("@color/")) return color(colors.getValue(ref.removePrefix("@color/")))
        require(ref.startsWith("#") && ref.length in listOf(7, 9)) { ref }
        return (if (ref.length == 7) "ff" else "").plus(ref.drop(1)).toLong(16)
    }

    private fun attr(theme: String, name: String): Long {
        val style = styles.getValue(theme)
        val items = style.getElementsByTagName("item")
        for (i in 0 until items.length) {
            val item = items.item(i) as Element
            if (item.getAttribute("name") == name) return color(item.textContent.trim())
        }
        return attr(style.getAttribute("parent").removePrefix("@style/"), name)
    }

    private fun luminance(fg: Long, bg: Long = 0): Double {
        val alpha = (fg shr 24) / 255.0
        fun channel(shift: Int): Double {
            val value = (((fg shr shift) and 255) * alpha + ((bg shr shift) and 255) * (1 - alpha)) / 255
            return if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
        }
        return .2126 * channel(16) + .7152 * channel(8) + .0722 * channel(0)
    }

    @Test fun settingsInputUsesTestedPaletteAndRemoteFocusReturnsToInput() {
        val layout = File(values.parentFile, "layout/dialog_setting_input.xml")
        val field = elements(layout, "EditText").single()
        assertEquals("?android:attr/textColorPrimary", field.getAttribute("android:textColor"))
        assertEquals("?android:attr/textColorSecondary", field.getAttribute("android:textColorHint"))
        assertEquals("@+id/reset", field.getAttribute("android:nextFocusDown"))
        val buttons = elements(layout, "TextView").filter { it.getAttribute("android:focusable") == "true" }
        assertEquals(listOf("@id/reset", "@+id/cancel", "@+id/save"), buttons.map { it.getAttribute("android:id") })
        for (button in buttons) {
            assertEquals("@id/input", button.getAttribute("android:nextFocusUp"))
            assertEquals("?android:attr/textColorPrimary", button.getAttribute("android:textColor"))
        }
        for (control in buttons + field) {
            assertEquals("@drawable/bg_setting_input", control.getAttribute("android:background"))
        }
        val selector = File(values.parentFile, "drawable/bg_setting_input.xml")
        val focused = elements(selector, "item").single { it.getAttribute("android:state_focused") == "true" }
        val edge = focused.getElementsByTagName("stroke").item(0) as Element
        assertEquals("?attr/focusEdgeColor", edge.getAttribute("android:color"))
        elements(selector, "solid").forEach { assertEquals("?attr/thirdBackgroundColor", it.getAttribute("android:color")) }
    }

    @Test fun pageDialogFocusAndFixedOverlay() {
        val errors = mutableListOf<String>()
        fun check(label: String, fg: Long, bg: Double, min: Double = 4.5) {
            require(fg shr 24 == 255L) { label }
            val text = luminance(fg)
            val ratio = (maxOf(text, bg) + .05) / (minOf(text, bg) + .05)
            if (ratio < min) errors += "$label $ratio < $min"
        }
        for (name in listOf("Dark", "Light", "Classics", "Pink", "Blue", "Purple", "Red")) {
            fun value(key: String) = attr(name + "Theme", key)
            val dialog = value("thirdBackgroundColor")
            // 经典主题页面是壁纸，只校验有确定底色的卡片。
            val page = if (name == "Classics") dialog else value("backgroundColor")
            require(page shr 24 == 255L && dialog shr 24 == 255L)
            val focused = luminance(value("focusFillColor"), page)
            for (key in listOf("android:textColorPrimary", "android:textColorSecondary")) {
                check("$name page $key", value(key), luminance(page))
                check("$name dialog $key", value(key), luminance(dialog))
                check("$name focus $key", value(key), focused)
            }
            check("$name input edge", value("focusEdgeColor"), luminance(dialog), 3.0)
            check("$name edge", value("focusEdgeColor"), luminance(page), 3.0)
            check("$name edge on fill", value("focusEdgeColor"), focused, 3.0)
        }
        check("overlay", color("@color/overlayText"), luminance(color("@color/overlaySurface")))
        assertTrue(errors.joinToString(), errors.isEmpty())
    }
}
