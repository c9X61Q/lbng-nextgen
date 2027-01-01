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
import com.mojang.math.Axis
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.NotificationEvent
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
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemStack

object ModuleWeaponModel : ClientModule("WeaponModel", ModuleCategories.RENDER, aliases = listOf("KnifeSkin")) {
    private val weapon by enumChoice("Weapon", Skin.REMODEL)
    private val packPath by text("PackPath", "")
    private val scale by float("Scale", 1f, 0.35f..2f, "x")
    private val enchantmentGlint by boolean("EnchantmentGlint", true)

    private var loaded: LoadedSkin? = null
    private var attempted: Selection? = null

    override fun onDisabled() {
        attempted = null
        releaseTextures()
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
        if (!running || item.isEmpty || !(item.isSword || item.isAxe)) {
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
            for (mesh in skin.meshes) {
                val texture = skin.textures[mesh.textureIndex]
                val type = if (glint) RenderTypes.entitySolidGlint(texture) else RenderTypes.entityCutout(texture, false)
                nodes.submitCustomGeometry(this, type) { pose, vertices -> mesh.emit(vertices, pose, light, overlay) }
            }
        }
        return true
    }

    private fun getSkin(): LoadedSkin? {
        val selection = Selection(weapon.id, packPath.trim())
        if (attempted == selection) {
            return loaded
        }
        attempted = selection
        releaseTextures()

        val model = try {
            BlockDeltaSkin.load(mc.gameDirectory.toPath(), selection.weapon, selection.path)
                ?: run {
                    notification(name, message("missingPack", selection.weapon), NotificationEvent.Severity.ERROR)
                    return null
                }
        } catch (error: Exception) {
            reportInvalidPack(selection, error)
            return null
        }

        val textures = mutableListOf<Identifier>()
        try {
            for ((index, bytes) in model.textures.withIndex()) {
                val id = LiquidBounce.identifier("weapon_model/$index")
                val image = NativeImage.read(bytes)
                try {
                    image.registerTexture(id)
                } catch (error: Exception) {
                    image.close()
                    throw error
                }
                textures.add(id)
            }
        } catch (error: Exception) {
            textures.forEach(mc.textureManager::release)
            reportInvalidPack(selection, error)
            return null
        }
        return LoadedSkin(model.meshes, textures).also { loaded = it }
    }

    private fun reportInvalidPack(selection: Selection, error: Exception) {
        logger.warn("Could not load Block Delta weapon {}", selection.weapon, error)
        notification(name, message("invalidPack", selection.weapon), NotificationEvent.Severity.ERROR)
    }

    private fun releaseTextures() {
        loaded?.textures?.forEach(mc.textureManager::release)
        loaded = null
    }

    private fun BlockDeltaSkin.Mesh.emit(vertices: VertexConsumer, pose: PoseStack.Pose, light: Int, overlay: Int) {
        for (index in indices.indices step 3) {
            // The vanilla entity pipeline accepts quads. Repeating the third vertex yields one visible triangle.
            appendVertex(vertices, pose, indices[index], light, overlay)
            appendVertex(vertices, pose, indices[index + 1], light, overlay)
            appendVertex(vertices, pose, indices[index + 2], light, overlay)
            appendVertex(vertices, pose, indices[index + 2], light, overlay)
        }
    }

    private fun BlockDeltaSkin.Mesh.appendVertex(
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
    private class LoadedSkin(val meshes: List<BlockDeltaSkin.Mesh>, val textures: List<Identifier>)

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
