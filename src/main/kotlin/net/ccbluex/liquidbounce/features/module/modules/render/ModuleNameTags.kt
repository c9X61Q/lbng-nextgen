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

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.target.HealthResolver
import net.ccbluex.liquidbounce.features.hud.target.HealthSource
import net.ccbluex.liquidbounce.features.hud.target.NameTagLayout
import net.ccbluex.liquidbounce.features.hud.target.TargetOverlayGeometry
import net.ccbluex.liquidbounce.features.hud.target.TargetPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.gui.element.GlassGuiElementRenderState
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.render.WorldToScreen.calculateScreenPos
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack

/**
 * Name tags, drawn by the client.
 *
 * A plate over the target's head with their face, their name, their equipment and their health - the same information
 * vanilla spreads over a skin, a health bar and a row of item icons, in one place and in one material.
 *
 * The tag is a screen overlay projected from the head's world position. Its 2:1 layout is scaled as one unit to fit
 * the current GUI resolution, keeping the face and the three information rows in proportion.
 */
object ModuleNameTags : ClientModule(
    "Nametags", ModuleCategories.RENDER, state = false, aliases = listOf("NameTags"),
) {

    /**
     * Scale of the whole plate. The default is small on purpose: the tag is a detail over the head, not a panel.
     *
     * Configurations written before the range was narrowed hold a value from the old 0.6 - 1.6 range, which means
     * nothing here; those fall back to the default instead of being clamped, because clamping would turn an old
     * config into the largest plate the slider can express.
     */
    internal val size by float("Size", 0.20f, 0.01f..0.60f, "x").onChange {
        if (it in 0.01f..0.60f) it else 0.20f
    }

    internal val healthSource = enumChoice("HealthSource", HealthSource.AUTO)
    internal val showHealth by boolean("Health", true)
    internal val showFace by boolean("Face", true)

    /** Range at which a tag is drawn; beyond it the plate would be a dot, so it is not drawn at all. */
    internal val range by float("Range", 48f, 8f..128f, "m")

    /** Equipment is its own group because the durability switch only makes sense inside it. */
    val equipment: Equipment = tree(Equipment())

    class Equipment : ToggleableValueGroup(ModuleNameTags, "Equipment", true) {
        /** The green percentage under each armor icon. */
        val durability by boolean("Durability", false)
    }

    @Suppress("unused")
    private val overlayHandler = handler<OverlayRenderEvent> { event ->
        val graphics = event.context
        val partial = event.tickDelta

        mc.level?.entitiesForRendering()?.forEach { entity ->
            if (entity !is LivingEntity || entity === mc.player || !entity.isAlive) return@forEach
            if (mc.player?.distanceTo(entity) ?: Float.MAX_VALUE > range) return@forEach
            drawTag(graphics, entity, partial)
        }
    }

    private fun drawTag(
        graphics: GuiGraphicsExtractor,
        entity: LivingEntity,
        partial: Float,
    ) {
        // The camera matrices are installed once per frame by the game-renderer hook, so a projection here is just a
        // call: no matrix is carried between passes.
        val head = entity.interpolateCurrentPosition(partial).add(0.0, entity.bbHeight + 0.12, 0.0)
        val screen = calculateScreenPos(head) ?: return

        val distance = (mc.player?.distanceTo(entity) ?: 0f).coerceAtMost(range)
        val requestedScale = TargetOverlayGeometry.scaleOf(size) * (0.72f + 0.28f * (1f - distance / range))
        val layout = TargetOverlayGeometry.nameTag(
            requestedScale, mc.window.guiScaledWidth.toFloat(), mc.window.guiScaledHeight.toFloat(),
        )
        val scale = layout.scale
        val plateWidth = layout.width
        val plateHeight = layout.height

        val health = if (showHealth) HealthResolver.healthOf(entity, healthSource.get()) else null
        val max = HealthResolver.maxHealthOf(entity)
        val worn = if (equipment.enabled) TargetPaint.armorOf(entity) else emptyList()
        val showDurability = equipment.enabled && equipment.durability

        val left = screen.x - plateWidth / 2f
        // Anchor the plate just above the head, but never let it leave the screen: a target that fills the view (or a
        // tall mob at close range) would otherwise push the tag off the top edge where it cannot be read.
        val maxTop = (mc.window.guiScaledHeight - plateHeight - 2f).coerceAtLeast(2f)
        val top = (screen.y - plateHeight).coerceIn(2f, maxTop)
        if (plateWidth <= 0f || plateHeight <= 0f) return

        // The plate is the same glass as every other pane; if the backdrop is not ready the call would draw nothing,
        // so a plain translucent fill stands in for the first frame.
        if (GlassBackdrop.isReady) {
            graphics.guiRenderState.addGuiElement(
                GlassGuiElementRenderState(
                    left, top, left + plateWidth, top + plateHeight, 5f * scale,
                    0xE01A1F29.toInt(), 0.55f, 0.65f,
                    graphics.copyPosePooled(), graphics.scissorStack.peek(),
                    graphics.getBounds(left, top, left + plateWidth, top + plateHeight),
                ),
            )
        } else {
            graphics.drawRoundedRect(left, top, left + plateWidth, top + plateHeight, 5f * scale,
                Color4b(0xE01A1F29.toInt()))
        }

        if (showFace) {
            TargetPaint.face(graphics, entity, left + layout.faceX, top + layout.faceY, layout.faceSize, 255)
        }

        drawNameAndHealth(graphics, entity, left, top, layout, health, max)
        drawArmor(graphics, worn, left, top, layout, showDurability)
    }

    private fun drawNameAndHealth(
        graphics: GuiGraphicsExtractor,
        entity: LivingEntity,
        left: Float,
        top: Float,
        layout: NameTagLayout,
        health: Float?,
        max: Float,
    ) {
        val scale = layout.scale
        val contentLeft = left + layout.contentX
        val name = entity.name.string
        val nameScale = scale * minOf(1f, layout.contentWidth / TargetPaint.width(name, scale).coerceAtLeast(0.01f))
        TargetPaint.text(graphics, name, contentLeft, top + 4f * scale,
            Color4b(0xFFFFFFFF.toInt()), nameScale)

        if (health == null || max <= 0f) return
        val healthText = "${"%.1f".format(health)} / ${"%.0f".format(max)}"
        TargetPaint.text(graphics, healthText, contentLeft, top + 23f * scale,
            Color4b(0xFFE2E6ED.toInt()), scale * 0.62f)
        val barTop = top + 33f * scale
        val barHeight = 3f * scale
        val fraction = (health / max).coerceIn(0f, 1f)
        graphics.drawRoundedRect(contentLeft, barTop, contentLeft + layout.contentWidth, barTop + barHeight,
            barHeight / 2f, Color4b(0x66000000))
        if (fraction > 0f) {
            graphics.drawRoundedRect(contentLeft, barTop,
                contentLeft + layout.contentWidth * fraction, barTop + barHeight,
                barHeight / 2f, healthColor(fraction))
        }
    }

    private fun drawArmor(
        graphics: GuiGraphicsExtractor,
        worn: List<ItemStack>,
        left: Float,
        top: Float,
        layout: NameTagLayout,
        showDurability: Boolean,
    ) {
        if (worn.isEmpty()) return
        val scale = layout.scale
        val contentLeft = left + layout.contentX
        val slotWidth = layout.contentWidth / worn.size
        val iconSize = (if (showDurability) 10f else 14f) * scale
        worn.forEachIndexed { index, stack ->
            val x = contentLeft + index * slotWidth + (slotWidth - iconSize) / 2f
            val y = top + 42f * scale
            TargetPaint.item(graphics, stack, x, y, iconSize)
            if (showDurability) {
                TargetPaint.durabilityOf(stack)?.let { fraction ->
                    val label = "${(fraction * 100).toInt()}%"
                    val textScale = scale * 0.42f
                    val labelWidth = TargetPaint.width(label, textScale)
                    TargetPaint.text(graphics, label, x + (iconSize - labelWidth) / 2f,
                        y + iconSize + scale, Color4b(0xFF32D74B.toInt()), textScale)
                }
            }
        }
    }

    private fun healthColor(fraction: Float): Color4b = when {
        fraction > 0.6f -> Color4b(0xFF32D74B.toInt())
        fraction > 0.3f -> Color4b(0xFFFF9F0A.toInt())
        else -> Color4b(0xFFFF375F.toInt())
    }

    /**
     * Called from [net.ccbluex.liquidbounce.injection.mixins.minecraft.render.entity.MixinEntityRenderer] to decide
     * whether the vanilla nametag above an entity should still be submitted. While this module runs, this tag is the
     * nametag: every entity is covered, so the vanilla one is always suppressed.
     */
    fun shouldRenderVanillaNametag(): Boolean = !running

}
