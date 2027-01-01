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

import com.mojang.blaze3d.vertex.PoseStack
import net.ccbluex.liquidbounce.render.withPush
import net.minecraft.client.model.geom.PartPose
import net.minecraft.client.model.geom.builders.CubeDeformation
import net.minecraft.client.model.geom.builders.LayerDefinition
import net.minecraft.client.model.player.PlayerModel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.PlayerModelType
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.abs

/** Aligns the vanilla skin's arm and sleeve to the recorded wrist and elbow. */
internal object WeaponHands {
    // Each submitted part keeps its visibility across deferred rendering and the outline capture.
    private val wide by lazy { bakeArms(slim = false, sleeves = false) }
    private val wideWithSleeves by lazy { bakeArms(slim = false, sleeves = true) }
    private val slim by lazy { bakeArms(slim = true, sleeves = false) }
    private val slimWithSleeves by lazy { bakeArms(slim = true, sleeves = true) }

    private fun bakeArms(slim: Boolean, sleeves: Boolean) = LayerDefinition.create(
        PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64,
    ).bakeRoot().also { root ->
        for ((arm, sleeve) in listOf("right_arm" to "right_sleeve", "left_arm" to "left_sleeve")) {
            root.getChild(arm).apply {
                loadPose(PartPose.ZERO)
                getChild(sleeve).visible = sleeves
            }
        }
    }

    @Suppress("LongParameterList")
    fun submit(
        avatar: AvatarRenderState,
        poses: PoseStack,
        nodes: SubmitNodeCollector,
        light: Int,
        playback: WeaponPlayback,
        drawSupport: Boolean,
        handScale: Float,
    ) {
        if (avatar.isInvisible) return
        val mirrored = avatar.mainArm == HumanoidArm.LEFT
        submitArm(avatar, poses, nodes, light, !mirrored, playback.hands[1], playback.hands[3], handScale)
        if (drawSupport) submitArm(avatar, poses, nodes, light, mirrored, playback.hands[2], playback.hands[4], handScale)
    }

    @Suppress("LongParameterList")
    private fun submitArm(
        avatar: AvatarRenderState,
        poses: PoseStack,
        nodes: SubmitNodeCollector,
        light: Int,
        right: Boolean,
        wrist: Matrix4f,
        elbow: Matrix4f,
        handScale: Float,
    ) {
        val isSlim = avatar.skin.model() == PlayerModelType.SLIM
        val showSleeve = if (right) avatar.showRightSleeve else avatar.showLeftSleeve
        val root = when {
            isSlim && showSleeve -> slimWithSleeves
            isSlim -> slim
            showSleeve -> wideWithSleeves
            else -> wide
        }
        val arm = root.getChild(if (right) "right_arm" else "left_arm")
        val type = RenderTypes.entityCutout(avatar.skin.body().texturePath(), false)
        val mirrored = avatar.mainArm == HumanoidArm.LEFT
        val wristPosition = wrist.getTranslation(Vector3f())
        val direction = Vector3f(wristPosition).sub(elbow.getTranslation(Vector3f()))
        val length = direction.length()
        if (length < 1e-5f) return
        direction.div(length)
        val side = Vector3f(wrist.m00(), wrist.m01(), wrist.m02())
        if (right == mirrored) side.negate()
        side.fma(-side.dot(direction), direction)
        if (side.lengthSquared() < 1e-6f) {
            if (abs(direction.x) < 0.9f) side.set(1f, 0f, 0f) else side.set(0f, 0f, 1f)
            side.fma(-side.dot(direction), direction)
        }
        side.normalize()
        val front = Vector3f(side).cross(direction).normalize()
        val armLength = (length / 0.55f).coerceIn(0.55f, 1.25f)
        val alignment = Matrix4f(
            side.x, side.y, side.z, 0f,
            direction.x, direction.y, direction.z, 0f,
            front.x, front.y, front.z, 0f,
            wristPosition.x, wristPosition.y, wristPosition.z, 1f,
        )
        poses.withPush {
            mulPose(alignment)
            if (mirrored) scale(-1f, 1f, 1f)
            scale(0.72f * handScale, armLength, 0.72f * handScale)
            val center = if (isSlim) 0.5f else 1f
            translate((if (right) center else -center) / 16f, -10f / 16f + 0.025f, 0f)
            nodes.submitModelPart(arm, this, type, light, OverlayTexture.NO_OVERLAY, null)
        }
    }

}
