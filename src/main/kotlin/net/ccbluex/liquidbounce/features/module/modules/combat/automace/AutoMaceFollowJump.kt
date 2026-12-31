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

import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.planFollowJump(p: LocalPlayer, elapsed: Int, origin: Vec3) {
    if (followJump?.let { elapsed >= it.fireAt } == true) return
    val enemy = target ?: return
    val plan = flight ?: return
    val observed = observedPearl != null || elapsed >= 5
    if (!valid(enemy) || !p.onGround() || elapsed >= plan.tick || !observed) return
    val canHop = canJumpAgain(p)
    if (!canHop || followJump == null) {
        val offset = pearlAim(enemy).subtract(checkNotNull(pearlEye))
        followJump =
            quickShot(
                checkNotNull(pearlVelocity),
                offset,
                elapsed,
                origin,
                if (canHop) null else movement(p),
                closeBoost,
                plan.tick + 3,
            )
    }
}

internal fun ModuleAutoMace.validFollowJump(p: LocalPlayer, jump: AutoMaceFlightPlan.JumpShot) =
    valid(target) && (jump.jumpAt < 0 || canJumpAgain(p))

internal fun ModuleAutoMace.waitForFollowJump(
    p: LocalPlayer,
    elapsed: Int,
    jump: AutoMaceFlightPlan.JumpShot,
): Boolean {
    if (!validFollowJump(p, jump)) return false
    if (elapsed < jump.jumpAt || jump.jumpAt < 0 && elapsed < jump.fireAt) return true
    if (elapsed == jump.jumpAt && p.onGround()) {
        jumpAt = p.tickCount + 1
        return true
    }
    return elapsed < jump.fireAt && p.deltaMovement.y > 0
}
