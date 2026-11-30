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

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.ClientUniformDefine
import net.ccbluex.liquidbounce.render.buffers.CachedUniform
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.setPipeline
import net.ccbluex.liquidbounce.render.engine.LazyRenderTargetHolder
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.render.putVec4
import org.joml.Vector4f

/**
 * The full-screen pass behind [ModuleCameraFilter].
 *
 * A filter that reads and writes the same attachment would be undefined, so the frame is copied once into a target of
 * its own and the filter samples that copy while writing the visible frame. The copy is the only per-frame cost and it
 * is a plain blit.
 */
object CameraFilterRenderer {

    private const val LABEL = "LiquidBounce Camera Filter"

    /** The scene, captured once so the filter can read what it is about to replace. */
    private val capture = LazyRenderTargetHolder("$LABEL Capture", useDepth = false)

    private val linearSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)

    private data class FilterUniform(
        val tint: Vector4f,
        val params: Vector4f,
    )

    private val uniform = CachedUniform<FilterUniform>(ClientUniformDefine.CAMERA_FILTER) { value ->
        putVec4(value.tint)
        putVec4(value.params)
    }

    /** Scratch vectors, so a per-frame update allocates nothing. */
    private val tintVector = Vector4f()
    private val paramsVector = Vector4f()

    /**
     * Applies the filter to [target].
     *
     * @param color the tint.
     * @param saturation `1` keeps the scene's colour, below drains it, above pushes it.
     * @param contrast `1` keeps the scene's range, applied around mid grey.
     * @param strength how far the scene is pulled towards the tint; `0` is a no-op.
     */
    @JvmStatic
    fun apply(target: RenderTarget, color: Color4b, saturation: Float, contrast: Float, strength: Float) {
        if (strength <= 0.001f) return
        val colorView = target.colorTextureView ?: return

        val width = target.width
        val height = target.height
        if (width <= 0 || height <= 0) return

        val captured = capture.initAndGet(width, height)
        val capturedView = captured.colorTextureView ?: return

        // Copy the finished frame aside. A blit does not touch the depth buffer, which the remaining passes still need.
        captured.createRenderPass({ "$LABEL copy" }, useDepthAttachment = false).use { pass ->
            pass.setPipeline(ClientRenderPipelines.SceneCopy)
            pass.setUniform("InSampler", colorView, linearSampler)
            pass.draw(3, 1, 0, 0)
        }

        tintVector.set(color.r / 255f, color.g / 255f, color.b / 255f, strength.coerceIn(0f, 1f))
        paramsVector.set(saturation, contrast, 0f, 0f)
        val slice = uniform.get(FilterUniform(tintVector, paramsVector))

        target.createRenderPass({ LABEL }, useDepthAttachment = false).use { pass ->
            pass.setPipeline(ClientRenderPipelines.CameraFilter)
            pass.setUniform("texture0", capturedView, linearSampler)
            ClientUniformDefine.CAMERA_FILTER.setTo(pass, slice)
            pass.draw(3, 1, 0, 0)
        }
    }

    @JvmStatic
    fun reset() {
        capture.close()
    }
}
