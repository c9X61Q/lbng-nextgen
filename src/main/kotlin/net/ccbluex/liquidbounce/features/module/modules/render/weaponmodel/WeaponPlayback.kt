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

package net.ccbluex.liquidbounce.features.module.modules.render.weaponmodel

import org.joml.Matrix4f

/** Tracks the visible item and blends interruptions from the most recently submitted hand pose. */
internal class WeaponPlayback(private val tracks: BlockDeltaTracks) {
    val hands = Array(5) { Matrix4f() }
    private val previousHands = Array(5) { Matrix4f() }
    var clip = tracks.idle
        private set
    var seconds = 0f
        private set
    val looping get() = clip == tracks.idle
    private var started = 0L
    private var previousSwing = 0f
    private var combo = 0
    private var lastSwing = 0L
    private var visible = false
    private var crossFade = false

    fun hide() {
        visible = false
        previousSwing = 0f
        combo = 0
    }

    fun update(now: Long, attack: Float, inspect: Boolean, changedItem: Boolean, speed: Float) {
        val swinging = attack > 0f && (previousSwing == 0f || attack < previousSwing)
        previousSwing = attack
        when {
            !visible || changedItem -> {
                visible = true
                combo = 0
                start(tracks.find("equip") ?: tracks.idle, now, blend = false)
            }
            swinging -> {
                if (now - lastSwing > 1350L) combo = 0
                val next = tracks.find("attack${combo + 1}")
                combo = if (next == null) 1 else combo + 1
                lastSwing = now
                (next ?: tracks.find("attack1"))?.let { start(it, now) }
            }
            inspect && (looping || elapsed(now, speed) >= tracks.duration(clip)) -> {
                tracks.find("inspect")?.let { start(it, now) }
            }
        }

        if (!looping && elapsed(now, speed) >= tracks.duration(clip)) {
            start(tracks.idle, now)
        }
        seconds = elapsed(now, speed)
        tracks.sampleHands(clip, seconds, looping, hands)
        if (crossFade) {
            val alpha = ((now - started) / 120f).coerceIn(0f, 1f)
            for (index in hands.indices) {
                hands[index].set(interpolateTransform(Matrix4f(previousHands[index]), hands[index], alpha))
            }
            crossFade = alpha < 1f
        }
    }

    private fun elapsed(now: Long, speed: Float) = ((now - started).coerceAtLeast(0L) / 1000f) * speed

    private fun start(next: String, now: Long, blend: Boolean = true) {
        for (index in hands.indices) previousHands[index].set(hands[index])
        crossFade = blend
        clip = next
        started = now
    }
}
