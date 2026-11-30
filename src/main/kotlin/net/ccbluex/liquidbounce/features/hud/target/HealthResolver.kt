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
package net.ccbluex.liquidbounce.features.hud.target

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventHook
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.EntityHealthUpdateEvent
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.world.entity.LivingEntity
import kotlin.math.abs
import net.minecraft.world.scores.DisplaySlot
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a health number comes from.
 *
 * Servers disagree about what a health bar means. Some publish the real value in entity metadata; some keep it pinned
 * at 20 and put the truth in a scoreboard; some publish a scaled value over the nametag. No single source is right
 * everywhere, which is why [AUTO] exists - and why the player can pin one when they know their server.
 */
enum class HealthSource(override val tag: String) : Tagged {
    /** Entity metadata. Correct on vanilla and most servers; a lie on the ones that fake it. */
    DIRECT("Direct"),

    /** A scoreboard objective, read from the sidebar or the health display under the name. */
    SCOREBOARD("Scoreboard"),

    /**
     * Tracked from damage: starts at the entity's max health, subtracts what it loses and regenerates what it gains,
     * so a server that pins health at 20 still produces a number that moves.
     */
    SIMULATED("Simulated"),

    /** Compares all three and picks the one the evidence supports. */
    AUTO("Auto"),
}

/**
 * Resolves the health of a target and remembers what it has seen.
 *
 * The resolver is the single owner of health decisions in the client: both the name tag and the target HUD ask it, so
 * the two never disagree about how much health a player has, and [AUTO] only has to be written once.
 */
object HealthResolver : EventListener {

    private const val MAX_HEALTH = 20f

    /** Last known simulated health per entity, and the metadata value it was tracking. */
    private class Tracked(var simulated: Float, var metadata: Float, var updatedAt: Long)

    private val tracked = ConcurrentHashMap<UUID, Tracked>()

    init {
        // Metadata changes are what a simulation needs; the client fires this for every living entity.
        EventManager.registerEventHook(
            EntityHealthUpdateEvent::class.java,
            EventHook<EntityHealthUpdateEvent>(this, 0) { observe(it) },
        )
    }

    private fun observe(event: EntityHealthUpdateEvent) {
        val entity = event.entity
        val max = event.max.takeIf { it > 0f } ?: MAX_HEALTH
        val entry = tracked.getOrPut(entity.uuid) { Tracked(event.new, event.new, System.currentTimeMillis()) }
        // A jump upward that the metadata did not explain is regeneration or a respawn; take it as truth.
        entry.simulated = when {
            event.new >= entry.metadata - 0.01f -> event.new
            else -> (entry.simulated - (entry.metadata - event.new)).coerceIn(0f, max)
        }
        entry.metadata = event.new
        entry.updatedAt = System.currentTimeMillis()
    }

    /** Health of [entity] under [source], or `null` when the source has nothing to say. */
    fun healthOf(entity: LivingEntity, source: HealthSource): Float? = when (source) {
        HealthSource.DIRECT -> entity.health.takeIf { it > 0f }
        HealthSource.SCOREBOARD -> scoreboardHealth(entity)
        HealthSource.SIMULATED -> simulatedHealth(entity)
        HealthSource.AUTO -> autoHealth(entity)
    }

    /** Max health, as the bar's denominator; a target with no max is treated as a normal player. */
    fun maxHealthOf(entity: LivingEntity): Float = entity.maxHealth.takeIf { it > 0f } ?: MAX_HEALTH

    /**
     * The scoreboard's answer.
     *
     * Two places are checked, because servers use either: the health objective drawn under the name, and the sidebar,
     * where a line usually looks like `PlayerName: 12` or `❤ 12`. A sidebar line only counts when it mentions the
     * target, so a server that lists something else in its sidebar cannot be mistaken for health.
     */
    private fun scoreboardHealth(entity: LivingEntity): Float? {
        val level = entity.level()
        val scoreboard = level.scoreboard

        scoreboard.getDisplayObjective(DisplaySlot.BELOW_NAME)?.let { objective ->
            val score = scoreboard.getPlayerScoreInfo(entity, objective)?.value()
            if (score != null && score > 0) return score.toFloat()
        }

        val sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR) ?: return null
        val name = entity.name.string
        val entries = scoreboard.listPlayerScores(sidebar)
        for (entry in entries) {
            val owner = entry.owner()
            if (!owner.contains(name, ignoreCase = true)) continue
            val value = HEALTH_PATTERN.find(owner)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                ?: entry.value().toFloat()
            if (value > 0f) return value
        }
        return null
    }

    private fun simulatedHealth(entity: LivingEntity): Float {
        val entry = tracked.getOrPut(entity.uuid) {
            Tracked(entity.health, entity.health, System.currentTimeMillis())
        }
        // Metadata moved: the simulation follows the move without losing its own accumulated damage.
        if (entry.metadata != entity.health) {
            val delta = entity.health - entry.metadata
            entry.simulated = (entry.simulated + delta).coerceIn(0f, maxHealthOf(entity))
            entry.metadata = entity.health
        }
        return entry.simulated
    }

    /**
     * Picks the source the evidence supports.
     *
     * The rules are simple on purpose, because a heuristic nobody can explain is worse than a switch:
     * - a scoreboard value beats everything: a server that publishes health in a scoreboard did so because its metadata
     *   is not the truth;
     * - otherwise the simulated value is used when metadata is pinned at exactly the max (the classic `health = 20`
     *   fake) and the simulation has actually moved;
     * - otherwise metadata is the answer.
     */
    private fun autoHealth(entity: LivingEntity): Float? {
        val scoreboard = scoreboardHealth(entity)
        if (scoreboard != null) return scoreboard

        val metadata = entity.health
        val max = maxHealthOf(entity)
        val simulated = simulatedHealth(entity)
        val pinned = abs(metadata - max) < 0.01f
        return if (pinned && simulated < max - 0.01f) simulated else metadata
    }

    /** Forgets [entity]; called when it leaves the world so the map cannot grow without bound. */
    fun forget(entity: LivingEntity) {
        tracked.remove(entity.uuid)
    }

    private val HEALTH_PATTERN = Regex("""(\d+(?:\.\d+)?)""")

    /** The client's own player position, so callers do not have to reach for [mc] just to test for self. */
    val self = mc.player
}
