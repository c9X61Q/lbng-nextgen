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

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import net.minecraft.util.PngInfo
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.div

/** Reads the bind-pose mesh and base-color textures from a locally installed Block Delta pack. */
internal class BlockDeltaSkin(val meshes: List<Mesh>, val textures: List<ByteArray>) {
    class Mesh(val vertices: FloatArray, val indices: IntArray, val textureIndex: Int)

    companion object {
        private const val MESH_MAGIC = 0x52424D31 // RBM1
        private const val VERTEX_STRIDE = 8 // position, normal, UV
        private const val MAX_VERTICES = 350_000
        private const val MAX_INDICES = 1_500_000
        private const val MAX_MODEL_BYTES = 32 * 1024 * 1024
        private const val MAX_TEXTURE_BYTES = 24 * 1024 * 1024
        private const val MAX_METADATA_BYTES = 256 * 1024
        private const val MAX_TEXTURE_DIMENSION = 4096
        private const val MAX_TOTAL_PIXELS = 16 * 1024 * 1024
        private const val ARCHIVE = "blockdelta-config-assets.zip"
        private val roots = listOf("", "blockdelta", "assets/blockdelta", "augustus/blockdelta",
            "config/augustus/blockdelta", "config/model/blockdelta")

        fun load(gameDirectory: Path, selection: String, configuredPath: String): BlockDeltaSkin? {
            val models = gameDirectory / "config/model"
            if (configuredPath.isNotBlank()) {
                return loadFrom(gameDirectory.resolve(configuredPath), selection)
            }

            val override = models / "blockdelta_path.txt"
            if (Files.isRegularFile(override)) {
                val path = readBytes(override, MAX_METADATA_BYTES).decodeToString().trim()
                if (path.isNotEmpty()) {
                    loadFrom(gameDirectory.resolve(path), selection)?.let { return it }
                }
            }
            return loadFrom(models, selection) ?: loadFrom(models / ARCHIVE, selection)
        }

        private fun loadFrom(pack: Path, selection: String): BlockDeltaSkin? = when {
            Files.isDirectory(pack) -> loadAtRoot(pack, selection)
            Files.isRegularFile(pack) -> FileSystems.newFileSystem(pack).use { zip ->
                loadAtRoot(zip.getPath("/"), selection)
            }
            else -> null
        }

        private fun loadAtRoot(pack: Path, selection: String): BlockDeltaSkin? {
            for (prefix in roots) {
                val root = pack.resolve(prefix)
                val weapon = root / "weapon" / selection
                val model = within(root, weapon / "first_person.bin")
                    ?: within(root, weapon / "world.bin")
                    ?: continue
                return loadModel(root, weapon, model, selection)
            }
            return null
        }

        private fun loadModel(root: Path, weapon: Path, model: Path, selection: String): BlockDeltaSkin {
            val textureDir = root / "textures/weapon" / selection
            val manifest = readJson(root, weapon / "manifest.json")
            val effects = readJson(root, weapon / "effects.json")
            val textures = mutableListOf<ByteArray>()
            val textureIndices = mutableMapOf<Path, Int>()
            var textureBytesLeft = MAX_TEXTURE_BYTES
            var texturePixelsLeft = MAX_TOTAL_PIXELS

            fun textureFor(material: String): Int {
                val texture = findTexture(root, textureDir, material, manifest, effects)
                    ?: throw IOException("Missing a base texture for material $material")
                return textureIndices.getOrPut(texture) {
                    val bytes = readBytes(texture, textureBytesLeft)
                    textureBytesLeft -= bytes.size
                    val info = PngInfo.fromBytes(bytes)
                    require(info.width() in 1..MAX_TEXTURE_DIMENSION && info.height() in 1..MAX_TEXTURE_DIMENSION) {
                        "Invalid Block Delta texture size"
                    }
                    texturePixelsLeft -= info.width() * info.height()
                    require(texturePixelsLeft >= 0) { "Block Delta textures exceed the decoded size limit" }
                    textures.add(bytes)
                    textures.lastIndex
                }
            }

            val bytes = readBytes(model, MAX_MODEL_BYTES)
            val meshes = DataInputStream(BufferedInputStream(bytes.inputStream())).use { input ->
                readModel(input, ::textureFor)
            }
            return BlockDeltaSkin(meshes, textures)
        }

        private fun findTexture(
            root: Path,
            dir: Path,
            material: String,
            manifest: JsonObject?,
            effects: JsonObject?,
        ): Path? {
            val name = material.lowercase()
            val materialEffects = effects?.objectOrNull("materials")
            val bindings = (materialEffects?.objectOrNull(material) ?: materialEffects?.objectOrNull(name))
                ?.objectOrNull("bindings")
            val explicitPath = manifest?.get("textures")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.asSequence()?.filterIsInstance<JsonObject>()
                ?.firstOrNull { it.stringOrNull("material") == material }?.stringOrNull("file")
            val candidates = buildList {
                if (name == "screen") {
                    add(dir / "screen02.png")
                    add(dir / "screen01.png")
                }
                bindings?.stringOrNull("blade")?.let { add(dir / "$it.png") }
                add(dir / "${material}_blade.png")
                add(dir / "${name}_blade.png")
                add(dir / "$material.png")
                add(dir / "$name.png")
                explicitPath?.let { add(root / it) }
                add(dir / "blade.png")
            }
            return candidates.firstNotNullOfOrNull { within(root, it) }
        }

        private fun readModel(input: DataInputStream, textureFor: (String) -> Int): List<Mesh> {
            require(input.readInt() == MESH_MAGIC) { "Not a Block Delta RBM1 mesh" }
            repeat(input.readCount(512)) {
                input.readUTF() // bone name
                input.skipNBytes(Int.SIZE_BYTES + 26L * Float.SIZE_BYTES) // parent, bind TRS, inverse bind matrix
            }

            var remainingVertices = MAX_VERTICES
            var remainingIndices = MAX_INDICES
            val meshes = buildList {
                repeat(input.readCount(512)) {
                    val material = input.readUTF()
                    val vertexCount = input.readCount(remainingVertices)
                    val indexCount = input.readCount(remainingIndices)
                    require(indexCount % 3 == 0) { "Incomplete Block Delta mesh triangle" }
                    remainingVertices -= vertexCount
                    remainingIndices -= indexCount
                    val vertices = FloatArray(vertexCount * VERTEX_STRIDE)
                    for (vertex in 0 until vertexCount) {
                        repeat(VERTEX_STRIDE) { component ->
                            val value = input.readFloat()
                            require(value.isFinite()) { "Invalid Block Delta vertex" }
                            vertices[vertex * VERTEX_STRIDE + component] = value
                        }
                        input.skipNBytes(4L * (Short.SIZE_BYTES + Float.SIZE_BYTES)) // joint indices and weights
                    }
                    val indices = IntArray(indexCount) {
                        input.readInt().also { require(it in 0 until vertexCount) { "Invalid Block Delta mesh index" } }
                    }
                    if (indices.isNotEmpty()) {
                        add(Mesh(vertices, indices, textureFor(material)))
                    }
                }
            }
            require(meshes.isNotEmpty()) { "Empty Block Delta mesh" }
            return meshes
        }

        private fun DataInputStream.readCount(maximum: Int) = readInt().also {
            require(it in 0..maximum) { "Invalid Block Delta mesh count" }
        }

        private fun readJson(root: Path, path: Path): JsonObject? = within(root, path)?.let {
            JsonParser.parseString(readBytes(it, MAX_METADATA_BYTES).decodeToString()).asJsonObject
        }

        private fun JsonObject.objectOrNull(key: String) = get(key) as? JsonObject

        private fun JsonObject.stringOrNull(key: String) = (get(key) as? JsonPrimitive)
            ?.takeIf { it.isString }?.asString

        private fun readBytes(path: Path, max: Int): ByteArray = Files.newInputStream(path).use {
            it.readNBytes(max + 1).also { bytes -> require(bytes.size <= max) { "Block Delta asset is too large" } }
        }

        private fun within(root: Path, path: Path): Path? {
            val candidate = path.normalize()
            if (!candidate.startsWith(root.normalize()) || !Files.isRegularFile(candidate)) {
                return null
            }
            return candidate.toRealPath().takeIf { it.startsWith(root.toRealPath()) }
        }
    }
}
