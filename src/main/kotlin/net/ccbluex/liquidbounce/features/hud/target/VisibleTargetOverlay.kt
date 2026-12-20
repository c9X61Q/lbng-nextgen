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
package net.ccbluex.liquidbounce.features.hud.target

import net.ccbluex.liquidbounce.interfaces.EntityRenderStateAddition
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal object VisibleTargetOverlay {
    fun pickedPoint(entity: LivingEntity): Vec3? {
        val hit = mc.hitResult as? EntityHitResult ?: return null
        return hit.location.takeIf { mc.crosshairPickEntity === entity && hit.entity === entity }
    }

    /** A visible body below a low ceiling is sufficient. Never use the point *above* the head as proof
     * of visibility: it can be exposed over an otherwise solid wall. */
    fun visible(entity: LivingEntity, state: EntityRenderState, picked: Vec3?): Boolean {
        val player = mc.player ?: return false
        val camera = mc.gameRenderer.mainCamera()
        if (camera.entity() !== player || player.isSpectator || entity === player || entity.level() !== player.level() ||
            !entity.isAlive || state.isInvisible || entity.isInvisible || entity.isInvisibleTo(player)) return false

        fun exposed(point: Vec3): Boolean = hasLineOfSight(camera.position(), point, player) &&
            player.level().clip(ClipContext(camera.position(), point, ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, player)).type == HitResult.Type.MISS

        if (picked != null) return exposed(picked)
        return exposed(Vec3(state.x, state.y + state.eyeHeight, state.z)) ||
            exposed(Vec3(state.x, state.y + state.boundingBoxHeight / 2.0, state.z))
    }

    fun entityOf(state: EntityRenderState): LivingEntity? =
        (state as? EntityRenderStateAddition)?.`liquid_bounce$getEntity`() as? LivingEntity

    /** Only a current vanilla pick, with a matching current render state. Never recover a hidden player name. */
    fun focusedState(entity: LivingEntity): EntityRenderState? {
        val picked = pickedPoint(entity) ?: return null
        val state = mc.gameRenderer.gameRenderState().levelRenderState.entityRenderStates
            .firstOrNull { entityOf(it) === entity } ?: return null
        if (state.nameTag == null && (entity is Player || entity.hasCustomName())) return null
        return state.takeIf { visible(entity, state, picked) }
    }

    // The client receives a dummy objective even for a server's HEALTH criterion. Read the *formatted*
    // vanilla label only: custom/blank number formats must never reveal the underlying score.
    private val healthLabel = Regex("""(\d{1,5})\s+(?:HP|health|生命值|血量|[❤♥]️?)""", RegexOption.IGNORE_CASE)

    fun parseHealth(label: String): Int? = healthLabel.matchEntire(label.trim())?.groupValues?.get(1)?.toIntOrNull()

    fun publicHealth(state: EntityRenderState): Int? {
        val score = state.scoreText ?: return null
        if (state.nameTag == null || state.distanceToCameraSq >= 100.0 ||
            score.toFlatList().any { it.style.isObfuscated }) return null
        return parseHealth(score.string)
    }
}
