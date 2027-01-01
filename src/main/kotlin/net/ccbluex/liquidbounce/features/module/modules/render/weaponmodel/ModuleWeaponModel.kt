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

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.math.Axis
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.liquidbounce.utils.item.isAxe
import net.ccbluex.liquidbounce.utils.item.isSword
import net.ccbluex.liquidbounce.utils.render.registerTexture
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState
import net.minecraft.client.renderer.state.level.PlayerRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.Util
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import org.joml.Matrix4f
import java.io.File

object ModuleWeaponModel : ClientModule("WeaponModel", ModuleCategories.RENDER, aliases = listOf("KnifeSkin")) {
    private val weapon by enumChoice("Weapon", Skin.REMODEL)
    private val packPath = file("PackPath", supportedExtensions = setOf("zip")).apply {
        onChange { File(it.path.trimPackPath()) }
    }
    private val scale by float("Scale", 1f, 0.35f..2f, "x")
    private val enchantmentGlint by boolean("EnchantmentGlint", true)
    private val usePackAnimations by boolean("PackAnimations", true)
    private val animationSpeed by float("AnimationSpeed", 1f, 0.5f..2f, "x")
    private val handScale by float("HandScale", 0.8f, 0.5f..1.5f, "x")
    private val inspectKey by bind("InspectKey", InputConstants.KEY_Y)

    private var loaded: LoadedSkin? = null
    private var attempted: Selection? = null
    private var visibleItem: Item? = null
    private var visibleSlot = -1
    private var inspectRequestTime: Long? = null

    @Suppress("unused")
    private val inspectHandler = handler<KeyboardKeyEvent> { event ->
        if (usePackAnimations && event.screen == null && mc.options.cameraType.isFirstPerson &&
            inspectKey.matchesKeyPress(event)
        ) {
            inspectRequestTime = Util.getMillis()
        }
    }

    @Suppress("unused")
    private val worldHandler = handler<WorldChangeEvent> { hideAnimation() }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!mc.options.cameraType.isFirstPerson) hideAnimation()
    }

    override fun onDisabled() {
        attempted = null
        hideAnimation()
        releaseTextures()
    }

    @JvmStatic
    fun updateVisibility(state: FirstPersonHandsAndItemsRenderState) {
        if (running && (state.isScoping || !state.handRenderSelection.renderMainHand || !replaces(state.mainHandItem))) {
            hideAnimation()
        }
    }

    private fun hideAnimation() {
        loaded?.playback?.hide()
        visibleItem = null
        visibleSlot = -1
        inspectRequestTime = null
    }

    private fun replaces(item: ItemStack) = !item.isEmpty && (item.isSword || item.isAxe)

    @JvmStatic
    @Suppress("LongParameterList")
    fun submitAnimated(
        player: PlayerRenderState,
        state: FirstPersonHandsAndItemsRenderState,
        item: ItemStack,
        poses: PoseStack,
        nodes: SubmitNodeCollector,
        light: Int,
        attack: Float,
    ): Boolean {
        if (!running || !replaces(item)) return false
        if (!usePackAnimations) {
            hideAnimation()
            return false
        }
        val skin = getSkin() ?: return false
        val playback = skin.playback ?: return false
        val avatar = player.avatarRenderState ?: return false
        val slot = mc.player?.inventory?.selectedSlot ?: -1
        val now = Util.getMillis()
        val inspect = inspectRequestTime?.let { now - it <= 250L } == true
        inspectRequestTime = null
        playback.update(now, attack, inspect, visibleItem !== item.item || visibleSlot != slot, animationSpeed)
        visibleItem = item.item
        visibleSlot = slot

        val mirrored = avatar.mainArm == HumanoidArm.LEFT
        val glint = enchantmentGlint && item.hasFoil()
        val track = skin.tracks?.boneClips?.get(playback.clip)
        val rest = skin.tracks?.boneClips?.get(skin.tracks.idle)
        val matrices = skin.skeleton.sample(track ?: rest, playback.seconds, track == null || playback.looping)
        poses.withPush {
            scale(if (mirrored) 1f else -1f, 1f, -1f)
            withPush {
                mulPose(playback.hands[0])
                scale(scale, scale, scale)
                skin.submitMeshes(skin.meshes, this, nodes, glint, light, OverlayTexture.NO_OVERLAY, matrices, mirrored)
            }
            for (prop in skin.props) {
                val window = prop.windows[playback.clip] ?: continue
                if (playback.seconds !in window) continue
                val propPose = prop.skeleton.sample(prop.tracks[playback.clip], playback.seconds, loop = false)
                withPush {
                    scale(scale, scale, scale)
                    skin.submitMeshes(prop.meshes, this, nodes, false, light, OverlayTexture.NO_OVERLAY, propPose, mirrored)
                }
            }
            WeaponHands.submit(avatar, this, nodes, light, playback, state.offHandItem.isEmpty, handScale)
        }
        return true
    }

    @JvmStatic
    fun submit(
        item: ItemStack,
        arm: HumanoidArm,
        poses: PoseStack,
        nodes: SubmitNodeCollector,
        light: Int,
        overlay: Int,
    ): Boolean {
        if (!running || !replaces(item)) {
            return false
        }
        val skin = getSkin() ?: return false
        val side = if (arm == HumanoidArm.RIGHT) 1f else -1f
        poses.withPush {
            // Block Delta meshes grip at the origin and point along -Y, with their broad face along X.
            translate(-0.10f * side, 0.10f, 0f)
            rotateDegrees(Axis.ZP, 26f * side)
            rotateDegrees(Axis.YP, 70f * side)
            rotateDegrees(Axis.XP, 180f)
            val modelScale = 1.55f * scale
            scale(modelScale, modelScale, modelScale)

            val glint = enchantmentGlint && item.hasFoil()
            skin.submitMeshes(skin.meshes, this, nodes, glint, light, overlay, null, mirrored = false)
        }
        return true
    }

    private fun getSkin(): LoadedSkin? {
        val selection = Selection(weapon.id, packPath.get().path)
        if (attempted == selection) {
            return loaded
        }
        attempted = selection
        releaseTextures()

        val model = try {
            // Picker selections inside the client folder use FileValue's relative path format.
            val path = if (selection.path.isNotEmpty() && packPath.absoluteFile.exists()) {
                packPath.absoluteFile.path
            } else {
                selection.path
            }
            BlockDeltaSkin.load(mc.gameDirectory.toPath(), selection.weapon, path)
                ?: run {
                    notification(name, message("missingPack", selection.weapon), NotificationEvent.Severity.ERROR)
                    return null
                }
        } catch (error: Exception) {
            reportInvalidPack(selection, error)
            return null
        }

        val textures = mutableListOf<LoadedTexture>()
        try {
            for ((index, texture) in model.textures.withIndex()) {
                val id = LiquidBounce.identifier("weapon_model/$index")
                val image = NativeImage.read(texture.base)
                try {
                    image.applyOpacity(texture)
                    image.registerTexture(id)
                } catch (error: Exception) {
                    image.close()
                    throw error
                }
                textures.add(LoadedTexture(id, texture.translucent))
            }
        } catch (error: Exception) {
            textures.forEach { mc.textureManager.release(it.id) }
            reportInvalidPack(selection, error)
            return null
        }
        return LoadedSkin(model.meshes, textures, model.skeleton, model.tracks, model.props).also { loaded = it }
    }

    private fun NativeImage.applyOpacity(texture: BlockDeltaSkin.Texture) {
        val maskBytes = texture.mask
        if (maskBytes != null && texture.cutoff != null) {
            val threshold = (texture.cutoff * 255f).toInt().coerceIn(1, 254)
            NativeImage.read(maskBytes).use { mask ->
                for (y in 0 until height) for (x in 0 until width) {
                    val alpha = ARGB.alpha(mask.getPixel(x * mask.width / width, y * mask.height / height))
                    setPixel(x, y, ARGB.color(if (alpha >= threshold) 255 else 0, getPixel(x, y)))
                }
            }
        } else if (texture.opaque) {
            for (y in 0 until height) for (x in 0 until width) setPixel(x, y, ARGB.opaque(getPixel(x, y)))
        }
    }

    private fun reportInvalidPack(selection: Selection, error: Exception) {
        logger.warn("Could not load Block Delta weapon {}", selection.weapon, error)
        notification(name, message("invalidPack", selection.weapon), NotificationEvent.Severity.ERROR)
    }

    private fun releaseTextures() {
        loaded?.textures?.forEach { mc.textureManager.release(it.id) }
        loaded = null
    }

    @Suppress("LongParameterList")
    private fun LoadedSkin.submitMeshes(
        meshes: List<BlockDeltaSkin.Mesh>,
        poses: PoseStack,
        nodes: SubmitNodeCollector,
        glint: Boolean,
        light: Int,
        overlay: Int,
        matrices: Array<Matrix4f>?,
        mirrored: Boolean,
    ) {
        for (mesh in meshes) {
            val texture = textures[mesh.textureIndex]
            val type = when {
                texture.translucent -> RenderTypes.entityTranslucent(texture.id, false)
                glint -> RenderTypes.entitySolidGlint(texture.id)
                else -> RenderTypes.entityCutout(texture.id, false)
            }
            val positions = if (matrices == null) mesh.vertices else mesh.skin(matrices)
            nodes.submitCustomGeometry(poses, type) { pose, output ->
                mesh.emit(output, pose, positions, light, overlay, mirrored)
            }
        }
    }

    @Suppress("LongParameterList")
    private fun BlockDeltaSkin.Mesh.emit(
        vertices: VertexConsumer, pose: PoseStack.Pose, positions: FloatArray, light: Int, overlay: Int, mirrored: Boolean,
    ) {
        for (index in indices.indices step 3) {
            // The vanilla entity pipeline accepts quads. Repeating the third vertex yields one visible triangle.
            val second = indices[index + if (mirrored) 2 else 1]
            val third = indices[index + if (mirrored) 1 else 2]
            appendVertex(positions, vertices, pose, indices[index], light, overlay)
            appendVertex(positions, vertices, pose, second, light, overlay)
            appendVertex(positions, vertices, pose, third, light, overlay)
            appendVertex(positions, vertices, pose, third, light, overlay)
        }
    }

    private fun appendVertex(
        vertices: FloatArray,
        output: VertexConsumer,
        pose: PoseStack.Pose,
        index: Int,
        light: Int,
        overlay: Int,
    ) {
        val i = index * 8
        output.addVertex(pose, vertices[i], vertices[i + 1], vertices[i + 2])
            .setColor(-1)
            .setUv(vertices[i + 6], vertices[i + 7])
            .setOverlay(overlay)
            .setLight(light)
            .setNormal(pose, vertices[i + 3], vertices[i + 4], vertices[i + 5])
    }

    private data class Selection(val weapon: String, val path: String)
    private class LoadedTexture(val id: Identifier, val translucent: Boolean)
    private class LoadedSkin(
        val meshes: List<BlockDeltaSkin.Mesh>,
        val textures: List<LoadedTexture>,
        val skeleton: BlockDeltaSkin.Skeleton,
        val tracks: BlockDeltaTracks?,
        val props: List<BlockDeltaSkin.Prop>,
    ) {
        val playback = tracks?.let(::WeaponPlayback)
    }

    internal enum class Skin(override val tag: String) : Tagged {
        REMODEL("w01 重塑"),
        CREED("w02 信条"),
        POLARIS("w03 北极星"),
        STARFALL("w04 坠星者"),
        DARK_STAR("w05 暗星"),
        BLACK_WOUND("w06 黑伤"),
        DRAGON_FANG("w07 龙牙"),
        MERCY("w08 怜悯"),
        BLACK_SEA("w09 黑海"),
        RED_OWL("w10 赤枭"),
        SHADOW_BLADE("w11 影锋"),
        BLACK_HAWK("w12 黑鹰"),
        TACTICAL_DAGGER("w13 战术匕首"),
        ELEGY("w14 挽歌"),
        CHAINSAW("w15 电锯惊魂"),
        EXECUTIONER_I("w16 处刑者（一阶）"),
        EXECUTIONER_II("w17 处刑者（二阶）"),
        EXECUTIONER_III("w18 处刑者（三阶）"),
        EXECUTIONER_IV("w19 处刑者（四阶）"),
        ;

        val id = tag.substringBefore(' ')
    }
}
