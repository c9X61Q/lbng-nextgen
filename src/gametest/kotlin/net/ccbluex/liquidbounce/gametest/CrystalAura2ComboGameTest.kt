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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.CrystalAura2Spots
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.entity.getDamageFromExplosion
import net.ccbluex.liquidbounce.utils.math.topCenter
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.client.player.RemotePlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RespawnAnchorBlock
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class CrystalAura2ComboGameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("difficulty easy")
    run("gamerule minecraft:natural_health_regeneration false")

    context.restoring(ModuleCrystalAura2) {
        prepareFight("sword")
        run("give $playerName minecraft:iron_sword 1")
        run("give $playerName minecraft:end_crystal 64")
        run("give $playerName minecraft:obsidian 64")
        val pedestal = BlockPos(origin.x + 2, origin.y - 1, origin.z + 3)
        run("setblock ${pedestal.x} ${pedestal.y} ${pedestal.z} minecraft:obsidian")
        run("summon husk 0.5 ${origin.y} 2.2 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        strengthenTarget()
        ticks(20)

        check(client { m ->
            val target = target(m.level!!.entitiesForRendering())
            !m.player!!.boundingBox.intersects(target.boundingBox)
        }) { "The combat test spawned the target inside the player's collision box" }

        val initialHealth = client { target(it.level!!.entitiesForRendering()).health }
        val initialTarget = client { target(it.level!!.entitiesForRendering()).position() }
        val camera = client { it.player!!.yRot to it.player!!.xRot }
        val startedAt = System.nanoTime()
        client {
            ModuleCrystalAura2.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.Advanced.breakDelay.set(0)
            ModuleCrystalAura2.Advanced.basePlaceDelay.set(0)
            ModuleCrystalAura2.Combo.maxDuration.set(2000)
            ModuleCrystalAura2.Combo.actionDelay.set(0)
            ModuleCrystalAura2.Combo.swordCrystalDelay.set(0)
            ModuleCrystalAura2.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
            ModuleCrystalAura2.enabled = true
        }

        var swinging = false
        var swordDamage = false
        var crystalSeen = false
        var crystalGone = false
        var knockedBack = false
        val stages = LinkedHashSet<ModuleCrystalAura2.Stage>()
        val attacks = AtomicInteger()
        val targetId = client { target(it.level!!.entitiesForRendering()).id }
        val listener = object : EventListener {}
        val trace = ArrayList<String>()
        listener.on(PacketEvent::class.java) { event ->
            if (event.origin == TransferOrigin.OUTGOING &&
                event.packet is ServerboundAttackPacket && event.packet.entityId == targetId
            ) {
                attacks.incrementAndGet()
            }
        }.use {
            for (tick in 1..40) {
                ticks(1)
                val frame = client { m ->
                    val target = target(m.level!!.entitiesForRendering())
                    Frame(
                        ModuleCrystalAura2.currentStageForTest(),
                        m.player!!.isSwinging,
                        target.health,
                        target.position(),
                        target.deltaMovement.lengthSqr(),
                        m.level!!.entitiesForRendering().count { it.type == EntityTypes.END_CRYSTAL },
                        target.hurtTime,
                        target.distanceToSqr(m.player!!),
                        m.player!!.mainHandItem.toString(),
                        RotationManager.serverRotation.yaw to RotationManager.serverRotation.pitch,
                    )
                }
                trace += "$tick:${frame.stage}/${frame.health}/${frame.crystals}/${frame.hurtTime}/" +
                    "%.2f".format(frame.distanceSqr) + "/${frame.heldItem}/${frame.serverRotation}"
                stages += frame.stage
                swinging = swinging || frame.swinging
                crystalSeen = crystalSeen || frame.crystals > 0
                swordDamage = swordDamage || (attacks.get() > 0 && frame.health < initialHealth)
                crystalGone = crystalGone || (crystalSeen && frame.crystals == 0)
                knockedBack = knockedBack || (frame.hurtTime > 0 && frame.motion > 0.0001) ||
                    (frame.hurtTime > 0 && frame.position.distanceTo(initialTarget) > 0.03)
                if (crystalGone && swordDamage) break
            }
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        println("[CrystalAura2-sword] elapsed=${elapsedMs}ms stages=$stages knockedBack=$knockedBack " +
            "attacks=${attacks.get()} trace=$trace")

        check(swordDamage) { "The sword phase never damaged the real server entity ($stages)" }
        check(swinging) { "The module sent actions without ever starting the local hand swing" }
        check(crystalSeen) { "The sword phase was not followed by an actual crystal placement ($stages)" }
        check(crystalGone) { "The follow-up crystal was placed but never attacked ($stages)" }
        check(knockedBack) { "The real entity took damage but received no knockback or displacement" }
        check(client { it.player!!.yRot == camera.first && it.player!!.xRot == camera.second }) {
            "The sword combo moved the camera instead of using silent rotations"
        }
        client { ModuleCrystalAura2.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleCrystalAura2) {
        prepareFight("anchor")
        run("give $playerName minecraft:respawn_anchor 64")
        run("give $playerName minecraft:glowstone 64")
        run("give $playerName minecraft:obsidian 64")
        run("give $playerName minecraft:ender_pearl 16")
        run("give $playerName minecraft:end_crystal 64")
        run("summon husk 0.5 ${origin.y} 4.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        strengthenTarget()
        ticks(20)

        val playerStart = client { it.player!!.position() }
        val startedAt = System.nanoTime()
        client {
            ModuleCrystalAura2.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.Advanced.breakDelay.set(0)
            ModuleCrystalAura2.Advanced.basePlaceDelay.set(0)
            ModuleCrystalAura2.Combo.maxDuration.set(5000)
            ModuleCrystalAura2.Combo.actionDelay.set(0)
            ModuleCrystalAura2.Combo.anchorSettleDelay.set(0)
            ModuleCrystalAura2.Combo.mode.set(ModuleCrystalAura2.ComboMode.AnchorPearlCrystal)
            ModuleCrystalAura2.enabled = true
        }

        var anchor: BlockPos? = null
        var guard: BlockPos? = null
        var fullCharge = false
        var guardSeen = false
        var guardReduction: Pair<Float, Float>? = null
        var detonated = false
        var pearlSeen = false
        var teleported = false
        var crystalSeen = false
        var crystalGone = false
        var swinging = false
        val stages = LinkedHashSet<ModuleCrystalAura2.Stage>()
        val trace = ArrayList<String>()
        for (tick in 1..100) {
            ticks(1)
            val currentAnchor = anchor ?: client { m -> findAnchor(m.level!!.entitiesForRendering().toList(), origin) }
            if (anchor == null && currentAnchor != null) {
                anchor = currentAnchor
                guard = CrystalAura2Spots.guardPos(currentAnchor, playerStart)
            }
            val frame = client { m ->
                val level = m.level!!
                val state = currentAnchor?.let(level::getBlockState)
                val charge = if (state?.block == Blocks.RESPAWN_ANCHOR) {
                    state.getValue(RespawnAnchorBlock.CHARGE)
                } else {
                    -1
                }
                val guardPresent = guard?.let { !level.getBlockState(it).isAir } == true
                val reduction = if (guardPresent && guardReduction == null) {
                    val probe = RemotePlayer(level, m.player!!.gameProfile).apply {
                        setPos(m.player!!.position().add(0.0, 0.0, 2.0))
                        abilities.invulnerable = false
                    }
                    val unguarded = probe.getDamageFromExplosion(
                        currentAnchor!!.topCenter,
                        power = 5f,
                        exclude = listOfNotNull(currentAnchor, guard).toSet(),
                    )
                    val guarded = probe.getDamageFromExplosion(
                        currentAnchor.topCenter,
                        power = 5f,
                        exclude = setOf(currentAnchor),
                        include = guard,
                    )
                    guarded to unguarded
                } else {
                    null
                }
                AnchorFrame(
                    ModuleCrystalAura2.currentStageForTest(),
                    m.player!!.isSwinging,
                    charge,
                    guardPresent,
                    currentAnchor != null && state?.block != Blocks.RESPAWN_ANCHOR,
                    level.entitiesForRendering().any { it.type == EntityTypes.ENDER_PEARL },
                    level.entitiesForRendering().any { it.type == EntityTypes.END_CRYSTAL },
                    m.player!!.position(),
                    reduction,
                    m.player!!.inventory.countItem(Items.GLOWSTONE),
                )
            }
            trace += "$tick:${frame.stage}/c=${frame.charge}/g=${frame.guardPresent}/x=${frame.exploded}/" +
                "pearl=${frame.pearl}/pos=${frame.playerPosition}/glow=${frame.glowstone}"
            stages += frame.stage
            swinging = swinging || frame.swinging
            fullCharge = fullCharge || frame.charge == 4
            if (frame.guardPresent && !guardSeen) {
                guardSeen = true
                guardReduction = frame.reduction
            }
            detonated = detonated || (fullCharge && frame.exploded)
            pearlSeen = pearlSeen || frame.pearl
            if (detonated && !teleported) {
                teleported = client {
                    currentAnchor?.let(CrystalAura2Spots::craterFloor)?.let(CrystalAura2Spots::isInCrater) == true
                }
            }
            crystalSeen = crystalSeen || frame.crystal
            crystalGone = crystalGone || (crystalSeen && !frame.crystal)
            if (crystalGone && teleported && detonated) break
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        println(
            "[CrystalAura2-anchor] elapsed=${elapsedMs}ms stages=$stages anchor=$anchor guard=$guard " +
                "full=$fullCharge detonated=$detonated pearl=$pearlSeen teleported=$teleported " +
                "crystal=$crystalSeen/$crystalGone reduction=$guardReduction",
        )

        check(anchor != null) { "The module never placed a respawn anchor by itself ($stages)" }
        check(fullCharge) { "The automatically placed anchor was not charged to four ($stages)" }
        check(guardSeen) { "No guard was placed on the anchor-to-player direction ($stages)" }
        check(guardReduction != null && guardReduction.first < guardReduction.second) {
            "The guard did not reduce calculated self-damage ($guardReduction)"
        }
        check(detonated) { "The charged anchor never actually exploded ($stages)" }
        check(pearlSeen) { "No ender pearl entity was thrown after the anchor explosion ($stages)" }
        check(teleported) { "The pearl phase finished without moving the player into the crater ($stages)" }
        check(crystalSeen) { "The anchor-pearl sequence never placed its follow-up crystal ($stages)" }
        check(crystalGone) { "The follow-up crystal was not detonated ($stages)" }
        val anchorsLeft = client { it.player!!.inventory.countItem(Items.RESPAWN_ANCHOR) }
        ticks(16)
        check(client { it.player!!.inventory.countItem(Items.RESPAWN_ANCHOR) } == anchorsLeft) {
            "The combo started another anchor after the crystal follow-up"
        }
        check(swinging) { "The anchor sequence never started a local hand swing" }
        client { ModuleCrystalAura2.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleCrystalAura2) {
        prepareFight("timeout")
        run("give $playerName minecraft:iron_sword 1")
        run("summon husk 0.5 ${origin.y} 2.2 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        run("attribute @e[type=minecraft:husk,limit=1] minecraft:knockback_resistance base set 1")
        strengthenTarget()
        ticks(20)
        client {
            ModuleCrystalAura2.placeEnabled.set(false)
            ModuleCrystalAura2.Combo.maxDuration.set(100)
            ModuleCrystalAura2.Combo.actionDelay.set(250)
            ModuleCrystalAura2.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
            ModuleCrystalAura2.enabled = true
        }
        var timedOut = false
        for (tick in 1..40) {
            ticks(1)
            timedOut = timedOut || client {
                ModuleCrystalAura2.currentStageForTest() == ModuleCrystalAura2.Stage.TimedOut
            }
            if (timedOut) break
        }
        check(timedOut) { "A combo kept running after its configured wall-clock budget" }
        client { ModuleCrystalAura2.enabled = false }
        ticks(3)
    }
})

class CrystalAura2PhysicalSwordGameTest : SingleplayerGameTest({
    run("time set noon")
    run("difficulty easy")
    run("gamerule minecraft:natural_health_regeneration false")

    context.restoring(ModuleCrystalAura2) {
        prepareFight("sword-airborne")
        val y = origin.y
        run("setblock 0 ${y - 1} 0 minecraft:bedrock")
        run("setblock -1 ${y - 1} 2 minecraft:obsidian")
        run("setblock 1 ${y - 1} 2 minecraft:obsidian")
        run("give $playerName minecraft:iron_sword 1")
        run("item replace entity $playerName weapon.offhand with minecraft:end_crystal 64")
        run("summon husk 0.5 $y 2.2 {Silent:1b,PersistenceRequired:1b}")
        run("attribute @e[type=minecraft:husk,limit=1] minecraft:movement_speed base set 0")
        run("attribute @e[type=minecraft:husk,limit=1] minecraft:knockback_resistance base set 0")
        strengthenTarget()
        ticks(20)

        val server = client { it.singleplayerServer!! }
        val targetId = client { target(it.level!!.entitiesForRendering()).id }
        val swordAttacks = AtomicInteger()
        val frames = ConcurrentLinkedQueue<PhysicalSwordFrame>()
        val recording = AtomicBoolean(true)
        ServerTickEvents.END_LEVEL_TICK.register { world ->
            if (recording.get() && world == server.overworld()) {
                val mob = world.getEntity(targetId) as? LivingEntity ?: return@register
                val crystals = world.getEntitiesOfClass(EndCrystal::class.java, mob.boundingBox.inflate(10.0))
                frames += PhysicalSwordFrame(
                    world.gameTime, mob.y, mob.onGround(), mob.health, crystals.map { it.id }.toSet(), swordAttacks.get(),
                )
            }
        }

        val listener = object : EventListener {}
        val clientTrace = ArrayList<String>()
        try {
            listener.on(PacketEvent::class.java) { event ->
                if (event.origin == TransferOrigin.OUTGOING &&
                    event.packet is ServerboundAttackPacket && event.packet.entityId == targetId
                ) {
                    swordAttacks.incrementAndGet()
                }
            }.use {
                ticks(3)
                client {
                    ModuleCrystalAura2.Advanced.basePlace.set(false)
                    ModuleCrystalAura2.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
                    ModuleCrystalAura2.enabled = true
                }
                repeat(45) {
                    ticks(1)
                    clientTrace += client { m ->
                        val stage = ModuleCrystalAura2.currentStageForTest()
                        val crystals = m.level!!.entitiesForRendering().filterIsInstance<EndCrystal>()
                        val eye = m.player!!.eyePosition
                        "$stage:${crystals.map { it.id to "%.2f".format(kotlin.math.sqrt(it.boundingBox.distanceToSqr(eye))) }}"
                    }
                }
            }
        } finally {
            recording.set(false)
        }

        val trace = frames.toList()
        val start = trace.first()
        check(start.grounded && start.crystals.isEmpty()) { "The arena must start grounded and crystal-free" }
        val lift = trace.indexOfFirst {
            it.swordAttacks == 1 && it.health < start.health && !it.grounded && it.y > start.y + 0.035
        }
        check(lift >= 0) { "The sword did not launch the target: $trace" }
        check(trace.take(lift).none { it.crystals.isNotEmpty() }) { "A crystal appeared before the sword launch" }
        val afterLaunch = trace.drop(lift)
        val landing = afterLaunch.indexOfFirst { it.grounded }
        check(landing > 0) { "The launched target did not land: $trace" }
        val airborne = afterLaunch.take(landing)
        val placed = airborne.flatMap { it.crystals }.toSet()
        val detonated = placed - airborne.last().crystals
        println("[CrystalAura2-sword-airborne] airborneTicks=$landing peakLift=${airborne.maxOf { it.y } - start.y} " +
            "placed=$placed detonated=$detonated")
        check(airborne.all { it.swordAttacks == 1 }) { "The sword interrupted the airborne crystal follow-up" }
        check(placed.size >= 2 && detonated.size >= 2) {
            "Before landing, the module placed ${placed.size} and detonated ${detonated.size} crystals " +
                "(server=$airborne, client=$clientTrace)"
        }
    }
})

private data class PhysicalSwordFrame(
    val tick: Long,
    val y: Double,
    val grounded: Boolean,
    val health: Float,
    val crystals: Set<Int>,
    val swordAttacks: Int,
)

private data class Frame(
    val stage: ModuleCrystalAura2.Stage,
    val swinging: Boolean,
    val health: Float,
    val position: Vec3,
    val motion: Double,
    val crystals: Int,
    val hurtTime: Int,
    val distanceSqr: Double,
    val heldItem: String,
    val serverRotation: Pair<Float, Float>,
)

private data class AnchorFrame(
    val stage: ModuleCrystalAura2.Stage,
    val swinging: Boolean,
    val charge: Int,
    val guardPresent: Boolean,
    val exploded: Boolean,
    val pearl: Boolean,
    val crystal: Boolean,
    val playerPosition: Vec3,
    val reduction: Pair<Float, Float>?,
    val glowstone: Int,
)

private fun GameTestScope.prepareFight(label: String) {
    run("kill @e[type=minecraft:husk]")
    run("kill @e[type=minecraft:end_crystal]")
    run("kill @e[type=minecraft:ender_pearl]")
    run("clear $playerName")
    run("gamemode survival $playerName")
    run("effect give $playerName minecraft:resistance 120 4 true")
    run("fill ${origin.x - 6} ${origin.y} ${origin.z - 6} " +
        "${origin.x + 6} ${origin.y + 4} ${origin.z + 8} minecraft:air")
    val ground = origin.y - 1
    run("fill ${origin.x - 6} $ground ${origin.z - 6} " +
        "${origin.x + 6} $ground ${origin.z + 8} minecraft:grass_block")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    println("[CrystalAura2-$label] prepared a real integrated-server fight")
}

private fun GameTestScope.strengthenTarget() {
    run("attribute @e[type=minecraft:husk,limit=1] minecraft:max_health base set 200")
    run("data merge entity @e[type=minecraft:husk,limit=1] {Health:200.0f}")
}

private fun target(entities: Iterable<Entity>): LivingEntity =
    entities.first { it.type == EntityTypes.HUSK } as LivingEntity

private fun findAnchor(entities: List<Entity>, origin: BlockPos): BlockPos? {
    val level = entities.firstOrNull()?.level() ?: return null
    return BlockPos.betweenClosed(
        origin.offset(-6, 0, -6),
        origin.offset(6, 4, 8),
    ).firstOrNull { level.getBlockState(it).block == Blocks.RESPAWN_ANCHOR }
}
