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
import com.mojang.blaze3d.vertex.VertexConsumer
import it.unimi.dsi.fastutil.floats.FloatArrayList
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.addVertex
import net.ccbluex.liquidbounce.render.drawCustomMesh
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.minecraft.client.model.Model
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.util.Util
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

object ModuleHitAfterimage : ClientModule("HitAfterimage", ModuleCategories.RENDER) {
    private const val MAX_IMAGES = 24
    private const val CAPTURE_WINDOW_MS = 250L

    private val duration by int("Duration", 700, 100..2500, "ms")
    private val tint by color("Color", Color4b(189, 142, 255, 148))
    private val players by boolean("Players", true)
    private val mobs by boolean("Mobs", true)

    private val pending = LinkedHashMap<LivingEntity, Long>()
    private val images = ArrayDeque<Afterimage>()

    @Suppress("unused")
    private val worldHandler = handler<WorldChangeEvent> { clear() }

    override fun onDisabled() = clear()

    private fun clear() {
        pending.clear()
        images.clear()
    }

    // Called by the client damage handler after the server's damage notification is processed.
    @JvmStatic
    fun onDamage(entity: LivingEntity) {
        if (!running || entity.level() !== mc.level || entity === mc.player || entity.isInvisible) {
            return
        }
        if (if (entity is Player) !players else !mobs) {
            return
        }

        if (pending.size == MAX_IMAGES && entity !in pending) {
            pending.remove(pending.keys.first())
        }
        pending[entity] = Util.getMillis()
    }

    // Freeze the base model the first time it is submitted after damage, including the renderer's transforms.
    @JvmStatic
    fun capture(entity: Entity?, model: Model<*>, state: Any, pose: PoseStack.Pose, camera: CameraRenderState) {
        if (!camera.initialized || entity !is LivingEntity) {
            return
        }
        val hitTime = pending.remove(entity) ?: return
        if (Util.getMillis() - hitTime >= minOf(duration.toLong(), CAPTURE_WINDOW_MS)) {
            return
        }

        val vertices = SnapshotVertices()
        val stack = PoseStack()
        stack.last().set(pose)
        // Vanilla submits this state with this model through the erased submitModel signature.
        @Suppress("UNCHECKED_CAST")
        (model as Model<Any>).setupAnim(state)
        model.renderToBuffer(stack, vertices, 0, 0, -1)
        if (vertices.positions.isEmpty()) {
            return
        }

        if (images.size == MAX_IMAGES) {
            images.removeFirst()
        }
        images.addLast(Afterimage(camera.pos, vertices.positions.toFloatArray(), hitTime))
    }

    @Suppress("unused")
    private val renderHandler = handler<WorldRenderEvent> { event ->
        val now = Util.getMillis()
        pending.values.removeIf { now - it >= CAPTURE_WINDOW_MS }
        images.removeAll { now - it.hitTime >= duration }
        if (images.isEmpty() || tint.isTransparent) {
            return@handler
        }

        event.renderEnvironment {
            val cameraPosition = camera.position()
            drawCustomMesh(ClientRenderPipelines.HitAfterimage) { pose ->
                for (image in images) {
                    val remaining = 1f - (now - image.hitTime).toFloat() / duration
                    val color = tint.fade(remaining * remaining).argb
                    val offset = image.origin.subtract(cameraPosition)
                    for (index in image.positions.indices step 3) {
                        addVertex(
                            pose,
                            image.positions[index] + offset.x,
                            image.positions[index + 1] + offset.y,
                            image.positions[index + 2] + offset.z,
                        ).setColor(color)
                    }
                }
            }
        }
    }

    private class Afterimage(val origin: Vec3, val positions: FloatArray, val hitTime: Long)

    private class SnapshotVertices : VertexConsumer {
        val positions = FloatArrayList()

        override fun addVertex(x: Float, y: Float, z: Float) = apply {
            positions.add(x)
            positions.add(y)
            positions.add(z)
        }

        override fun setColor(r: Int, g: Int, b: Int, a: Int) = this
        override fun setColor(argb: Int) = this
        override fun setUv(u: Float, v: Float) = this
        override fun setUv1(u: Int, v: Int) = this
        override fun setUv2(u: Int, v: Int) = this
        override fun setUv3(u: Float, v: Float) = this
        override fun setNormal(x: Float, y: Float, z: Float) = this
        override fun setLineWidth(width: Float) = this
    }
}
