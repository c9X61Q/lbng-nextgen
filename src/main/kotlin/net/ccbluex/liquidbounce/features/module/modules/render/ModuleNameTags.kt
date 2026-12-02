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
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.target.HealthResolver
import net.ccbluex.liquidbounce.features.hud.target.HealthSource
import net.ccbluex.liquidbounce.features.hud.target.TargetOverlayGeometry
import net.ccbluex.liquidbounce.features.hud.target.TargetPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleUiTheme
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.render.WorldToScreen.calculateScreenPos
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import kotlin.math.roundToInt

object ModuleNameTags : ClientModule(
    "Nametags", ModuleCategories.RENDER, state = false, aliases = listOf("NameTags"),
) {
    internal val size by float("Size", 0.20f, 0.01f..0.60f, "x").onChange {
        if (it in 0.01f..0.60f) it else 0.20f
    }
    internal val healthSource = enumChoice("HealthSource", HealthSource.AUTO)
    internal val showHealth by boolean("Health", true)
    internal val showFace by boolean("Face", true)
    internal val range by float("Range", 48f, 8f..128f, "m")
    internal val borderWidth by float("BorderWidth", 1f, 0f..8f)
    internal val backgroundRadius by float("BackgroundRadius", 2f, 0f..16f)

    val equipment: Equipment = tree(Equipment())

    class Equipment : ToggleableValueGroup(ModuleNameTags, "Equipment", true) {
        val durability by boolean("Durability", false)
    }

    @Suppress("unused")
    private val overlayHandler = handler<OverlayRenderEvent> { event ->
        mc.level?.entitiesForRendering()?.forEach { entity ->
            if (entity !is LivingEntity || entity === mc.player || !entity.isAlive) return@forEach
            if (mc.player?.distanceTo(entity) ?: Float.MAX_VALUE > range) return@forEach
            drawTag(event.context, entity, event.tickDelta)
        }
    }

    private fun drawTag(graphics: GuiGraphicsExtractor, entity: LivingEntity, partial: Float) {
        val head = entity.interpolateCurrentPosition(partial)
            .add(0.0, entity.getEyeHeight(entity.pose) + 0.55, 0.0)
        val screen = calculateScreenPos(head) ?: return
        val scale = TargetOverlayGeometry.scaleOf(size).coerceAtLeast(0.01f)
        val font = FontManager.FONT_RENDERER
        val fontScale = font.scaleToVanillaFont * scale
        val text = textOf(entity)
        val textWidth = font.getStringWidth(text, fontScale)
        val faceWidth = if (showFace) 20f * scale else 0f
        val lineHeight = mc.font.lineHeight * scale
        val width = textWidth + faceWidth + 6f * scale
        val left = screen.x - width / 2f
        val top = screen.y - lineHeight / 2f - 2f * scale

        graphics.drawRoundedRect(left, top, left + width, top + lineHeight + 4f * scale,
            backgroundRadius * scale, Color4b.DEFAULT_BG_COLOR,
            outlineColor = Color4b.BLACK, outlineWidth = borderWidth * scale)
        if (showFace) {
            TargetPaint.face(graphics, entity, left + 3f * scale, top + 2f * scale, lineHeight, 255)
        }
        font.draw(graphics, text, left + 3f * scale + faceWidth, top + 2f * scale,
            Color4b.WHITE, true, fontScale)

        if (equipment.enabled) {
            drawEquipment(graphics, TargetPaint.armorOf(entity), screen.x, top - 4f * scale, scale)
        }
    }

    private fun textOf(entity: LivingEntity): Component {
        val distance = mc.player?.distanceTo(entity)?.roundToInt() ?: 0
        val component = Component.empty()
            .append(Component.literal("${distance}m ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(entity.name.string).withStyle(ChatFormatting.WHITE))
        if (showHealth) {
            val health = HealthResolver.healthOf(entity, healthSource.get())
            if (health != null) {
                val total = (health + entity.absorptionAmount).toInt()
                val color = when {
                    total >= 14 -> ChatFormatting.GREEN
                    total >= 8 -> ChatFormatting.YELLOW
                    else -> ChatFormatting.RED
                }
                component.append(Component.literal(" $total HP").withStyle(color))
            }
        }
        return component
    }

    private fun drawEquipment(
        graphics: GuiGraphicsExtractor,
        armor: List<ItemStack>,
        centreX: Float,
        bottom: Float,
        scale: Float,
    ) {
        if (armor.isEmpty()) return
        val iconSize = 16f * scale
        val width = armor.size * 20f * scale - 4f * scale
        var x = centreX - width / 2f
        val y = bottom - iconSize
        armor.forEach { stack ->
            TargetPaint.item(graphics, stack, x, y, iconSize)
            if (equipment.durability) {
                TargetPaint.durabilityOf(stack)?.let { fraction ->
                    val label = "${(fraction * 100f).toInt()}%"
                    TargetPaint.text(graphics, label, x + 8f * scale - TargetPaint.width(label, scale * 0.42f) / 2f,
                        y + iconSize + scale, SimpleUiTheme.success, scale * 0.42f)
                }
            }
            x += 20f * scale
        }
    }

    fun shouldRenderVanillaNametag(): Boolean = !running
}
