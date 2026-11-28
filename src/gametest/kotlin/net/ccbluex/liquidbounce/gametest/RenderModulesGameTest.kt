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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.screenshot
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleCameraFilter
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleKeystrokes
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleViewModel
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Drives the two render modules on a real level and keeps a frame of each.
 *
 * The tint moves the whole scene towards one hue and leaves nothing behind when it is off, so a screenshot plus the
 * module state is enough to tell that the pass ran rather than crashed.
 */
class RenderModulesGameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 10")

    context.restoring(ModuleCameraFilter, ModuleViewModel, ModuleKeystrokes) {
        client { ModuleCameraFilter.enabled = true }
        ticks(20)

        check(client { ModuleCameraFilter.running }) { "The CameraFilter module did not start" }
        keep("camera-filter.png", ImageIO.read(context.takeScreenshot("camera-filter").toFile()))

        client { ModuleViewModel.enabled = true }
        ticks(20)

        check(client { ModuleViewModel.running }) { "The ViewModel module did not start" }
        screenshot("render-modules")

        client {
            ModuleCameraFilter.enabled = false
            ModuleViewModel.enabled = false
            ModuleKeystrokes.enabled = true
        }
        ticks(20)
        check(client { ModuleKeystrokes.running }) { "The Keystrokes module did not start" }
        keep("keystrokes.png", ImageIO.read(context.takeScreenshot("keystrokes").toFile()))
    }
})

/** Keeps a copy of a capture outside the run directory, so it survives the next run. */
private fun keep(name: String, shot: BufferedImage) {
    val out = File("build/reports/$name")
    out.parentFile.mkdirs()
    ImageIO.write(shot, "png", out)
}
