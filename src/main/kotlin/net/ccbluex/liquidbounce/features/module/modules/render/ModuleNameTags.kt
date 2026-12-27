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

import net.ccbluex.liquidbounce.interfaces.EntityRenderStateAddition
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.target.HealthResolver
import net.ccbluex.liquidbounce.features.hud.target.HealthSource
import net.ccbluex.liquidbounce.features.hud.target.TagBounds
import net.ccbluex.liquidbounce.features.hud.target.TargetOverlayGeometry
import net.ccbluex.liquidbounce.features.hud.target.TargetPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.drawVerticalLine
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.render.WorldToScreen.calculateScreenPos
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt
import net.ccbluex.liquidbounce.features.hud.AmberHudPalette as Colors

object ModuleNameTags : ClientModule(
    "Nametags", ModuleCategories.RENDER, state = false, aliases = listOf("NameTags"),
) {
    private val size by float("Size", 0.20f, 0.01f..0.60f, "x")
    private val showHealth by boolean("Health", true)
    private val showHeldItem by boolean("HeldItem", true)
    private val showFace by boolean("Face", true)
    private val range by float("Range", 48f, 8f..128f, "m")
    private val borderWidth by float("BorderWidth", 1f, 0f..8f)
    private val backgroundRadius by float("BackgroundRadius", 2f, 0f..16f)

    private data class Tag(
        val entity: LivingEntity, val title: String, val anchor: Vec3, val distance: Float,
        val focused: Boolean, val hp: Float?, val maxHp: Float, val held: ItemStack?,
        val face: AbstractClientPlayer?,
    )

    private val replacements = HashSet<EntityRenderState>()

    /** The world render list is cleared after this frame; only actual replacements are retained. */
    internal fun replacementFor(name: String): EntityRenderState? =
        replacements.firstOrNull { it.nameTag?.string == name }

    override fun onDisabled() = replacements.clear()

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> { replacements.clear() }

    private fun tagOf(entity: LivingEntity, partialTicks: Float): Tag? {
        val player = mc.player ?: return null
        if (entity === player || !entity.isAlive || entity.isInvisibleTo(player)) return null
        val distance = player.distanceTo(entity)
        if (distance > range) return null
        val name = entity.name
        val anchor = entity.interpolateCurrentPosition(partialTicks)
            .add(0.0, entity.getEyeHeight(entity.pose) + 0.35, 0.0)
        val focused = mc.crosshairPickEntity === entity
        val health = if (showHealth) HealthResolver.healthOf(entity, HealthSource.AUTO) else null
        val absorption = entity.absorptionAmount
        val hp = health?.let { (it + absorption).coerceAtLeast(0f) }
        val maxHp = (HealthResolver.maxHealthOf(entity) + absorption).coerceAtLeast(1f)
        val held = if (showHeldItem) entity.mainHandItem.takeUnless { it.isEmpty } else null
        val label = TargetPaint.title(name) ?: return null
        val face = if (showFace) entity as? AbstractClientPlayer else null
        return Tag(entity, label, anchor, distance, focused, hp, maxHp, held, face)
    }

    @Suppress("unused")
    private val overlayHandler = handler<OverlayRenderEvent> { event ->
        replacements.clear()
        if (mc.gui.hud.isHidden || !FontManager.isLoaded) return@handler
        val tags = mc.level?.entitiesForRendering()?.asSequence()
            ?.filterIsInstance<LivingEntity>()
            ?.mapNotNull { entity -> tagOf(entity, event.tickDelta) }
            ?.sortedWith(compareByDescending(Tag::focused).thenBy(Tag::distance))
            ?.toList()
            ?: return@handler
        val occupied = ArrayList<TagBounds>()
        for (tag in tags) {
            drawTag(event.context, tag, occupied)
        }
    }

    private fun drawTag(graphics: GuiGraphicsExtractor, tag: Tag, occupied: MutableList<TagBounds>) {
        // The attachment is at the crown, not at the top of the rendered head/hat. Use a world-space
        // clearance up close and a small screen-space gap at distance.
        val screen = calculateScreenPos(tag.anchor) ?: return
        if (!screen.x.isFinite() || !screen.y.isFinite()) return
        val camera = mc.gameRenderer.mainCamera().position()
        if (tag.entity.position().subtract(camera).dot(mc.player!!.lookAngle) <= 0.0) return
        val screenX = screen.x
        val screenY = screen.y
        val scale = TargetOverlayGeometry.scaleOf(size) * (1f - tag.distance / 240f)
        val nameScale = 0.94f * scale
        val metaScale = 0.81f * scale
        val label = TargetPaint.fit(tag.title, 104f * scale, nameScale)
        val distance = "${tag.distance.roundToInt()}m"
        val distanceWidth = TargetPaint.width(distance, metaScale)
        val hpText = tag.hp?.let { "${it.roundToInt()} HP" }
        val scoreWidth = if (hpText == null || !showHealth) 0f else TargetPaint.width(hpText, metaScale) + 6f * scale
        val faceWidth = if (tag.face == null) 0f else 13f * scale
        val left = (if (tag.held == null) 6f else 19f) * scale + faceWidth
        val width = left + TargetPaint.width(label, nameScale) + scoreWidth + 16f * scale + distanceWidth
        val bounds = TargetOverlayGeometry.tag(screenX, screenY, width, scale)
        val (x, y, _, height) = bounds
        if (x < 0 || y < 0 || x + width > graphics.guiWidth() || y + height > graphics.guiHeight()) return
        // Never suppress a vanilla label that we did not actually replace.
        if (occupied.any(bounds::overlaps)) return
        occupied.add(bounds)

        val center = y + height * 0.42f
        val distanceX = x + width - 6f * scale - distanceWidth
        val divider = distanceX - 5f * scale
        graphics.drawRoundedRect(x, y, x + width, y + height, minOf(backgroundRadius * scale, height / 2f),
            Colors.PANEL.alpha(238), outlineColor = if (tag.focused) Colors.AMBER_BORDER else Colors.BORDER,
            outlineWidth = borderWidth * scale)
        if (tag.face != null) TargetPaint.skin(graphics, tag.face, x + 9f * scale, center, 10f * scale)
        if (tag.held != null) TargetPaint.item(graphics, tag.held, x + 2f * scale + faceWidth, y + 2f * scale, scale)
        TargetPaint.text(graphics, label, x + left, center, Colors.TEXT, nameScale)
        val hp = tag.hp
        if (hp != null && showHealth) {
            val polarity = (hp / tag.maxHp * 20f).roundToInt()
            TargetPaint.text(graphics, hpText!!, divider + scale - scoreWidth, center,
                TargetPaint.healthInk(polarity), metaScale)
            val barTop = y + height - 3.2f * scale
            val barBottom = y + height - 1.6f * scale
            val barLeft = x + 6f * scale
            val barRight = x + width - 6f * scale
            graphics.drawRoundedRect(barLeft, barTop, barRight, barBottom, 0.8f * scale, Colors.BORDER)
            val fill = (barRight - barLeft) * (hp / tag.maxHp).coerceIn(0f, 1f)
            if (fill > 0.2f) {
                graphics.drawRoundedRect(barLeft, barTop, barLeft + fill, barBottom,
                    minOf(0.8f * scale, fill / 2f), TargetPaint.healthInk(polarity))
            }
        }
        graphics.drawVerticalLine(divider, center - 3.5f * scale, center + 3.5f * scale, 0.75f * scale, Colors.STATE_OFF)
        TargetPaint.text(graphics, distance, distanceX, center,
            if (tag.focused) ModuleHud.accent else Colors.MUTED_TEXT, metaScale)
        replacements.add(
            mc.gameRenderer.gameRenderState().levelRenderState.entityRenderStates
                .firstOrNull { (it as? EntityRenderStateAddition)
                    ?.`liquid_bounce$getEntity`() === tag.entity }
                ?: return
        )
    }
}
