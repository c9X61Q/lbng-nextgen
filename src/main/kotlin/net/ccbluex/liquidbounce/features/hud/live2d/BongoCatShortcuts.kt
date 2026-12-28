/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.hud.live2d

import com.google.gson.JsonParser
import net.ccbluex.liquidbounce.utils.input.InputBind.Modifier
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal const val BONGO_CAT_MVER_METADATA = ".bongo-cat-mver.json"

internal data class BongoCatBehavior(val name: String, val motion: Boolean) {
    fun play(pet: DeskPetAnimator) {
        if (motion) pet.playMotion(name) else pet.playExpression(name)
    }
}

internal class BongoCatShortcuts(settings: Path?) {
    private data class Chord(val name: String, val modifiers: Set<Modifier> = emptySet(), val gamepad: Boolean = false) {
        companion object {
            fun parse(value: String): Chord? {
                if (value.startsWith("Gamepad:")) return Chord(value.substringAfter(':'), gamepad = true)
                val parts = value.split('+')
                val modifiers = parts.dropLast(1).map { part ->
                    Modifier.entries.firstOrNull { it.tag.equals(part, ignoreCase = true) } ?: return null
                }.toSet()
                val key = parts.last().let { name ->
                    when {
                        name == "Enter" -> "Return"
                        name.startsWith("Arrow") -> name.removePrefix("Arrow") + "Arrow"
                        name.length == 1 && name[0] in 'A'..'Z' -> "Key" + name
                        name.length == 1 && name[0] in '0'..'9' -> "Num" + name
                        else -> name
                    }
                }
                return Chord(key.lowercase(), modifiers)
            }
        }
    }

    private val bindings = settings?.let { runCatching { read(it) }.getOrNull() }.orEmpty()

    fun keyboard(key: String, mods: Int): List<BongoCatBehavior> {
        if (bindings.isEmpty()) return emptyList()
        return bindings[Chord(key.lowercase(), Modifier.entries.filterTo(HashSet()) { it.isActive(mods) })].orEmpty()
    }

    fun gamepad(key: String): List<BongoCatBehavior> = bindings[Chord(key, gamepad = true)].orEmpty()

    private fun read(settings: Path): Map<Chord, List<BongoCatBehavior>> {
        val metadata = settings.resolveSibling(BONGO_CAT_MVER_METADATA)
        if (!Files.isRegularFile(metadata, NOFOLLOW_LINKS) || Files.size(metadata) > 256 * 1024) return emptyMap()
        val entries = Files.newBufferedReader(metadata).use { JsonParser.parseReader(it).asJsonObject }
            .getAsJsonArray("bindings") ?: return emptyMap()
        val expressions = Files.newBufferedReader(settings).use { JsonParser.parseReader(it).asJsonObject }
            .getAsJsonObject("FileReferences").getAsJsonArray("Expressions")
        return entries.mapNotNull { node ->
            val entry = node.asJsonObject
            val index = entry.get("index")?.asInt ?: return@mapNotNull null
            val behavior = when (entry.get("kind")?.asString) {
                "expression" -> expressions?.takeIf { index in 0 until it.size() }?.get(index)
                    ?.asJsonObject?.get("Name")?.asString
                    ?.let { BongoCatBehavior(it, false) }
                "motion" -> entry.get("group")?.asString?.let { BongoCatBehavior("${it}_$index", true) }
                else -> null
            } ?: return@mapNotNull null
            val chord = Chord.parse(entry.get("shortcut")?.asString ?: return@mapNotNull null) ?: return@mapNotNull null
            chord to behavior
        }.groupBy({ it.first }, { it.second })
    }
}
