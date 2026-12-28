/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.backends.external.ExternalSystemBrowserBackend
import net.ccbluex.liquidbounce.integration.backend.browser.Browser
import net.ccbluex.liquidbounce.integration.backend.browser.BrowserViewport
import net.ccbluex.liquidbounce.integration.backend.browser.hasLoadError
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import kotlin.math.roundToInt

internal class BongoCatOverlay : AutoCloseable {
    private var browser: Browser? = null
    private var failed = false
    var renderedModel: Int? = null
    fun drawsPet(id: Int) = renderedModel == id && browser?.texture != null

    fun update(visible: Boolean) {
        val view = browser
        if (view != null) {
            if (view.state.hasLoadError) {
                close()
                failed = true
            } else {
                view.visible = visible
                if (visible) {
                    val position = viewport()
                    if (view.viewport != position) view.viewport = position
                }
            }
            return
        }
        if (!visible || failed || ClientInteropServer.isSkipping) return
        val backend = BrowserBackendManager.backend?.takeIf { it.isInitialized } ?: return
        if (backend is ExternalSystemBrowserBackend) return
        browser = runCatching {
            backend.createBrowser(ThemeManager.pageUrl(CustomScreenType.BONGO_CAT_HUD), position = viewport())
        }.onFailure {
            failed = true
            clientLogger("BongoCat").warn("Unable to open the BongoCat HUD", it)
        }.getOrNull()
    }

    private fun viewport(): BrowserViewport {
        val (left, top, width, height) = ModuleDeskPet.screenRect()
        val scale = mc.window.guiScale.toFloat()
        return BrowserViewport(
            (left * scale).roundToInt(), (top * scale).roundToInt(),
            (width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1),
        )
    }

    override fun close() {
        browser?.close()
        browser = null
        renderedModel = null
        failed = false
    }
}

internal fun bongoKeyCap(key: String): String? {
    val name = key.removePrefix("key.keyboard.")
    return when {
        name == key -> null
        name.length == 1 && name[0] in 'a'..'z' -> "Key" + name[0].uppercaseChar()
        name.length == 1 && name[0] in '0'..'9' -> "Num" + name
        else -> keyCaps[name]
    }
}

private val keyCaps = mapOf(
    "space" to "Space", "left.shift" to "ShiftLeft", "right.shift" to "ShiftRight",
    "left.control" to "ControlLeft", "right.control" to "ControlRight", "left.alt" to "Alt", "right.alt" to "AltGr",
    "left.super" to "Meta", "right.super" to "Meta", "enter" to "Return", "tab" to "Tab", "escape" to "Escape",
    "backspace" to "Backspace", "caps.lock" to "CapsLock", "delete" to "Delete", "grave.accent" to "BackQuote",
    "slash" to "Slash", "backslash" to "BackSlash", "apostrophe" to "Quote", "semicolon" to "Semicolon",
    "comma" to "Comma", "period" to "Period", "minus" to "Minus", "equal" to "Equal",
    "left.bracket" to "BracketLeft", "right.bracket" to "BracketRight",
    "up" to "UpArrow", "down" to "DownArrow", "left" to "LeftArrow", "right" to "RightArrow",
    "insert" to "Insert", "home" to "Home", "end" to "End", "page.up" to "PageUp", "page.down" to "PageDown",
    "pause" to "Pause", "num.lock" to "NumLock", "scroll.lock" to "ScrollLock", "print.screen" to "PrintScreen",
    "menu" to "Apps", "keypad.multiply" to "KpMultiply", "keypad.add" to "KpPlus", "keypad.subtract" to "KpMinus",
    "keypad.decimal" to "KpDecimal", "keypad.divide" to "KpDivide", "keypad.enter" to "Return",
) + (1..12).associate { "f$it" to "F$it" } + (0..9).associate { "keypad.$it" to "Kp$it" }
