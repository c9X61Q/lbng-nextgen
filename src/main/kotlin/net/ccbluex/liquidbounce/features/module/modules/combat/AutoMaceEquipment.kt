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
package net.ccbluex.liquidbounce.features.module.modules.combat

import net.ccbluex.liquidbounce.utils.item.attackSpeed
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments

internal fun ModuleAutoMace.weapon(p: LocalPlayer): Int {
    if (!autoSwap) return mace(p)
    val sword: Int = find(p, { s -> s.`is`(ItemTags.SWORDS) })
    if (sword >= 0) return sword
    val fast: Int = fastHotbar(p)
    if (fast >= 0) return fast
    val item: Int = find(p, ModuleAutoMace::fastItem)
    if (item >= 0) return item
    val spare: Int = find(p, { it.isEmpty })
    return if (spare >= 0) spare else mace(p)
}

internal fun ModuleAutoMace.fastItem(item: ItemStack): Boolean {
    return (item.getItem() is BlockItem || item.has(DataComponents.FOOD)) &&
        item.attackSpeed >= ItemStack.EMPTY.attackSpeed
}

internal fun ModuleAutoMace.fastHotbar(p: LocalPlayer): Int {
    return fastHotbar(p, false)
}

internal fun ModuleAutoMace.fastHotbar(p: LocalPlayer, preferFood: Boolean): Int {
    var block: Int = -1
    var food: Int = -1
    for (i in 0..<9) {
        val stack: ItemStack = p.getInventory().getItem(i)
        if (stack.isEmpty()) return i
        if ((if (preferFood) food else block) >= 0 || !fastItem(stack)) continue
        if (stack.has(DataComponents.FOOD) && food < 0) food = i
        if (stack.getItem() is BlockItem && block < 0) block = i
    }
    if (preferFood && food >= 0) return food
    return if (block >= 0) block else food
}

internal fun ModuleAutoMace.equip(p: LocalPlayer, weapon: Int) {
    original = p.getInventory().getSelectedSlot()
    heldSlot = if (weapon < 9) weapon else original
    if (weapon >= 9) {
        borrowed = weapon
        borrowedWeapon = p.getInventory().getItem(weapon).copy()
        swap(p, borrowed, heldSlot)
    }
    // Starting mid-fall, selecting a fresh sword for even one tick would discard
    // an already charged hand. Decide before sending the first slot change.
    if (!p.onGround() && weapon != original && autoSwap) {
        if (p.getInventory().getItem(original).isEmpty() || fastHotbar(p) == original) {
            chargeSlot = original
        }
        prepareSmashHand(p, p.entityInteractionRange(), 0.0f)
    }
    if (chargeSlot < 0) select(p, heldSlot)
}

internal fun ModuleAutoMace.chargeCount(p: LocalPlayer): Int {
    var count: Int =
        if (p.getOffhandItem().`is`(Items.WIND_CHARGE)) p.getOffhandItem().getCount() else 0
    for (i in 0..<(if (inventory) 36 else 9)) {
        if (!(count < 2)) break
        val stack: ItemStack = p.getInventory().getItem(i)
        if (stack.`is`(Items.WIND_CHARGE)) count += stack.getCount()
    }
    return count
}

internal fun ModuleAutoMace.availablePearl(p: LocalPlayer): Int {
    if (
        p.getHealth() + p.getAbsorptionAmount() <= 5 ||
            p.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance())
    )
        return -1
    return if (p.getOffhandItem().`is`(Items.ENDER_PEARL)) 40
    else find(p, { s -> s.`is`(Items.ENDER_PEARL) })
}

internal fun ModuleAutoMace.usableWings(stack: ItemStack): Boolean {
    return stack.`is`(Items.ELYTRA) && LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST)
}

internal fun ModuleAutoMace.wings(p: LocalPlayer): Int {
    if (
        !elytraChase.get() ||
            !p.inventoryMenu.getCarried().isEmpty() ||
            !p.inventoryMenu.getSlot(CHEST_SLOT).mayPickup(p)
    )
        return -1
    if (usableWings(p.getItemBySlot(EquipmentSlot.CHEST))) {
        // Already wearing wings. Reserve a chestplate or an empty slot to take them off.
        val armor: Int =
            find(
                p,
                { s ->
                    !s.isEmpty() &&
                        !s.`is`(Items.ELYTRA) &&
                        p.getEquipmentSlotForItem(s) == EquipmentSlot.CHEST
                },
            )
        return if (armor >= 0) armor else find(p, { it.isEmpty })
    }
    return find(p, ModuleAutoMace::usableWings)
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
    if (
        p != null &&
            mc.gameMode != null &&
            p.containerMenu === p.inventoryMenu &&
            p.inventoryMenu.getCarried().isEmpty() &&
            p.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA) &&
            ItemStack.isSameItemSameComponents(savedChest, p.getInventory().getItem(chestSource))
    ) {
        swapChest(p, chestSource)
        if (!p.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA) && p.isFallFlying())
            p.stopFallFlying()
    }
    chestSource = -1
    savedChest = ItemStack.EMPTY
}

internal fun ModuleAutoMace.spear(p: LocalPlayer): Int {
    if (!spearChase.get() || p.getFoodData().getFoodLevel() <= 6) return -1
    return find(
        p,
        { s -> s.has(DataComponents.PIERCING_WEAPON) && s.getEnchantment(Enchantments.LUNGE) > 0 },
    )
}

internal fun ModuleAutoMace.releaseHand(p: LocalPlayer) {
    if (chargeSlot >= 0 && p.getInventory().getSelectedSlot() == chargeSlot) select(p, heldSlot)
    chargeSlot = -1
}

internal fun ModuleAutoMace.find(p: LocalPlayer, matches: (ItemStack) -> Boolean): Int {
    val selected: Int = p.getInventory().getSelectedSlot()
    if (matches(p.getInventory().getItem(selected))) return selected
    for (i in 0..<(if (inventory) 36 else 9)) {
        if (matches(p.getInventory().getItem(i))) return i
    }
    return -1
}

internal fun ModuleAutoMace.charge(p: LocalPlayer): Int {
    if (p.getCooldowns().isOnCooldown(Items.WIND_CHARGE.getDefaultInstance())) return -1
    return if (p.getOffhandItem().`is`(Items.WIND_CHARGE)) 40
    else find(p, { s -> s.`is`(Items.WIND_CHARGE) })
}

internal fun ModuleAutoMace.mace(p: LocalPlayer): Int {
    return mace(p, 0.0)
}

internal fun ModuleAutoMace.mace(p: LocalPlayer, fall: Double): Int {
    var best: Int = -1
    var score: Int = -1
    for (i in 0..<(if (inventory) 36 else 9)) {
        val stack: ItemStack = p.getInventory().getItem(i)
        if (!stack.`is`(Items.MACE)) continue
        var rating: Int =
            stack.getEnchantment(if (fall >= 5) Enchantments.DENSITY else Enchantments.BREACH)
        if (chain) rating += 10 * stack.getEnchantment(Enchantments.WIND_BURST)
        if (rating > score) {
            best = i
            score = rating
        }
    }
    return best
}

// Borrow an axe ahead of impact. Swapping it back on the attack tick can race durability updates.
internal fun ModuleAutoMace.prepareAxe(p: LocalPlayer, mace: Int): Int {
    val axe: Int = find(p, { stack -> stack.`is`(ItemTags.AXES) })
    if (axe < 9) return axe
    if (axeSource >= 0) return -1
    val fast: Int = fastHotbar(p, true)
    var spare: Int = -1
    for (i in 8 downTo 0) {
        if (i == heldSlot || i == chargeSlot || i == mace || i == maceHotbar || i == fast) continue
        spare = i
        if (p.getInventory().getItem(i).isEmpty()) break
    }
    if (spare < 0) return -1
    swap(p, axe, spare)
    axeSource = axe
    axeHotbar = spare
    return spare
}

// Keep inventory clicks out of the sword -> mace -> sword attack itself.
internal fun ModuleAutoMace.prepareMace(p: LocalPlayer, fall: Double): Int {
    val slot: Int = mace(p, fall)
    if (slot < 9) return slot
    if (maceSource >= 0) restoreMace(p)
    var spare: Int = -1
    for (i in 0..<9) {
        val item: ItemStack = p.getInventory().getItem(i)
        if (
            i == heldSlot ||
                i == chargeSlot ||
                i == axeHotbar ||
                item.`is`(Items.MACE) ||
                item.`is`(Items.WIND_CHARGE)
        )
            continue
        spare = i
        if (item.isEmpty()) break
    }
    if (spare < 0) return slot
    swap(p, slot, spare)
    maceSource = slot
    maceHotbar = spare
    return spare
}

internal fun ModuleAutoMace.restoreMace(p: LocalPlayer) {
    if (
        maceSource >= 0 &&
            (p.getInventory().getItem(maceHotbar).`is`(Items.MACE) ||
                p.getInventory().getItem(maceHotbar).isEmpty())
    ) {
        swap(p, maceSource, maceHotbar)
    }
    maceHotbar = -1
    maceSource = maceHotbar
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
