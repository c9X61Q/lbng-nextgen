/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.hud.live2d

import com.google.gson.JsonParser
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption
import java.util.zip.ZipFile
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension

internal enum class BongoCatModelMode(val folder: String) {
    STANDARD("standard"), KEYBOARD("keyboard"), GAMEPAD("gamepad");

    companion object {
        fun read(root: Path): BongoCatModelMode? = root.resolve(".bongocat-mode")
            .takeIf { Files.isRegularFile(it, NOFOLLOW_LINKS) && Files.size(it) <= 16 }
            ?.let(Files::readString)?.trim()?.let { name -> entries.firstOrNull { it.folder == name } }
    }
}

/** Stages the chosen assets before exposing the model in ClickGUI. */
internal object BongoCatModelImport {
    private const val MAX_FILES = 2048
    private const val MAX_BYTES = 256L * 1024 * 1024
    private const val DISCOVERY_DEPTH = 6
    private val assetTypes = setOf("json", "moc3", "png", "ogg", "flac", "wav")

    @Synchronized
    fun install(source: Path, models: Path): Path {
        Files.createDirectories(models)
        val workspace = Files.createTempDirectory(models, ".import-")
        try {
            val input = if (Files.isDirectory(source, NOFOLLOW_LINKS)) source else {
                val expanded = Files.createDirectory(workspace.resolve("archive"))
                unpack(source, expanded)
                expanded
            }
            val output = Files.createDirectory(workspace.resolve("model"))
            val packageRoot = Files.find(input, DISCOVERY_DEPTH, { path, attrs ->
                attrs.isDirectory && Files.isRegularFile(path.resolve("config.json"), NOFOLLOW_LINKS) &&
                    Files.isDirectory(path.resolve("img"), NOFOLLOW_LINKS)
            }).use { it.findFirst().orElse(null) }
            if (packageRoot == null) {
                val manifest = findManifest(input) ?: error("No Live2D model3.json found")
                copyModel(manifest, output)
            } else {
                BongoCatMverImport.convert(packageRoot, output, ::copyModel)
            }
            val base = (if (input == source) source.name else source.nameWithoutExtension)
                .trim().trimStart('.').ifBlank { "BongoCat" }
            val names = Files.list(models).use { files -> files.map { it.name.lowercase() }.toList().toHashSet() }
            val destination = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }
                .first { it.lowercase() !in names }.let(models::resolve)
            return Files.move(output, destination, ATOMIC_MOVE)
        } finally {
            remove(workspace)
        }
    }

    fun remove(directory: Path) {
        Files.walk(directory).use { files -> files.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }

    fun findManifest(root: Path): Path? = Files.find(root, DISCOVERY_DEPTH, { path, attrs ->
        attrs.isRegularFile && path.name.endsWith(".model3.json", ignoreCase = true)
    }).use { files -> files.min(compareBy<Path> { it.nameCount }.thenBy { it }).orElse(null) }

    private fun copyModel(manifest: Path, destination: Path) {
        val root = manifest.parent
        val realRoot = root.toRealPath()
        val settings = Files.newBufferedReader(manifest).use { JsonParser.parseReader(it).asJsonObject }
        val references = settings.getAsJsonObject("FileReferences") ?: error("Missing model file references")
        val textures = references.getAsJsonArray("Textures") ?: error("Missing model textures")
        require(!textures.isEmpty) { "The model contains no textures" }
        val required = listOf(references.get("Moc")?.asString ?: error("Missing model geometry")) +
            textures.map { it.asString }
        for (name in required) {
            val file = root.resolve(name.replace('\\', '/')).normalize()
            require(file.startsWith(root) && Files.isRegularFile(file) && file.toRealPath().startsWith(realRoot)) {
                "Missing or invalid model file: $name"
            }
        }
        Files.createDirectories(destination)
        var remaining = MAX_BYTES
        Files.walk(root, DISCOVERY_DEPTH).use { paths ->
            val files = paths.filter {
                Files.isRegularFile(it, NOFOLLOW_LINKS) && (it.extension.lowercase() in assetTypes ||
                    it.name == ".bongocat-mode" || it.name == ".bongo-cat-mver.json")
            }.limit(MAX_FILES + 1L).toList()
            require(files.size <= MAX_FILES) { "Too many model files" }
            for (file in files) {
                val target = destination.resolve(root.relativize(file))
                Files.createDirectories(target.parent)
                remaining = Files.newInputStream(file).use { copy(it, target, remaining) }
            }
        }
    }

    private fun unpack(source: Path, destination: Path) {
        ZipFile(source.toFile()).use { zip ->
            require(zip.size() <= MAX_FILES) { "Too many files in the model archive" }
            var remaining = MAX_BYTES
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val relative = Path.of(entry.name.replace('\\', '/'))
                val target = destination.resolve(relative).normalize()
                require(!relative.isAbsolute && target.startsWith(destination) && target != destination) {
                    "Invalid model archive entry: ${entry.name}"
                }
                Files.createDirectories(target.parent)
                remaining = zip.getInputStream(entry).use { copy(it, target, remaining) }
            }
        }
    }

    private fun copy(input: InputStream, target: Path, budget: Long): Long {
        var remaining = budget
        Files.newOutputStream(target, StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE).use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                remaining -= read
                require(remaining >= 0) { "The model package exceeds 256 MiB" }
                output.write(buffer, 0, read)
            }
        }
        return remaining
    }
}
