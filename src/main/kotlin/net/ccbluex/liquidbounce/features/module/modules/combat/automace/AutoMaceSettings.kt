/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import net.ccbluex.liquidbounce.config.types.list.Tagged

internal enum class Pursuit(val label: String) {
    PROJECTILES("Projectiles"), ELYTRA("Elytra"), SPEAR("Weapons")
}

internal data class PursuitOrder(val slots: List<Pursuit?>) : Tagged {
    val options = slots.filterNotNull()
    override val tag = slots.joinToString(" → ") { it?.label ?: EMPTY }
    override val tagAliases = if (options.size == slots.size) listOf(tag.replace("Weapons", "Spear")) else emptyList()

    fun choicesAt(index: Int): List<Pursuit?> = slotChoices.filter { choice ->
        choice == null || choice !in options || slots[index] == choice
    }

    fun replace(index: Int, choice: Pursuit?): PursuitOrder =
        PursuitOrder(slots.mapIndexed { i, previous -> if (i == index) choice else previous })

    companion object {
        const val EMPTY = "Empty"
        val DEFAULT = PursuitOrder(Pursuit.entries.toList())
        private val slotChoices = Pursuit.entries + listOf(null)
        val choices = buildSet {
            for (first in slotChoices) {
                for (second in slotChoices) {
                    for (third in slotChoices) {
                        val slots = listOf(first, second, third)
                        val filled = slots.filterNotNull()
                        if (filled.size == filled.toSet().size) add(PursuitOrder(slots))
                    }
                }
            }
        }
    }
}

internal val ModuleAutoMace.projectilePursuit: Boolean
    get() = Pursuit.PROJECTILES in pursuitOrder.options

internal fun ModuleAutoMace.prefersProjectiles(
    withProjectiles: Boolean,
    withElytra: Boolean,
    withSpear: Boolean,
): Boolean = pursuitOrder.options.firstOrNull {
    when (it) {
        Pursuit.PROJECTILES -> withProjectiles
        Pursuit.ELYTRA -> withElytra
        Pursuit.SPEAR -> withSpear
    }
} == Pursuit.PROJECTILES

internal fun migrateAutoMaceSettings(config: JsonObject) {
    val values = config.getAsJsonArray("value") ?: return
    val stored = values.mapNotNull { it as? JsonObject }.associate { it["name"].asString to it["value"] }
    val oldAltitude = stored["HighAltitude"]
    val oldStrike = stored["AirPearlStrike"]
    val altitude = if (oldAltitude != null || oldStrike != null) {
        JsonPrimitive(oldAltitude?.asBoolean == true || oldStrike?.asBoolean == true)
    } else {
        null
    }
    val groups = arrayOf(
        "Target" to settings("CustomTargets" to stored["CustomTargets"]),
        "Projectiles" to settings(
            "PearlBoost" to stored["PearlBoost"],
            "PearlApproach" to stored["PearlBoost"],
            "AirborneBoost" to settings("Enabled" to altitude, "AirPearlStrike" to oldStrike),
        ),
        "Elytra" to settings("ElytraChase" to stored["ElytraChase"]),
        "Weapons" to settings(
            "ShieldSmash" to stored["ShieldSmash"],
            "SpearChase" to settings("Enabled" to stored["SpearChase"]),
        ),
    )
    for ((group, children) in groups) {
        if (group !in stored && children != null) values.add(setting(group, children))
    }
}

private fun settings(vararg entries: Pair<String, JsonElement?>): JsonArray? = JsonArray().apply {
    for ((name, value) in entries) if (value != null) add(setting(name, value.deepCopy()))
}.takeUnless { it.isEmpty }

private fun setting(name: String, value: JsonElement) = JsonObject().apply {
    addProperty("name", name)
    add("value", value)
}
