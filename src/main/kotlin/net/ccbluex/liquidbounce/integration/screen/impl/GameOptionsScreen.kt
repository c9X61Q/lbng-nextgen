/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen.impl

import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.browser.Browser
import net.ccbluex.liquidbounce.integration.backend.browser.hasLoadError
import net.ccbluex.liquidbounce.integration.backend.input.InputAcceptor
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.OptionsScreen

internal class GameOptionsScreen(private val parent: Screen) : CustomMinecraftScreen(CustomScreenType.OPTIONS) {
    private var browser: Browser? = null
    private var openedAt = 0L
    var category = "video"

    override fun added() {
        super.added()
        openedAt = System.nanoTime()
        browser = runCatching {
            checkNotNull(BrowserBackendManager.backend).createBrowser(
                ThemeManager.pageUrl(screenType),
                settings = ScreenManager.browserSettings,
                priority = 20,
                inputAcceptor = InputAcceptor { mc.gui.screen() === this },
            ).also { it.visible = true }
        }.onFailure { logger.warn("Could not open the themed game settings", it) }.getOrNull()
    }

    override fun tick() {
        val page = browser
        if (page == null || page.state.hasLoadError ||
            (page.texture == null && System.nanoTime() - openedAt > LOAD_TIMEOUT_NANOS)
        ) {
            mc.gui.setScreen(OptionsScreen(parent, mc.options))
        }
    }

    override fun onClose() = mc.gui.setScreen(parent)

    override fun removed() {
        browser?.close()
        browser = null
        super.removed()
    }

    private companion object {
        val logger = clientLogger("GameOptionsScreen")
        const val LOAD_TIMEOUT_NANOS = 10_000_000_000L
    }
}
