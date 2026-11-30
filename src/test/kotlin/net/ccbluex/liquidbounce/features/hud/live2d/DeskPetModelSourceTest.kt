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

import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Comparator
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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
        const val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGA" +
            "WjR9awAAAABJRU5ErkJggg=="
    }
}
