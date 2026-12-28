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

import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.integration.screen.nativeui.WorldClickGuiStyle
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

internal object AmberHudPalette {
    val PANEL get() = WorldClickGuiStyle.fallback
    val BORDER = Color4b(0xFF343745.toInt())
    val CHIP = Color4b(0xFF282C37.toInt())
    val TEXT = Color4b(0xFFF0F2FA.toInt())
    val MUTED_TEXT = Color4b(0xFFB6BAC9.toInt())
    val STATE_OFF = Color4b(0xFF75796F.toInt())
    val AMBER get() = WorldClickGuiStyle.accent
    val AMBER_CHIP get() = PANEL.interpolateTo(AMBER, 0.18f)
    val AMBER_BORDER get() = PANEL.interpolateTo(AMBER, 0.36f)
    val GREEN = Color4b(0xFFA8CCAD.toInt())
    val GREEN_CHIP = Color4b(0xFF32453A.toInt())
    val CORAL = Color4b(0xFFF4B0A1.toInt())
    val CORAL_CHIP = Color4b(0xFF4D3431.toInt())
}
