/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen

import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.integration.companion.CompanionSession
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.render.splash.SplashPhaseScreen
import net.ccbluex.liquidbounce.render.splash.SplashTimeline
import net.ccbluex.liquidbounce.utils.client.ClientPlatform
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.util.FormattedCharSequence

object AndroidCompanionStartup {

    @JvmStatic
    fun wrapInitialScreens(vanillaStart: Runnable): Runnable {
        if (ClientPlatform.current != ClientPlatform.ANDROID || ClientInteropServer.isSkipping ||
            !LiquidBounce.isInitialized
        ) {
            return vanillaStart
        }

        return Runnable {
            mc.gui.setScreen(StartupScreen(vanillaStart))
        }
    }

    private class StartupScreen(private val vanillaStart: Runnable) : SplashPhaseScreen(
        translation("liquidbounce.splash.companion.title"), SplashTimeline.Phase.CHOICE,
    ) {
        private var copied: String? = null
        private var lines = emptyList<FormattedCharSequence>()
        private var cardWidth = 0
        private var cardHeight = 0
        private var cardTop = 0
        private var started = false

        override fun init() {
            super.init()
            CompanionSession.prepareTitle(mc.window.width, mc.window.height)
            cardWidth = (width - 24).coerceAtMost(340)
            lines = font.split(translation("liquidbounce.splash.companion.hint"), cardWidth - 32)
            cardHeight = 130 + lines.size * LINE_HEIGHT
            cardTop = (height - cardHeight) / 2
            val actionWidth = cardWidth - 32
            val actionX = (width - actionWidth) / 2
            val actionY = cardTop + 68 + lines.size * LINE_HEIGHT
            val half = (actionWidth - 8) / 2
            addRenderableWidget(Button.builder(translation("liquidbounce.splash.companion.copy")) {
                mc.keyboardHandler.clipboard = ClientInteropServer.port.toString()
                copied = "liquidbounce.splash.companion.copied"
            }.bounds(actionX, actionY, half, BUTTON_HEIGHT).build())
            addRenderableWidget(Button.builder(translation("liquidbounce.splash.companion.copyCode")) {
                mc.keyboardHandler.clipboard = CompanionSession.pairingCode.orEmpty()
                copied = "liquidbounce.splash.companion.codeCopied"
            }.bounds(actionX + half + 8, actionY, half, BUTTON_HEIGHT).build())
            val secondRow = actionY + BUTTON_HEIGHT + 8
            addRenderableWidget(Button.builder(translation("liquidbounce.splash.companion.fallback")) {
                CompanionSession.cancelTitle()
                ScreenManager.useAndroidTitleFallback()
                finishStartup()
            }.bounds(actionX, secondRow, half, BUTTON_HEIGHT).build())
            addRenderableWidget(Button.builder(translation("liquidbounce.splash.error.quit")) { mc.stop() }
                .bounds(actionX + half + 8, secondRow, half, BUTTON_HEIGHT).build())
        }

        override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
            graphics.fill(0, 0, width, height, 0xFF111318.toInt())
        }

        override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
            val cardX = (width - cardWidth) / 2
            val center = width / 2
            graphics.fill(cardX, cardTop, cardX + cardWidth, cardTop + cardHeight, 0xFF1D2029.toInt())
            graphics.centeredText(font, title, center, cardTop + 15, 0xFFE4E7F3.toInt())
            lines.forEachIndexed { index, line ->
                graphics.centeredText(font, line, center, cardTop + 32 + index * LINE_HEIGHT, 0xFFC4C8D5.toInt())
            }
            graphics.centeredText(font, ClientInteropServer.port.toString(), center,
                cardTop + 32 + lines.size * LINE_HEIGHT, 0xFFB9C7FF.toInt())
            graphics.centeredText(font, translation("liquidbounce.splash.companion.code", CompanionSession.pairingCode.orEmpty()),
                center, cardTop + 44 + lines.size * LINE_HEIGHT, 0xFFE4E7F3.toInt())
            val status = if (CompanionSession.connected) "liquidbounce.splash.companion.waitingForFrame" else copied
            status?.let {
                graphics.centeredText(font, translation(it),
                    center, cardTop + 56 + lines.size * LINE_HEIGHT, 0xFFB9C7FF.toInt())
            }
            super.extractRenderState(graphics, mouseX, mouseY, partialTick)
        }

        override fun tick() {
            if (!started && CompanionSession.titleReady()) {
                LiquidBounce.logger.info("Android companion menu received. Continuing game startup.")
                finishStartup()
            }
        }

        private fun finishStartup() {
            if (started) return
            started = true
            vanillaStart.run()
        }

        private companion object {
            const val LINE_HEIGHT = 12
            const val BUTTON_HEIGHT = 24
        }
    }
}
