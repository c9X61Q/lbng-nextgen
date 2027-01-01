/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import kotlin.math.ceil
import net.ccbluex.liquidbounce.utils.math.getNearestPoint
import net.minecraft.world.phys.shapes.CollisionContext
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.flightmodel.AutoMaceFlightModels
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.phys.Vec3

private fun glideRotation(p: LocalPlayer, direction: Vec3) =
    Rotation(Rotation.lookingAt(direction, p.position()).yaw, AutoMaceFlightModels.GLIDE_PITCH)

internal fun ModuleAutoMace.startGlide(p: LocalPlayer, reach: Double): Boolean {
    val enemy = target ?: return false
    val canDeploy = elytraChase.get() && !glideUsed && !protectedFall && !p.onGround()
    if (!canDeploy || p.deltaMovement.y > 0 || p.y - enemy.y < 2.5 || !p.hasLineOfSight(enemy)) {
        return false
    }
    val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
    if (
        offset.horizontalDistance() <= reach ||
            offset.subtract(p.getDeltaMovement().scale(5.0)).horizontalDistance() <= reach
    ) {
        return false
    }
    val source: Int = wings(p)
    if (source < 0 || chestSource >= 0) return false
    glideUsed = true
    releaseHand(p)
    val wearing: Boolean = usableWings(p.getItemBySlot(EquipmentSlot.CHEST))
    chestSource = source
    startedWithElytra = wearing
    savedChest =
        (if (wearing) {
                p.getInventory().getItem(source)
            } else {
                p.getItemBySlot(EquipmentSlot.CHEST)
            })
            .copy()
    if (!wearing) swapChest(p, source)
    if (InventoryManager.isInventoryOpen || !p.inventoryMenu.carried.isEmpty ||
        !usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) || !p.tryToStartFallFlying()
    ) {
        restoreChest(p, reset = true)
        return false
    }
    p.connection.send(
        ServerboundPlayerCommandPacket(
            p,
            ServerboundPlayerCommandPacket.Action.START_FALL_FLYING,
        )
    )
    enter(Phase.GLIDE)
    aim(glideRotation(p, enemy.position()))
    return true
}

internal fun ModuleAutoMace.continueGlide(p: LocalPlayer): Boolean {
    val enemy = target ?: return false
    val airborne = p.isFallFlying && !p.onGround() && !p.horizontalCollision
    val wings = usableWings(p.getItemBySlot(EquipmentSlot.CHEST))
    if (!elytraChase.get() || !airborne || !wings || ticks >= 100) {
        return false
    }
    if (!valid(enemy) || !p.hasLineOfSight(enemy)) return false
    peakY = Math.max(peakY, p.getY())
    val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
    val gap = offset.horizontalDistance()
    val reach = p.entityInteractionRange()
    val velocity = p.deltaMovement
    if (gap > targetRange || gap <= reach || offset.y > -3 && velocity.y <= 0) return false

    val rotation = glideRotation(p, enemy.position())
    val forecast = forecastGlide(p, rotation)
    if (forecast == null) {
        if (offset.subtract(velocity.scale(5.0)).horizontalDistance() <= reach) return false
    } else {
        if (!p.level().noCollision(p, p.boundingBox.expandTowards(forecast.displacement))) return false
        val step = enemy.position().subtract(enemy.oldPosition())
        val motion = if (step.lengthSqr() > .36) step.normalize().scale(.6) else step
        if (shouldDismount(offset, motion, velocity, forecast, reach)) return false
    }
    aim(rotation)
    return true
}

internal fun ModuleAutoMace.tryLunge(p: LocalPlayer, reach: Double): Boolean {
    val slot = spear(p)
    val enemy = target ?: return false
    val delta = enemy.position().subtract(p.position())
    if (slot < 0 || delta.horizontalDistance() <= reach || DirectionalInput(mc.options).isMoving ||
        !p.hasLineOfSight(enemy)) {
        return false
    }
    if (chaseAtApex && p.deltaMovement.y > 0.65) return false
    val item = p.inventory.getItem(slot)
    val rotation = lungeRotation(p, delta, item.getEnchantment(Enchantments.LUNGE)) ?: return false
    return executeLunge(p, slot, item, rotation)
}

private fun ModuleAutoMace.lungeRotation(p: LocalPlayer, delta: Vec3, level: Int): Rotation? {
    val motion = p.deltaMovement
    val exitY = p.y + minOf(0.0, delta.y + 2)
    val time = PlayerSimulationCache.getSimulationForLocalPlayer().simulateBetween(1..24)
        .takeWhile { it.pos.y > exitY }
        .count()
    val travel = (1 - Math.pow(0.91, maxOf(4, time).toDouble())) / 0.09
    val need = delta.scale(1 / travel).subtract(motion)
    if (need.x * delta.x + need.z * delta.z <= 0.08 * delta.horizontalDistance()) return null
    val pitch = Math.toDegrees(Math.acos(minOf(1.0, need.horizontalDistance() / (0.458 * level))))
    val geometric = Rotation(Rotation.fromRotationVec(need).yaw, pitch.toFloat())
    return if (spearTechnology == ModuleAutoMace.Technology.NEURAL) {
        neuralLunge(p, geometric, delta, travel, level)
    } else {
        geometric
    }
}

private fun ModuleAutoMace.executeLunge(
    p: LocalPlayer,
    slot: Int,
    item: ItemStack,
    rotation: Rotation,
): Boolean {
    if (chargeSlot < 0) {
        chargeSlot = fastHotbar(p)
        if (chargeSlot < 0) return false
        select(p, chargeSlot)
        aim(rotation)
        return true
    }
    aim(rotation)
    if (chaseAtApex || p.getAttackStrengthScale(0.5f) < 0.99f ||
        RotationManager.serverRotation.directionAngleTo(rotation) > 8) {
        return true
    }
    val piercing = item.get(DataComponents.PIERCING_WEAPON)
    if (piercing != null) {
        val animation = item.attackAnimation
        val used = withItem(p, slot) {
            if (RotationManager.actualServerRotation.directionAngleTo(rotation) > 8) return@withItem false
            checkNotNull(mc.gameMode).piercingAttack(animation, piercing)
            true
        }
        if (!used) return false
        nextStab = p.tickCount + (lungeDelay + 49) / 50
    }
    return piercing != null
}

internal fun ModuleAutoMace.protect(p: LocalPlayer) {
    if (InventoryManager.isInventoryOpen) return
    if (protectedFall || !clutch || p.getDeltaMovement().y >= 0 || p.fallDistance < 2) return
    val slot: Int = charge(p, hotbarOnly = true)
    if (slot < 0) return
    val collision = p.fallingPlayer(RotationManager.movementYaw).findCollision(16) ?: return
    val block = collision.pos ?: return
    val forecast = PlayerSimulationCache.getSimulationForLocalPlayer()
    val feet = forecast.getSnapshotAt(collision.tick + 1).pos
    val shape = p.level().getBlockState(block).getCollisionShape(p.level(), block, CollisionContext.of(p))
    val support = shape.toAabbs().map { it.move(block) }.minByOrNull { it.distanceToSqr(feet) } ?: return
    if (!needsClutch(
            peakY,
            windImpactY,
            support.maxY,
            p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
            p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER),
        )
    ) {
        return
    }
    val surface = Vec3(feet.x, support.maxY, feet.z)
    val inside = support.getNearestPoint(surface).lerp(support.center, 0.05)
    val impact = Vec3(inside.x, support.maxY, inside.z)
    val flight = impact.subtract(p.eyePosition)
    val inherited = movement(p).dot(flight.normalize())
    val speed = TrajectoryInfo.WIND_CHARGE.initialVelocity + inherited
    if (speed <= 0) return
    val flightTicks = ceil(flight.length() / speed).toInt()
    val ready = aimProjectile(Rotation.lookingAt(impact, p.eyePosition))
    isAimingClutch = true
    if (ready && clutchWindow(collision.tick, flightTicks) &&
        useProjectile(p, slot, RotationManager.actualServerRotation)
    ) {
        protectedFall = true
        if (phase != Phase.HIT && phase != Phase.LAND) enter(Phase.RECOVER)
    }
}
