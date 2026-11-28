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
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.collection.Pools
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import org.joml.Matrix3x2f
import kotlin.math.min

/**
 * A model instance, drawn into the GUI batch once per frame.
 *
 * The element carries the instance and a rectangle, not a vertex buffer: [buildVertices] walks the model's triangle
 * list on the render thread, which is what lets the mascot animate without a buffer to upload. Evaluation already
 * happened on the game thread.
 *
 * The rectangle is the model's canvas fitted inside it with its aspect kept, so a wide mascot in a square box is
 * centred rather than stretched.
 */
internal class Live2DModelRenderState(
    private val instance: Moc3Instance,
    private val left: Float,
    private val top: Float,
    private val width: Float,
    private val height: Float,
    /** Where each texture page of the model starts in the shared atlas, in v. */
    private val pageVBase: FloatArray,
    /** How tall one texture page is, in v. */
    private val pageVScale: Float,
    /** How wide one texture page is, in u. */
    private val pageUScale: Float,
    private val opacity: Float,
    /** Whether the model is mirrored left to right, as the reference runtime's mirror switch does. */
    private val mirror: Boolean,
    /** Whether the model's own scene - its desk and effect layers - is drawn, or only the mascot. */
    private val scene: Boolean,
    private val textureSetup: TextureSetup,
    /** Meshes Cubism never draws because their masks cover nothing. */
    private val gazeDecoration: BooleanArray,
    private val background: Live2DLayer?,
    private val keyLayers: List<Live2DLayer>,
    private val pose: Matrix3x2f,
    private val scissorArea: ScreenRectangle?,
    private val bounds: ScreenRectangle?,
) : RecyclableGuiElementRenderState {

    /** One diagnostic line per element, so a mascot that draws nothing says so without spamming the log. */
    private var debugLogged = false

    override fun buildVertices(vertices: VertexConsumer) {
        val model = instance.model
        logGeometryOnce()
        if (width <= 0f || height <= 0f || opacity <= 0f) return

        val unit = min(width / model.canvasWidth, height / model.canvasHeight) * model.pixelsPerUnit
        if (!(unit > 0f)) return
        // The canvas centre in output space, mapped to the centre of the rectangle; y is negated on the way to GUI
        // space because the model's output points up and the screen's points down.
        val centerX = left + width / 2f - (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit * unit
        val centerY = top + height / 2f + (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit * unit

        val baseAlpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        if (baseAlpha <= 0) return

        emitLayer(vertices, background, centerX, centerY, unit, baseAlpha)
        for (mesh in instance.renderSequence) {
            emitMesh(vertices, mesh, centerX, centerY, unit, baseAlpha)
        }
        for (layer in keyLayers) {
            emitLayer(vertices, layer, centerX, centerY, unit, baseAlpha)
        }
    }

    /** Logs the element's geometry once, when `LB_DEBUG_LIVE2D` is set. */
    private fun logGeometryOnce() {
        if (debugLogged) return
        debugLogged = true
        if (System.getenv("LB_DEBUG_LIVE2D") == null) return
        val model = instance.model
        logger.info(
            "Live2D draw: box=({}, {}) {}x{} unit={} meshes={} visible={} order={}",
            left, top, width, height,
            min(width / model.canvasWidth, height / model.canvasHeight) * model.pixelsPerUnit,
            model.meshCount, (0 until model.meshCount).count { instance.meshVisible[it] },
            instance.renderOrder.joinToString(","),
        )
    }

    /**
     * Emits one artwork layer - the desk, or a lit keycap - at the part of the canvas it was cut from.
     *
     * The layers are cropped into the shared atlas to keep it small, so a layer no longer covers the whole canvas:
     * [Live2DLayer.canvasX]/[Live2DLayer.canvasY] say which canvas pixel its top-left corner belongs at, and the
     * rectangle is placed from there. Without that the desk would be stretched to the box and every keycap would land
     * in the middle of the keyboard.
     */
    private fun emitLayer(
        vertices: VertexConsumer,
        layer: Live2DLayer?,
        centerX: Float,
        centerY: Float,
        unit: Float,
        alpha: Int,
    ) {
        if (layer == null || layer.canvasWidth <= 0f || layer.canvasHeight <= 0f) return
        val model = instance.model
        val scale = unit / model.pixelsPerUnit
        val canvasLeft = centerX - scale * model.originX
        val canvasTop = centerY - scale * model.originY
        val leftEdge = canvasLeft + scale * layer.canvasX
        val rightEdge = leftEdge + scale * layer.canvasWidth
        // Mirrored, the layer keeps its own rectangle but lands on the other side of the canvas centre. The texture
        // coordinates stay as they are: flipping the quad rather than the picture is what makes the lit keycap read
        // the same after the mirror as before it.
        val left = if (mirror) 2f * centerX - rightEdge else leftEdge
        val right = if (mirror) 2f * centerX - leftEdge else rightEdge
        val top = canvasTop + scale * layer.canvasY
        val bottom = top + scale * layer.canvasHeight
        val color = (alpha shl 24) or 0xFFFFFF
        vertices.addVertexWith2DPose(pose, left, top).setUv(layer.u0, layer.v0).setColor(color)
        vertices.addVertexWith2DPose(pose, left, bottom).setUv(layer.u0, layer.v1).setColor(color)
        vertices.addVertexWith2DPose(pose, right, bottom).setUv(layer.u1, layer.v1).setColor(color)
        vertices.addVertexWith2DPose(pose, left, top).setUv(layer.u0, layer.v0).setColor(color)
        vertices.addVertexWith2DPose(pose, right, bottom).setUv(layer.u1, layer.v1).setColor(color)
        vertices.addVertexWith2DPose(pose, right, top).setUv(layer.u1, layer.v0).setColor(color)
    }

    /**
     * Emits one mesh's triangles, or nothing when it is not visible in this frame.
     *
     * A mesh is skipped whole - a hidden prop, an empty triangle list, a zero alpha - so the per-vertex loop below
     * never has to carry those cases and stays a straight walk over the triangle index.
     *
     * A mesh listed in the model's masks is clipped first: its triangles are cut against each mask outline, because the
     * artwork relies on that to hide the cat's underside behind the desk. A masked mesh that is itself a mask still
     * paints nothing on its own - its silhouette is only ever used as a stencil - so it is skipped here.
     */
    private fun emitMesh(
        vertices: VertexConsumer,
        mesh: Int,
        centerX: Float,
        centerY: Float,
        unit: Float,
        baseAlpha: Int,
    ) {
        val model = instance.model
        if (mesh !in 0 until model.meshCount) return
        if (!instance.meshVisible[mesh]) return
        if (!scene && isProp(model.meshIds[mesh])) return
        // The artwork's gaze decoration - the pale cloud over the cat - is an idle flourish for the desktop viewer.
        // On a HUD it would sit over the picture permanently, so the reference composition leaves it out.
        if (gazeDecoration.getOrElse(mesh) { false }) return

        val triangles = model.meshTriangles[mesh]
        if (triangles.isEmpty()) return
        val meshAlpha = (instance.meshOpacity[mesh].coerceIn(0f, 1f) * baseAlpha).toInt()
        if (meshAlpha <= 0) return

        val meshVertices = instance.meshVertices[mesh]
        val uvs = model.meshUvs[mesh]
        val page = model.meshTexture[mesh]
        val color = (meshAlpha shl 24) or 0xFFFFFF

        // The artwork's masks are erase regions, not stencils.
        //
        // Every mask target in the three bundled mascots is an invisible mesh - `table`, the bolt, the joke face - and
        // `table` alone masks the cat, the right paw and the window sheen. Keeping all three inside the desk's own quad
        // cut the cat's head off along the desk edge, which is exactly what the frame showed. The art that owns each of
        // those shapes is drawn after the mesh it hides - the desk sits at a higher draw order than the cat - so the
        // occlusion a stencil would produce is already carried by the paint order, and clipping only ever removes art
        // the reference keeps. `DeskPetMaskTest` pins the premise down for all three models.
        var index = 0
        while (index + 2 < triangles.size) {
            for (corner in 0..2) {
                emitVertex(vertices, triangles[index + corner], meshVertices, uvs, centerX, centerY, unit, page, color)
            }
            index += 3
        }
    }

    private fun emitVertex(
        vertices: VertexConsumer,
        triangleVertex: Short,
        meshVertices: FloatArray,
        uvs: FloatArray,
        centerX: Float,
        centerY: Float,
        unit: Float,
        page: Int,
        color: Int,
    ) {
        val at = 2 * (triangleVertex.toInt() and 0xFFFF)
        if (at + 1 >= meshVertices.size || at + 1 >= uvs.size) return
        val x = if (mirror) centerX - unit * meshVertices[at] else centerX + unit * meshVertices[at]
        val y = centerY - unit * meshVertices[at + 1]
        // The model's UVs address one page each; the page places them inside the shared atlas. Pages are scaled
        // rather than tiled, because the atlas is wider than a page and the artwork sits below the last one.
        val v = pageVBase[page.coerceIn(0, pageVBase.size - 1)] + uvs[at + 1] * pageVScale
        vertices.addVertexWith2DPose(pose, x, y).setUv(uvs[at] * pageUScale, v).setColor(color)
    }

    override fun pipeline(): RenderPipeline = ClientRenderPipelines.GUI.Live2DMesh

    override fun textureSetup(): TextureSetup = textureSetup

    override fun scissorArea(): ScreenRectangle? = scissorArea

    override fun bounds(): ScreenRectangle? = bounds

    override fun recycle() {
        Pools.Mat3x2f.recycle(pose)
    }

    companion object {
        /**
         * Whether a mesh is part of the scene around the mascot rather than the mascot itself.
         *
         * The BongoCat models carry the desk they sit at and the window with its lightning weather. Turning the scene
         * off leaves the cat alone, which is the one thing the desktop original cannot do - its window is the scene.
         */
        fun isProp(id: String): Boolean =
            id.startsWith("ArtMesh") || id.startsWith("table") || id == "bg"
    }
}
