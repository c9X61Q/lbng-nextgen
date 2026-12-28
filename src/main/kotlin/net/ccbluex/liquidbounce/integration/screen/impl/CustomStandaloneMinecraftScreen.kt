/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen.impl

import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.browser.hasLoadError
import net.ccbluex.liquidbounce.integration.backend.input.InputAcceptor
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.game.isTyping
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen

internal class CustomStandaloneMinecraftScreen(
    private val cached: Boolean = false,
    screenType: CustomScreenType = CustomScreenType.CLICK_GUI,
    private val parent: Screen? = null,
) : CustomMinecraftScreen(screenType), AutoCloseable {

    val isMenu get() = screenType != CustomScreenType.CLICK_GUI
    var hudEditorSelected = false
    private var openedAt = 0L

    private val browser = checkNotNull(BrowserBackendManager.backend).createBrowser(
        ThemeManager.pageUrl(screenType),
        settings = ScreenManager.browserSettings,
        priority = 20,
        inputAcceptor = InputAcceptor { mc.gui.screen() === this },
    )

    init {
        browser.visible = false
    }

    override fun init() {
        openedAt = System.nanoTime()
        browser.visible = true
    }

    override fun tick() {
        if (browser.state.hasLoadError ||
            (browser.texture == null && System.nanoTime() - openedAt > LOAD_TIMEOUT_NANOS)
        ) {
            if (isMenu) ScreenManager.menuLoadFailed() else ModuleClickGui.openNativeFallback(this, parent)
        }
    }

    override fun removed() {
        browser.visible = false
        if (!isMenu) isTyping = false
        if (!cached) close()
        super.removed()
    }

    override fun onClose() {
        if (screenType != CustomScreenType.TITLE) mc.gui.setScreen(parent)
    }

    // Use vanilla menu blur for both ClickGUI layouts. HUD editing needs the unobscured game.
    override fun isInGameUi() = !isMenu && hudEditorSelected

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (isMenu) extractPanorama(graphics, delta)
    }

    override fun extractTransparentBackground(graphics: GuiGraphicsExtractor) = Unit
    override fun isPauseScreen() = false

    fun sync() = browser.reload()
    override fun close() = browser.close()

    private companion object {
        const val LOAD_TIMEOUT_NANOS = 10_000_000_000L
    }
}
