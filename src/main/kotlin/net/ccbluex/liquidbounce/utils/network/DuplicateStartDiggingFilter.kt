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
package net.ccbluex.liquidbounce.utils.network

import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket

/**
 * Vanilla emits one START_DESTROY_BLOCK for a target. Several automation paths can reach the same
 * target in one tick; drop only the exact duplicate at the packet boundary.
 */
internal object DuplicateStartDiggingFilter : EventListener {
    private var lastTick = Long.MIN_VALUE
    private var lastPos: Any? = null

    val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.READ_FINAL_STATE) { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled) return@handler
        val packet = event.packet as? ServerboundPlayerActionPacket ?: return@handler
        if (packet.action != ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) return@handler

        val tick = System.nanoTime() / 50_000_000L
        if (tick == lastTick && packet.pos == lastPos) {
            event.cancelEvent()
            return@handler
        }
        lastTick = tick
        lastPos = packet.pos
    }

    @Suppress("unused")
    private val disconnectHandler = handler<DisconnectEvent> {
        lastTick = Long.MIN_VALUE
        lastPos = null
    }
}
