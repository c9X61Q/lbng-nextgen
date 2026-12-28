/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen.impl

import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.backends.external.ExternalSystemBrowserBackend
import net.ccbluex.liquidbounce.integration.backend.browser.hasLoadError
import net.ccbluex.liquidbounce.integration.backend.input.InputAcceptor
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen

/** Page-local search results. The controller owns all audio and outlives the window. */
internal class MusicScreen private constructor() : CustomMinecraftScreen(CustomScreenType.MUSIC) {
    private val browser = checkNotNull(BrowserBackendManager.backend).createBrowser(
        ThemeManager.pageUrl(screenType), settings = ScreenManager.browserSettings, priority = 20,
        inputAcceptor = InputAcceptor { mc.gui.screen() === this },
    )
    private val openedAt = System.nanoTime()
    private var lastSnapshot: MusicSnapshot? = null
    private var revision = 0L
    var results = emptyList<MusicTrack>()
    var queryNumber = 0

    // Queue, library and timeline are immutable snapshots. Only send them again when replaced.
    fun revision(snapshot: MusicSnapshot): Long {
        val last = lastSnapshot
        if (last?.queue !== snapshot.queue || last.localPlaylists !== snapshot.localPlaylists ||
            last.lyrics !== snapshot.lyrics || last.track !== snapshot.track
        ) {
            lastSnapshot = snapshot
            revision++
        }
        return revision
    }

    override fun init() {
        browser.visible = true
    }

    override fun tick() {
        if (browser.state.hasLoadError || (browser.texture == null && System.nanoTime() - openedAt > TIMEOUT)) {
            mc.gui.setScreen(NativeMusicScreen())
        }
    }

    override fun isPauseScreen() = false
    override fun isInGameUi() = mc.level != null
    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (mc.level == null) extractPanorama(graphics, delta)
    }
    override fun extractTransparentBackground(graphics: GuiGraphicsExtractor) = Unit
    override fun onClose() = mc.gui.setScreen(if (mc.level == null) TitleScreen() else null)
    override fun removed() {
        browser.close()
        super.removed()
    }

    companion object {
        private const val TIMEOUT = 10_000_000_000L
        fun create(): Screen {
            val backend = BrowserBackendManager.backend
            if (backend?.isInitialized != true || backend is ExternalSystemBrowserBackend ||
                ClientInteropServer.isSkipping
            ) return NativeMusicScreen()
            return runCatching { MusicScreen() }.getOrElse {
                clientLogger("Music").warn("Unable to open the music page", it)
                NativeMusicScreen()
            }
        }
    }
}
