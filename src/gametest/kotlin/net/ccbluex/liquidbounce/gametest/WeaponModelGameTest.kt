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

package net.ccbluex.liquidbounce.gametest

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.FileDialogMode
import net.ccbluex.liquidbounce.config.types.FileValue
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHandOutline
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.features.module.modules.render.weaponmodel.BlockDeltaSkin
import net.ccbluex.liquidbounce.features.module.modules.render.weaponmodel.ModuleWeaponModel
import net.minecraft.client.CameraType
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.SwingAnimation
import java.awt.image.BufferedImage
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs

class WeaponModelGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("fill -8 $y 10 8 ${y + 8} 10 smooth_stone")
    run("tp $playerName 0.5 $y 0.5 0 0")
    run("item replace entity $playerName weapon.mainhand with iron_sword")
    run("item replace entity $playerName weapon.offhand with shield")

    val directory = client { it.gameDirectory.toPath().toAbsolutePath() }
    val fixture = Files.createTempFile(directory, "weapon-model-fixture-", ".zip")
    try {
        createSkinPack(fixture)
        context.restoring(ModuleWeaponModel, ModuleHandOutline, ModuleHud) {
            client {
                it.options.cameraType = CameraType.FIRST_PERSON
                ModuleHud.enabled = false
            }
            ticks(20)
            val vanilla = screenshot("weapon-model-vanilla")
            client {
                val picker = ModuleWeaponModel.containedValues.single { it.name == "PackPath" } as FileValue
                check(picker.dialogMode == FileDialogMode.OPEN_FILE && picker.supportedExtensions == setOf("zip")) {
                    "PackPath does not open the system ZIP picker"
                }
                val legacyConfig = ConfigSystem.serializeValueGroup(ModuleWeaponModel)
                legacyConfig.getAsJsonArray("value").map { it.asJsonObject }
                    .single { it.get("name").asString == "PackPath" }.addProperty("value", "\"$fixture\"")
                ConfigSystem.deserializeValueGroup(ModuleWeaponModel, legacyConfig)
                check(picker.get().toPath() == fixture) { "A quoted path from an existing config did not migrate" }
                ModuleWeaponModel.enabled = true
            }
            ticks(4)
            val equipped = screenshot("weapon-model-imported")
            check(equipped.fixturePixels() > 400) { "The fixture did not replace the vanilla sword" }
            check(client { it.player?.mainHandItem?.`is`(Items.IRON_SWORD) == true }) { "The held stack changed" }

            client { ModuleHandOutline.enabled = true }
            ticks(4)
            check(equipped.changedOnRight(screenshot("weapon-model-with-outline")) > 100) {
                "The hand outline did not draw around the replacement"
            }
            client { ModuleHandOutline.enabled = false }

            setSkin(fixture, 2)
            ticks(4)
            val fallback = screenshot("weapon-model-missing-skin")
            check(fallback.fixturePixels() == 0 && fallback.swordTipPixels() > 100) {
                "The unavailable skin did not restore the vanilla model"
            }

            System.getenv("LBNG_TEST_WEAPON_PACK")?.let { verifyAnimatedPack(directory, it, vanilla) }
        }
    } finally {
        Files.deleteIfExists(fixture)
    }
})

private fun GameTestScope.verifyAnimatedPack(directory: Path, configured: String, vanilla: BufferedImage) {
    val archive = Path.of(configured)
    for (skin in ModuleWeaponModel.Skin.entries) {
        val model = checkNotNull(BlockDeltaSkin.load(directory, skin.id, "\"$configured\"")) {
            "Missing real skin ${skin.id}"
        }
        checkNotNull(model.tracks) { "Missing first-person tracks for ${skin.id}" }
        if (skin in listOf(ModuleWeaponModel.Skin.BLACK_WOUND, ModuleWeaponModel.Skin.ELEGY)) {
            check(model.props.isNotEmpty()) { "The inspect props were not loaded for ${skin.id}" }
        }
    }
    run("item replace entity $playerName weapon.offhand with air")
    for (number in listOf(1, 7, 13, 19)) {
        setSkin(archive, number)
        ticks(40)
        val preview = screenshot("block-delta-weapon-$number")
        check(vanilla.changedOnRight(preview) > 400) { "The real skin $number did not reach the frame" }
    }

    setSkin(archive, 1)
    ticks(5)
    val equip = screenshot("block-delta-equip")
    ticks(35)
    val idle = screenshot("block-delta-idle")
    check(equip.changedOnRight(idle) > 400) { "The equip track did not move the model" }
    input.pressKey(InputConstants.KEY_Y)
    ticks(6)
    check(idle.changedOnRight(screenshot("block-delta-inspect")) > 400) { "The inspect track did not move the model" }
    client { it.player?.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false) }
    ticks(5)
    check(idle.changedOnRight(screenshot("block-delta-attack")) > 400) { "The attack track did not move the model" }

    client { ModuleHandOutline.enabled = true }
    ticks(30)
    check(idle.changedOnRight(screenshot("block-delta-animated-outline")) > 100) {
        "The animated arms and model did not reach the hand outline"
    }

    client { ModuleHandOutline.enabled = false }
    setSkin(archive, 6)
    ticks(60)
    input.pressKey(InputConstants.KEY_Y)
    ticks(26)
    screenshot("block-delta-inspect-props")
}

private fun GameTestScope.setSkin(pack: Path, weapon: Int) = client {
    ModuleWeaponModel.containedValues.single { value -> value.name == "PackPath" }.setByString(pack.toString())
    ModuleWeaponModel.containedValues.single { value -> value.name == "Weapon" }.setByString(
        ModuleWeaponModel.Skin.entries[weapon - 1].tag
    )
    ModuleWeaponModel.enabled = true
}

private fun GameTestScope.screenshot(name: String): BufferedImage = ImageIO.read(context.takeScreenshot(name).toFile())

private fun BufferedImage.fixturePixels(): Int = countPixels(width / 2, width, height / 4, height * 3 / 4) { color ->
    val green = color shr 8 and 255
    (color shr 16 and 255) - green > 60 && (color and 255) - green > 25
}

private fun BufferedImage.swordTipPixels(): Int = countPixels(width * 19 / 20, width, height / 3, height / 2) { color ->
    val red = color shr 16 and 255
    red < 130 && red == (color shr 8 and 255) && red == (color and 255)
}

private inline fun BufferedImage.countPixels(
    left: Int,
    right: Int,
    top: Int,
    bottom: Int,
    match: (Int) -> Boolean,
): Int {
    var count = 0
    for (y in top until bottom) for (x in left until right) if (match(getRGB(x, y))) count++
    return count
}

private fun BufferedImage.changedOnRight(other: BufferedImage): Int {
    require(width == other.width && height == other.height)
    var count = 0
    for (y in height / 3 until height * 3 / 4) {
        for (x in width / 2 until width) {
            val a = getRGB(x, y)
            val b = other.getRGB(x, y)
            val r = abs((a shr 16 and 255) - (b shr 16 and 255))
            val g = abs((a shr 8 and 255) - (b shr 8 and 255))
            val blue = abs((a and 255) - (b and 255))
            if (r + g + blue > 48) count++
        }
    }
    return count
}

private fun createSkinPack(path: Path) {
    ZipOutputStream(Files.newOutputStream(path)).use { zip ->
        zip.putNextEntry(ZipEntry("augustus/blockdelta/weapon/w01/world.bin"))
        val data = DataOutputStream(zip)
        data.writeInt(0x52424D31)
        data.writeInt(0) // bones
        data.writeInt(1) // meshes
        data.writeUTF("fixture")
        data.writeInt(4)
        data.writeInt(6)
        for ((y, z) in listOf(0.08f to -0.055f, 0.08f to 0.055f, -0.27f to 0.055f, -0.34f to -0.04f)) {
            for (component in floatArrayOf(0f, y, z, -1f, 0f, 0f, 0f, 0f)) data.writeFloat(component)
            repeat(4) { data.writeShort(0) }
            repeat(4) { data.writeFloat(0f) }
        }
        for (index in intArrayOf(0, 1, 2, 2, 3, 0)) data.writeInt(index)
        zip.closeEntry()

        zip.putNextEntry(ZipEntry("augustus/blockdelta/textures/weapon/w01/fixture.png"))
        val texture = BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB)
        for (y in 0..1) for (x in 0..1) texture.setRGB(x, y, 0xffff52ab.toInt())
        check(ImageIO.write(texture, "png", zip))
        zip.closeEntry()
    }
}
