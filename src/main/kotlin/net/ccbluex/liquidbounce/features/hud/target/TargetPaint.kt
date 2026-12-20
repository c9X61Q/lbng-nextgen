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
package net.ccbluex.liquidbounce.features.hud.target

import net.ccbluex.liquidbounce.features.module.modules.misc.nameprotect.ModuleNameProtect
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.font.VerticalAnchor
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.text.stripMinecraftColorCodes
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.PlayerFaceExtractor
import net.minecraft.client.gui.screens.inventory.InventoryScreen.extractEntityInInventoryFollowsMouse
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import kotlin.math.roundToInt
import net.ccbluex.liquidbounce.features.hud.AmberHudPalette as Colors

/** Native HUD ink and typography shared by the on-head strip and the crosshair card. */
internal object TargetPaint {
    private val font get() = FontManager.FONT_RENDERER

    fun healthInk(hp: Int) = when {
        hp <= 6 -> Colors.CORAL
        hp <= 10 -> Colors.AMBER
        else -> Colors.GREEN
    }

    fun face(graphics: GuiGraphicsExtractor, entity: LivingEntity, left: Float, top: Float, scale: Float) {
        val edge = 28f * scale
        graphics.drawRoundedRect(left, top, left + edge, top + edge, 4f * scale,
            Colors.AMBER_CHIP, Colors.CHIP, Colors.AMBER_BORDER, 0.65f * scale)
        val centerX = left + edge / 2f
        val centerY = top + edge / 2f
        if (entity is AbstractClientPlayer) {
            skin(graphics, entity, centerX, centerY, 20f * scale)
            return
        }

        // The inventory helper takes pixels per block, not the desired image height. It normalizes
        // the entity's scale, so measure the unscaled dimensions as well.
        val extent = maxOf(entity.bbHeight, entity.bbWidth) / entity.scale.coerceAtLeast(0.01f)
        val pixelsPerBlock = (edge * 0.82f / extent.coerceAtLeast(0.5f)).roundToInt().coerceAtLeast(1)
        extractEntityInInventoryFollowsMouse(
            graphics, left.roundToInt(), top.roundToInt(), (left + edge).roundToInt(), (top + edge).roundToInt(),
            pixelsPerBlock, 0f, centerX + 24f, centerY - 4f, entity,
        )
    }

    fun skin(graphics: GuiGraphicsExtractor, player: AbstractClientPlayer, x: Float, y: Float, edge: Float) {
        val size = edge.roundToInt().coerceAtLeast(1)
        PlayerFaceExtractor.extractRenderState(graphics, player.skin,
            (x - size / 2f).roundToInt(), (y - size / 2f).roundToInt(), size)
    }

    fun item(graphics: GuiGraphicsExtractor, stack: ItemStack, x: Float, y: Float, scale: Float) {
        graphics.drawRoundedRect(x, y, x + 13f * scale, y + 13f * scale, 3f * scale, Colors.CHIP)
        val pose = graphics.pose()
        pose.pushMatrix()
        try {
            pose.translate(x + scale, y + scale)
            pose.scale(11f * scale / 16f, 11f * scale / 16f)
            graphics.item(stack, 0, 0)
        } finally {
            pose.popMatrix()
        }
    }

    /** Do not flatten obfuscated text or truncate a name before the privacy substitution. */
    fun title(component: Component): String? {
        if (!component.visualOrderText.accept { _, style, _ -> !style.isObfuscated }) return null
        val text = ModuleNameProtect.replace(component.string.stripMinecraftColorCodes()).trim()
        return text.takeIf { it.isNotEmpty() }
    }

    fun width(text: String, scale: Float): Float =
        font.getStringWidth(Component.literal(text), font.scaleToVanillaFont * scale)

    fun fit(text: String, maxWidth: Float, scale: Float): String =
        TargetOverlayGeometry.fit(text, maxWidth) { width(it, scale) }

    /** Anchor both text sizes to the visual middle of a shared row. */
    fun text(graphics: GuiGraphicsExtractor, text: String, x: Float, centerY: Float, color: Color4b, scale: Float) {
        font.draw(graphics, Component.literal(text), x, centerY, color, false,
            font.scaleToVanillaFont * scale, verticalAnchor = VerticalAnchor.MIDDLE)
    }
}
