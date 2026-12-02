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

import com.mojang.blaze3d.platform.NativeImage
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.render.readNativeImage
import net.ccbluex.liquidbounce.utils.render.registerTexture
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.Identifier
import kotlin.math.min

internal fun CardCanvas.originalPanelChrome(state: OriginalPanelState, title: String, contentHeight: Float) {
    val width = OriginalClickGuiMetrics.PANEL_WIDTH
    val height = state.height(contentHeight)
    roundedRect(0f, 0f, width, height, 5f, SimpleUiTheme.panelBody)
    roundedRect(0f, 0f, width, 40f, 5f, SimpleUiTheme.panelHeader)
    quad(0f, 34f, width, 38f, SimpleUiTheme.panelHeader)
    quad(0f, 38f, width, 40f, SimpleUiTheme.accent)
    originalCategoryIcon(this, state.tag, 15f, 12f, SimpleUiTheme.text)
    text(title, 42f, 10f, SimpleUiTheme.text, 1.8f, 174f)
    val centreX = 229f
    val centreY = 20f
    polyline(floatArrayOf(centreX - 6f, centreY, centreX + 6f, centreY), SimpleUiTheme.text)
    if (!state.expanded) {
        polyline(floatArrayOf(centreX, centreY - 6f, centreX, centreY + 6f), SimpleUiTheme.text)
    }
}

internal fun CardCanvas.originalSwitch(x: Float, y: Float, enabled: Boolean) {
    roundedRect(x, y + 2f, x + 22f, y + 10f, 4f,
        if (enabled) SimpleUiTheme.switchTrackActive else SimpleUiTheme.switchTrack)
    val knobX = x + if (enabled) 10f else 0f
    roundedRect(knobX, y, knobX + 12f, y + 12f, 6f,
        if (enabled) SimpleUiTheme.accent else SimpleUiTheme.text)
}

internal fun CardCanvas.originalExpandArrow(x: Float, y: Float, expanded: Boolean) {
    val points = if (expanded) {
        floatArrayOf(x, y, x + 5f, y + 5f, x + 5f, y + 5f, x + 10f, y)
    } else {
        floatArrayOf(x + 2f, y - 1f, x + 7f, y + 4f, x + 7f, y + 4f, x + 2f, y + 9f)
    }
    polyline(points, SimpleUiTheme.secondary)
}

internal fun CardCanvas.originalSlider(left: Float, top: Float, width: Float, start: Float, end: Float) {
    quad(left, top, left + width, top + 4f, SimpleUiTheme.sliderTrack)
    quad(left + width * start, top, left + width * end, top + 4f, SimpleUiTheme.accent)
    roundedRect(left + width * start - 3f, top - 4f, left + width * start + 3f, top + 8f, 3f, SimpleUiTheme.accent)
    if (end != start) {
        roundedRect(left + width * end - 3f, top - 4f, left + width * end + 3f, top + 8f, 3f, SimpleUiTheme.accent)
    }
}

internal fun originalCategoryIcon(canvas: CardCanvas, tag: String, x: Float, y: Float, color: Color4b) {
    val assetTag = tag.lowercase()
    if (assetTag in originalCategoryIconTags) {
        val texture = originalCategoryTexture(assetTag) ?: return
        val source = texture.texture ?: return
        val sourceWidth = source.getWidth(0).toFloat()
        val sourceHeight = source.getHeight(0).toFloat()
        if (sourceWidth <= 0f || sourceHeight <= 0f) return

        val scale = min(ORIGINAL_CATEGORY_ICON_SIZE / sourceWidth, ORIGINAL_CATEGORY_ICON_SIZE / sourceHeight)
        val width = sourceWidth * scale
        val height = sourceHeight * scale
        val left = x + (ORIGINAL_CATEGORY_ICON_SIZE - width) / 2f
        val top = y + (ORIGINAL_CATEGORY_ICON_SIZE - height) / 2f
        canvas.image(texture, left, top, left + width, top + height, color)
        return
    }

    canvas.roundedRect(x + 2f, y + 2f, x + 14f, y + 14f, 6f,
        SimpleUiTheme.text.with(a = 0), outline = color)
    canvas.roundedRect(x + 6f, y + 6f, x + 10f, y + 10f, 2f, color)
}

private const val ORIGINAL_CATEGORY_ICON_SIZE = 16f

private val originalCategoryIconTags = setOf(
    "combat", "movement", "player", "render", "world", "misc", "exploit", "fun", "settings",
)
private val originalCategoryTextures = HashMap<String, AbstractTexture?>()
private val originalCategoryIconLogger = clientLogger("OriginalCategoryIcons")

private fun originalCategoryTexture(tag: String): AbstractTexture? {
    if (originalCategoryTextures.containsKey(tag)) return originalCategoryTextures[tag]
    val identifier = Identifier.fromNamespaceAndPath("liquidbounce", "textures/clickgui/category-$tag.png")
    val texture = runCatching {
        val resource = mc.resourceManager.getResource(identifier).orElseThrow {
            IllegalStateException("Missing category artwork $identifier")
        }
        resource.open().readNativeImage().registerTexture(identifier)
    }.onFailure {
        originalCategoryIconLogger.error("Failed to load category artwork $identifier", it)
    }.getOrNull()
    originalCategoryTextures[tag] = texture
    return texture
}
