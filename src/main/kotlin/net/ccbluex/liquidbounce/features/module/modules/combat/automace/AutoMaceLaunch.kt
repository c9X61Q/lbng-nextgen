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
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity

internal fun ModuleAutoMace.findStartTarget(p: LocalPlayer): Boolean {
    val canChase = spear(p) >= 0 || wings(p) >= 0
    val onGround = p.onGround()
    val pearlReady = availablePearl(p) >= 0
    val chargeReady = charge(p) >= 0
    val climb = pearlReady && highAltitude.get() && (chargeReady || airPearlStrike.get())
    val approach = projectilePursuit && pearlReady && pearlApproach
    val pair = projectilePursuit && pearlReady && pearlBoost.get() && chargeReady
    val active = if (onGround) approach || pair || chargeReady && hasLaunchSpace(p, 4.0)
    else canChase || approach || pair
    val ready = active || climb
    if (!ready) return false
    val radius = if (canChase || pair || approach) maxOf(targetRange, range) else range
    val candidates = targetSelector.targets()
    target = candidates.firstOrNull { climb && canTriggerClimb(p, it) && p.hasLineOfSight(it) }
        ?: candidates.firstOrNull { active && inRange(p, it, radius, !onGround) && p.hasLineOfSight(it) }
    if (target == null) return false
    return if (onGround) {
        enter(Phase.AIM)
        true
    } else {
        enterAirChase(p)
    }
}

private fun ModuleAutoMace.enterAirChase(p: LocalPlayer): Boolean {
    val slot = weapon(p)
    if (slot < 0 || mace(p, hotbarOnly = true) < 0) return false
    equip(p, slot)
    peakY = p.y + p.fallDistance
    enter(Phase.TRACK)
    return true
}

internal fun ModuleAutoMace.prepareLaunch(p: LocalPlayer) {
    val pearlSlot = pearl(p)
    val glider = wings(p) >= 0
    val spear = spear(p) >= 0
    val enemy = target
    val extended = spear || pearlSlot >= 0 || glider || projectilePursuit && pearlApproach
    val radius = if (extended) maxOf(range, targetRange) else range
    val hasGear = mace(p) >= 0
    if (
        !hasGear || !p.onGround() || ticks > 60 || enemy == null || !valid(enemy) || !p.hasLineOfSight(enemy)
    ) {
        reset(p)
        return
    }
    if (!stageMace(p) || InventoryManager.isInventoryOpen) return
    stageAxe(p)
    if (InventoryManager.isInventoryOpen) return
    stageWindCharges(p)
    if (InventoryManager.isInventoryOpen) return
    val weaponSlot = weapon(p)
    if (weaponSlot < 0) return
    if (tryPassiveClimb(p, enemy, weaponSlot) || isAimingProjectile) return
    if (!inRange(p, enemy, radius, false)) {
        reset(p)
        return
    }
    planLaunch(p, enemy, weaponSlot, pearlSlot, glider, spear)
}

private fun ModuleAutoMace.planLaunch(
    p: LocalPlayer,
    enemy: LivingEntity,
    weaponSlot: Int,
    pearlSlot: Int,
    glider: Boolean,
    spear: Boolean,
) {
    launchY = p.y
    val offset = enemy.position().subtract(p.position())
    val gap = offset.horizontalDistance()
    val inReach = inRange(p, enemy, range, false)
    val closing =
        autoMove &&
            gap < 7 &&
            offset.subtract(movement(p).scale(14.0)).horizontalDistance() <=
                p.entityInteractionRange()
    val hasCharge = charge(p) >= 0
    val canApproach = projectilePursuit && pearlApproach && availablePearl(p) >= 0
    val preferPearl = prefersProjectiles(hasCharge && pearlSlot >= 0 || canApproach, glider, spear)
    closeBoost = hasCharge && pearlSlot >= 0 && inRange(p, enemy, p.entityInteractionRange(), false)
    val tryQuickBoost = hasCharge && pearlSlot >= 0 && (closeBoost || preferPearl && !inReach && !closing)
    if (tryQuickBoost) {
        if (heldSlot < 0) equip(p, weaponSlot)
        val slot = pearl(p)
        if (slot >= 0 && (startPearl(p, slot) || isAimingProjectile)) return
    }
    closeBoost = false
    if (canApproach && (preferPearl || !hasCharge) && (tryPearlApproach(p, enemy) || isAimingProjectile)) return
    if (tryQuickBoost && gap > 40 && canJumpAgain(p)) {
        jumpAt = p.tickCount + 1
        enter(Phase.HOP)
        return
    }
    if (!hasCharge || !hasLaunchSpace(p, 4.0)) {
        reset(p)
        return
    }
    val hasAlternative = closing || glider || spear || inReach
    if (!hasAlternative) {
        if (canApproach && (tryPearlApproach(p, enemy) || isAimingProjectile)) return
        reset(p)
        return
    }
    val waitForGlide = glider && autoMove && gap > 6 && ticks < 3
    if (!waitForGlide || movement(p).horizontalDistance() >= 0.15) launchWindCharge(p, weaponSlot)
}

private fun ModuleAutoMace.launchWindCharge(p: LocalPlayer, weaponSlot: Int) {
    if (InventoryManager.isInventoryOpen) return
    val down = Rotation(p.yRot, 90.0f).normalize()
    if (!aimProjectile(down)) return
    if (heldSlot < 0) equip(p, weaponSlot)
    if (InventoryManager.isInventoryOpen) return
    val slot = charge(p, hotbarOnly = true)
    if (slot < 0 || !useProjectile(p, slot, RotationManager.actualServerRotation)) {
        reset(p)
        return
    }
    windLaunchTick = p.tickCount
    jumpAt = p.tickCount + 1
    enter(Phase.LAUNCH)
}

internal fun ModuleAutoMace.waitForApproach(p: LocalPlayer) {
    val plan = checkNotNull(flight)
    val arrived = p.onGround() && arrived(p.eyePosition, checkNotNull(pearlEye), plan.destination)
    if (arrived || ticks > plan.tick + 20) reset(p)
}

internal fun ModuleAutoMace.tickHop(p: LocalPlayer) {
    val slot = pearl(p)
    val enemy = target
    if (slot < 0 || charge(p) < 0 || enemy == null || !valid(enemy) || !p.hasLineOfSight(enemy) || ticks > 7) {
        reset(p)
        return
    }
    val verticalSpeed = movement(p).y
    if (!p.onGround() && verticalSpeed in 0.0..0.17 && !startPearl(p, slot) && !isAimingProjectile) reset(p)
}

private fun hasLaunchSpace(p: LocalPlayer, height: Double) =
    p.level().noCollision(p, p.boundingBox.expandTowards(0.0, height, 0.0))
