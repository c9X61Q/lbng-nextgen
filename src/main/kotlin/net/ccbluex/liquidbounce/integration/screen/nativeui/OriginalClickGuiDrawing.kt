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

import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.render.readNativeImage
import net.ccbluex.liquidbounce.utils.render.registerTexture
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.Identifier
import kotlin.math.min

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
