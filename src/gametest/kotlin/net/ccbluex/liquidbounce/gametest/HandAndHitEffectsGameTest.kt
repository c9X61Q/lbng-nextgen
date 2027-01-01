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

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHandOutline
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHitAfterimage
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleItemChams
import net.minecraft.client.CameraType
import net.minecraft.util.ARGB
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.component.SwingAnimation
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

class HandAndHitEffectsGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("difficulty easy")
    run("gamemode creative $playerName")
    run("fill -8 $y 10 8 ${y + 5} 10 smooth_stone")
    run("tp $playerName 0.5 $y 0.5 0 0")
    run("item replace entity $playerName weapon.mainhand with iron_sword")
    run("item replace entity $playerName weapon.offhand with shield")
    ticks(20)

    context.restoring(ModuleHandOutline, ModuleHitAfterimage, ModuleItemChams) {
        verifyHandOutline()
        verifyHitAfterimage(y)
    }
})

private fun GameTestScope.verifyHandOutline() {
    val perspective = client { it.options.cameraType }
    try {
        client {
            it.options.cameraType = CameraType.FIRST_PERSON
            ModuleHandOutline.containedValues.single { it.name == "Color" }.setByString("#E088FF")
            ModuleHandOutline.containedValues.single { it.name == "SecondColor" }.setByString("#A060FF")
            ModuleHandOutline.enabled = true
        }
        ticks(3)
        val outlined = captureFrame("hand-outline")
        check(outlined.effectPixels(0, outlined.width / 2, outlined.height / 2, outlined.height) > 50) {
            "The offhand shield had no outline"
        }
        check(outlined.effectPixels(outlined.width / 2, outlined.width, outlined.height / 2, outlined.height) > 50) {
            "The main-hand sword had no outline"
        }

        client { it.options.cameraType = CameraType.THIRD_PERSON_BACK }
        ticks(3)
        val thirdPerson = captureFrame("hand-outline-third-person")
        check(thirdPerson.effectPixels(0, thirdPerson.width, thirdPerson.height / 2, thirdPerson.height) < 20) {
            "The hand outline was visible in third person"
        }

        client {
            it.options.cameraType = CameraType.FIRST_PERSON
            ModuleItemChams.enabled = true
            ModuleItemChams.Effects.enabled = true
        }
        ticks(3)
        captureFrame("hand-outline-with-item-chams")
        client { ModuleItemChams.enabled = false }
        ticks(3)
        val afterChams = captureFrame("hand-outline-after-item-chams")
        check(afterChams.effectPixels(0, afterChams.width, afterChams.height / 2, afterChams.height) > 100) {
            "Disabling ItemChams stopped the independent hand outline"
        }
    } finally {
        client {
            it.options.cameraType = perspective
            ModuleHandOutline.enabled = false
        }
    }
}

private fun GameTestScope.verifyHitAfterimage(y: Int) {
    run("summon husk 0.5 $y 4.5 {Tags:[visual_test],NoAI:1b,Silent:1b,Rotation:[180f,0f]}")
    client {
        ModuleHitAfterimage.containedValues.single { it.name == "Duration" }.setByString("2500")
        ModuleHitAfterimage.enabled = true
        it.player?.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
    }
    ticks(3)
    check(captureFrame("hit-afterimage-miss").targetEffectPixels() < 20) { "A swing created a damage afterimage" }

    run("damage @e[tag=visual_test,limit=1] 2 minecraft:generic")
    ticks(2)
    run("tp @e[tag=visual_test,limit=1] 6.5 $y 4.5")
    ticks(3)
    check(captureFrame("hit-afterimage").targetEffectPixels() > 100) {
        "The afterimage did not remain at the damage position after the mob moved"
    }

    ticks(60)
    check(captureFrame("hit-afterimage-expired").targetEffectPixels() < 20) { "The afterimage did not expire" }
}

private fun GameTestScope.captureFrame(name: String): BufferedImage = ImageIO.read(context.takeScreenshot(name).toFile())

private fun BufferedImage.targetEffectPixels() = effectPixels(width * 2 / 5, width * 3 / 5, height / 3, height * 4 / 5)

private fun BufferedImage.effectPixels(left: Int, right: Int, top: Int, bottom: Int): Int {
    var pixels = 0
    for (y in top until bottom) {
        for (x in left until right) {
            val color = getRGB(x, y)
            val green = ARGB.green(color)
            val blue = ARGB.blue(color)
            if (blue >= 155 && blue - green >= 24 && ARGB.red(color) - green >= 12) {
                pixels++
            }
        }
    }
    return pixels
}
