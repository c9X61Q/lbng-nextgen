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

import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class BundledBlockDeltaPackTest {
    @Test
    fun `extracts a nested pack and refreshes an incomplete cache entry`(@TempDir directory: Path) {
        val payload = byteArrayOf(80, 75, 5, 6)
        val jar = directory.resolve("client.jar")
        ZipOutputStream(Files.newOutputStream(jar)).use { archive ->
            archive.putNextEntry(ZipEntry("weaponmodel/pack.zip"))
            archive.write(payload)
            archive.closeEntry()
        }
        val resource = URI.create("jar:${jar.toUri()}!/weaponmodel/pack.zip").toURL()
        val cache = directory.resolve("cache")
        val cachedPack = BundledBlockDeltaPack.materialize(resource, cache)
        assertContentEquals(payload, Files.readAllBytes(cachedPack))
        assertEquals(cachedPack, BundledBlockDeltaPack.materialize(resource, cache))

        Files.write(cachedPack, byteArrayOf(80, 75))
        assertEquals(cachedPack, BundledBlockDeltaPack.materialize(resource, cache))
        assertContentEquals(payload, Files.readAllBytes(cachedPack))
    }
}
