/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.hud.target

import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.InventoryScreen.extractEntityInInventoryFollowsMouse
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack

/**
 * The pieces a target overlay is built from: a face, a name, equipment and a health bar.
 *
 * Both the name tag and the target HUD draw these, and both draw them over the game rather than in a pane, so this file
 * owns the two things that are easy to get wrong: where a player's face comes from, and how equipment is measured.
 */
internal object TargetPaint {

    private val font get() = FontManager.FONT_RENDERER

    /** The 8x8 face of a player's skin, or `null` for a non-player or a skin that has not arrived yet. */
    private fun faceTexture(entity: LivingEntity): Identifier? =
        (entity as? AbstractClientPlayer)?.skin?.body()?.texturePath()

    /**
     * A player's face, cropped from their skin, or the entity itself rendered as a 3D portrait.
     *
     * Players use the skin texture: the head is the 8x8 block at (8, 8) of a 64x64 skin, which is the same crop the
     * vanilla player head item uses, and nearest filtering keeps it crisp. Mobs have no skin, so they are rendered by
     * the same helper the vanilla inventory uses for the player preview - their real model, at the real pose.
     */
    fun face(graphics: GuiGraphicsExtractor, entity: LivingEntity, left: Float, top: Float, size: Float, alpha: Int) {
        val texture = faceTexture(entity)
        if (texture != null) {
            graphics.blit(
                RenderPipelines.GUI_TEXTURED, texture,
                left.toInt(), top.toInt(), 8f, 8f,
                size.toInt().coerceAtLeast(1), size.toInt().coerceAtLeast(1),
                8, 8, 64, 64,
                (alpha shl 24) or 0xFFFFFF,
            )
            return
        }

        // A mob: draw its actual model inside the face box. The scale is derived from the box so the portrait fills
        // it regardless of the entity's size, and the model is rotated to a three-quarter view by the mouse-follow
        // helper, aimed at the centre of the box.
        val x1 = left.toInt()
        val y1 = top.toInt()
        val x2 = (left + size).toInt().coerceAtLeast(x1 + 1)
        val y2 = (top + size).toInt().coerceAtLeast(y1 + 1)
        val centreX = (x1 + x2) / 2f
        val centreY = (y1 + y2) / 2f
        extractEntityInInventoryFollowsMouse(
            graphics, x1, y1, x2, y2,
            (size * 0.85f).toInt().coerceAtLeast(1), 0f,
            centreX, centreY, entity,
        )
    }

    /** `true` when [entity] is drawn as a skin face rather than a rendered model. */
    fun hasFace(entity: LivingEntity): Boolean = faceTexture(entity) != null

    fun armorOf(entity: LivingEntity): List<ItemStack> =
        listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
            .map(entity::getItemBySlot)
            .filterNot { it.isEmpty }

    /**
     * Durability of [stack] as a fraction, or `null` when it has none (blocks, food, most non-tools).
     *
     * The value is `(max - damage) / max`, which is the number a player cares about: a pickaxe at half damage is at
     * 50%, not 0%.
     */
    fun durabilityOf(stack: ItemStack): Float? {
        if (!stack.isDamageableItem) return null
        val max = stack.maxDamage.takeIf { it > 0 } ?: return null
        return ((max - stack.damageValue).toFloat() / max).coerceIn(0f, 1f)
    }

    /** An item icon at [size] GUI units, with the vanilla item count and durability bar suppressed. */
    fun item(graphics: GuiGraphicsExtractor, stack: ItemStack, left: Float, top: Float, size: Float) {
        val scaled = (size / 16f).coerceAtLeast(0.25f)
        graphics.pose().pushMatrix()
        graphics.pose().translate(left, top)
        graphics.pose().scale(scaled, scaled)
        graphics.item(stack, 0, 0)
        graphics.pose().popMatrix()
    }

    /**
     * The renderer's own scale that lands one line on vanilla's nine pixels.
     *
     * [scale] below is in the same units the HUD uses - one means "vanilla text" - so every measurement multiplies by
     * this. Without it the plate would be laid out for the font's internal 43px size and drawn nine times too large.
     */
    private fun drawScale(scale: Float): Float = font.scaleToVanillaFont * scale

    /** Line height of the interface font at [scale], in GUI units. */
    fun lineHeight(scale: Float): Float = mc.font.lineHeight * scale

    fun width(text: String, scale: Float): Float =
        font.getStringWidth(Component.literal(text), drawScale(scale))

    fun text(graphics: GuiGraphicsExtractor, text: String, x: Float, y: Float,
             color: Color4b, scale: Float) {
        font.draw(graphics, Component.literal(text), x, y, color, false,
            drawScale(scale))
    }

}
