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

import net.minecraft.world.entity.player.Inventory
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.inventory.ContainerInput

internal fun ModuleAutoMace.releaseHand(p: LocalPlayer) {
    if (chargeSlot >= 0 && p.getInventory().getSelectedSlot() == chargeSlot) select(p, heldSlot)
    chargeSlot = -1
}

internal fun ModuleAutoMace.withItem(p: LocalPlayer, slot: Int, action: () -> Boolean): Boolean {
    val previous: Int = p.getInventory().getSelectedSlot()
    val fromInventory = slot >= Inventory.SELECTION_SIZE
    if (fromInventory) swap(p, slot, previous)
    val equippedSlot = if (fromInventory) previous else slot
    try {
        if (!select(p, equippedSlot)) return false
        return action()
    } finally {
        if (p.inventory.selectedSlot == equippedSlot) select(p, previous)
        if (fromInventory) swap(p, slot, previous)
    }
}

internal fun ModuleAutoMace.select(p: LocalPlayer, slot: Int): Boolean {
    if (!Inventory.isHotbarSlot(slot) || !SilentHotbar.selectSlotSilently(this, slot, 2)) return false
    p.inventory.selectedSlot = slot
    checkNotNull(mc.gameMode).ensureHasSentCarriedItem()
    return true
}

internal fun ModuleAutoMace.swap(p: LocalPlayer, slot: Int, hotbar: Int) {
    checkNotNull(mc.gameMode)
        .handleContainerInput(p.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, p)
}
