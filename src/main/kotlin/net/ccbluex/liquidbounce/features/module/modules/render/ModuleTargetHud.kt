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
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.hud.target.HealthResolver
import net.ccbluex.liquidbounce.features.hud.target.HealthSource
import net.ccbluex.liquidbounce.features.hud.target.TargetOverlayGeometry
import net.ccbluex.liquidbounce.features.hud.target.TargetPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.render.gui.element.GlassGuiElementRenderState
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.combat.TargetTracker
import net.ccbluex.liquidbounce.utils.render.WorldToScreen.calculateScreenPos
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.entity.LivingEntity

/**
 * The target HUD: face, name, and how much health is left.
 *
 * It hangs on the target rather than in a corner, because the question it answers is "how close is this fight to over",
 * and that question is about one entity. The plate is projected from the target's chest, so it follows them as they
 * move, strafe and jump without any of the HUD being pinned to the screen.
 *
 * Health comes from [HealthResolver], which knows three ways a server can publish it and can compare them; see
 * [HealthSource] for what each one means and why `Auto` exists.
 */
object ModuleTargetHud : ClientModule("TargetHUD", ModuleCategories.RENDER, state = false), EventListener {

    internal val healthSource = enumChoice("HealthSource", HealthSource.AUTO)

    /**
     * Size of the plate, in GUI units; the whole layout is derived from it.
     *
     * Configurations written before the range was narrowed hold a value from the old 0.6 - 1.8 range, which means
     * nothing here; those fall back to the default instead of being clamped, because clamping would turn an old
     * config into the largest plate the slider can express.
     */
    internal val size by float("Size", 0.20f, 0.01f..0.60f, "x").onChange {
        if (it in 0.01f..0.60f) it else 0.20f
    }

    /** Vertical offset from the center of the target's collision box. */
    internal val verticalOffset by float("VerticalOffset", 0f, -1f..2.5f, "m")

    /** Show the numbers next to the bar, or only the bar. */
    internal val showNumbers by boolean("Numbers", true)

    /** Show the target's face. */
    internal val showFace by boolean("Face", true)

    /**
     * Which entity the HUD describes.
     *
     * `Combat` is the entity the client is currently attacking or aiming at, which is what a fight HUD should follow;
     * `Last` keeps the last one for a moment after the fight, so the plate does not vanish the instant a hit lands.
     */
    internal val targetMode = enumChoice("Target", TargetMode.AUTO)

    enum class TargetMode(override val tag: String) : Tagged {
        AUTO("Auto"),
        CROSSHAIR("Crosshair"),
        LAST("Last"),
    }

    /** The last entity the HUD described, kept so `Last` and a brief hold can work without a tracker. */
    private var lastTarget: LivingEntity? = null
    private var lastSeenAt = 0L

    @Suppress("unused")
    private val overlayHandler = handler<OverlayRenderEvent> { event ->
        val target = resolveTarget()
        if (target == null) return@handler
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

        val scale = minOf(
            TargetOverlayGeometry.scaleOf(size),
            mc.window.guiScaledWidth * 0.9f / 160f,
            mc.window.guiScaledHeight * 0.5f / 70f,
        ).coerceAtLeast(0.01f)
        val lineHeight = TargetPaint.lineHeight(scale)
        val padding = 6f * scale
        val faceSize = lineHeight * 2.2f
        val health = HealthResolver.healthOf(target, healthSource.get())
        val max = HealthResolver.maxHealthOf(target)
        val numberText = health?.let { "${"%.1f".format(it)} / ${"%.0f".format(max)}" }.orEmpty()
        val barHeight = 5f * scale

        val nameWidth = TargetPaint.width(target.name.string, scale)
        val numberWidth = TargetPaint.width(numberText, scale)
        val textWidth = maxOf(nameWidth, numberWidth, 70f * scale)
        val columnHeight = lineHeight * 1.15f + barHeight + padding * 0.9f +
            if (showNumbers) lineHeight * 0.95f else 0f
        val faceOffset = if (showFace) faceSize + padding else 0f
        val width = padding * 2f + faceOffset + textWidth
        val height = maxOf(faceSize, columnHeight) + padding * 2f
        if (width <= 0f || height <= 0f) return

        val left = screen.x - width / 2f
        val top = TargetOverlayGeometry.centeredTop(screen.y, height)
        drawPlate(graphics, left, top, width, height, scale)

        if (showFace) {
            TargetPaint.face(graphics, target, left + padding, top + (height - faceSize) / 2f, faceSize, 255)
        }
        val columnLeft = left + padding + faceOffset
        val columnRight = columnLeft + textWidth
        TargetPaint.text(graphics, target.name.string, columnLeft, top + padding,
            Color4b(0xFFFFFFFF.toInt()), scale)

        val barTop = top + padding + lineHeight * 1.15f + padding * 0.35f
        val fraction = if (health != null && max > 0f) (health / max).coerceIn(0f, 1f) else 0f
        graphics.drawRoundedRect(columnLeft, barTop, columnRight, barTop + barHeight, barHeight / 2f,
            Color4b(0x66000000))
        if (fraction > 0f) {
            graphics.drawRoundedRect(columnLeft, barTop, columnLeft + (columnRight - columnLeft) * fraction,
                barTop + barHeight, barHeight / 2f, healthColor(fraction))
        }

        if (showNumbers && numberText.isNotEmpty()) {
            TargetPaint.text(graphics, numberText, columnLeft, barTop + barHeight + padding * 0.25f,
                Color4b(0xE6D6DAE2.toInt()), scale * 0.86f)
        }
    }

    /** The glass behind the plate, or a plain fill on the frame the backdrop is not ready yet. */
    private fun drawPlate(
        graphics: GuiGraphicsExtractor,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        scale: Float,
    ) {
        if (GlassBackdrop.isReady) {
            graphics.guiRenderState.addGuiElement(
                GlassGuiElementRenderState(
                    left, top, left + width, top + height, 6f * scale,
                    0xE61A1F29.toInt(), 0.55f, 0.65f,
                    graphics.copyPosePooled(), graphics.scissorStack.peek(),
                    graphics.getBounds(left, top, left + width, top + height),
                ),
            )
        } else {
            graphics.drawRoundedRect(left, top, left + width, top + height, 6f * scale,
                Color4b(0xE61A1F29.toInt()))
        }
    }

    private fun healthColor(fraction: Float): Color4b = when {
        fraction > 0.6f -> Color4b(0xFF32D74B.toInt())
        fraction > 0.3f -> Color4b(0xFFFF9F0A.toInt())
        else -> Color4b(0xFFFF375F.toInt())
    }

    private const val HOLD_MILLIS = 2500L

    /** Unused tracker kept for add-on compatibility with the HUD's earlier API. */
    @Suppress("unused")
    private val tracker = TargetTracker()
}
