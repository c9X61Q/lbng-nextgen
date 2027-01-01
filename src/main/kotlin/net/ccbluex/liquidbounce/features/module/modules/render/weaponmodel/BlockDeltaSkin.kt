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
import org.joml.Matrix4f
import org.joml.Vector3f
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.div

/** Reads a first-person weapon mesh, materials and animation tracks from a locally installed Block Delta pack. */
internal class BlockDeltaSkin(
    val meshes: List<Mesh>,
    val textures: List<Texture>,
    val skeleton: Skeleton,
    val tracks: BlockDeltaTracks?,
    val props: List<Prop>,
) {
    class Texture(val base: ByteArray, val mask: ByteArray?, val cutoff: Float?, val opaque: Boolean, val translucent: Boolean)

    class Prop(
        val meshes: List<Mesh>,
        val skeleton: Skeleton,
        val tracks: Map<String, BlockDeltaTracks.Clip>,
        val windows: Map<String, ClosedFloatingPointRange<Float>>,
    )

    private data class Material(
        val base: Path, val mask: Path?, val cutoff: Float?, val opaque: Boolean, val translucent: Boolean,
    )

    class Mesh(
        val vertices: FloatArray,
        val indices: IntArray,
        val textureIndex: Int,
        private val joints: ShortArray,
        private val weights: FloatArray,
    ) {
        private val skinned = vertices.copyOf()

        fun skin(matrices: Array<Matrix4f>): FloatArray {
            val position = Vector3f()
            val normal = Vector3f()
            val transformed = Vector3f()
            for (vertex in 0 until vertices.size / VERTEX_STRIDE) {
                val offset = vertex * VERTEX_STRIDE
                position.zero()
                normal.zero()
                var sum = 0f
                for (influence in 0 until INFLUENCES) {
                    val slot = vertex * INFLUENCES + influence
                    val weight = weights[slot]
                    val matrix = matrices.getOrNull(joints[slot].toInt()) ?: continue
                    if (weight <= 0f) continue
                    transformed.set(vertices[offset], vertices[offset + 1], vertices[offset + 2])
                    position.fma(weight, matrix.transformPosition(transformed))
                    transformed.set(vertices[offset + 3], vertices[offset + 4], vertices[offset + 5])
                    normal.fma(weight, matrix.transformDirection(transformed))
                    sum += weight
                }
                if (sum > 0f) {
                    position.div(sum)
                    skinned[offset] = position.x
                    skinned[offset + 1] = position.y
                    skinned[offset + 2] = position.z
                    if (normal.lengthSquared() > 1e-8f) normal.normalize()
                    skinned[offset + 3] = normal.x
                    skinned[offset + 4] = normal.y
                    skinned[offset + 5] = normal.z
                }
            }
            return skinned
        }
    }

    class Skeleton(private val parent: IntArray, private val inverseBind: Array<Matrix4f>) {
        private val transforms = Array(parent.size) { Matrix4f() }
        private val skinMatrices = Array(parent.size) { Matrix4f() }

        fun sample(clip: BlockDeltaTracks.Clip?, seconds: Float, loop: Boolean): Array<Matrix4f>? {
            if (transforms.isEmpty() || clip == null || !clip.sampleBones(seconds, loop, transforms)) {
                return null
            }
            for (index in transforms.indices) {
                val transform = transforms[index]
                val parentIndex = parent[index]
                if (parentIndex in 0 until index) transforms[parentIndex].mul(transform, transform)
                transform.mul(inverseBind[index], skinMatrices[index])
            }
            return skinMatrices
        }
    }

    companion object {
        private const val MESH_MAGIC = 0x52424D31 // RBM1
        private const val VERTEX_STRIDE = 8 // position, normal, UV
        private const val INFLUENCES = 4
        private const val MAX_VERTICES = 350_000
        private const val MAX_INDICES = 1_500_000
        private const val MAX_MODEL_BYTES = 32 * 1024 * 1024
        private const val MAX_TEXTURE_BYTES = 64 * 1024 * 1024
        private const val MAX_METADATA_BYTES = 256 * 1024
        private const val MAX_TRACK_BYTES = 32 * 1024 * 1024
        private const val MAX_TEXTURE_DIMENSION = 4096
        private const val MAX_TOTAL_PIXELS = 32 * 1024 * 1024
        private const val ARCHIVE = "blockdelta-config-assets.zip"
        private val roots = listOf("", "blockdelta", "assets/blockdelta", "augustus/blockdelta",
            "config/augustus/blockdelta", "config/model/blockdelta")

        fun load(gameDirectory: Path, selection: String, configuredPath: String): BlockDeltaSkin? {
            val models = gameDirectory / "config/model"
            val path = configuredPath.trimPackPath()
            if (path.isNotEmpty()) {
                return loadFrom(gameDirectory.resolve(path), selection)
            }

            val override = models / "blockdelta_path.txt"
            if (Files.isRegularFile(override)) {
                val overridePath = readBytes(override, MAX_METADATA_BYTES).decodeToString().trimPackPath()
                if (overridePath.isNotEmpty()) {
                    loadFrom(gameDirectory.resolve(overridePath), selection)?.let { return it }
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
            val textures = mutableListOf<Texture>()
            val textureIndices = mutableMapOf<Material, Int>()
            var textureBytesLeft = MAX_TEXTURE_BYTES
            var texturePixelsLeft = MAX_TOTAL_PIXELS

            fun readTexture(path: Path): ByteArray {
                val bytes = readBytes(path, textureBytesLeft)
                textureBytesLeft -= bytes.size
                val info = PngInfo.fromBytes(bytes)
                require(info.width() in 1..MAX_TEXTURE_DIMENSION && info.height() in 1..MAX_TEXTURE_DIMENSION) {
                    "Invalid Block Delta texture size"
                }
                texturePixelsLeft -= info.width() * info.height()
                require(texturePixelsLeft >= 0) { "Block Delta textures exceed the decoded size limit" }
                return bytes
            }

            fun textureFor(name: String): Int {
                val flags = effects?.objectOrNull("materials")?.let { it.objectOrNull(name) ?: it.objectOrNull(name.lowercase()) }
                val base = findTexture(root, textureDir, name, manifest, flags)
                    ?: throw IOException("Missing a base texture for material $name")
                val mask = if (flags?.booleanOrNull("opacityFromMraAlpha") == true) {
                    val bound = flags.objectOrNull("bindings")?.stringOrNull("mra")
                    listOfNotNull(bound, "${name}_mra", "mra").firstNotNullOfOrNull { within(root, textureDir / "$it.png") }
                } else null
                val cutoff = mask?.let { flags?.get("alphaCutoff")?.asFloat ?: 0.1f }
                val translucent = flags?.booleanOrNull("translucent") == true ||
                    flags?.stringOrNull("profile") in setOf("glass", "hologram", "motion_blur")
                val opaque = mask == null && flags?.booleanOrNull("baseAlphaIsOpacity") == false && !translucent
                val material = Material(base, mask, cutoff, opaque, translucent)
                return textureIndices.getOrPut(material) {
                    textures.add(Texture(readTexture(base), mask?.let(::readTexture), cutoff, opaque, translucent))
                    textures.lastIndex
                }
            }

            val (skeleton, meshes) = readModel(model, ::textureFor)
            val tracks = if (model.fileName.toString() == "first_person.bin") {
                within(root, weapon / "hands.bin")?.let {
                    val hands = readBytes(it, MAX_TRACK_BYTES)
                    val bones = within(root, weapon / "animations.bin")?.let { readBytes(it, MAX_TRACK_BYTES) }
                    val sheathed = readJson(root, weapon / "forms.json")?.stringOrNull("default") == "sheathed"
                    BlockDeltaTracks.read(hands, bones, sheathed)
                }
            } else null
            val props = if (tracks == null) emptyList() else readProps(root, weapon, ::textureFor)
            return BlockDeltaSkin(meshes, textures, skeleton, tracks, props)
        }

        private fun readProps(root: Path, weapon: Path, textureFor: (String) -> Int): List<Prop> {
            val props = readJson(root, weapon / "props.json")?.objectOrNull("props") ?: return emptyList()
            require(props.size() <= 16) { "Too many Block Delta viewmodel props" }
            return props.entrySet().mapNotNull { (_, value) ->
                val prop = value as? JsonObject ?: return@mapNotNull null
                val resource = prop.stringOrNull("resourceRoot") ?: return@mapNotNull null
                val folder = weapon / resource
                val model = within(weapon, folder / "model.bin") ?: return@mapNotNull null
                val windows = prop.objectOrNull("clips")?.entrySet()?.associate { (clip, interval) ->
                    val window = interval.asJsonObject
                    clip to (window.get("start").asFloat..window.get("end").asFloat)
                }.orEmpty()
                val (skeleton, meshes) = readModel(model, textureFor)
                val tracks = within(weapon, folder / "animations.bin")?.let {
                    BlockDeltaTracks.readBones(readBytes(it, MAX_TRACK_BYTES))
                }.orEmpty()
                Prop(meshes, skeleton, tracks, windows)
            }
        }

        private fun readModel(model: Path, textureFor: (String) -> Int): Pair<Skeleton, List<Mesh>> {
            val bytes = readBytes(model, MAX_MODEL_BYTES)
            return DataInputStream(BufferedInputStream(bytes.inputStream())).use { input ->
                require(input.readInt() == MESH_MAGIC) { "Not a Block Delta RBM1 mesh" }
                readSkeleton(input) to readMeshes(input, textureFor)
            }
        }

        private fun findTexture(
            root: Path,
            dir: Path,
            material: String,
            manifest: JsonObject?,
            flags: JsonObject?,
        ): Path? {
            val name = material.lowercase()
            val bindings = flags?.objectOrNull("bindings")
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

        private fun readSkeleton(input: DataInputStream): Skeleton {
            val parents = IntArray(input.readCount(512))
            val inverseBind = Array(parents.size) { index ->
                input.readUTF() // bone name
                parents[index] = input.readInt()
                input.skipNBytes(10L * Float.SIZE_BYTES) // bind TRS
                Matrix4f().set(FloatArray(16) { input.readFiniteFloat() })
            }
            return Skeleton(parents, inverseBind)
        }

        private fun readMeshes(input: DataInputStream, textureFor: (String) -> Int): List<Mesh> {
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
                    val joints = ShortArray(vertexCount * INFLUENCES)
                    val weights = FloatArray(joints.size)
                    for (vertex in 0 until vertexCount) {
                        repeat(VERTEX_STRIDE) { component ->
                            vertices[vertex * VERTEX_STRIDE + component] = input.readFiniteFloat()
                        }
                        repeat(INFLUENCES) { joints[vertex * INFLUENCES + it] = input.readShort() }
                        repeat(INFLUENCES) { weights[vertex * INFLUENCES + it] = input.readFiniteFloat() }
                    }
                    val indices = IntArray(indexCount) {
                        input.readInt().also { require(it in 0 until vertexCount) { "Invalid Block Delta mesh index" } }
                    }
                    if (indices.isNotEmpty()) {
                        add(Mesh(vertices, indices, textureFor(material), joints, weights))
                    }
                }
            }
            require(meshes.isNotEmpty()) { "Empty Block Delta mesh" }
            return meshes
        }

        private fun DataInputStream.readFiniteFloat() = readFloat().also {
            require(it.isFinite()) { "Invalid Block Delta mesh component" }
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

        private fun JsonObject.booleanOrNull(key: String) = (get(key) as? JsonPrimitive)
            ?.takeIf { it.isBoolean }?.asBoolean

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

internal fun String.trimPackPath(): String = trim().removeSurrounding("\"").removeSurrounding("'").trim()
