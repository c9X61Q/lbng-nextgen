/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen.impl

import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeGuiRenderer
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.lang.translation
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

/** The in-game version of the bundled title theme for Android launchers. */
internal class AndroidTitleScreen : Screen(Component.literal("LiquidBounce")) {
    private val renderer = NativeGuiRenderer()
    private val palette = MenuPalette()
    private var inset = 0
    private var logoWidth = 0
    private var logoHeight = 0

    override fun init() {
        inset = (width / 30).coerceIn(9, 22)
        logoWidth = (height / 3).coerceIn(72, 126)
        logoHeight = logoWidth * LOGO_SOURCE_HEIGHT / LOGO_SOURCE_WIDTH
        val footerTop = height - inset - FOOTER_HEIGHT
        addMainCards(inset + logoHeight + 14, footerTop)
        addFooter(footerTop)
    }

    private fun addMainCards(top: Int, footerTop: Int) {
        val stacked = width >= 420 && height >= 235
        val columns = if (stacked) 1 else 2
        val rows = MAIN_CARDS.size / columns
        val availableWidth = width - inset * 2
        val groupWidth = if (stacked) (width * 0.38f).toInt().coerceIn(165, 300) else availableWidth.coerceAtMost(460)
        val cardWidth = (groupWidth - (columns - 1) * GAP) / columns
        val cardHeight = ((footerTop - top - 12 - (rows - 1) * GAP) / rows).coerceIn(23, 48)
        val startY = top + (footerTop - top - cardHeight * rows - (rows - 1) * GAP) / 3
        MAIN_CARDS.forEachIndexed { index, card ->
            val x = inset + index % columns * (cardWidth + GAP)
            val y = startY + index / columns * (cardHeight + GAP)
            val label = card.label?.let(Component::translatable) ?: title
            addRenderableWidget(MenuButton(label, x, y, cardWidth, cardHeight, card.icon) {
                val menu = this
                if (card.destination == "clickgui") {
                    mc.gui.setScreen(object : SimpleClickGuiScreen() {
                        override fun onClose() = mc.gui.setScreen(menu)
                    })
                } else {
                    ScreenManager.openFromMenu(card.destination, menu)
                }
            })
        }
    }

    private fun addFooter(y: Int) {
        val buttonWidth = ((width - inset * 2 - GAP * 3) / 4).coerceAtMost(92)
        addRenderableWidget(MenuButton(translation("liquidbounce.menu.android.music"), inset, y,
            buttonWidth, FOOTER_HEIGHT, 4, compact = true) { mc.gui.setScreen(MusicScreen.create()) })
        addRenderableWidget(MenuButton(Component.translatable("menu.online"), inset + buttonWidth + GAP, y,
            buttonWidth, FOOTER_HEIGHT, 5, compact = true) { ScreenManager.openFromMenu("multiplayer_realms", this) })
        val right = width - inset - buttonWidth
        addRenderableWidget(MenuButton(translation("liquidbounce.menu.android.basicMode"), right - buttonWidth - GAP, y,
            buttonWidth, FOOTER_HEIGHT, 6, compact = true) { ScreenManager.useBasicMode() })
        addRenderableWidget(MenuButton(Component.translatable("menu.quit"), right, y,
            buttonWidth, FOOTER_HEIGHT, 7, compact = true) { mc.stop() })
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val aspect = width.toFloat() / height
        val u = (aspect / WALLPAPER_ASPECT).coerceAtMost(1f)
        val v = (WALLPAPER_ASPECT / aspect).coerceAtMost(1f)
        graphics.blit(WALLPAPER, 0, 0, width, height, (1f - u) / 2f, (1f + u) / 2f, (1f - v) / 2f, (1f + v) / 2f)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        graphics.blit(LOGO, inset, inset, inset + logoWidth, inset + logoHeight, 0f, 1f, 0f, 1f)
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
    }

    override fun shouldCloseOnEsc() = false

    private inner class MenuButton(
        label: Component,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        private val icon: Int,
        private val compact: Boolean = false,
        action: () -> Unit,
    ) : Button(x, y, width, height, label, { action() }, DEFAULT_NARRATION) {

        override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
            val left = x.toFloat()
            val top = y.toFloat()
            val surface = if (isHoveredOrFocused) palette.highlight else palette.surface
            graphics.drawRoundedRect(left, top, left + width, top + height, if (compact) 6f else 9f,
                surface, outlineColor = if (isFocused) palette.focus else Color4b.TRANSPARENT)

            val badgeSize = if (compact) 15 else (height - 10).coerceIn(17, 32)
            val badgeX = x + if (compact) 5 else 9
            val badgeY = y + (height - badgeSize) / 2
            graphics.drawRoundedRect(badgeX.toFloat(), badgeY.toFloat(), (badgeX + badgeSize).toFloat(),
                (badgeY + badgeSize).toFloat(), badgeSize * (if (compact) 0.25f else 0.5f), palette.accent)
            val iconSize = badgeSize * 2 / 3
            val iconOffset = (badgeSize - iconSize) / 2
            graphics.blit(RenderPipelines.GUI_TEXTURED, ICONS, badgeX + iconOffset, badgeY + iconOffset, 0f,
                (icon * ICON_SOURCE_SIZE).toFloat(), iconSize, iconSize, ICON_SOURCE_SIZE, ICON_SOURCE_SIZE,
                ICON_SOURCE_SIZE, ICON_SOURCE_SIZE * ICON_COUNT)

            val textX = badgeX + badgeSize + if (compact) 5 else 9
            val textScale = if (compact) 0.9f else 1.28f
            renderer.text(graphics, message.string, textX.toFloat(), top + (height - renderer.textHeight(textScale)) / 2f,
                Color4b.WHITE, textScale, (x + width - textX - 4).toFloat())
        }
    }

    private class MenuPalette {
        private val seed = if (ModuleClickGui.monet) ModuleClickGui.themeColor.with(a = 255) else Color4b.LIQUID_BOUNCE
        val accent = Color4b(0xFF172543.toInt()).interpolateTo(seed, 0.61f)
        val focus = Color4b.WHITE.interpolateTo(seed, 0.37f)
        val surface = Color4b(0xFF181C24.toInt()).interpolateTo(seed, 0.035f)
            .with(a = if (ModuleClickGui.coldGlass) 218 else 255)
        val highlight = surface.interpolateTo(seed.with(a = surface.a), 0.19f)
    }

    private data class Card(val label: String?, val destination: String, val icon: Int)

    private companion object {
        val WALLPAPER: Identifier = Identifier.fromNamespaceAndPath("liquidbounce", "textures/gui/menu/title_wallpaper.png")
        val LOGO: Identifier = Identifier.fromNamespaceAndPath("liquidbounce", "textures/gui/menu/title_logo.png")
        val ICONS: Identifier = Identifier.fromNamespaceAndPath("liquidbounce", "textures/gui/menu/title_icons.png")
        val MAIN_CARDS = listOf(
            Card("menu.singleplayer", "singleplayer", 0),
            Card("menu.multiplayer", "multiplayer", 1),
            Card(null, "clickgui", 2),
            Card("menu.options", "options", 3),
        )
        const val WALLPAPER_ASPECT = 16f / 9f
        const val LOGO_SOURCE_WIDTH = 520
        const val LOGO_SOURCE_HEIGHT = 196
        const val ICON_SOURCE_SIZE = 64
        const val ICON_COUNT = 8
        const val GAP = 7
        const val FOOTER_HEIGHT = 25
    }
}
