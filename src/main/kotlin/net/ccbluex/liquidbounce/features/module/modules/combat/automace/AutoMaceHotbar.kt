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

import net.ccbluex.liquidbounce.utils.network.sendCloseInventory
import net.minecraft.tags.ItemTags
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.Items
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Item
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.minecraft.world.entity.player.Inventory
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.inventory.ContainerInput

internal fun ModuleAutoMace.releaseHand(p: LocalPlayer) {
    if (chargeSlot >= 0 && p.getInventory().getSelectedSlot() == chargeSlot) select(p, heldSlot)
    chargeSlot = -1
}

internal fun ModuleAutoMace.withItem(p: LocalPlayer, slot: Int, action: () -> Boolean): Boolean {
    if (InventoryManager.isInventoryOpen) return false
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
    if (InventoryManager.isInventoryOpenServerSide) p.connection.sendCloseInventory()
}

internal class AutoMaceStagedProjectile(
    val source: Int,
    val hotbar: Int,
    val item: Item,
    val previous: ItemStack,
) {
    fun canRestore(p: LocalPlayer): Boolean {
        val current = p.inventory.getItem(hotbar)
        return (current.isEmpty || current.item == item) && ItemStack.matches(previous, p.inventory.getItem(source))
    }
}

internal fun ModuleAutoMace.stageProjectile(p: LocalPlayer, source: Int): Boolean {
    if (!inventory || source !in Inventory.SELECTION_SIZE..<Inventory.INVENTORY_SIZE) return false
    val item = p.inventory.getItem(source)
    if (item.isEmpty || stagedProjectiles.any { it.item == item.item }) return false
    val hotbar = spareHotbar(p) ?: return false
    val staged = AutoMaceStagedProjectile(source, hotbar, item.item, p.inventory.getItem(hotbar).copy())
    swap(p, source, hotbar)
    stagedProjectiles.add(staged)
    return true
}

internal fun ModuleAutoMace.spareHotbar(p: LocalPlayer): Int? {
    val candidates = (0..<Inventory.SELECTION_SIZE).filterNot {
        it == p.inventory.selectedSlot || isReservedHotbar(it)
    }
    return candidates.firstOrNull { p.inventory.getItem(it).isEmpty }
        ?: candidates.firstOrNull { slot ->
            val item = p.inventory.getItem(slot)
            val essential = item.item == Items.WIND_CHARGE || item.item == Items.ENDER_PEARL ||
                item.item == Items.MACE || item.item == Items.ELYTRA
            !essential && !item.has(DataComponents.PIERCING_WEAPON) &&
                !item.`is`(ItemTags.AXES) && !item.`is`(ItemTags.SWORDS)
        }
}

internal fun ModuleAutoMace.isReservedHotbar(slot: Int): Boolean =
    slot == heldSlot || slot == chargeSlot || slot == maceHotbar || slot == axeHotbar ||
        slot == chestSource || stagedProjectiles.any { it.hotbar == slot }

internal fun ModuleAutoMace.hasBorrowedFrom(slot: Int): Boolean =
    slot == maceSource || slot == axeSource || stagedProjectiles.any { it.source == slot }
