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
import net.ccbluex.liquidbounce.event.events.WorldPostRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc

/**
 * Camera filter
 *
 * Tints the world through one colour - the "put on coloured glasses" effect. The tint behaves as light rather than as a
 * coloured sheet: it scales the scene's own brightness, so terrain keeps its depth and the hue reads as lighting.
 *
 * The pass runs once, after the level and its post effects and before the HUD, so the interface, the crosshair
 * and every
 * notification stay neutral. Disabling the module restores the frame exactly, because strength is a mix ending at zero.
 *
 * OptiFine-style shader packs render the world into their own buffers and composite them at the end of the level pass.
 * This filter samples the main target after that composite, so it tints the shader pack's output instead of fighting
 * it: the pack still runs, and the filter sits on top of the finished image.
 */
object ModuleCameraFilter : ClientModule("CameraFilter", ModuleCategories.RENDER, aliases = listOf("ColorFilter")) {

    private val color by color("Color", Color4b(0xFF6E4AFF.toInt()))

    /** How far the scene is pulled towards [color]; `0` is off, `1` is a full tint. */
    private val strength by float("Strength", 45f, 0f..100f, "%")

    private val saturation by float("Saturation", 100f, 0f..200f, "%")

    /**
     * Contrast around mid grey. A tint compresses the range on its own, so a slight lift keeps the picture from
     * reading as washed out.
     */
    private val contrast by float("Contrast", 105f, 50f..150f, "%")

    /** Preview swatch shown in the settings card: the tint at its current strength over a neutral grey. */
    val previewColor: Color4b
        get() = color.alpha((strength / 100f * 255f).toInt().coerceIn(0, 255))

    @Suppress("unused")
    private val renderHandler = handler<WorldPostRenderEvent> {
        val amount = strength / 100f
        if (amount <= 0.001f) return@handler
        val target = mc.gameRenderer.mainRenderTarget()
        CameraFilterRenderer.apply(target, color, saturation / 100f, contrast / 100f, amount)
    }

    override fun onDisabled() {
        CameraFilterRenderer.reset()
    }
}
