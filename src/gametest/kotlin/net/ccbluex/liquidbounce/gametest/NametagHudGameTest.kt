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
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleNameTags
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleTracers
import net.ccbluex.liquidbounce.features.module.modules.render.esp.ModuleESP
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders the client's nametags over a mob and the keybinds pane, and captures the frame so the material can be
 * inspected. Also asserts the module is actually running, which is what gates the vanilla nametag.
 */
class NametagHudGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("difficulty easy")
    run("gamemode creative $playerName")
    run("summon zombie 0.5 $y 3.0 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[180f,0f]}")
    run("tp $playerName 0.5 $y 0.5 0 12")
    client { it.options.guiScale().set(2) }
    ticks(20)

    client {
        ModuleNameTags.enabled = true
        ModuleHud.enabled = true
        ModuleESP.enabled = true
        ModuleTracers.enabled = true
        ModuleTracers.bindValue.set(
            InputBind(
                InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_R),
                InputBind.BindAction.TOGGLE,
                emptySet(),
            ),
        )
        ModuleESP.bindValue.set(
            InputBind(
                InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_X),
                InputBind.BindAction.TOGGLE,
                emptySet(),
            ),
        )
    }
    ticks(20)

    check(client { ModuleNameTags.running }) {
        "The Nametags module is enabled but not running, so the vanilla nametag is not suppressed"
    }

    val shot = ImageIO.read(context.takeScreenshot("nametag-hud").toFile())

    // Keep a copy outside the run directory for inspection.
    val out = File("build/reports/nametag-hud.png")
    out.parentFile.mkdirs()
    ImageIO.write(shot, "png", out)
    check(shot.width > 0 && shot.height > 0) { "Screenshot is empty" }
})
