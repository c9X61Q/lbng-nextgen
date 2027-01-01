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

import net.ccbluex.liquidbounce.utils.io.atomicWrite
import java.net.JarURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal object BundledBlockDeltaPack {
    private const val RESOURCE = "/resources/liquidbounce/weaponmodel/blockdelta-config-assets.zip"

    fun find(gameDirectory: Path): Path? = BundledBlockDeltaPack::class.java.getResource(RESOURCE)?.let {
        materialize(it, gameDirectory.resolve("cache/weapon-model"))
    }

    /** Gives the ZIP reader a seekable file without loading the nested archive into the Java heap. */
    @Synchronized
    internal fun materialize(resource: URL, cache: Path): Path {
        if (resource.protocol == "file") return Path.of(resource.toURI())
        val connection = resource.openConnection() as JarURLConnection
        connection.useCaches = false
        return connection.jarFile.use { jar ->
            val entry = checkNotNull(jar.getJarEntry(connection.entryName)) { "Missing bundled Block Delta pack" }
            val target = cache.resolve("blockdelta-${entry.crc.toString(16)}.zip")
            if (!Files.isRegularFile(target) || Files.size(target) != entry.size) {
                Files.createDirectories(cache)
                target.atomicWrite { temporary ->
                    jar.getInputStream(entry).use { data ->
                        check(Files.copy(data, temporary, StandardCopyOption.REPLACE_EXISTING) == entry.size) {
                            "Incomplete bundled Block Delta pack"
                        }
                    }
                }
            }
            target
        }
    }
}
