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

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.textures.FilterMode
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.ClientTesselator
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.mesh.MeshDraw
import net.ccbluex.liquidbounce.render.mesh.MeshDraw.DefaultUploader.bindAndDraw
import net.ccbluex.liquidbounce.render.mesh.MeshDraw.DefaultUploader.toMeshDraw
import net.ccbluex.liquidbounce.render.setPipeline
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.render.TextureSetup
import org.joml.Vector4f
import kotlin.math.ceil
import kotlin.math.min

/**
 * Cubism composition rendered outside Minecraft's GUI element batch.
 *
 * Each distinct clipping group is drawn into four coverage channels. Channels are combined with `min`, which gives the
 * intersection of separate masks; several mask meshes in one channel are combined with `max`, which gives their union.
 * The finished colour target is the only texture the GUI sees.
 */
internal object Live2DOffscreenRenderer {

    private val logger = clientLogger("Live2DRenderer")
    private val linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
    private val nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
    private val pending = ArrayList<Live2DModelRenderState>()
    private val available = ArrayList<Frame>()
    private val allocators = ObjectArrayList<ByteBufferBuilder>()
    private var lastFailure = false

    fun register(state: Live2DModelRenderState): Frame {
        val scale = mc.window.guiScale.toFloat().coerceAtLeast(1f) * SUPERSAMPLE
        val width = ceil(state.width * scale).toInt().coerceIn(2, MAX_TARGET_SIZE)
        val height = ceil(state.height * scale).toInt().coerceIn(2, MAX_TARGET_SIZE)
        val frame = available.removeLastOrNull() ?: Frame(width, height)
        frame.resize(width, height)
        pending += state
        return frame
    }

    fun recycle(state: Live2DModelRenderState, frame: Frame) {
        pending -= state
        if (frame !in available) available += frame
    }

    /** Called by the GUI renderer after state extraction and before any GUI vertex buffer is built. */
    @JvmStatic
    fun onGuiDraw() {
        if (pending.isEmpty()) return
        val frames = pending.toList()
        pending.clear()
        for (state in frames) {
            runCatching { render(state) }
                .onSuccess { lastFailure = false }
                .onFailure {
                    if (!lastFailure) logger.error("Could not render the Live2D frame", it)
                    lastFailure = true
                }
        }
        ClientTesselator.recycleAll(allocators)
        allocators.clear()
    }

    fun close() {
        pending.clear()
        available.forEach(Frame::close)
        available.clear()
    }

    private fun render(state: Live2DModelRenderState) {
        val frame = state.frame
        gpuDevice.createCommandEncoder().clearColorTexture(frame.colour.colorTexture!!, Vector4f(0f))
        val projection = Projection(state, frame.colour.width, frame.colour.height)

        drawLayer(state, frame, projection, state.background)
        var segment: Segment? = null
        for (mesh in state.instance.renderSequence) {
            val model = state.instance.model
            if (!isPainted(state, mesh)) continue
            val masks = model.meshMasks[mesh].takeIf { it.isNotEmpty() }
            val inverted = model.meshInvertedMask[mesh]
            if (masks != null) {
                require(masks.size <= MASK_CHANNELS) {
                    "${model.meshIds[mesh]} uses ${masks.size} clipping masks; one pass supports $MASK_CHANNELS"
                }
            }
            val current = segment
            if (current == null || current.inverted != inverted || !current.masks.contentEquals(masks)) {
                flushSegment(state, frame, projection, segment)
                segment = Segment(masks, inverted, Geometry(state, projection))
            }
            segment!!.geometry.mesh(mesh)
        }
        flushSegment(state, frame, projection, segment)
        for (layer in state.keyLayers) drawLayer(state, frame, projection, layer)
    }

    private fun isPainted(state: Live2DModelRenderState, mesh: Int): Boolean {
        val model = state.instance.model
        if (mesh !in 0 until model.meshCount || !state.instance.meshVisible[mesh]) return false
        if (!state.scene && Live2DModelRenderState.isProp(model.meshIds[mesh])) return false
        return state.instance.meshOpacity[mesh] > 0f && model.meshTriangles[mesh].isNotEmpty()
    }

    private fun flushSegment(
        state: Live2DModelRenderState,
        frame: Frame,
        projection: Projection,
        segment: Segment?,
    ) {
        if (segment == null) return
        val draw = segment.geometry.build(ClientRenderPipelines.Live2D.Mesh) ?: return
        val masks = segment.masks
        if (masks != null) drawMask(state, frame, projection, masks)
        frame.colour.createRenderPass({ "Live2D colour" }, useDepthAttachment = false).use { pass ->
            val pipeline = when {
                masks == null -> ClientRenderPipelines.Live2D.Mesh
                segment.inverted -> ClientRenderPipelines.Live2D.MaskedInverted
                else -> ClientRenderPipelines.Live2D.Masked
            }
            pass.setPipeline(pipeline)
            pass.setUniform("Sampler0", state.textureSetup.texure0(), state.textureSetup.sampler0())
            if (masks != null) pass.setUniform("Sampler1", frame.mask.colorTextureView, nearest)
            pass.bindAndDraw(draw)
        }
    }

    private fun drawMask(
        state: Live2DModelRenderState,
        frame: Frame,
        projection: Projection,
        masks: IntArray,
    ) {
        val clear = FloatArray(4) { if (it < masks.size) 0f else 1f }
        val draws = masks.indices.mapNotNull { channel ->
            val mesh = masks[channel]
            val geometry = Geometry(state, projection)
            geometry.mesh(mesh, maskSource = true)
            val pipeline = ClientRenderPipelines.Live2D.Masks[channel]
            geometry.build(pipeline)?.let { pipeline to it }
        }
        gpuDevice.createCommandEncoder().clearColorTexture(
            frame.mask.colorTexture!!,
            Vector4f(clear[0], clear[1], clear[2], clear[3]),
        )
        frame.mask.createRenderPass(
            { "Live2D clipping masks" },
            useDepthAttachment = false,
        ).use { pass ->
            for ((pipeline, draw) in draws) {
                pass.setPipeline(pipeline)
                pass.setUniform("Sampler0", state.textureSetup.texure0(), state.textureSetup.sampler0())
                pass.bindAndDraw(draw)
            }
        }
    }

    private fun drawLayer(
        state: Live2DModelRenderState,
        frame: Frame,
        projection: Projection,
        layer: Live2DLayer?,
    ) {
        if (layer == null || layer.canvasWidth <= 0f || layer.canvasHeight <= 0f) return
        val geometry = Geometry(state, projection)
        geometry.layer(layer)
        val draw = geometry.build(ClientRenderPipelines.Live2D.Mesh) ?: return
        frame.colour.createRenderPass({ "Live2D artwork" }, useDepthAttachment = false).use { pass ->
            pass.setPipeline(ClientRenderPipelines.Live2D.Mesh)
            pass.setUniform("Sampler0", state.textureSetup.texure0(), state.textureSetup.sampler0())
            pass.bindAndDraw(draw)
        }
    }

    private class Segment(val masks: IntArray?, val inverted: Boolean, val geometry: Geometry)

    private class Projection(state: Live2DModelRenderState, val width: Int, val height: Int) {
        private val model = state.instance.model
        // One scale for both axes: the mascots are drawn, not fitted, and a per-axis scale would flatten the cat and
        // swing the desk's diagonal out of shape. The target is built at the canvas's own aspect, so it fills exactly.
        private val unit = min(width / model.canvasWidth, height / model.canvasHeight) * model.pixelsPerUnit
        private val centreX = width / 2f - (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit * unit
        private val centreY = height / 2f + (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit * unit
        private val mirror = state.mirror

        fun x(modelX: Float): Float {
            val x = if (mirror) centreX - unit * modelX else centreX + unit * modelX
            return x / width * 2f - 1f
        }

        fun y(modelY: Float): Float = 1f - (centreY - unit * modelY) / height * 2f

        fun layer(layer: Live2DLayer, corner: Int): FloatArray {
            val scale = unit / model.pixelsPerUnit
            val canvasLeft = centreX - scale * model.originX
            val canvasTop = centreY - scale * model.originY
            val left = canvasLeft + scale * layer.canvasX
            val right = left + scale * layer.canvasWidth
            val leftEdge = if (mirror) 2f * centreX - right else left
            val rightEdge = if (mirror) 2f * centreX - left else right
            val top = canvasTop + scale * layer.canvasY
            val bottom = top + scale * layer.canvasHeight
            val x = if (corner == 0 || corner == 1) leftEdge else rightEdge
            val y = if (corner == 0 || corner == 3) top else bottom
            return floatArrayOf(x / width * 2f - 1f, 1f - y / height * 2f)
        }
    }

    /** Streams one consecutive set of meshes into the shared dynamic vertex buffers. */
    private class Geometry(state: Live2DModelRenderState, private val projection: Projection) {
        private val instance = state.instance
        private val pageVBase = state.pageVBase
        private val pageVScale = state.pageVScale
        private val pageUScale = state.pageUScale
        private var builder: BufferBuilder? = null

        fun mesh(mesh: Int, maskSource: Boolean = false) {
            val model = instance.model
            if (mesh !in 0 until model.meshCount) return
            if (!maskSource && !instance.meshVisible[mesh]) return
            // Clipping sources are often invisible drawables. Their paint visibility and opacity do not erase the
            // coverage they contribute to the mask; only the texture's alpha shapes it.
            val alpha = if (maskSource) 1f else instance.meshOpacity[mesh].coerceIn(0f, 1f)
            val triangles = model.meshTriangles[mesh]
            val vertices = instance.meshVertices[mesh]
            val uvs = model.meshUvs[mesh]
            val page = model.meshTexture[mesh].coerceIn(0, pageVBase.size - 1)
            val output = builder(ClientRenderPipelines.Live2D.Mesh)
            var index = 0
            while (index + 2 < triangles.size) {
                for (corner in 0..2) {
                    val at = 2 * (triangles[index + corner].toInt() and 0xFFFF)
                    output.addVertex(projection.x(vertices[at]), projection.y(vertices[at + 1]), 0f)
                        .setUv(uvs[at] * pageUScale, pageVBase[page] + uvs[at + 1] * pageVScale)
                        .setColor(1f, 1f, 1f, alpha)
                }
                index += 3
            }
        }

        fun layer(layer: Live2DLayer) {
            val output = builder(ClientRenderPipelines.Live2D.Mesh)
            val uv = floatArrayOf(layer.u0, layer.v0, layer.u0, layer.v1, layer.u1, layer.v1, layer.u1, layer.v0)
            for (corner in LIVE2D_LAYER_CORNERS) {
                val position = projection.layer(layer, corner)
                output.addVertex(position[0], position[1], 0f)
                    .setUv(uv[2 * corner], uv[2 * corner + 1])
                    .setColor(1f, 1f, 1f, 1f)
            }
        }

        fun build(pipeline: RenderPipeline): MeshDraw? {
            val draw = builder?.build()?.use { it.toMeshDraw(pipeline) }
            builder = null
            return draw
        }

        private fun builder(pipeline: RenderPipeline): BufferBuilder =
            builder ?: ClientTesselator.begin(pipeline, allocators).also { builder = it }
    }

    internal class Frame(width: Int, height: Int) {
        var colour = TextureTarget("LiquidBounce Live2D colour", width, height, GpuFormat.RGBA8_UNORM, null)
            private set
        var mask = TextureTarget("LiquidBounce Live2D mask", width, height, GpuFormat.RGBA8_UNORM, null)
            private set
        var textureSetup = TextureSetup.singleTexture(colour.colorTextureView!!, linear)
            private set

        fun resize(width: Int, height: Int) {
            if (colour.width == width && colour.height == height) return
            colour.resize(width, height)
            mask.resize(width, height)
            textureSetup = TextureSetup.singleTexture(colour.colorTextureView!!, linear)
        }

        fun close() {
            colour.destroyBuffers()
            mask.destroyBuffers()
        }
    }

    private const val SUPERSAMPLE = 1f
    private const val MAX_TARGET_SIZE = 2048
    private const val MASK_CHANNELS = 4
}

/**
 * The two triangles of a rectangle layer's quad, as corner indices.
 *
 * The corners are `0` top-left, `1` bottom-left, `2` bottom-right and `3` top-right. Splitting the quad along the
 * `0-2` diagonal (`0,1,2` + `0,2,3`) covers it; the `0,2,3` + `0,3,1` split leaves the bottom-right corner out, which
 * is what showed up as a triangle of missing desk.
 */
internal val LIVE2D_LAYER_CORNERS = intArrayOf(0, 1, 2, 0, 2, 3)
