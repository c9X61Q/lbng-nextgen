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
package net.ccbluex.liquidbounce.features.hud.live2d

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Comparator
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DeskPetModelSourceTest {
    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `file source reads case preserving references and keeps them inside the model`() {
        withModelDirectory { directory ->
            val settings = directory.resolve("cat.model3.json")
            Files.writeString(settings, "settings")
            val texture = Files.createDirectories(directory.resolve("Textures")).resolve("Upper.PNG")
            Files.write(texture, byteArrayOf(1, 2, 3))
            val source = FileLive2DSource(settings)

            assertContentEquals("settings".toByteArray(), source.open(source.settings).use { it.readBytes() })
            assertContentEquals(byteArrayOf(1, 2, 3), source.open(source.sibling("Textures/Upper.PNG")).use {
                it.readBytes()
            })
            assertFailsWith<IllegalArgumentException> { source.sibling("../outside.json") }
        }
    }

    @Test
    fun `file source lists nested artwork with lower cased layer names`() {
        withModelDirectory { directory ->
            val settings = directory.resolve("cat.model3.json")
            Files.writeString(settings, "{}")
            val layer = Files.createDirectories(directory.resolve("resources/left-keys")).resolve("KeyW.png")
            Files.write(layer, Base64.getDecoder().decode(PNG))
            val source = FileLive2DSource(settings)
            val directoryName = source.settings.path.substringBeforeLast('/')
            val artwork = source.artwork(directoryName)

            assertEquals(
                listOf("left-keys/keyw"),
                artwork.keys.map { it.path.substringAfter("/resources/").removeSuffix(".png") },
            )
            artwork.values.forEach { it.close() }
        }
    }

    @Test
    fun `import publishes the selected Mver mode and converts its input layers`() = withModelDirectory { directory ->
        val archive = directory.resolve("Mver.zip")
        val files = mapOf(
            "Mver/config.json" to """{"keyboard":{"lefthand":[[65,16]],"righthand":[[16,76]],
                "l2d_expression":[[18,69]],"l2d_motion_lockhand":[[17,16,37]]}}""".toByteArray(),
            "Mver/img/keyboard/cat_model/cat.model3.json" to ("""{"Version":3,"FileReferences":{"Moc":"model.moc3",
                "Textures":["atlas.png"],"Expressions":[{"Name":"Smile","File":"smile.exp3.json"}],
                "Motions":{"CAT_motion_lock":[{"File":"hold.motion3.json"}]}}}""").toByteArray(),
            "Mver/img/keyboard/cat_model/model.moc3" to byteArrayOf(1),
            "Mver/img/keyboard/cat_model/atlas.png" to Base64.getDecoder().decode(PNG),
            "Mver/img/keyboard/lefthand/0.png" to byteArrayOf(2),
            "Mver/img/keyboard/righthand/0.png" to byteArrayOf(3),
        )
        zip(archive, files)
        val models = directory.resolve("models")
        val mode = BongoCatModelImport.install(archive, models).resolve("keyboard")
        assertEquals(BongoCatModelMode.KEYBOARD, BongoCatModelMode.read(mode))
        assertTrue(Files.isRegularFile(mode.resolve("cat.model3.json")))
        assertContentEquals(byteArrayOf(2), Files.readAllBytes(mode.resolve("resources/left-keys/keya.png")))
        assertContentEquals(byteArrayOf(2), Files.readAllBytes(mode.resolve("resources/left-keys/shiftleft.png")))
        assertContentEquals(byteArrayOf(3), Files.readAllBytes(mode.resolve("resources/right-keys/shiftright.png")))
        val shortcuts = BongoCatShortcuts(mode.resolve("cat.model3.json"))
        assertEquals(listOf(BongoCatBehavior("Smile", false)), shortcuts.keyboard("KeyE", InputConstants.MOD_ALT))
        assertEquals(emptyList(), shortcuts.keyboard("KeyE", InputConstants.MOD_ALT or InputConstants.MOD_SHIFT))
        assertEquals(listOf(BongoCatBehavior("CAT_motion_lock_0", true)),
            shortcuts.keyboard("LeftArrow", InputConstants.MOD_CONTROL or InputConstants.MOD_SHIFT))
        assertEquals("Mver (2)", BongoCatModelImport.install(archive, models).fileName.toString())
    }

    @Test
    fun `a failed archive leaves no staged model or escaped file`() = withModelDirectory { directory ->
        val archive = directory.resolve("Invalid.zip")
        zip(archive, mapOf("../escape.model3.json" to MANIFEST.toByteArray()))
        val models = directory.resolve("models")
        assertFailsWith<IllegalArgumentException> { BongoCatModelImport.install(archive, models) }
        assertEquals(0L, Files.list(models).use { it.count() })
        assertTrue(Files.notExists(directory.resolve("escape.model3.json")))
    }

    private fun zip(file: Path, entries: Map<String, ByteArray>) = ZipOutputStream(Files.newOutputStream(file)).use { zip ->
        for ((name, bytes) in entries) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }
    }

    @Test
    fun `choice refresh preserves additions and falls back after removal`() {
        val standard = Choice("Standard")
        val custom = Choice("Custom: Test")
        val choices = linkedSetOf(standard)
        val value = ChoiceListValue("Model", defaultValue = standard, choices = choices)
        choices += custom
        value.refreshChoices()
        value.setByString("Custom: Test")
        assertEquals(custom, value.get())

        choices -= custom
        value.refreshChoices()
        assertEquals(standard, value.get())
        assertEquals(listOf("Standard"), value.getChoicesStrings().toList())
    }

    private fun withModelDirectory(block: (Path) -> Unit) {
        val directory = Files.createTempDirectory("liquidbounce-deskpet-model")
        try {
            block(directory)
        } finally {
            Files.walk(directory).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
            }
        }
    }

    private data class Choice(override val tag: String) : Tagged

    private companion object {
        const val MANIFEST = """{"Version":3,"FileReferences":{"Moc":"model.moc3","Textures":["atlas.png"]}}"""
        const val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGA" +
            "WjR9awAAAABJRU5ErkJggg=="
    }
}
