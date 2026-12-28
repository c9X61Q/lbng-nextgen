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
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

internal fun ModuleAutoMace.usableWings(stack: ItemStack): Boolean {
    return stack.`is`(Items.ELYTRA) && LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST)
}

internal fun ModuleAutoMace.swapChest(p: LocalPlayer, source: Int) {
    if (source < 9) {
        swap(p, CHEST_SLOT, source)
        return
    }
    // Main inventory and menu indices agree for slots 9..35.
    val empty: Boolean = p.getInventory().getItem(source).isEmpty()
    if (!empty) pickup(p, source)
    pickup(p, CHEST_SLOT)
    if (!p.inventoryMenu.getCarried().isEmpty()) pickup(p, source)
}

private fun ModuleAutoMace.pickup(p: LocalPlayer, slot: Int) {
    checkNotNull(mc.gameMode)
        .handleContainerInput(p.inventoryMenu.containerId, slot, 0, ContainerInput.PICKUP, p)
}

internal fun ModuleAutoMace.restoreChest(p: LocalPlayer?) {
    if (chestSource < 0) return
    val canSwap = mc.gameMode != null && p?.containerMenu === p?.inventoryMenu
    if (
        p != null && canSwap && p.inventoryMenu.carried.isEmpty &&
            p.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA) &&
            ItemStack.isSameItemSameComponents(savedChest, p.getInventory().getItem(chestSource))
    ) {
        swapChest(p, chestSource)
        if (!p.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA) && p.isFallFlying()) {
            p.stopFallFlying()
        }
    }
    chestSource = -1
    savedChest = ItemStack.EMPTY
}
