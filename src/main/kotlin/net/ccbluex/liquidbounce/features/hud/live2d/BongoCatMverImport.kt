/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.hud.live2d

import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.imageio.ImageIO

/** Converts Mver's numbered hand and keyboard images into layers addressed by input name. */
internal object BongoCatMverImport {
    fun convert(root: Path, output: Path, copyModel: (Path, Path) -> Unit) {
        val config = Files.newBufferedReader(root.resolve("config.json")).use { JsonParser.parseReader(it).asJsonObject }
        var imported = false
        for (mode in BongoCatModelMode.entries) {
            val assets = root.resolve("img").resolve(mode.folder)
            val input = config.getAsJsonObject(mode.folder) ?: continue
            if (!Files.isDirectory(assets, NOFOLLOW_LINKS)) continue
            val shared = root.resolve("Resources/cat")
            val manifest = listOf(assets.resolve("cat_model"), assets, shared).firstNotNullOfOrNull { folder ->
                folder.takeIf { Files.isDirectory(it, NOFOLLOW_LINKS) }?.let(BongoCatModelImport::findManifest)
            } ?: error("Missing Live2D model for Mver ${mode.folder}")
            val destination = output.resolve(mode.folder)
            copyModel(manifest, destination)
            writeInputLayers(assets, destination.resolve("resources"), mode, input)
            writeShortcuts(destination, manifest, mode, input)
            Files.writeString(destination.resolve(".bongocat-mode"), mode.folder)
            imported = true
        }
        require(imported) { "No supported modes in this Mver package" }
    }

    private fun JsonObject.matrix(name: String): List<List<Int>> = getAsJsonArray(name)?.map { row ->
        row.asJsonArray.map { it.asInt }
    }.orEmpty()

    private fun writeShortcuts(destination: Path, manifest: Path, mode: BongoCatModelMode, input: JsonObject) {
        val references = Files.newBufferedReader(manifest).use { JsonParser.parseReader(it).asJsonObject }
            .getAsJsonObject("FileReferences")
        val groups = references.getAsJsonObject("Motions")
        val bindings = JsonArray()
        val gamepad = mode == BongoCatModelMode.GAMEPAD && input.get("input_mode")?.asInt != 0
        val fields = listOf("l2d_expression" to null, "l2d_motion" to "CAT_motion",
            "l2d_motion_lockhand" to "CAT_motion_lock")
        for ((field, group) in fields) {
            val rows = input.matrix(field)
            val entries = if (group == null) references.getAsJsonArray("Expressions") else groups?.getAsJsonArray(group)
            require(group == null || rows.isEmpty() || entries != null) { "Missing Live2D motion group: $group" }
            rows.take(entries?.size() ?: 0).forEachIndexed { index, codes ->
                val shortcut = requireNotNull(shortcut(codes, gamepad)) { "Invalid Mver shortcut in $field at $index" }
                bindings.add(JsonObject().apply {
                    addProperty("kind", if (group == null) "expression" else "motion")
                    if (group != null) addProperty("group", group)
                    addProperty("index", index)
                    addProperty("shortcut", shortcut)
                })
            }
        }
        if (!bindings.isEmpty) Files.writeString(destination.resolve(BONGO_CAT_MVER_METADATA), JsonObject().apply {
            addProperty("version", 1)
            add("bindings", bindings)
        }.toString())
    }

    private fun shortcut(codes: List<Int>, gamepad: Boolean): String? {
        val single = codes.singleOrNull()
        if (gamepad && single != null && single in gamepadKeys.indices) return "Gamepad:${gamepadKeys[single]}"
        val key = codes.filterNot { it in 16..18 }.singleOrNull() ?: return null
        val name = keyNames(key, 1, 1).singleOrNull() ?: return null
        return buildString {
            if (17 in codes) append("Control+")
            if (16 in codes) append("Shift+")
            if (18 in codes) append("Alt+")
            append(when (name) {
                "Return" -> "Enter"
                "UpArrow", "DownArrow", "LeftArrow", "RightArrow" -> "Arrow" + name.removeSuffix("Arrow")
                else -> if (name.length == 4 && (name.startsWith("Key") || name.startsWith("Num"))) name.last().toString()
                    else name
            })
        }
    }

    private fun writeInputLayers(assets: Path, output: Path, mode: BongoCatModelMode, input: JsonObject) {
        val left = if (mode == BongoCatModelMode.STANDARD) "hand" else "lefthand"
        val groups = listOf(left to "left-keys", "righthand" to "right-keys")
        val rows = groups.map { (group, _) -> input.matrix(group) }
        val counts = rows.flatten().flatten().groupingBy { it }.eachCount()
        val seen = HashMap<Int, Int>()
        val keyboard = input.matrix("keyboard")
        val controller = mode == BongoCatModelMode.GAMEPAD && input.get("input_mode")?.asInt != 0
        for ((index, group) in groups.withIndex()) {
            val (handFolder, layerFolder) = group
            val destination = Files.createDirectories(output.resolve(layerFolder))
            for ((imageIndex, codes) in rows[index].withIndex()) {
                val hand = assets.resolve("$handFolder/$imageIndex.png")
                for (code in codes) {
                    val occurrence = seen.merge(code, 1, Int::plus) ?: 1
                    if (!Files.isRegularFile(hand, NOFOLLOW_LINKS)) continue
                    val base = assets.resolve("keyboard/${keyboard.indexOfFirst { code in it }}.png")
                        .takeIf { Files.isRegularFile(it, NOFOLLOW_LINKS) }
                    val names = if (controller) listOfNotNull(gamepadKeys.getOrNull(code)) else
                        keyNames(code, occurrence, counts.getValue(code))
                    for (name in names) writeLayer(hand, base, destination.resolve("${name.lowercase()}.png"))
                }
            }
        }
    }

    private fun writeLayer(hand: Path, keyboard: Path?, target: Path) {
        if (keyboard == null) {
            Files.copy(hand, target, REPLACE_EXISTING)
            return
        }
        val base = checkNotNull(ImageIO.read(keyboard.toFile())) { "Cannot read Mver keyboard image" }
        val top = checkNotNull(ImageIO.read(hand.toFile())) { "Cannot read Mver hand image" }
        val combined = BufferedImage(maxOf(base.width, top.width), maxOf(base.height, top.height),
            BufferedImage.TYPE_INT_ARGB)
        val paint = combined.createGraphics()
        try {
            paint.drawImage(base, 0, 0, null)
            paint.drawImage(top, 0, 0, null)
        } finally {
            paint.dispose()
        }
        check(ImageIO.write(combined, "png", target.toFile()))
    }

    private fun keyNames(code: Int, occurrence: Int, total: Int): List<String> = when (code) {
        in 48..57 -> listOf("Num${code.toChar()}")
        in 65..90 -> listOf("Key${code.toChar()}")
        in 96..105 -> listOf("Kp${code - 96}")
        in 112..123 -> listOf("F${code - 111}")
        in 16..18 -> modifiers[code - 16].let { if (total == 1) it else listOf(it[(occurrence - 1).coerceAtMost(1)]) }
        else -> listOfNotNull(keyboardKeys[code])
    }

    private val modifiers = listOf(listOf("ShiftLeft", "ShiftRight"), listOf("ControlLeft", "ControlRight"),
        listOf("Alt", "AltGr"))
    private val keyboardKeys = mapOf(
        8 to "Backspace", 9 to "Tab", 13 to "Return", 19 to "Pause", 20 to "CapsLock", 27 to "Escape",
        32 to "Space", 33 to "PageUp", 34 to "PageDown", 35 to "End", 36 to "Home", 37 to "LeftArrow",
        38 to "UpArrow", 39 to "RightArrow", 40 to "DownArrow", 44 to "PrintScreen", 45 to "Insert", 46 to "Delete",
        91 to "Meta", 92 to "Meta", 93 to "Apps", 106 to "KpMultiply", 107 to "KpPlus", 109 to "KpMinus",
        110 to "KpDecimal", 111 to "KpDivide", 144 to "NumLock", 145 to "ScrollLock", 186 to "Semicolon",
        187 to "Equal", 188 to "Comma", 189 to "Minus", 190 to "Period", 191 to "Slash", 192 to "BackQuote",
        219 to "BracketLeft", 220 to "Backslash", 221 to "BracketRight", 222 to "Quote",
    )
    private val gamepadKeys = listOf(
        "South", "East", "West", "North", "LeftTrigger", "RightTrigger", "LeftTrigger2", "RightTrigger2",
        "LeftThumb", "RightThumb", "DPadLeft", "DPadRight", "DPadUp", "DPadDown", "Start", "Select",
    )
}
