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
package net.ccbluex.liquidbounce.features.hud

import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleUiTheme
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.render.readNativeImage
import net.ccbluex.liquidbounce.utils.render.registerTexture
import net.ccbluex.liquidbounce.utils.render.textureSetup
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.Identifier

private val artworkCache = HashMap<String, AbstractTexture?>()

internal fun originalHudArtwork(name: String): AbstractTexture? {
    if (name in artworkCache) return artworkCache[name]
    val identifier = Identifier.fromNamespaceAndPath("liquidbounce", "textures/hud/$name.png")
    val texture = runCatching {
        val resource = mc.resourceManager.getResource(identifier).orElseThrow {
            IllegalStateException("Missing HUD artwork $identifier")
        }
        resource.open().readNativeImage().registerTexture(identifier)
    }.onFailure {
        clientLogger("OriginalHudArtwork").error("Could not load $identifier", it)
    }.getOrNull()
    artworkCache[name] = texture
    return texture
}

internal fun HudPaint.artwork(
    name: String,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    tint: Color4b = Color4b.WHITE,
) {
    val texture = originalHudArtwork(name) ?: return
    textured(left, top, left + width, top + height, texture.textureSetup, tint)
}

/** Only the two left corners of an ArrayList row are rounded, as in the theme's CSS. */
internal fun HudPaint.arrayListSurface(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    tint: Color4b,
    border: Color4b,
) {
    val radius = px(4f)
    val borderWidth = px(4f)
    graphics.drawRoundedRect(left, top, right, bottom, radius, tint)
    graphics.drawQuad(right - radius, top, right, bottom, tint)
    graphics.drawRoundedRect(left, top, left + radius * 2f, bottom, radius, border)
    graphics.drawQuad(left + radius, top, left + borderWidth, bottom, border)
    graphics.drawQuad(left + borderWidth, top, right - radius, bottom, tint)
}

internal object OriginalHudPalette {
    val panel = SimpleUiTheme.sidebar
    val secondaryPanel = Color4b(0x80000000.toInt())
    val dimmed = SimpleUiTheme.secondary
}
