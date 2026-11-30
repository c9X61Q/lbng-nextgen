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

import com.mojang.blaze3d.platform.NativeImage
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.resources.Identifier
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

internal interface Live2DSource {
    val settings: Identifier
    fun sibling(path: String): Identifier
    fun open(location: Identifier): InputStream
    fun artwork(directory: String): Map<Identifier, NativeImage>
}

internal class ResourceLive2DSource(override val settings: Identifier) : Live2DSource {
    override fun sibling(path: String): Identifier {
        val directory = settings.path.substringBeforeLast('/', "")
        return Identifier.fromNamespaceAndPath(settings.namespace, "$directory/$path")
    }

    override fun open(location: Identifier): InputStream =
        mc.resourceManager.getResource(location).orElseThrow {
            IllegalStateException("missing $location")
        }.open()

    override fun artwork(directory: String): Map<Identifier, NativeImage> =
        mc.resourceManager.listResources("$directory/resources") {
            it.namespace == settings.namespace && it.path.endsWith(".png") &&
                it.path != "$directory/resources/cover.png"
        }.toSortedMap().mapValues { (_, resource) -> resource.open().use(NativeImage::read) }
}

internal class FileLive2DSource(private val file: Path) : Live2DSource {
    private val absoluteFile = file.toAbsolutePath().normalize()
    private val directoryPath = absoluteFile.parent
    private val locations = HashMap<Identifier, Path>()

    override val settings: Identifier = Identifier.fromNamespaceAndPath(
        "liquidbounce",
        "live2d/external/${UUID.nameUUIDFromBytes(absoluteFile.toString().toByteArray())}/cat.model3.json",
    )

    init {
        locations[settings] = absoluteFile
    }

    override fun sibling(path: String): Identifier {
        val resolved = directoryPath.resolve(path.replace('\\', '/')).normalize()
        require(resolved.startsWith(directoryPath)) { "Model reference leaves its directory: $path" }
        val relative = directoryPath.relativize(resolved).joinToString("/") { it.toString() }.lowercase()
        val location = Identifier.fromNamespaceAndPath(
            settings.namespace,
            "${settings.path.substringBeforeLast('/')}/$relative",
        )
        locations[location] = resolved
        return location
    }

    override fun open(location: Identifier): InputStream =
        Files.newInputStream(locations[location] ?: error("Unregistered model resource $location"))

    override fun artwork(directory: String): Map<Identifier, NativeImage> {
        val resources = directoryPath.resolve("resources")
        if (!Files.isDirectory(resources)) return emptyMap()
        val images = Files.walk(resources).use { paths ->
            paths.filter {
                Files.isRegularFile(it) && it.fileName.toString().endsWith(".png", ignoreCase = true) &&
                    it.fileName.toString() != "cover.png"
            }.toList()
        }.sortedBy { resources.relativize(it).toString() }
        return images.associateTo(sortedMapOf()) { path ->
            val relative = resources.relativize(path).joinToString("/") { it.toString() }
            val location = sibling("resources/$relative")
            location to Files.newInputStream(path).use(NativeImage::read)
        }
    }
}
