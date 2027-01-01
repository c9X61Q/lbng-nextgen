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

package net.ccbluex.liquidbounce.features.module.modules.render.weaponmodel

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.io.DataInputStream

private const val HAND_MAGIC = 0x52424832 // RBH2
private const val BONE_MAGIC = 0x52424131 // RBA1
private const val HAND_MATRICES = 5
private const val MATRIX_SIZE = 16
private const val BONE_TRANSFORM_SIZE = 10

internal class BlockDeltaTracks(
    private val handClips: Map<String, Clip>,
    val boneClips: Map<String, Clip>,
    private val sheathed: Boolean,
) {
    val idle = find("idle") ?: handClips.keys.first()

    fun find(action: String): String? {
        val alternate = "sheathed_$action"
        return when {
            sheathed && alternate in handClips -> alternate
            action in handClips -> action
            else -> null
        }
    }

    fun duration(clip: String) = handClips.getValue(clip).duration

    fun sampleHands(clip: String, time: Float, loop: Boolean, output: Array<Matrix4f>) {
        handClips.getValue(clip).sample(time, loop) { data, from, to, blend ->
            for (index in output.indices) {
                val offset = index * MATRIX_SIZE
                val transform = output[index].set(data, from + offset)
                if (from != to && blend > 0f) {
                    interpolateTransform(transform, Matrix4f().set(data, to + offset), blend)
                }
            }
        }
    }

    class Clip(private val fps: Float, private val frames: Int, val stride: Int, private val values: FloatArray) {
        val duration = (frames - 1) / fps

        fun sampleBones(time: Float, loop: Boolean, output: Array<Matrix4f>): Boolean {
            if (stride != output.size * BONE_TRANSFORM_SIZE) return false
            val position = Vector3f()
            val scale = Vector3f()
            val rotation = Quaternionf()
            val target = Quaternionf()
            val vector = Vector3f()
            sample(time, loop) { data, from, to, blend ->
                for (index in output.indices) {
                    val a = from + index * BONE_TRANSFORM_SIZE
                    val b = to + index * BONE_TRANSFORM_SIZE
                    position.set(data[a], data[a + 1], data[a + 2])
                        .lerp(vector.set(data[b], data[b + 1], data[b + 2]), blend)
                    scale.set(data[a + 7], data[a + 8], data[a + 9])
                        .lerp(vector.set(data[b + 7], data[b + 8], data[b + 9]), blend)
                    rotation.set(data[a + 3], data[a + 4], data[a + 5], data[a + 6])
                    target.set(data[b + 3], data[b + 4], data[b + 5], data[b + 6])
                    if (rotation.lengthSquared() < 1e-8f) rotation.identity() else rotation.normalize()
                    if (target.lengthSquared() < 1e-8f) target.identity() else target.normalize()
                    output[index].translationRotateScale(position, rotation.slerp(target, blend), scale)
                }
            }
            return true
        }

        inline fun sample(time: Float, loop: Boolean, read: (FloatArray, Int, Int, Float) -> Unit) {
            val frame = if (loop) (time * fps) % frames else (time * fps).coerceAtMost((frames - 1).toFloat())
            val from = frame.toInt()
            val to = if (loop) (from + 1) % frames else (from + 1).coerceAtMost(frames - 1)
            read(values, from * stride, to * stride, frame - from)
        }
    }

    companion object {
        fun read(hands: ByteArray, bones: ByteArray?, sheathed: Boolean): BlockDeltaTracks {
            val handClips = DataInputStream(hands.inputStream()).use {
                require(it.readInt() == HAND_MAGIC) { "Invalid Block Delta hand tracks" }
                readClips(it, HAND_MATRICES * MATRIX_SIZE)
            }
            require(handClips.isNotEmpty()) { "Empty Block Delta hand tracks" }
            val boneClips = bones?.let(::readBones).orEmpty()
            return BlockDeltaTracks(handClips, boneClips, sheathed)
        }

        fun readBones(bytes: ByteArray): Map<String, Clip> = DataInputStream(bytes.inputStream()).use {
            require(it.readInt() == BONE_MAGIC) { "Invalid Block Delta bone tracks" }
            val boneCount = it.readInt()
            require(boneCount in 0..512) { "Invalid Block Delta bone count" }
            readClips(it, boneCount * BONE_TRANSFORM_SIZE)
        }

        private fun readClips(input: DataInputStream, stride: Int): Map<String, Clip> {
            val count = input.readInt()
            require(count in 0..2048) { "Invalid Block Delta clip count" }
            return buildMap {
                repeat(count) {
                    val name = input.readUTF()
                    val rate = input.readFloat()
                    // The exporter uses zero for single-frame pose clips.
                    val fps = rate.takeIf { it.isFinite() && it > 0f && it <= 1000f } ?: 60f
                    val frames = input.readInt()
                    require(frames in 1..24_000 && frames.toLong() * stride * Float.SIZE_BYTES <= input.available()) {
                        "Incomplete Block Delta clip $name"
                    }
                    val data = FloatArray(frames * stride) {
                        input.readFloat().also { value -> require(value.isFinite()) { "Invalid Block Delta transform" } }
                    }
                    put(name, Clip(fps, frames, stride, data))
                }
            }
        }
    }
}

internal fun interpolateTransform(from: Matrix4f, to: Matrix4f, amount: Float): Matrix4f {
    val position = from.getTranslation(Vector3f()).lerp(to.getTranslation(Vector3f()), amount)
    val scale = from.getScale(Vector3f()).lerp(to.getScale(Vector3f()), amount)
    val rotation = from.getUnnormalizedRotation(Quaternionf()).normalize()
        .slerp(to.getUnnormalizedRotation(Quaternionf()).normalize(), amount)
    return from.translationRotateScale(position, rotation, scale)
}
