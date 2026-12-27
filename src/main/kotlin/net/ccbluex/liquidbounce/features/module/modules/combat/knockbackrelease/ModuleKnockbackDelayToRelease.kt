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
package net.ccbluex.liquidbounce.features.module.modules.combat.knockbackrelease

import com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL
import net.ccbluex.liquidbounce.event.events.DeathEvent
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerPostTickEvent
import net.ccbluex.liquidbounce.event.events.ScreenEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.player.Limit
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAntiExploit
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.util.Util
import net.minecraft.world.phys.Vec3
import java.util.Locale
import java.util.Optional
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

object ModuleKnockbackDelayToRelease : ClientModule("KnockbackDelayToRelease", ModuleCategories.COMBAT) {
    private const val DOUBLE_TAP_MS = 350L
    private const val PANEL = 0xE622241F.toInt()
    private const val ACCENT = 0xFFF0C486.toInt()
    private const val TEXT = 0xFFF3EFE6.toInt()
    private const val MUTED = 0xFFBEBAB0.toInt()
    private const val PREPARED = 0xFF9FE5AE.toInt()
    private const val PREPARED_BACKGROUND = 0xFF2C4132.toInt()

    private val hud by boolean("HUD", true)
    private val lock = Any()
    private val buffer = KnockbackBuffer()
    private val hotbarClicks = ArrayList<KeyMapping>()
    private var owner: LocalPlayer? = null
    private var firstJumpPress: Long? = null
    private var pendingRelease = Vec3.ZERO

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.FINAL_DECISION) { event ->
        if (!event.original || event.origin != TransferOrigin.INCOMING || event.isCancelled) return@handler
        val packet = event.packet
        if (packet !is ClientboundSetEntityMotionPacket && packet !is ClientboundExplodePacket) return@handler

        synchronized(lock) {
            val player = mc.player ?: return@synchronized
            if (!running || !player.isAlive) return@synchronized
            if (owner !== player) {
                reset()
                owner = player
            }
            if (buffer.isFull) return@synchronized

            val vector = when (packet) {
                is ClientboundSetEntityMotionPacket -> packet.movement.takeIf { packet.id == player.id }
                is ClientboundExplodePacket -> packet.playerKnockback.orElse(null)
                else -> null
            } ?: return@synchronized
            if (!vector.isFinite || vector.lengthSqr() == 0.0) return@synchronized

            if (packet is ClientboundExplodePacket) {
                if (ModuleAntiExploit.canLimit(Limit.EXPLOSION_STRENGTH) &&
                    (abs(vector.x) > 10.0 || abs(vector.y) > 10.0 || abs(vector.z) > 10.0)
                ) return@synchronized

                val connection = mc.connection ?: return@synchronized
                // Apply sound, particles and other explosion effects with their normal packet timing.
                val effects = ClientboundExplodePacket(
                    packet.center, packet.radius, packet.blockCount, Optional.empty(), packet.explosionParticle,
                    packet.explosionSound, packet.blockParticles, packet.playSound,
                )
                mc.packetProcessor().scheduleIfPossible(connection, effects)
            }

            buffer.add(vector)
            event.cancelEvent()
        }
    }

    @Suppress("unused")
    private val keyboardHandler = handler<KeyboardKeyEvent> { event ->
        if (event.screen != null || event.isReleased) return@handler

        if (event.mods and MOD_CONTROL != 0) {
            val number = event.key.numericKeyValue.orElse(0)
            val handled = synchronized(lock) {
                if (owner !== mc.player || !buffer.hasSlot(number)) return@synchronized false
                if (event.isPressed) {
                    buffer.toggle(number)
                }
                mc.options.keyHotbarSlots.firstOrNull { it.matches(event.key) }?.let(hotbarClicks::add)
                true
            }
            if (handled) return@handler
        }

        if (event.isPressed && mc.options.keyJump.matches(event.key)) onJumpPress()
    }

    @Suppress("unused")
    private val mouseHandler = handler<MouseButtonEvent> { event ->
        if (event.screen == null && event.isPressed && mc.options.keyJump.matches(event.key)) onJumpPress()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        synchronized(lock) {
            // The raw key event runs before vanilla registers the hotbar click.
            hotbarClicks.forEach { it.consumeClick() }
            hotbarClicks.clear()
        }
    }

    @Suppress("unused")
    private val releaseHandler = handler<PlayerPostTickEvent> {
        synchronized(lock) {
            val player = owner ?: return@synchronized
            if (player !== mc.player || !player.isAlive) {
                reset()
            } else if (pendingRelease != Vec3.ZERO) {
                // Apply once after vanilla's jump so it cannot replace the stored vertical impulse.
                player.addDeltaMovement(pendingRelease)
                pendingRelease = Vec3.ZERO
            }
        }
    }

    @Suppress("unused")
    private val screenHandler = handler<ScreenEvent> { event ->
        if (event.screen != null) synchronized(lock) {
            firstJumpPress = null
            hotbarClicks.clear()
        }
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> { clear() }

    @Suppress("unused")
    private val disconnectHandler = handler<DisconnectEvent> { clear() }

    @Suppress("unused")
    private val deathHandler = handler<DeathEvent> { clear() }

    override fun onDisabled() = clear()

    private fun clear() = synchronized(lock) { reset() }

    private fun reset() {
        buffer.clear()
        hotbarClicks.clear()
        owner = null
        firstJumpPress = null
        pendingRelease = Vec3.ZERO
    }

    private fun onJumpPress() = synchronized(lock) {
        if (owner !== mc.player || !buffer.hasPrepared) {
            firstJumpPress = null
            return@synchronized
        }
        val now = Util.getMillis()
        val first = firstJumpPress
        if (first != null && now - first <= DOUBLE_TAP_MS) {
            pendingRelease = pendingRelease.add(buffer.release())
            firstJumpPress = null
        } else {
            firstJumpPress = now
        }
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (!hud || mc.gui.hud.isHidden) return@handler
        val rows = synchronized(lock) { if (owner === mc.player) buffer.rows() else emptyList() }
        val labels = rows.map(::formatRow)
        val title = message("hudTitle", rows.size, KnockbackBuffer.CAPACITY)
        val hint = message("hudHint", mc.options.keyJump.translatedKeyMessage)
        val font = mc.font
        val width = maxOf(font.width(title), font.width(hint), labels.maxOfOrNull(font::width) ?: 0) + 16
        val rowHeight = font.lineHeight + 5
        val graphics = event.context
        val left = 8
        val top = 14
        val right = left + width
        val hintTop = top + 5 + rowHeight * (rows.size + 1)
        graphics.fill(left, top, right, hintTop + rowHeight, PANEL)
        graphics.fill(left, top, right, top + 1, ACCENT)
        graphics.text(font, title, left + 8, top + 5, ACCENT)
        rows.forEachIndexed { index, row ->
            val y = top + 5 + rowHeight * (index + 1)
            if (row.prepared) {
                graphics.fill(left + 3, y - 2, right - 3, y + font.lineHeight, PREPARED_BACKGROUND)
                graphics.fill(left + 3, y - 2, left + 5, y + font.lineHeight, PREPARED)
            }
            graphics.text(font, labels[index], left + 8, y, if (row.prepared) PREPARED else TEXT)
        }
        graphics.text(font, hint, left + 8, hintTop, MUTED)
    }

    private fun formatRow(row: KnockbackBuffer.Row): String {
        val vector = row.vector
        val horizontal = vector.horizontalDistance()
        // Compass bearing: north is 0°, east is 90°. Elevation is signed relative to the horizon.
        val bearing = if (horizontal == 0.0) "—" else {
            val degrees = Math.toDegrees(atan2(vector.x, -vector.z)).roundToInt()
            "${Math.floorMod(degrees, 360)}°"
        }
        val elevation = Math.toDegrees(atan2(vector.y, horizontal)).roundToInt()
        return String.format(Locale.ROOT, "#%d   %s / %+d°   %.3f", row.number, bearing, elevation, vector.length())
    }
}
