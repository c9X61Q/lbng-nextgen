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
import net.minecraft.client.gui.font.TextFieldHelper
import net.minecraft.client.input.KeyEvent

/** Single-line, selection-aware editing. Sensitive fields never export their contents to the clipboard. */
internal class MusicTextInput(
    private val readClipboard: () -> String,
    writeClipboard: (String) -> Unit,
    private val sensitive: Boolean = false,
    private val replaceOnPaste: Boolean = false,
) {
    var text = ""
        private set
    private val editor = TextFieldHelper({ text }, { text = it }, ::clipboardLine, writeClipboard, { true })
    val cursor: Int get() = editor.cursorPos
    val anchor: Int get() = editor.selectionPos

    fun replace(value: String) {
        text = value
        editor.setCursorToEnd()
    }

    fun insert(value: String) = editor.insertText(value)

    private fun clipboardLine() = readClipboard().lineSequence().first().trim()

    fun keyPressed(input: KeyEvent): Boolean {
        if (sensitive && (input.isCopy || input.isCut)) return true
        if (replaceOnPaste && input.isPaste) {
            replace(clipboardLine())
            return true
        }
        // The vanilla helper performs forward delete but returns false for that key.
        return editor.keyPressed(input) || input.key == InputConstants.KEY_DELETE
    }
}
