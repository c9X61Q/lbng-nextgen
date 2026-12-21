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

import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.HudBounds
import net.ccbluex.liquidbounce.features.hud.target.HealthResolver
import net.ccbluex.liquidbounce.features.hud.target.HealthSource
import net.ccbluex.liquidbounce.features.hud.target.TargetCard
import net.ccbluex.liquidbounce.features.hud.target.TargetOverlayGeometry
import net.ccbluex.liquidbounce.features.hud.target.TargetPaint
import net.ccbluex.liquidbounce.features.hud.target.VisibleTargetOverlay
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.entity.LivingEntity
import kotlin.math.exp
import net.ccbluex.liquidbounce.features.hud.AmberHudPalette as Colors

object ModuleTargetHud : ClientModule("TargetHUD", ModuleCategories.RENDER, state = false) {
    private val size by float("Size", 0.20f, 0.01f..0.60f, "x")
    private val showNumbers by boolean("Numbers", true)
    private val showFace by boolean("Face", true)

    private const val TITLE_SCALE = 1.08f
    private const val META_SCALE = 0.78f
    private var lastTarget: LivingEntity? = null
    private var startedAt = 0L
    private var updatedAt = 0L
    private var bar: Float? = null
    internal var visibleBounds: HudBounds? = null
        private set

    override fun onDisabled() = resetAnimation()

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> { resetAnimation() }

    private fun resetAnimation() {
        visibleBounds = null
        lastTarget = null
        startedAt = 0L
        updatedAt = 0L
        bar = null
    }

    @Suppress("unused")
    private val overlayHandler = handler<OverlayRenderEvent> { event ->
        if (!FontManager.isLoaded || mc.gui.hud.isHidden || !drawFocusedCard(event.context)) resetAnimation()
    }

    private fun drawFocusedCard(graphics: GuiGraphicsExtractor): Boolean {
        val target = mc.crosshairPickEntity as? LivingEntity ?: return false
        val state = VisibleTargetOverlay.focusedState(target) ?: return false
        val title = TargetPaint.title(state.nameTag ?: target.type.description) ?: return false
        val hp = HealthResolver.healthOf(target, HealthSource.AUTO)
            ?.let { (it + target.absorptionAmount).coerceAtLeast(0f).toInt() }
        val scale = TargetOverlayGeometry.scaleOf(size)
        val card = TargetOverlayGeometry.card(graphics.guiWidth(), graphics.guiHeight(), scale,
            TargetPaint.width(title, TITLE_SCALE * scale), showFace, hp != null) ?: return false
        val offset = animate(target, hp) * card.scale
        visibleBounds = HudBounds(card.x, card.y + offset, card.width, card.height)
        drawCard(graphics, target, title, hp, card.copy(y = card.y + offset))
        return true
    }

    /** Ease in once; loss of focus or visibility hides everything in the same frame. */
    private fun animate(target: LivingEntity, hp: Int?): Float {
        val now = System.nanoTime()
        if (lastTarget !== target) {
            lastTarget = target
            startedAt = now
            bar = null
        }
        val elapsed = ((now - updatedAt) / 1_000_000f).coerceIn(0f, 250f)
        updatedAt = now
        // A public label has no maximum: use a 20-point reference scale, never private attributes.
        bar = hp?.let {
            val current = (it / 20f).coerceIn(0f, 1f)
            current + ((bar ?: current) - current) * exp(-elapsed / 85f)
        }
        val remaining = (1f - (now - startedAt) / 140_000_000f).coerceIn(0f, 1f)
        return TargetOverlayGeometry.CARD_ENTER_OFFSET * remaining * remaining
    }

    private fun drawCard(graphics: GuiGraphicsExtractor, target: LivingEntity, title: String, hp: Int?, card: TargetCard) {
        val (x, y, width, height, textX, textWidth, scale) = card
        val right = textX + textWidth
        val accent = ModuleHud.accent
        val shadowOffset = TargetOverlayGeometry.CARD_SHADOW_OFFSET * scale
        graphics.drawRoundedRect(x, y + shadowOffset, x + width, y + height + shadowOffset,
            6f * scale, Color4b.BLACK.alpha(65))
        graphics.drawRoundedRect(x, y, x + width, y + height, 6f * scale, Colors.PANEL.alpha(250),
            Colors.PANEL.alpha(235), Colors.BORDER, 0.8f * scale)
        if (showFace) TargetPaint.face(graphics, target, x + 5f * scale, y + height / 2f - 14f * scale, scale)

        val metadataY = y + (if (hp == null) height / 2f - 6f * scale else 10f * scale)
        val caption = if (UILanguage.current == UILanguageChoice.CHINESE) "目标" else "TARGET"
        graphics.drawRoundedRect(textX, metadataY - 1.5f * scale, textX + 3f * scale, metadataY + 1.5f * scale,
            1.5f * scale, accent)
        TargetPaint.text(graphics, caption, textX + 6f * scale, metadataY, accent, META_SCALE * scale)
        val name = TargetPaint.fit(title, textWidth, TITLE_SCALE * scale)
        TargetPaint.text(graphics, name, textX, metadataY + 11.5f * scale, Colors.TEXT, TITLE_SCALE * scale)
        if (hp == null) return
        val ink = TargetPaint.healthInk(hp)
        if (showNumbers) {
            val score = "$hp HP"
            val left = right - TargetPaint.width(score, META_SCALE * scale)
            TargetPaint.text(graphics, score, left, metadataY, ink, META_SCALE * scale)
        }

        val barTop = y + height - 11f * scale
        val bottom = barTop + 4f * scale
        graphics.drawRoundedRect(textX, barTop, right, bottom, 2f * scale, Colors.BORDER)
        val fill = textWidth * (bar ?: 0f)
        if (fill > 0.2f) {
            graphics.drawRoundedRect(textX, barTop, textX + fill, bottom, minOf(2f * scale, fill / 2f), ink)
        }
        for (tick in 1..3) {
            val marker = textX + textWidth * tick / 4f
            graphics.drawQuad(marker - 0.4f * scale, barTop, marker + 0.4f * scale, bottom, Colors.PANEL)
        }
    }
}
