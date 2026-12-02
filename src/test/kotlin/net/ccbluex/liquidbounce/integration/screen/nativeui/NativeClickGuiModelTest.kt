/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeClickGuiModelTest {

    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `scroll offset is clamped to content bounds`() {
        val scroll = ScrollState(contentHeight = 400f, viewportHeight = 100f)

        scroll.scrollBy(-1000.0)
        assertEquals(300f, scroll.offset)

        scroll.scrollBy(1000.0)
        assertEquals(0f, scroll.offset)
    }

    @Test
    fun `empty viewport does not produce negative scroll range`() {
        val scroll = ScrollState(contentHeight = 20f, viewportHeight = 100f)
        scroll.scrollBy(-10.0)

        assertEquals(0f, scroll.offset)
        assertEquals(0f, scroll.maxOffset)
    }

    @Test
    fun `text editor inserts unicode and removes whole codepoints`() {
        val editor = TextEditorState("ab")
        editor.insert("🚀")
        assertEquals("ab🚀", editor.text)

        editor.backspace()
        assertEquals("ab", editor.text)
    }

    @Test
    fun `search matches names aliases and descriptions case insensitively`() {
        assertTrue(matchesModuleQuery("KillAura", emptyList(), "Attacks targets", "aura"))
        assertTrue(matchesModuleQuery("KillAura", listOf("KA"), "Attacks targets", "ka"))
        assertTrue(matchesModuleQuery("KillAura", emptyList(), "Attacks targets", "TARGETS"))
        assertFalse(matchesModuleQuery("KillAura", emptyList(), "Attacks targets", "speed"))
        assertTrue(matchesModuleQuery("KillAura", emptyList(), "Attacks targets", "  "))
    }

    @Test
    fun `search also matches the displayed chinese module name`() {
        val original = UILanguage.current
        try {
            UILanguage.set(UILanguageChoice.CHINESE)
            assertTrue(matchesModuleQuery("KillAura", emptyList(), null, "杀戮"))
            assertFalse(matchesModuleQuery("KillAura", emptyList(), null, "飞行"))
        } finally {
            UILanguage.set(original)
        }
    }

    @Test
    fun `value rows include only visible values and the active mode`() {
        val root = object : ToggleableValueGroup(
            null,
            "Root",
            false,
        ) {
            fun installModes() = modes(this, "Mode", activeIndex = 0) { parent ->
                arrayOf(
                    TestMode("First", parent),
                    TestMode("Second", parent),
                )
            }
        }
        val visible = root.boolean("Visible", true)
        val hidden = root.boolean("Hidden", true).visibleWhen { false }
        val modeGroup = root.installModes()
        val secondValue = modeGroup.modes[1].int("SecondValue", 1, 0..2)
        modeGroup.setByString("Second")

        val rows = flattenValueRows(root)

        assertTrue(visible in rows)
        assertFalse(hidden in rows)
        assertTrue(modeGroup in rows)
        assertTrue(secondValue in rows)
        assertFalse(rows.any { it.valueType == ValueType.INVALID })
    }

    @Test
    fun `mode groups expose real choices to normal and world popups`() {
        val root = object : ToggleableValueGroup(null, "Root", false) {
            fun installModes() = modes(this, "Mode", activeIndex = 0) { parent ->
                arrayOf(TestMode("First", parent), TestMode("Second", parent))
            }
        }
        val group = root.installModes()

        val popup = checkNotNull(choicePopupFor(group))
        check(popup.entries.map { it.label } == listOf("First", "Second"))
        popup.entries[1].toggle()
        check(group.activeMode.name == "Second")
    }

    private class TestMode(
        name: String,
        override val parent: ModeValueGroup<*>,
    ) :
        Mode(name)
}
