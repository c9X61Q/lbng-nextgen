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

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.target.HealthResolver
import net.ccbluex.liquidbounce.features.hud.target.HealthSource
import net.ccbluex.liquidbounce.features.hud.target.TargetOverlayGeometry
import net.ccbluex.liquidbounce.features.hud.target.TargetPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleUiTheme
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.combat.TargetTracker
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.render.WorldToScreen.calculateScreenPos
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import kotlin.math.floor

object ModuleTargetHud : ClientModule("TargetHUD", ModuleCategories.RENDER, state = false), EventListener {
    internal val healthSource = enumChoice("HealthSource", HealthSource.AUTO)
    internal val size by float("Size", 0.20f, 0.01f..0.60f, "x").onChange {
        if (it in 0.01f..0.60f) it else 0.20f
    }
    internal val verticalOffset by float("VerticalOffset", 0f, -1f..2.5f, "m")
    internal val showNumbers by boolean("Numbers", true)
    internal val showFace by boolean("Face", true)
    internal val targetMode = enumChoice("Target", TargetMode.AUTO)

    enum class TargetMode(override val tag: String) : Tagged {
        AUTO("Auto"),
        CROSSHAIR("Crosshair"),
        LAST("Last"),
    }

    private var lastTarget: LivingEntity? = null
    private var lastSeenAt = 0L

    @Suppress("unused")
    private val overlayHandler = handler<OverlayRenderEvent> { event ->
        val target = resolveTarget() ?: return@handler
        draw(event.context, target, event.tickDelta)
    }

    private fun resolveTarget(): LivingEntity? {
        val crosshair = mc.crosshairPickEntity as? LivingEntity
        val picked = when (targetMode.get()) {
            TargetMode.CROSSHAIR -> crosshair
            TargetMode.LAST -> lastTarget
            TargetMode.AUTO -> crosshair ?: lastTarget?.takeIf { System.currentTimeMillis() - lastSeenAt < HOLD_MILLIS }
        }
        if (picked != null && picked.isAlive && picked !== mc.player) {
            lastTarget = picked
            lastSeenAt = System.currentTimeMillis()
        }
        return picked?.takeIf { it.isAlive }
    }

    private fun draw(graphics: GuiGraphicsExtractor, target: LivingEntity, partial: Float) {
        val anchor = target.interpolateCurrentPosition(partial).add(
            0.0, target.bbHeight / 2.0 + verticalOffset.toDouble(), 0.0,
        )
        val screen = calculateScreenPos(anchor) ?: return
        val scale = TargetOverlayGeometry.scaleOf(size).coerceAtLeast(0.01f)
        val health = HealthResolver.healthOf(target, healthSource.get())
        val maxHealth = HealthResolver.maxHealthOf(target)
        val absorption = target.absorptionAmount
        val armor = TargetPaint.armorOf(target)
        val faceSize = if (showFace) 50f * scale else 0f
        val textColumn = 92f * scale
        val armorWidth = if (armor.isEmpty()) {
            0f
        } else {
            (armor.size * 40f + (armor.size - 1) * 10f + 5f) * scale
        }
        val contentWidth = faceSize + (if (showFace) 10f * scale else 0f) + textColumn + armorWidth
        val width = contentWidth + 30f * scale
        val height = 78f * scale
        val left = screen.x - width / 2f
        val top = TargetOverlayGeometry.centeredTop(screen.y, height)

        graphics.drawRoundedRect(left, top, left + width, top + height, 5f * scale, SimpleUiTheme.sidebar)
        val mainLeft = left + 15f * scale
        val mainTop = top + 10f * scale
        if (showFace) {
            TargetPaint.face(graphics, target, mainLeft, mainTop, faceSize, 255)
        }
        val textLeft = mainLeft + faceSize + if (showFace) 10f * scale else 0f
        TargetPaint.text(graphics, target.name.string, textLeft, mainTop + 3f * scale,
            SimpleUiTheme.text, scale)
        if (showNumbers) {
            val healthText = "${floor(health ?: 0f).toInt()}"
            TargetPaint.text(graphics, healthText, textLeft, mainTop + 29f * scale,
                SimpleUiTheme.secondary, scale)
            TargetPaint.text(graphics, "♥", textLeft + 22f * scale, mainTop + 29f * scale,
                SimpleUiTheme.error, scale)
            var statX = textLeft + 44f * scale
            if (absorption > 0f) {
                TargetPaint.text(graphics, "${floor(absorption).toInt()} ◆", statX, mainTop + 29f * scale,
                    SimpleUiTheme.warning, scale)
                statX += 42f * scale
            }
            TargetPaint.text(graphics, "${target.armorValue} ▣", statX, mainTop + 29f * scale,
                SimpleUiTheme.secondary, scale)
        }
        drawArmor(graphics, armor, textLeft + textColumn + 5f * scale, mainTop + 10f * scale, scale)

        val fraction = if (health != null && maxHealth > 0f) {
            ((health + absorption) / (maxHealth + absorption)).coerceIn(0f, 1f)
        } else {
            0f
        }
        if (fraction > 0f) {
            graphics.drawQuad(left, top + 70f * scale, left + width * fraction, top + 78f * scale,
                SimpleUiTheme.error)
        }
    }

    private fun drawArmor(
        graphics: GuiGraphicsExtractor,
        armor: List<ItemStack>,
        left: Float,
        top: Float,
        scale: Float,
    ) {
        armor.forEachIndexed { index, stack ->
            val x = left + index * 50f * scale
            TargetPaint.item(graphics, stack, x, top, 30f * scale)
            val durability = TargetPaint.durabilityOf(stack) ?: return@forEachIndexed
            val active = (durability * 10f).toInt()
            repeat(10) { point ->
                graphics.drawRoundedRect(x + 35f * scale, top + (27f - point * 3f) * scale,
                    x + 40f * scale, top + (30f - point * 3f) * scale, scale,
                    if (point < active) SimpleUiTheme.accent else SimpleUiTheme.input)
            }
        }
    }

    private const val HOLD_MILLIS = 2500L

    @Suppress("unused")
    private val tracker = TargetTracker()
}
