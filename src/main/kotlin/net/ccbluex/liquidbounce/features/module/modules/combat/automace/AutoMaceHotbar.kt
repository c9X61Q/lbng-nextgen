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
import net.minecraft.world.inventory.ContainerInput

internal fun ModuleAutoMace.releaseHand(p: LocalPlayer) {
    if (chargeSlot >= 0 && p.getInventory().getSelectedSlot() == chargeSlot) select(p, heldSlot)
    chargeSlot = -1
}

internal fun ModuleAutoMace.withItem(p: LocalPlayer, slot: Int, action: () -> Boolean): Boolean {
    val previous: Int = p.getInventory().getSelectedSlot()
    if (slot >= 9) swap(p, slot, previous) else select(p, slot)
    try {
        return action()
    } finally {
        if (slot >= 9) swap(p, slot, previous) else select(p, previous)
    }
}

internal fun ModuleAutoMace.select(p: LocalPlayer, slot: Int) {
    p.getInventory().setSelectedSlot(slot)
    checkNotNull(mc.gameMode).ensureHasSentCarriedItem()
}

internal fun ModuleAutoMace.swap(p: LocalPlayer, slot: Int, hotbar: Int) {
    checkNotNull(mc.gameMode)
        .handleContainerInput(p.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, p)
}
