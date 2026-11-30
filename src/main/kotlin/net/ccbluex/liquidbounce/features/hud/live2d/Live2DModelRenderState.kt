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
package net.ccbluex.liquidbounce.features.hud.live2d

import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.gui.element.RecyclableGuiElementRenderState
import net.ccbluex.liquidbounce.utils.collection.Pools
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import org.joml.Matrix3x2f

/**
 * A completed Live2D frame, submitted to Minecraft as one textured quad.
 *
 * Geometry and clipping are rendered by [Live2DOffscreenRenderer] before the GUI batch is built. The GUI therefore
 * cannot reorder the desk, the model's drawables and the key highlights against one another.
 */
internal class Live2DModelRenderState(
    val instance: Moc3Instance,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val pageVBase: FloatArray,
    val pageVScale: Float,
    val pageUScale: Float,
    val opacity: Float,
    val mirror: Boolean,
    val scene: Boolean,
    val textureSetup: TextureSetup,
    val background: Live2DLayer?,
    val keyLayers: List<Live2DLayer>,
    private val pose: Matrix3x2f,
    private val scissorArea: ScreenRectangle?,
    private val bounds: ScreenRectangle?,
) : RecyclableGuiElementRenderState {

    internal val frame = Live2DOffscreenRenderer.register(this)

    override fun buildVertices(vertices: VertexConsumer) {
        if (width <= 0f || height <= 0f || opacity <= 0f) return
        val color = (opacity.coerceIn(0f, 1f) * 255f).toInt() shl 24 or 0xFFFFFF
        vertices.addVertexWith2DPose(pose, left, top).setUv(0f, textureV(top = true)).setColor(color)
        vertices.addVertexWith2DPose(pose, left, top + height).setUv(0f, textureV(top = false)).setColor(color)
        vertices.addVertexWith2DPose(pose, left + width, top + height)
            .setUv(1f, textureV(top = false)).setColor(color)
        vertices.addVertexWith2DPose(pose, left + width, top)
            .setUv(1f, textureV(top = true)).setColor(color)
    }

    override fun pipeline(): RenderPipeline = ClientRenderPipelines.GUI.TexQuadNoCull

    override fun textureSetup(): TextureSetup = frame.textureSetup

    override fun scissorArea(): ScreenRectangle? = scissorArea

    override fun bounds(): ScreenRectangle? = bounds

    override fun recycle() {
        Pools.Mat3x2f.recycle(pose)
        Live2DOffscreenRenderer.recycle(this, frame)
    }

    companion object {
        /** The offscreen target is rendered in GL's bottom-up space; the GUI quad addresses it top-down. */
        fun textureV(top: Boolean): Float = if (top) 1f else 0f

        fun isProp(id: String): Boolean =
            id.startsWith("ArtMesh") || id.startsWith("table") || id == "bg"
    }
}
