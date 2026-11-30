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

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.integration.screen.nativeui.ViewmodelDragScreen
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.util.Mth

/**
 * View model
 *
 * Moves the held item around in first person: where it sits, how big it is, how it is tilted, and whether it turns on
 * its own. This is the POV model only - other players see the normal animation.
 *
 * The numbers are applied on top of the vanilla pose, so a value of zero everywhere is exactly the game's own model and
 * turning the module off restores it without a reset. [Edit] replaces typing numbers with dragging: it opens a frame
 * over the item, forces the cursor to be visible - in a world screen the game would otherwise grab it - and writes the
 * offsets as the frame is dragged. Escape takes the frame away.
 */
@Suppress("MagicNumber")
object ModuleViewModel : ClientModule("ViewModel", ModuleCategories.RENDER, aliases = listOf("FirstPerson", "ItemPos")),
    EventListener {

    /** Offset from the vanilla position, in the same units the pose uses (a block is 1). */
    private val offsetXValue = float("X", 0f, -1f..1f)
    private val offsetYValue = float("Y", 0f, -1f..1f)
    private val offsetZValue = float("Z", 0f, -1f..1f)

    internal val offsetX: Float get() = offsetXValue.get()
    internal val offsetY: Float get() = offsetYValue.get()
    internal val offsetZ: Float get() = offsetZValue.get()

    /** Uniform scale of the model; `1` is the game's own size. */
    private val scaleValue = float("Scale", 1f, 0.1f..4f, "x")

    internal val scale: Float get() = scaleValue.get()

    /** Tilt, in degrees, applied after the offsets. */
    private val rotationXValue = float("RotationX", 0f, -180f..180f, "°")
    private val rotationYValue = float("RotationY", 0f, -180f..180f, "°")
    private val rotationZValue = float("RotationZ", 0f, -180f..180f, "°")

    internal val rotationX: Float get() = rotationXValue.get()
    internal val rotationY: Float get() = rotationYValue.get()
    internal val rotationZ: Float get() = rotationZValue.get()

    /** Turns the model on its own around the vertical axis, [spinSpeed] degrees per second. */
    private val spinValue = boolean("Spin", false)
    private val spinSpeedValue = float("SpinSpeed", 40f, 0f..360f, "°/s")

    internal val spin: Boolean get() = spinValue.get()
    internal val spinSpeed: Float get() = spinSpeedValue.get()

    /** Swing the model slightly as the player walks, so a still model does not look pasted on. */
    private val walkSwayValue = boolean("WalkSway", false)
    private val swayAmountValue = float("SwayAmount", 1f, 0f..5f, "x")

    /**
     * Opens the drag frame.
     *
     * It is a switch rather than a keybind because the frame is the editing session: pressing it starts the session,
     * and closing the frame turns it back off, so the module cannot be left in "editing" with nothing on screen.
     */
    private val editValue = boolean("Edit", false).onChanged { editing ->
        if (editing && running && mc.gui.screen() !is ViewmodelDragScreen) {
            mc.execute { mc.gui.setScreen(ViewmodelDragScreen()) }
        }
    }

    /** Called by the drag frame when it closes; keeps [edit] in step so the switch never lies. */
    fun onEditorClosed() {
        if (editValue.get()) {
            editValue.set(false)
        }
    }

    /**
     * The offset the drag frame writes to, in block units per GUI pixel.
     *
     * A full block is about a hundred and forty pixels at the default field of view, so a drag across half the screen
     * moves the model roughly one block - enough to reach anywhere useful without the frame being twitchy.
     */
    internal fun dragToOffset(pixels: Float): Float = pixels / 140f

    /** Current offsets, for the drag frame's readout. The delegated properties hand back values, not the values. */
    internal val offset: Triple<Float, Float, Float>
        get() = Triple(offsetX, offsetY, offsetZ)

    /** Replaces the horizontal offset.. Called by the drag frame as the pointer moves. */
    internal fun setHorizontalOffset(x: Float, y: Float) {
        this.offsetXValue.set(x.coerceIn(-1f, 1f))
        this.offsetYValue.set(y.coerceIn(-1f, 1f))
    }

    /** Replaces the depth offset. Called by the drag frame's wheel. */
    internal fun setDepthOffset(z: Float) {
        this.offsetZValue.set(z.coerceIn(-1f, 1f))
    }

    /** Uniform scale, for the readout. */
    internal val currentScale: Float
        get() = scale

    /**
     * Applies the model to a pose. Called from the first-person mixin right after the pose is pushed, before vanilla
     * positions the arm, so the offsets compose with the vanilla pose rather than replacing it.
     */
    @JvmStatic
    fun applyTo(poseStack: PoseStack, timeMillis: Long, partialTicks: Float) {
        if (!running) return

        poseStack.translate(offsetX, offsetY, offsetZ)
        if (scale != 1f) {
            poseStack.scale(scale, scale, scale)
        }

        var yaw = rotationY
        if (spinValue.get()) {
            yaw += (timeMillis % 3_600_000L) / 1000f * spinSpeedValue.get()
        }
        if (walkSwayValue.get() && mc.player != null) {
            // The walk bob is a sine of the player's own stride, so the sway matches their steps instead of drifting.
            val stride = mc.player!!.walkAnimation.position(partialTicks)
            yaw += Mth.sin((stride * Math.PI.toFloat() * 2f).toDouble()).toFloat() * swayAmountValue.get()
        }

        if (rotationX != 0f) poseStack.rotateDegrees(Axis.XP, rotationX)
        if (yaw != 0f) poseStack.rotateDegrees(Axis.YP, yaw % 360f)
        if (rotationZ != 0f) poseStack.rotateDegrees(Axis.ZP, rotationZ)
    }
}
