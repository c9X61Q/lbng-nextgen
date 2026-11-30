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
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModel
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeDeskPetScreen
import net.minecraft.resources.Identifier
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator

class DeskPetModelGameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 10")

    fun resource(path: String): ByteArray = client { minecraft ->
        val location = Identifier.fromNamespaceAndPath("liquidbounce", path)
        minecraft.resourceManager.getResource(location).orElseThrow().open().use { it.readBytes() }
    }

    val directory = client { ModuleDeskPet.modelDirectory.resolve("TestPet") }
    Files.createDirectories(directory.resolve("demomodel.1024"))
    Files.write(directory.resolve("demomodel.moc3"), resource("live2d/bongocat/standard/demomodel.moc3"))
    for (index in 0..2) {
        val name = "texture_0$index.png"
        Files.write(
            directory.resolve("demomodel.1024/$name"),
            resource("live2d/bongocat/standard/demomodel.1024/$name"),
        )
    }
    Files.writeString(
        directory.resolve("cat.model3.json"),
        """{"Version":3,"FileReferences":{"Moc":"demomodel.moc3","Textures":[""" +
            """"demomodel.1024/texture_00.png","demomodel.1024/texture_01.png",""" +
            """"demomodel.1024/texture_02.png"]},"Groups":[]}""",
    )

    context.restoring(ModuleDeskPet) {
        client { ModuleDeskPet.refreshModels() }
        val custom = client {
            ModuleDeskPet.availableModelsForTest().single { it.tag == "Custom: TestPet" }
        }
        check(client { Live2DModel.load(custom.externalSettings!!) != null }) {
            "The external model did not load from its model3.json and relative files"
        }

        client {
            ModuleDeskPet.selectModelForTest(custom)
            ModuleDeskPet.enabled = true
        }
        ticks(30)
        check(client { ModuleDeskPet.currentModelForTest() == custom }) { "The custom model was not selected" }
        check(client { ModuleDeskPet.modelForTest() != null && ModuleDeskPet.rectForTest() != null }) {
            "Selecting the external model did not reach the HUD renderer"
        }
        context.takeScreenshot("desk-pet-external-model")

        fun clickDesign(point: FloatArray) {
            val physical = client { minecraft ->
                val screen = minecraft.gui.screen() as NativeDeskPetScreen
                val frame = screen.windowFrameForTest()
                Pair(
                    (frame[0] + point[0] * frame[2]) * minecraft.window.width / screen.width.toDouble(),
                    (frame[1] + point[1] * frame[2]) * minecraft.window.height / screen.height.toDouble(),
                )
            }
            context.input.setCursorPos(physical.first, physical.second)
            ticks(1)
            context.input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
            ticks(1)
            context.input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
            ticks(2)
        }

        client { it.gui.setScreen(NativeDeskPetScreen()) }
        ticks(4)
        val modelRow = client {
            (it.gui.screen() as NativeDeskPetScreen).rowCentreForTest("Model")!!
        }
        clickDesign(modelRow)
        val standardChoice = client {
            (it.gui.screen() as NativeDeskPetScreen).choiceCentreForTest("Standard")
                ?: error("The Model row did not open its choices")
        }
        clickDesign(standardChoice)
        check(client { ModuleDeskPet.currentModelForTest() == ModuleDeskPet.PetModel.STANDARD }) {
            "Clicking Standard in the Model popup did not change the model"
        }
        clickDesign(modelRow)
        val customChoice = client {
            (it.gui.screen() as NativeDeskPetScreen).choiceCentreForTest("Custom: TestPet")
                ?: error("The external model was missing from the Model popup")
        }
        clickDesign(customChoice)
        check(client { ModuleDeskPet.currentModelForTest() == custom }) {
            "Clicking the external model in the Model popup did not select it"
        }
        context.takeScreenshot("desk-pet-model-popup")
        client { it.gui.setScreen(null) }
        ticks(3)

        val saved = client { ConfigSystem.serializeValueGroup(ModuleDeskPet) }
        client {
            ModuleDeskPet.selectModelForTest(ModuleDeskPet.PetModel.STANDARD)
            ConfigSystem.deserializeValueGroup(ModuleDeskPet, saved)
        }
        check(client { ModuleDeskPet.currentModelForTest() == custom }) {
            "The config round-trip did not restore the external model"
        }
        ticks(5)

        client { ModuleDeskPet.enabled = false }
        deleteTree(directory)
        client { ModuleDeskPet.refreshModels() }
        check(client { ModuleDeskPet.currentModelForTest() == ModuleDeskPet.PetModel.STANDARD }) {
            "Removing the selected model did not fall back to Standard"
        }
        check(client { ModuleDeskPet.availableModelsForTest().none { it.tag == "Custom: TestPet" } }) {
            "The deleted model stayed in the Model choices"
        }
    }
})

private fun deleteTree(directory: Path) {
    if (!Files.exists(directory)) return
    Files.walk(directory).use { paths ->
        paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
    }
}
