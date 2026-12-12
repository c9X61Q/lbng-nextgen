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
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.verdict.ServerReport
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.CrystalAura2Spots
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.entity.getDamageFromExplosion
import net.ccbluex.liquidbounce.utils.math.topCenter
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.client.player.RemotePlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RespawnAnchorBlock
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class CrystalAura2ComboGameTest : SingleplayerGameTest(crystalAura2Combos)

class CrystalAura2ComboServerGameTest : ServerGameTest(crystalAura2Combos)

private val crystalAura2Combos: GameTestScope.() -> Unit = {
    run("time set noon")
    run("weather clear")
    run("difficulty easy")
    run("gamerule minecraft:natural_health_regeneration false")

    scenario("sword") {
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
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.basePlaceDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.maxDuration.set(2000)
            ModuleCrystalAura2.INSTANCE.Combo.actionDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.swordCrystalDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
            ModuleCrystalAura2.INSTANCE.enabled = true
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
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(25)
        check(reportedViolations().none { "AntiKB" in it.toString() }) {
            "Anti-cheat reported an unapplied knockback after the sword-crystal sequence"
        }
    }

    scenario("sword-airborne") {
        prepareFight("sword-airborne")
        val y = origin.y
        run("fill -4 ${y - 1} -4 4 ${y - 1} 6 minecraft:grass_block")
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
                    val module = ModuleCrystalAura2.INSTANCE
                    module.Advanced.basePlace.set(false)
                    module.Combo.actionJitter.set(0..0)
                    module.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
                    module.enabled = true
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

    scenario("anchor") {
        prepareFight("anchor")
        val ground = origin.y - 1
        run("fill -6 $ground -6 6 $ground 8 minecraft:grass_block")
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
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.basePlaceDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.actionDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.anchorSettleDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.AnchorPearlCrystal)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }

        var anchor: BlockPos? = null
        var guard: BlockPos? = null
        var fullCharge = false
        var guardSeen = false
        var guardReduction: Pair<Float, Float>? = null
        var detonated = false
        var pearlSeen = false
        var landedInCrater = false
        var crystalSeen = false
        var crystalGone = false
        var swinging = false
        val stages = LinkedHashSet<ModuleCrystalAura2.Stage>()
        val anchorTrace = ArrayList<String>()
        val pearlListener = object : EventListener {}
        pearlListener.on(PacketEvent::class.java) { event ->
            if (event.origin == TransferOrigin.OUTGOING && event.packet is ServerboundUseItemPacket) {
                pearlSeen = true
            }
        }.use {
            for (tick in 1..100) {
                ticks(1)
                val currentAnchor = anchor ?: client { m ->
                    findAnchor(m.level!!.entitiesForRendering().toList(), origin)
                }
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
                        val probe = RemotePlayer(m.level!!, m.player!!.gameProfile).apply {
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
                        reduction,
                        buildString {
                            val husk = m.level!!.entitiesForRendering()
                                .firstOrNull { it.type == EntityTypes.HUSK }
                            append("player=${m.player!!.position()} ")
                            append("target=${targetHealth(level.entitiesForRendering())}@${husk?.position()} ")
                            append("rendered=${ModuleCrystalAura2.renderedTargetForTest()} ")
                            append("floor=${currentAnchor?.let(CrystalAura2Spots::craterFloor)} ")
                            append("rotation=${RotationManager.serverRotation}")
                        },
                    )
                }
                stages += frame.stage
                if (detonated) {
                    anchorTrace += "$tick:${frame.stage}/landed=$landedInCrater/crystal=${frame.crystal}/${frame.debug}"
                }
                swinging = swinging || frame.swinging
                fullCharge = fullCharge || frame.charge == 4
                if (frame.guardPresent && !guardSeen) {
                    guardSeen = true
                    guardReduction = frame.reduction
                }
                detonated = detonated || (fullCharge && frame.exploded)
                pearlSeen = pearlSeen || frame.pearl
                if (detonated) {
                    landedInCrater = landedInCrater || client {
                        val floor = CrystalAura2Spots.craterFloor(currentAnchor!!)
                        floor != null && CrystalAura2Spots.isInCrater(floor)
                    }
                }
                crystalSeen = crystalSeen || (landedInCrater && frame.crystal)
                crystalGone = crystalGone || (crystalSeen && !frame.crystal)
                if (crystalGone && landedInCrater && detonated) break
            }
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        println(
            "[CrystalAura2-anchor] elapsed=${elapsedMs}ms stages=$stages anchor=$anchor guard=$guard " +
                "full=$fullCharge detonated=$detonated pearl=$pearlSeen landed=$landedInCrater " +
                "crystal=$crystalSeen/$crystalGone reduction=$guardReduction trace=$anchorTrace",
        )

        check(anchor != null) { "The module never placed a respawn anchor by itself ($stages)" }
        check(fullCharge) { "The automatically placed anchor was not charged to four ($stages)" }
        check(guardSeen) { "No guard was placed on the anchor-to-player direction ($stages)" }
        check(guardReduction != null && guardReduction.first < guardReduction.second) {
            "The guard did not reduce calculated self-damage ($guardReduction)"
        }
        check(detonated) { "The charged anchor never actually exploded ($stages)" }
        check(pearlSeen) { "No ender pearl entity was thrown after the anchor explosion ($stages)" }
        check(landedInCrater) { "The pearl phase finished without moving the player into the crater ($stages)" }
        check(crystalSeen) { "The anchor-pearl sequence never placed its follow-up crystal ($stages)" }
        check(crystalGone) { "The follow-up crystal was not detonated ($stages)" }
        val anchorsLeft = client { it.player!!.inventory.countItem(Items.RESPAWN_ANCHOR) }
        ticks(16)
        check(client { it.player!!.inventory.countItem(Items.RESPAWN_ANCHOR) } == anchorsLeft) {
            "The combo started another anchor after the crystal follow-up"
        }
        check(swinging) { "The anchor sequence never started a local hand swing" }
        check(ModuleCrystalAura2.Stage.TimedOut !in stages) {
            "A progressing anchor-pearl sequence timed out and restarted: $stages"
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(10)
        val anchorViolations = reportedViolations().filter { it.report == ServerReport.FLAG }.map { it.toString() }
        check(anchorViolations.isEmpty()) {
            "Anti-cheat reported a violation during the anchor-pearl sequence: ${anchorViolations.take(5)}"
        }
    }

    scenario("moving") {
        prepareFight("moving")
        run("give $playerName minecraft:iron_sword 1")
        run("give $playerName minecraft:end_crystal 64")
        run("give $playerName minecraft:obsidian 64")
        val pedestal = BlockPos(origin.x + 2, origin.y - 1, origin.z + 5)
        run("setblock ${pedestal.x} ${pedestal.y} ${pedestal.z} minecraft:obsidian")
        run("summon husk 0.5 ${origin.y} 4.5 {Silent:1b,PersistenceRequired:1b}")
        run("attribute @e[type=minecraft:husk,limit=1] minecraft:movement_speed base set 0.3")
        strengthenTarget()
        ticks(20)

        val playerStart = client { it.player!!.position() }
        var targetStart = client { target(it.level!!.entitiesForRendering()).position() }
        client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.basePlaceDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.maxDuration.set(4000)
            ModuleCrystalAura2.INSTANCE.Combo.actionDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.swordCrystalDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }

        var damaged = false
        var crystalSeen = false
        var lastStage = ModuleCrystalAura2.Stage.Idle
        var playerMaxMoved = 0.0
        var targetMaxMoved = 0.0
        var lastAimYaw: Float? = null
        var lastAimDelta = 0.0f
        var rotationFlips = 0
        val movingTick = AtomicInteger()
        val packetTrace = ArrayList<String>()
        var attackDebug = "none"
        val packetListener = object : EventListener {}
        packetListener.on(PacketEvent::class.java) { event ->
            if (event.origin != TransferOrigin.OUTGOING) return@on
            val name = when (event.packet) {
                is ServerboundAttackPacket -> "attack(${event.packet.entityId},$attackDebug," +
                    "server=${RotationManager.serverRotation},current=${RotationManager.currentRotation})"
                is ServerboundUseItemOnPacket -> {
                    val hit = event.packet.hitResult
                    val cursor = hit.location.subtract(
                        hit.blockPos.x.toDouble(),
                        hit.blockPos.y.toDouble(),
                        hit.blockPos.z.toDouble(),
                    )
                    "useOn(${hit.direction},%.6f,%.6f,%.6f)".format(cursor.x, cursor.y, cursor.z)
                }
                is ServerboundUseItemPacket -> "use"
                is ServerboundMovePlayerPacket -> if (event.packet.hasRotation()) {
                    "move(%.2f,%.2f)".format(event.packet.yRot, event.packet.xRot)
                } else {
                    "move"
                }
                else -> return@on
            }
            packetTrace += "${movingTick.get()}:$name"
        }.use {
            input.holdKey { it.keyUp }
            try {
                for (tick in 1..60) {
                movingTick.set(tick)
                if (client { m -> m.level!!.entitiesForRendering().none { it.type == EntityTypes.HUSK } }) {
                    run("summon husk 0.5 ${origin.y} 4.5 {Silent:1b,PersistenceRequired:1b}")
                    strengthenTarget()
                    targetStart = client { target(it.level!!.entitiesForRendering()).position() }
                }
                attackDebug = client { m ->
                    val target = m.level!!.entitiesForRendering().firstOrNull { it.type == EntityTypes.HUSK }
                    "player=${m.player!!.position()} target=${target?.position()} box=${target?.boundingBox}"
                }
                ticks(1)
                val frame = client { m ->
                    val target = m.level!!.entitiesForRendering().firstOrNull {
                        it.type == EntityTypes.HUSK
                    } as? LivingEntity ?: return@client null
                    MovingFrame(
                        target.health,
                        m.level!!.entitiesForRendering().count { it.type == EntityTypes.END_CRYSTAL },
                        ModuleCrystalAura2.currentStageForTest(),
                        m.player!!.position().distanceTo(playerStart),
                        target.position().distanceTo(targetStart),
                        (RotationManager.currentRotation ?: RotationManager.serverRotation).yaw,
                    )
                } ?: break
                damaged = damaged || frame.health < 200f
                crystalSeen = crystalSeen || frame.crystals > 0
                lastStage = frame.stage
                playerMaxMoved = maxOf(playerMaxMoved, frame.playerMoved)
                targetMaxMoved = maxOf(targetMaxMoved, frame.targetMoved)
                val aimYaw = frame.aimYaw
                if (lastAimYaw != null) {
                    val delta = Mth.wrapDegrees(aimYaw - lastAimYaw!!)
                    if (abs(delta) > 45.0f && delta * lastAimDelta < 0.0f) rotationFlips++
                    lastAimDelta = delta
                }
                lastAimYaw = aimYaw
                if (damaged && crystalSeen && tick >= 60) break
            }
            } finally {
                input.releaseKey { it.keyUp }
            }
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(10)

        println(
            "[CrystalAura2-moving] playerMoved=$playerMaxMoved targetMoved=$targetMaxMoved " +
                "damaged=$damaged crystal=$crystalSeen stage=$lastStage rotationFlips=$rotationFlips " +
                "packets=$packetTrace",
        )

        check(playerMaxMoved > 0.5) { "The moving scenario did not move the player ($playerMaxMoved blocks)" }
        check(targetMaxMoved > 0.5) { "The moving scenario did not move the target ($targetMaxMoved blocks)" }
        check(damaged) { "The module did not damage a moving target (stage=$lastStage)" }
        check(crystalSeen) { "The module did not place a crystal against a moving target (stage=$lastStage)" }
        check(rotationFlips <= 2) { "Rotation ownership kept switching between the target and crystal placement" }
        val movingViolations = reportedViolations().filter { it.report == ServerReport.FLAG }.map { it.toString() }
        check(movingViolations.isEmpty()) {
            "Anti-cheat reported a movement or rotation violation while both sides were moving: " +
                movingViolations.take(5)
        }
    }

    scenario("moving-base") {
        prepareFight("moving-base")
        run("give $playerName minecraft:iron_sword 1")
        run("give $playerName minecraft:end_crystal 64")
        run("give $playerName minecraft:obsidian 64")
        run("summon husk 0.5 ${origin.y} 4.5 {Silent:1b,PersistenceRequired:1b}")
        run("attribute @e[type=minecraft:husk,limit=1] minecraft:movement_speed base set 0.3")
        strengthenTarget()
        ticks(20)

        val playerStart = client { it.player!!.position() }
        client {
            ModuleCrystalAura2.INSTANCE.Advanced.maxSelfDamage.set(20.0f)
            ModuleCrystalAura2.INSTANCE.Advanced.minEfficiency.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.minHealth.set(0.0f)
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.None)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }

        var baseSeen = false
        var firstBaseTick = 0
        var baseAtPlayerLevel = false
        var basePlacedWhileMoving = false
        var baseDetails = "none"
        var crystalSeen = false
        var firstCrystalTick = 0
        var damaged = false
        var detonations = 0
        var firstDamageTick = 0
        val postHitStages = ArrayList<String>()
        var playerMaxMoved = 0.0
        var lastStage = ModuleCrystalAura2.Stage.Idle
        var rotatingTicks = 0
        var waitingTicks = 0
        var longestWaitingStreak = 0
        var currentWaitingStreak = 0
        var targetHealthBeforeTick = 200f
        input.holdKey { it.keyUp }
        input.holdKey { it.keySprint }
        try {
            for (tick in 1..100) {
                if (tick % 6 == 1) {
                    if ((tick / 6) % 2 == 0) {
                        input.holdKey { it.keyLeft }
                        input.releaseKey { it.keyRight }
                    } else {
                        input.holdKey { it.keyRight }
                        input.releaseKey { it.keyLeft }
                    }
                }
                if (tick % 16 == 1) input.holdKey { it.keyJump }
                if (tick % 16 == 3) input.releaseKey { it.keyJump }
                if (tick % 24 == 1) input.releaseKey { it.keyUp }
                if (tick % 24 == 3) input.holdKey { it.keyUp }
                if (tick % 5 == 0) {
                    client { it.player!!.yRot += 18.0f }
                }
                ticks(1)
                val frame = client { m ->
                    val player = m.player!!
                    val nearbyObsidian = BlockPos.betweenClosed(
                        player.blockPosition().offset(-4, -2, -4),
                        player.blockPosition().offset(4, 2, 4),
                    ).map { it.immutable() }.filter { m.level!!.getBlockState(it).block == Blocks.OBSIDIAN }
                    val playerMoved = player.position().distanceTo(playerStart)
                    val hasBase = nearbyObsidian.isNotEmpty()
                    if (hasBase && baseDetails == "none") {
                        baseDetails = "$nearbyObsidian player=${player.blockPosition()}"
                    }
                    Triple(
                        hasBase && nearbyObsidian.any { it.y == player.blockPosition().y },
                        hasBase && playerMoved > 0.5,
                        playerMoved,
                    ) to (
                        m.level!!.entitiesForRendering().any { it.type == EntityTypes.END_CRYSTAL } to
                            target(m.level!!.entitiesForRendering()).health
                        )
                }
                baseAtPlayerLevel = baseAtPlayerLevel || frame.first.first
                basePlacedWhileMoving = basePlacedWhileMoving || frame.first.second
                playerMaxMoved = maxOf(playerMaxMoved, frame.first.third)
                val baseJustSeen = baseSeen.not() && (frame.first.second || frame.first.first)
                if (baseJustSeen) {
                    firstBaseTick = tick
                }
                baseSeen = baseSeen || frame.first.second || frame.first.first
                if (!crystalSeen && frame.second.first) {
                    firstCrystalTick = tick
                }
                crystalSeen = crystalSeen || frame.second.first
                val previousHealth = targetHealthBeforeTick
                val currentHealth = frame.second.second
                if (currentHealth < previousHealth) {
                    damaged = true
                    detonations++
                    if (firstDamageTick == 0) {
                        firstDamageTick = tick
                    }
                }
                targetHealthBeforeTick = currentHealth
                lastStage = ModuleCrystalAura2.currentStageForTest()
                if (firstDamageTick != 0 && tick <= firstDamageTick + 20) {
                    postHitStages += "$tick:${lastStage}"
                }
                if (lastStage == ModuleCrystalAura2.Stage.Rotating) rotatingTicks++
                if (lastStage == ModuleCrystalAura2.Stage.Waiting) {
                    waitingTicks++
                    currentWaitingStreak++
                    longestWaitingStreak = maxOf(longestWaitingStreak, currentWaitingStreak)
                } else {
                    currentWaitingStreak = 0
                }
                if (baseSeen && crystalSeen && damaged && tick >= 60) break
            }
        } finally {
                input.releaseKey { it.keyUp }
                input.releaseKey { it.keySprint }
                input.releaseKey { it.keyJump }
                input.releaseKey { it.keyLeft }
                input.releaseKey { it.keyRight }
            }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(10)

        println(
            "[CrystalAura2-moving-base] base=$baseSeen sameY=$baseAtPlayerLevel " +
                "whileMoving=$basePlacedWhileMoving moved=$playerMaxMoved " +
                "crystal=$crystalSeen damaged=$damaged stage=$lastStage " +
                "rotatingTicks=$rotatingTicks detonations=$detonations firstBaseTick=$firstBaseTick " +
                "firstCrystalTick=$firstCrystalTick firstDamageTick=$firstDamageTick " +
                "postHit=$postHitStages waitingTicks=$waitingTicks longestWaiting=$longestWaitingStreak " +
                "details=$baseDetails",
        )
        check(playerMaxMoved > 3.0) {
            "The moving base scenario stopped before the player had moved continuously ($playerMaxMoved blocks)"
        }
        check(baseSeen) { "The module did not place an obsidian base while moving (stage=$lastStage)" }
        check(baseAtPlayerLevel) { "The module selected a base below the player's feet instead of their Y level" }
        check(basePlacedWhileMoving) { "The obsidian base was not placed until movement stopped" }
        check(crystalSeen) { "The moving base was never followed by a crystal (stage=$lastStage)" }
        check(damaged) { "The moving base-and-crystal sequence did not damage the target" }
        check(detonations >= 2) {
            "The moving base-and-crystal sequence only landed $detonations hit(s) in 60 ticks"
        }
        check(longestWaitingStreak < 8) {
            "The moving base-and-crystal sequence stalled in Waiting for $longestWaitingStreak ticks"
        }
        val movingBaseViolations = reportedViolations().filter { it.report == ServerReport.FLAG }.map { it.toString() }
        check(movingBaseViolations.isEmpty()) {
            "Anti-cheat reported a violation during moving base placement: ${movingBaseViolations.take(5)}"
        }
    }

    scenario("timeout") {
        prepareFight("timeout")
        run("fill -3 ${origin.y - 1} -3 3 ${origin.y - 1} 5 minecraft:grass_block")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("give $playerName minecraft:iron_sword 1")
        run("give $playerName minecraft:end_crystal 64")
        run("summon husk 0.5 ${origin.y} 2.2 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        strengthenTarget()
        ticks(20)
        client {
            ModuleCrystalAura2.INSTANCE.Combo.maxDuration.set(100)
            ModuleCrystalAura2.INSTANCE.Combo.actionDelay.set(250)
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.SwordCrystal)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }
        val listener = object : EventListener {}
        listener.on(AttackEntityEvent::class.java) { event -> event.cancelEvent() }.use {
            var timedOut = false
            for (tick in 1..40) {
                ticks(1)
                timedOut = client { ModuleCrystalAura2.currentStageForTest() == ModuleCrystalAura2.Stage.TimedOut }
                if (timedOut) break
            }
            check(timedOut) { "A combo kept waiting for its opening attack after the configured budget" }
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }

    scenario("vanilla-movement") {
        prepareFight("vanilla-movement")
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        var targetHealthBeforeTick = 200f
        input.holdKey { it.keyUp }
        input.holdKey { it.keySprint }
        try {
            for (tick in 1..100) {
                if (tick % 6 == 1) {
                    if ((tick / 6) % 2 == 0) {
                        input.holdKey { it.keyLeft }
                        input.releaseKey { it.keyRight }
                    } else {
                        input.holdKey { it.keyRight }
                        input.releaseKey { it.keyLeft }
                    }
                }
                if (tick % 16 == 1) input.holdKey { it.keyJump }
                if (tick % 16 == 3) input.releaseKey { it.keyJump }
                if (tick % 24 == 1) input.releaseKey { it.keyUp }
                if (tick % 24 == 3) input.holdKey { it.keyUp }
                if (tick % 5 == 0) {
                    client { it.player!!.yRot += 18.0f }
                }
                ticks(1)
            }
        } finally {
            input.releaseKey { it.keyUp }
            input.releaseKey { it.keySprint }
            input.releaseKey { it.keyJump }
            input.releaseKey { it.keyLeft }
            input.releaseKey { it.keyRight }
        }
        ticks(10)
        val violations = reportedViolations().filter { it.report == ServerReport.FLAG }.map { it.toString() }
        check(violations.isEmpty()) { "Vanilla movement already produced anti-cheat violations: $violations" }
    }

    scenario("ordinary-server") {
        prepareFight("ordinary-server")
        run("give $playerName minecraft:end_crystal 64")
        run("give $playerName minecraft:obsidian 64")
        val pedestal = BlockPos(origin.x + 2, origin.y - 1, origin.z + 3)
        run("setblock ${pedestal.x} ${pedestal.y} ${pedestal.z} minecraft:obsidian")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        strengthenTarget()
        ticks(20)

        val healthBefore = client { target(it.level!!.entitiesForRendering()).health }
        client {
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.None)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }
        var targetSelected = false
        var targetRendered = false
        var crystalSeen = false
        var damaged = false
        val stages = LinkedHashSet<ModuleCrystalAura2.Stage>()
        for (tick in 1..100) {
            ticks(1)
            val frame = client { m ->
                val entities = m.level!!.entitiesForRendering()
                OrdinaryFrame(
                    ModuleCrystalAura2.currentStageForTest(),
                    ModuleCrystalAura2.INSTANCE.targetTracker.target != null,
                    ModuleCrystalAura2.renderedTargetForTest() != null,
                    entities.any { it.type == EntityTypes.END_CRYSTAL },
                    targetHealth(entities),
                )
            }
            stages += frame.stage
            targetSelected = targetSelected || frame.targetSelected
            targetRendered = targetRendered || frame.targetRendered
            crystalSeen = crystalSeen || frame.crystal
            damaged = frame.health < healthBefore
            if (damaged) break
        }
        check(targetSelected) { "Ordinary mode did not select the real server target ($stages)" }
        check(targetRendered) { "Ordinary mode never rendered its selected crystal target ($stages)" }
        check(crystalSeen) { "Ordinary mode never placed a crystal on the real server ($stages)" }
        check(damaged) { "Ordinary mode never detonated against the real server target ($stages)" }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }

    scenario("vanilla-explosion") {
        prepareFight("vanilla-explosion")
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        run("setblock 0 ${origin.y - 1} 2 minecraft:obsidian")
        run("summon end_crystal 0.5 ${origin.y} 2.5")
        ticks(5)
        client {
            val crystal = it.level!!.entitiesForRendering().first { entity -> entity.type == EntityTypes.END_CRYSTAL }
            val rotation = Rotation.lookingAt(crystal.position().add(0.0, 0.5, 0.0), it.player!!.getEyePosition())
            it.player!!.yRot = rotation.yaw
            it.player!!.xRot = rotation.pitch
            attackEntity(crystal, SwingMode.DO_NOT_HIDE)
        }
        input.holdKey { it.keyUp }
        input.holdKey { it.keySprint }
        try {
            for (tick in 1..100) {
                if (tick % 6 == 1) {
                    if ((tick / 6) % 2 == 0) {
                        input.holdKey { it.keyLeft }
                        input.releaseKey { it.keyRight }
                    } else {
                        input.holdKey { it.keyRight }
                        input.releaseKey { it.keyLeft }
                    }
                }
                if (tick % 16 == 1) input.holdKey { it.keyJump }
                if (tick % 16 == 3) input.releaseKey { it.keyJump }
                if (tick % 24 == 1) input.releaseKey { it.keyUp }
                if (tick % 24 == 3) input.holdKey { it.keyUp }
                if (tick % 5 == 0) {
                    client { it.player!!.yRot += 18.0f }
                }
                ticks(1)
            }
        } finally {
            input.releaseKey { it.keyUp }
            input.releaseKey { it.keySprint }
            input.releaseKey { it.keyJump }
            input.releaseKey { it.keyLeft }
            input.releaseKey { it.keyRight }
        }
        ticks(10)
        val violations = reportedViolations().filter { it.report == ServerReport.FLAG }.map { it.toString() }
        check(violations.isEmpty()) { "A single manual crystal explosion produced anti-cheat violations: $violations" }
    }

    scenario("unavailable-combo-fallback") {
        prepareFight("unavailable-combo-fallback")
        run("give $playerName minecraft:end_crystal 64")
        run("give $playerName minecraft:obsidian 64")
        val pedestal = BlockPos(origin.x + 2, origin.y - 1, origin.z + 3)
        run("setblock ${pedestal.x} ${pedestal.y} ${pedestal.z} minecraft:obsidian")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        strengthenTarget()
        ticks(20)

        val healthBefore = client { target(it.level!!.entitiesForRendering()).health }
        client {
            ModuleCrystalAura2.INSTANCE.Combo.mode.set(ModuleCrystalAura2.ComboMode.AnchorPearlCrystal)
            ModuleCrystalAura2.INSTANCE.Combo.actionDelay.set(0)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }

        var crystalSeen = false
        var damaged = false
        val stages = LinkedHashSet<ModuleCrystalAura2.Stage>()
        for (tick in 1..80) {
            ticks(1)
            val frame = client { m ->
                ModuleCrystalAura2.currentStageForTest() to
                    (m.level!!.entitiesForRendering().any { it.type == EntityTypes.END_CRYSTAL } to
                        targetHealth(m.level!!.entitiesForRendering()))
            }
            stages += frame.first
            crystalSeen = crystalSeen || frame.second.first
            damaged = frame.second.second < healthBefore
            if (damaged) break
        }

        check(crystalSeen) {
            "An unavailable anchor combo blocked the ordinary crystal placement loop ($stages)"
        }
        check(damaged) { "The ordinary crystal fallback never detonated next to the target ($stages)" }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }
}

private data class OrdinaryFrame(
    val stage: ModuleCrystalAura2.Stage,
    val targetSelected: Boolean,
    val targetRendered: Boolean,
    val crystal: Boolean,
    val health: Float,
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
    val reduction: Pair<Float, Float>?,
    val debug: String,
)

private data class MovingFrame(
    val health: Float,
    val crystals: Int,
    val stage: ModuleCrystalAura2.Stage,
    val playerMoved: Double,
    val targetMoved: Double,
    val aimYaw: Float,
)

private data class PhysicalSwordFrame(
    val tick: Long,
    val y: Double,
    val grounded: Boolean,
    val health: Float,
    val crystals: Set<Int>,
    val swordAttacks: Int,
)

private fun GameTestScope.scenario(name: String, block: () -> Unit) {
    val only = System.getenv("LB_CA2_ONLY")
    if (only != null && name !in only.split(',')) return
    context.restoring(ModuleCrystalAura2.INSTANCE) { block() }
}

private fun GameTestScope.prepareFight(label: String) {
    run("kill @e[type=minecraft:husk]")
    run("kill @e[type=minecraft:end_crystal]")
    run("kill @e[type=minecraft:ender_pearl]")
    run("clear $playerName")
    run("gamemode survival $playerName")
    run("attribute $playerName minecraft:knockback_resistance base set 0")
    run("effect give $playerName minecraft:resistance 120 4 true")
    run("fill ${origin.x - 6} ${origin.y} ${origin.z - 6} " +
        "${origin.x + 6} ${origin.y + 4} ${origin.z + 8} minecraft:air")
    run("fill ${origin.x - 6} ${origin.y - 1} ${origin.z - 6} " +
        "${origin.x + 6} ${origin.y - 1} ${origin.z + 8} minecraft:grass_block replace minecraft:obsidian")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    println("[CrystalAura2-$label] prepared a real server fight")
}

private fun GameTestScope.strengthenTarget() {
    run("attribute @e[type=minecraft:husk,limit=1] minecraft:max_health base set 200")
    run("data merge entity @e[type=minecraft:husk,limit=1] {Health:200.0f}")
}

private fun target(entities: Iterable<Entity>): LivingEntity =
    entities.first { it.type == EntityTypes.HUSK } as LivingEntity

private fun targetHealth(entities: Iterable<Entity>): Float =
    entities.firstOrNull { it.type == EntityTypes.HUSK }?.let { (it as LivingEntity).health } ?: 0.0f

private fun findAnchor(entities: List<Entity>, origin: BlockPos): BlockPos? {
    val level = entities.firstOrNull()?.level() ?: return null
    return BlockPos.betweenClosed(
        origin.offset(-6, 0, -6),
        origin.offset(6, 4, 8),
    ).firstOrNull { level.getBlockState(it).block == Blocks.RESPAWN_ANCHOR }
}
