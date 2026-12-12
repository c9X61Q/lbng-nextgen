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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.gametest.harness.command
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.CrystalAura2Planner
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.CrystalAura2Spots
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2
import net.ccbluex.liquidbounce.utils.entity.getDamageFromExplosion
import net.ccbluex.liquidbounce.utils.math.topCenter
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.client.player.RemotePlayer
import net.minecraft.world.level.ServerExplosion
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RespawnAnchorBlock
import kotlin.math.abs
import kotlin.math.sqrt

/** How many ticks the loop is given to place and detonate. */
private const val PLACE_WAIT_TICKS = 200

/**
 * CrystalAura2 against a live target on a real level.
 *
 * A stand-in target is placed next to an obsidian pedestal, and the module is left to do its job: it has to find the
 * target, silently turn the server towards a spot, place a crystal there, and detonate it so the target loses health.
 * Every one of those steps is asserted separately, because a module that merely "ran" can fail at any of them without
 * failing the others.
 *
 * The camera assertion is the one this module exists for. The player's own yaw and pitch have to be exactly where they
 * were left, while the server's rotation moves to the aim - that is what makes the turn silent.
 */
class CrystalAura2GameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("difficulty easy")
    run("gamemode creative $playerName")
    run("kill @e[type=minecraft:husk]")
    run("kill @e[type=minecraft:end_crystal]")

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        val ground = origin.y
        // The target stands three blocks ahead on the floor, with a bare obsidian pedestal beside it. The pedestal has
        // to be empty above - a target standing on it would be occupying the two blocks the crystal needs.
        val pedestal = BlockPos(origin.x + 2, ground - 1, origin.z + 3)
        run("tp $playerName 0.5 $ground 0.5 0 0")
        run("setblock ${pedestal.x} ${pedestal.y} ${pedestal.z} minecraft:obsidian")
        run("setblock ${pedestal.x} ${pedestal.y + 1} ${pedestal.z} minecraft:air")
        run("setblock ${pedestal.x} ${pedestal.y + 2} ${pedestal.z} minecraft:air")
        run("summon husk 0.5 $ground 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        // The module pulls crystals out of the hotbar or the offhand, exactly as a player would.
        run("give $playerName minecraft:end_crystal 64")
        ticks(20)

        // ---- the defaults a fresh install gets ----
        // The spec's central requirement: usable without tuning. These assertions are that promise written down, so a
        // later default change has to be deliberate.
        check(client { ModuleCrystalAura2.INSTANCE.placeEnabled.get() }) { "CrystalAura2 does not place by default" }
        check(client { ModuleCrystalAura2.INSTANCE.breakEnabled.get() }) { "CrystalAura2 does not detonate by default" }
        check(client { ModuleCrystalAura2.INSTANCE.autoSwitch.get() }) {
            "CrystalAura2 does not switch silently by default"
        }
        check(client { ModuleCrystalAura2.silentRotation() }) { "CrystalAura2 does not turn silently by default" }
        check(client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            target.hurtTime = 10
            ModuleCrystalAura2.INSTANCE.targetTracker.validate(target)
        }) { "A target disappeared from the aura for ten ticks after taking a crystal hit" }

        check(client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.get() == 0 &&
                ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.get() == 0
        }) { "The default crystal timing has a built-in startup delay" }

        client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.set(725)
            ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.set(625)
            ModuleCrystalAura2.INSTANCE.enabled = true
            ModuleCrystalAura2.INSTANCE.enabled = false
            ModuleCrystalAura2.INSTANCE.enabled = true
            ModuleCrystalAura2.INSTANCE.enabled = false
        }
        check(client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.get() == 725 &&
                ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.get() == 625
        }) { "Re-enabling the module overwrote the player's crystal timing" }

        val savedTiming = client { ConfigSystem.serializeValueGroup(ModuleCrystalAura2.INSTANCE) }
        client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.set(0)
            ConfigSystem.deserializeValueGroup(ModuleCrystalAura2.INSTANCE, savedTiming)
        }
        check(client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.get() == 725 &&
                ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.get() == 625
        }) { "The config round-trip did not preserve custom crystal timing" }
        client {
            ModuleCrystalAura2.INSTANCE.Advanced.placeDelay.set(0)
            ModuleCrystalAura2.INSTANCE.Advanced.breakDelay.set(0)
        }

        // ---- placement rules agree with the game ----
        fun targetHealth(): Float = client { m ->
            (m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity).health
        }
        val bases = client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            CrystalAura2Spots.placementBases(target, 6f)
        }
        check(pedestal in bases) { "The open obsidian pedestal was not offered as a placement spot" }
        // Only obsidian and bedrock may hold a crystal - the rule `EndCrystalItem.useOn` enforces.
        check(client {
            bases.all { b ->
                val block = it.level!!.getBlockState(b).block
                block == Blocks.OBSIDIAN || block == Blocks.BEDROCK
            }
        }) { "A placement spot was offered on a block crystals cannot be placed on" }

        // A block directly above the pedestal closes the column; the spot has to disappear.
        run("setblock ${pedestal.x} ${pedestal.y + 1} ${pedestal.z} minecraft:stone")
        ticks(2)
        check(client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            pedestal !in CrystalAura2Spots.placementBases(target, 6f)
        }) {
            "A pedestal with a block directly above it was still offered as a placement spot"
        }
        run("setblock ${pedestal.x} ${pedestal.y + 1} ${pedestal.z} minecraft:air")
        ticks(2)

        // ---- the loop actually places and detonates ----
        val diagnostics = client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            val basesNow = CrystalAura2Spots.placementBases(target, 6f)
            val scored = basesNow.mapNotNull { CrystalAura2Spots.scorePlacement(it, target) }
            "target=${target.blockPosition()} bases=${basesNow.size} scored=${scored.size} " +
                "minEff=${ModuleCrystalAura2.INSTANCE.Advanced.minEfficiency.get()} " +
                "maxSelf=${ModuleCrystalAura2.INSTANCE.Advanced.maxSelfDamage.get()} " +
                "dmg=${scored.map { it.targetDamage }} self=${scored.map { it.selfDamage }}"
        }
        println("[CrystalAura2] $diagnostics")

        check(client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            val player = m.player!!
            val oldHealth = player.health
            try {
                player.health = 10f
                ModuleCrystalAura2.INSTANCE.Advanced.minHealth.set(20f)
                CrystalAura2Spots.scorePlacement(pedestal, target) == null
            } finally {
                player.health = oldHealth
                ModuleCrystalAura2.INSTANCE.Advanced.minHealth.set(4f)
            }
        }) { "A placement that would leave the player below MinHealth was accepted" }

        val cameraYawBefore = client { it.player!!.yRot }
        val cameraPitchBefore = client { it.player!!.xRot }
        val healthBefore = targetHealth()

        client {
            ModuleCrystalAura2.INSTANCE.Advanced.showStage.set(true)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }
        check(client { ModuleCrystalAura2.INSTANCE.running }) { "CrystalAura2 did not start" }
        check(client { ModuleCrystalAura2.INSTANCE.tag != null }) { "ShowStage did not expose a stage to the HUD" }

        var crystalSeen = false
        var damaged = false
        var serverYawMoved = false
        var targetSeen = false
        var stageSeen: ModuleCrystalAura2.Stage? = null

        for (tick in 1..PLACE_WAIT_TICKS) {
            ticks(1)
            val snapshot = client { m ->
                val crystals = m.level!!.entitiesForRendering().count { e -> e is EndCrystal }
                val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
                Triple(crystals, target.health, RotationManager.serverRotation.yaw)
            }
            val (crystals, health, serverYaw) = snapshot
            if (crystals > 0) crystalSeen = true
            if (client { ModuleCrystalAura2.renderedTargetForTest() != null }) targetSeen = true
            if (health < healthBefore) {
                damaged = true
                break
            }
            if (abs(serverYaw - cameraYawBefore) > 1f) serverYawMoved = true
            stageSeen = stageSeen ?: client { ModuleCrystalAura2.currentStageForTest() }
        }

        // The camera must not have moved, whatever the module did.
        check(client { abs(it.player!!.yRot - cameraYawBefore) < 0.01f }) {
            "The camera turned while CrystalAura2 was aiming; silent rotation has to leave it alone " +
                "(yaw ${cameraYawBefore} -> ${client { it.player!!.yRot }})"
        }
        check(client { abs(it.player!!.xRot - cameraPitchBefore) < 0.01f }) {
            "The camera pitched while CrystalAura2 was aiming " +
                "(pitch $cameraPitchBefore -> ${client { it.player!!.xRot }})"
        }

        check(crystalSeen) {
            "CrystalAura2 never placed a crystal next to the target (stage seen: $stageSeen)"
        }
        check(serverYawMoved) {
            "The server rotation never moved, so no silent turn was ever sent"
        }
        check(targetSeen) { "The selected placement was never sent to the world renderer" }
        check(damaged) {
            "The target took no damage: a crystal was placed but never detonated " +
                "(health $healthBefore -> ${targetHealth()})"
        }

        // ---- switching off clears the state ----
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
        check(client { ModuleCrystalAura2.currentStageForTest() == ModuleCrystalAura2.Stage.Idle }) {
            "The module kept a stage after being switched off"
        }
        check(client { ModuleCrystalAura2.INSTANCE.targetTracker.players.get() }) {
            "Players are not targetable by default"
        }
        check(client { ModuleCrystalAura2.INSTANCE.targetTracker.monsters.get() }) {
            "Monsters are not targetable by default"
        }
        check(client { ModuleCrystalAura2.renderedTargetForTest() == null }) {
            "The module kept a rendered target after being switched off"
        }
    }

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        run("kill @e[type=minecraft:husk]")
        run("kill @e[type=minecraft:end_crystal]")
        run("setblock ${origin.x + 2} ${origin.y - 1} ${origin.z + 3} minecraft:air")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        run("give $playerName minecraft:end_crystal 64")
        run("give $playerName minecraft:obsidian 64")
        ticks(20)

        check(client { ModuleCrystalAura2.INSTANCE.Advanced.basePlace.get() }) {
            "Automatic obsidian bases are not enabled by default"
        }
        check(client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            CrystalAura2Spots.basePlacements(target, 3.5f).isNotEmpty()
        }) { "No legal obsidian base position was found around the target" }

        val healthBefore = client { m ->
            (m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity).health
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = true }

        var baseSeen = false
        var crystalSeen = false
        var basePresentWithFirstCrystal = false
        var damaged = false
        for (tick in 1..PLACE_WAIT_TICKS) {
            ticks(1)
            val snapshot = client { m ->
                val level = m.level!!
                val target = level.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
                val centre = target.blockPosition()
                val obsidian = BlockPos.betweenClosed(
                    centre.offset(-4, -2, -4), centre.offset(4, 2, 4),
                ).any { level.getBlockState(it).block == Blocks.OBSIDIAN }
                Triple(obsidian, level.entitiesForRendering().any { it is EndCrystal }, target.health)
            }
            baseSeen = baseSeen || snapshot.first
            if (!crystalSeen && snapshot.second) {
                crystalSeen = true
                basePresentWithFirstCrystal = baseSeen
            }
            if (snapshot.third < healthBefore) {
                damaged = true
                break
            }
        }

        val baseDiag = client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            val bases = CrystalAura2Spots.placementBases(target, 4.5f)
            val raw = bases.joinToString(",") { base ->
                val explosion = base.topCenter
                val density = ServerExplosion.getSeenPercent(explosion, target)
                val normalized = sqrt(target.distanceToSqr(explosion)) / 12.0
                val impact = (1.0 - normalized) * density
                val damage = (impact * impact + impact) / 2.0 * 8.0 * 12.0 + 1.0
                val self = m.player!!.getDamageFromExplosion(explosion, maxBlastResistance = 9f)
                "$base(density=%.2f,eff=%.3f,self=%.1f)".format(density, damage / 97.0, self)
            }
            "stage=${ModuleCrystalAura2.currentStageForTest()} reason=${CrystalAura2Planner.lastReasonForTest()} raw=[$raw]"
        }
        println("[CrystalAura2-baseplace] $baseDiag")
        check(baseSeen) { "The module never placed an obsidian base" }
        check(crystalSeen) { "The module placed a base but never placed a crystal on it ($baseDiag)" }
        check(basePresentWithFirstCrystal) { "A crystal appeared before its obsidian base" }
        check(damaged) { "The automatic base-and-crystal sequence did not damage the target" }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        run("kill @e[type=minecraft:husk]")
        run("kill @e[type=minecraft:end_crystal]")
        run("setblock ${origin.x + 2} ${origin.y - 1} ${origin.z + 3} minecraft:air")
        run("fill ${origin.x - 4} ${origin.y} ${origin.z - 4} " +
            "${origin.x + 4} ${origin.y + 2} ${origin.z + 8} minecraft:air")
        run("clear $playerName")
        run("give $playerName minecraft:obsidian 64")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        ticks(20)
        client { ModuleCrystalAura2.INSTANCE.enabled = true }
        ticks(40)
        check(client { m -> m.level!!.entitiesForRendering().none { it is EndCrystal } }) {
            "A crystal appeared without any crystal item"
        }
        check(client { m ->
            val level = m.level!!
            BlockPos.betweenClosed(
                BlockPos(origin.x - 4, origin.y - 1, origin.z - 4),
                BlockPos(origin.x + 4, origin.y + 2, origin.z + 8),
            ).none { level.getBlockState(it).block == Blocks.OBSIDIAN }
        }) { "Obsidian was placed even though there were no crystals to use it" }
        client { ModuleCrystalAura2.INSTANCE.targetTracker.monsters.set(false) }
        ticks(1)
        check(client { ModuleCrystalAura2.currentStageForTest() == ModuleCrystalAura2.Stage.NoTarget }) {
            "The selected monster remained a target after Monsters was turned off"
        }
        client { ModuleCrystalAura2.INSTANCE.targetTracker.monsters.set(true) }
        run("kill @e[type=minecraft:husk]")
        ticks(5)
        check(client { ModuleCrystalAura2.currentStageForTest() == ModuleCrystalAura2.Stage.NoTarget }) {
            "The module did not report the missing target after it disappeared"
        }
        check(client { ModuleCrystalAura2.renderedTargetForTest() == null }) {
            "The rendered target survived the target's removal"
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        run("kill @e[type=minecraft:husk]")
        run("kill @e[type=minecraft:end_crystal]")
        run("clear $playerName")
        run("give $playerName minecraft:end_crystal 64")
        run("setblock ${origin.x + 2} ${origin.y - 1} ${origin.z + 3} minecraft:obsidian")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        ticks(20)
        val healthBefore = client { m ->
            (m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity).health
        }
        client {
            ModuleCrystalAura2.INSTANCE.breakEnabled.set(false)
            ModuleCrystalAura2.INSTANCE.enabled = true
        }
        var crystalSeen = false
        for (tick in 1..PLACE_WAIT_TICKS) {
            ticks(1)
            if (client { m -> m.level!!.entitiesForRendering().any { it is EndCrystal } }) {
                crystalSeen = true
                break
            }
        }
        check(crystalSeen) { "Placement stopped working when Break was disabled" }
        ticks(20)
        check(client { m -> m.level!!.entitiesForRendering().any { it is EndCrystal } }) {
            "The crystal was detonated while Break was disabled"
        }
        check(client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            target.health == healthBefore
        }) { "The target was damaged while Break was disabled" }
        run("clear $playerName")
        ticks(3)
        client {
            ModuleCrystalAura2.INSTANCE.placeEnabled.set(false)
            ModuleCrystalAura2.INSTANCE.breakEnabled.set(true)
        }
        for (tick in 1..PLACE_WAIT_TICKS) {
            ticks(1)
            if (client { m -> m.level!!.entitiesForRendering().none { it is EndCrystal } }) break
        }
        check(client { m -> m.level!!.entitiesForRendering().none { it is EndCrystal } }) {
            "Break did not detonate an existing crystal with Place disabled and an empty inventory"
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        run("kill @e[type=minecraft:husk]")
        run("kill @e[type=minecraft:end_crystal]")
        run("fill ${origin.x - 4} ${origin.y} ${origin.z - 4} " +
            "${origin.x + 4} ${origin.y + 2} ${origin.z + 8} minecraft:air")
        run("clear $playerName")
        run("give $playerName minecraft:end_crystal 64")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        // The fake player is a client-side entity created by a client command, so it must not go through the server.
        command("fakeplayer spawn TestBot")
        ticks(20)

        fun targetReport(): String = client { m ->
            val player = m.player!!
            m.level!!.entitiesForRendering()
                .filter { it is LivingEntity && it !== player }
                .joinToString(" | ") { e ->
                    val living = e as LivingEntity
                    "type=${e.type} cls=${e.javaClass.simpleName} id=${e.id}" +
                        " d=%.2f".format(living.distanceTo(player)) +
                        " invisible=${living.isInvisible}" +
                        " hurtTime=${living.hurtTime}" +
                        " attacked=${living.shouldBeAttacked()}"
                }
        }

        check(client { m -> m.level!!.entitiesForRendering().any { it is RemotePlayer } }) {
            "The fake player was not spawned: ${targetReport()}"
        }

        // Only Players on: the husk must drop out and the fake player must be the one chosen.
        client { ModuleCrystalAura2.INSTANCE.targetTracker.selectTargetsForTest(true, false) }
        client { ModuleCrystalAura2.INSTANCE.enabled = true }
        ticks(5)
        val playerOnly = client { ModuleCrystalAura2.INSTANCE.targetTracker.selectFirst() }
        check(playerOnly is RemotePlayer) {
            "With only Players selected the fake player was not chosen: ${targetReport()}"
        }

        // Only Monsters on: the fake player must drop out, so the pick must never be a player. The husk itself has
        // just been hit, so it may legitimately be skipped by the HurtTime filter this tick; the switch is what is
        // under test here, not whether the monster is momentarily attackable.
        client {
            ModuleCrystalAura2.INSTANCE.targetTracker.selectTargetsForTest(false, true)
        }
        ticks(5)
        val monsterOnly = client { m ->
            val picked = ModuleCrystalAura2.INSTANCE.targetTracker.selectFirst()
            picked to (picked === m.player)
        }
        check(monsterOnly.first !is RemotePlayer && !monsterOnly.second) {
            "With only Monsters selected a player was still chosen " +
                "(picked=${monsterOnly.first?.javaClass?.simpleName}, " +
                "kinds=${client { ModuleCrystalAura2.INSTANCE.targetTracker.enemyKindsForTest() }}) " +
                targetReport()
        }

        // Both on: a player is preferred over a monster by the tracker's own priority.
        client {
            ModuleCrystalAura2.INSTANCE.targetTracker.selectTargetsForTest(true, true)
        }
        ticks(5)
        val both = client { ModuleCrystalAura2.INSTANCE.targetTracker.selectFirst() }
        check(both is RemotePlayer) {
            "With both switches on the player was not preferred: ${targetReport()}"
        }

        check(client { ModuleCrystalAura2.silentRotation() }) { "Silent rotation changed unexpectedly" }
        client { ModuleCrystalAura2.INSTANCE.targetTracker.reset() }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
        command("fakeplayer clear")
        ticks(2)
    }

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        run("kill @e[type=minecraft:husk]")
        run("kill @e[type=minecraft:end_crystal]")
        run("clear $playerName")
        run("give $playerName minecraft:obsidian 64")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        ticks(20)
        client { ModuleCrystalAura2.INSTANCE.enabled = true }
        ticks(10)
        check(client { ModuleCrystalAura2.currentStageForTest() == ModuleCrystalAura2.Stage.NoCrystal }) {
            "Having no crystal item was not reported as NoCrystal"
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleCrystalAura2.INSTANCE) {
        run("kill @e[type=minecraft:husk]")
        run("kill @e[type=minecraft:end_crystal]")
        run("fill ${origin.x - 4} ${origin.y} ${origin.z - 4} " +
            "${origin.x + 4} ${origin.y + 4} ${origin.z + 8} minecraft:air")
        run("setblock ${origin.x + 2} ${origin.y - 1} ${origin.z + 4} minecraft:obsidian")
        run("setblock ${origin.x + 2} ${origin.y} ${origin.z + 4} minecraft:air")
        run("setblock ${origin.x + 2} ${origin.y + 1} ${origin.z + 4} minecraft:air")
        run("clear $playerName")
        run("give $playerName minecraft:end_crystal 64")
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        run("summon husk 0.5 ${origin.y} 3.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        run("gamemode survival $playerName")
        for (slot in listOf("head", "chest", "legs", "feet")) {
            val item = "minecraft:diamond_" + when (slot) {
                "head" -> "helmet"
                "chest" -> "chestplate"
                "legs" -> "leggings"
                else -> "boots"
            }
            run("item replace entity $playerName armor.$slot with $item")
            run("item replace entity @e[type=minecraft:husk,limit=1] armor.$slot with $item")
        }
        ticks(20)

        val armoured = client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            val player = m.player!!
            val basesNow = CrystalAura2Spots.placementBases(target, 4.5f)
            val raw = basesNow.joinToString(",") { base ->
                val explosion = base.topCenter
                val self = player.getDamageFromExplosion(explosion, maxBlastResistance = 9f)
                val dealt = target.getDamageFromExplosion(explosion, maxBlastResistance = 9f)
                "$base(self=%.2f,dealt=%.2f)".format(self, dealt)
            }
            val scored = basesNow.mapNotNull { CrystalAura2Spots.scorePlacement(it, target) }
            "playerArmor=${player.armorValue} targetArmor=${target.armorValue} " +
                "bases=${basesNow.size} scored=${scored.size} raw=[$raw] " +
                "minEff=${ModuleCrystalAura2.INSTANCE.Advanced.minEfficiency.get()} " +
                "maxSelf=${ModuleCrystalAura2.INSTANCE.Advanced.maxSelfDamage.get()} " +
                "minHealth=${ModuleCrystalAura2.INSTANCE.Advanced.minHealth.get()} " +
                "playerHealth=${player.health}"
        }
        println("[CrystalAura2-armoured] $armoured")

        val oldDefaultRejected = client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            val previous = ModuleCrystalAura2.INSTANCE.Advanced.maxSelfDamage.get()
            try {
                ModuleCrystalAura2.INSTANCE.Advanced.maxSelfDamage.set(2f)
                CrystalAura2Spots.placementBases(target, 4.5f)
                    .none { CrystalAura2Spots.scorePlacement(it, target) != null }
            } finally {
                ModuleCrystalAura2.INSTANCE.Advanced.maxSelfDamage.set(previous)
            }
        }
        check(oldDefaultRejected) {
            "This scenario does not reproduce the old default's refusal; the probe is not testing the reported bug"
        }
        check(client { m ->
            val target = m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity
            CrystalAura2Spots.placementBases(target, 4.5f)
                .any { CrystalAura2Spots.scorePlacement(it, target) != null }
        }) { "The default safety settings still refuse every safe placement in an armoured close-range fight" }

        val healthBefore = client { m ->
            (m.level!!.entitiesForRendering().first { it.type == EntityTypes.HUSK } as LivingEntity).health
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = true }
        var damaged = false
        var stageSeen: ModuleCrystalAura2.Stage? = null
        for (tick in 1..PLACE_WAIT_TICKS) {
            ticks(1)
            stageSeen = stageSeen ?: client { ModuleCrystalAura2.currentStageForTest() }
            val health = client { m ->
                (m.level!!.entitiesForRendering().firstOrNull { it.type == EntityTypes.HUSK } as? LivingEntity)?.health
            } ?: break
            if (health < healthBefore) {
                damaged = true
                break
            }
        }
        check(damaged) {
            "An armoured player fighting an armoured target was never acted on " +
                "(stage: $stageSeen, probe: $armoured)"
        }
        client { ModuleCrystalAura2.INSTANCE.enabled = false }
        ticks(3)
    }


})
