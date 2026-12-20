/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.integration.screen.nativeui

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.input.InputQuirks
import net.minecraft.client.input.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class MusicTextInputTest {
    private val selectAll = KeyEvent(InputConstants.KEY_A, 'a'.code, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER)
    private val shiftLeft = KeyEvent(InputConstants.KEY_LEFT, 1073741904, 1)
    private val delete = KeyEvent(InputConstants.KEY_DELETE, 127, 0)

    @Test
    fun `selecting a query and typing replaces it`() {
        val field = MusicTextInput({ "" }, {})
        field.replace("old song")
        field.keyPressed(selectAll)
        field.insert("雨")
        assertEquals("雨", field.text)
        assertEquals(1, field.cursor)
    }

    @Test
    fun `shift selection and delete remove whole Unicode codepoints`() {
        val field = MusicTextInput({ "" }, {})
        field.replace("春🌙夜")
        field.keyPressed(shiftLeft)
        field.keyPressed(shiftLeft)
        field.keyPressed(delete)
        assertEquals("春", field.text)
        assertEquals(field.cursor, field.anchor)
    }

    @Test
    fun `pasting a song title replaces the selected query with only one line`() {
        val field = MusicTextInput({ "新歌\nignored" }, {})
        field.replace("old")
        field.keyPressed(selectAll)
        field.keyPressed(KeyEvent(InputConstants.KEY_V, 'v'.code, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER))
        assertEquals("新歌", field.text)
    }

    @Test
    fun `pasting a session field still replaces the whole old value`() {
        val field = MusicTextInput({ " second-value " }, {}, sensitive = true, replaceOnPaste = true)
        field.replace("first-value")
        field.keyPressed(KeyEvent(InputConstants.KEY_V, 'v'.code, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER))
        assertEquals("second-value", field.text)
        assertEquals(field.text.length, field.cursor)
    }

    @Test
    fun `private fields never copy or cut their contents to the clipboard`() {
        var clipboard = "unchanged"
        val field = MusicTextInput({ clipboard }, { clipboard = it }, sensitive = true)
        field.replace("synthetic-value")
        field.keyPressed(selectAll)
        field.keyPressed(KeyEvent(InputConstants.KEY_C, 'c'.code, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER))
        field.keyPressed(KeyEvent(InputConstants.KEY_X, 'x'.code, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER))
        assertEquals("unchanged", clipboard)
        assertEquals("synthetic-value", field.text)
    }
}
