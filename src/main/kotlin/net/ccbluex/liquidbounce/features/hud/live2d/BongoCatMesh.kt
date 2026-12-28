/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.hud.live2d

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/** Immutable geometry and texture layout. The browser receives these once per model. */
internal class BongoCatMesh(private val pet: Live2DModel, keys: Map<String, Live2DLayer>) {
    val id = ids.incrementAndGet()
    private val model = pet.model
    private val layerIndices = keys.keys.withIndex().associate { (index, name) -> name to index }
    val description = Description(
        model.canvasWidth, model.canvasHeight, model.originX, model.originY, model.pixelsPerUnit,
        pet.background, keys.values.toList(),
        List(model.meshCount) { index ->
            val uv = model.meshUvs[index].copyOf()
            val page = model.meshTexture[index].coerceIn(pet.pageVBase.indices)
            for (coordinate in uv.indices step 2) {
                uv[coordinate] *= pet.pageUScale
                uv[coordinate + 1] = pet.pageVBase[page] + uv[coordinate + 1] * pet.pageVScale
            }
            Drawable(
                uv, model.meshTriangles[index].map { it.toInt() and 0xffff }.toIntArray(),
                model.meshMasks[index], model.meshInvertedMask[index],
                Live2DModelRenderState.isProp(model.meshIds[index]),
            )
        },
    )

    fun frame(revision: Int, animator: DeskPetAnimator, opacity: Float, mirror: Boolean, scene: Boolean): ByteArray {
        val instance = animator.instance
        val frame = ByteBuffer.allocate(Int.SIZE_BYTES * (HEADER_WORDS + model.meshCount * 2 +
            instance.meshVertices.sumOf { it.size })).order(ByteOrder.LITTLE_ENDIAN)
        frame.putInt(revision).putInt(id)
        frame.putInt((if (mirror) 1 else 0) or (if (scene) 2 else 0))
        frame.putFloat(opacity)
        for (side in Live2DModel.Side.entries) {
            val key = animator.activeKey(side)?.let { pet.keyLayerName(side, it) }
            frame.putInt(key?.let(layerIndices::get) ?: -1)
        }
        for (index in instance.renderSequence) frame.putInt(index)
        for (index in instance.meshOpacity.indices) {
            frame.putFloat(if (instance.meshVisible[index]) instance.meshOpacity[index] else 0f)
        }
        for (mesh in instance.meshVertices) for (coordinate in mesh) frame.putFloat(coordinate)
        return frame.array()
    }

    data class Description(
        val width: Float,
        val height: Float,
        val originX: Float,
        val originY: Float,
        val pixelsPerUnit: Float,
        val background: Live2DLayer?,
        val keys: List<Live2DLayer>,
        val meshes: List<Drawable>,
    )

    data class Drawable(
        val uv: FloatArray,
        val triangles: IntArray,
        val masks: IntArray,
        val inverted: Boolean,
        val prop: Boolean,
    )

    companion object {
        private const val HEADER_WORDS = 6
        private val ids = AtomicInteger()
    }
}
