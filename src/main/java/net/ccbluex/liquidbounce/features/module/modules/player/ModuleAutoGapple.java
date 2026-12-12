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
package net.ccbluex.liquidbounce.features.module.modules.player;

import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.KeybindIsPressedEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class ModuleAutoGapple extends ClientModule {
    public static final ModuleAutoGapple INSTANCE = new ModuleAutoGapple();

    public final RangedValue<Float> health = floating("Health", 10f, 1f, 20f, "HP");
    public final Value<Boolean> silent = bool("Silent", false);

    private Consumption consumption;

    private ModuleAutoGapple() {
        super("AutoGapple", ModuleCategories.PLAYER);
        on(GameTickEvent.class, event -> tick());
        on(KeybindIsPressedEvent.class, event -> {
            if (event.getKeyBinding() == getMc().options.keyUse && isEating(getMc().player)) {
                event.setPressed(true);
            }
        });
        on(WorldChangeEvent.class, event -> {
            consumption = null;
            SilentHotbar.INSTANCE.resetSlot(this);
        });
    }

    private void tick() {
        if (!getInGame()) {
            return;
        }

        LocalPlayer player = getPlayer();
        if (consumption != null) {
            if (!isEating(player)) {
                finish(player);
            }
            return;
        }

        if (player.getHealth() >= health.get() || player.isDeadOrDying() || player.isSpectator()
            || player.isUsingItem() || getMc().gui.screen() != null) {
            return;
        }

        HotbarItemSlot slot = SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.GOLDEN_APPLE);
        if (slot == null) {
            slot = SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.ENCHANTED_GOLDEN_APPLE);
        }
        if (slot != null) {
            startEating(player, slot);
        }
    }

    private void startEating(LocalPlayer player, HotbarItemSlot slot) {
        ItemStack stack = slot.getItemStack();
        Item apple = stack.getItem();
        Integer index = slot.getHotbarIndex();
        int previousSlot = -1;

        if (index != null) {
            if (silent.get()) {
                if (!SilentHotbar.INSTANCE.selectSlotSilently(this, slot, stack.getUseDuration(player) + 2)) {
                    return;
                }
            } else {
                if (SilentHotbar.INSTANCE.isSlotModified()) {
                    return;
                }
                Inventory inventory = player.getInventory();
                previousSlot = inventory.getSelectedSlot();
                inventory.setSelectedSlot(index);
            }
        }

        consumption = new Consumption(slot, apple, previousSlot);
        InteractionUtilsKt.useItem(slot.getUseHand(), player.getYRot(), player.getXRot(), SwingMode.DO_NOT_HIDE);
        if (!isEating(player)) {
            finish(player);
        }
    }

    private boolean isEating(LocalPlayer player) {
        return consumption != null && player != null && player.isUsingItem()
            && player.getUsedItemHand() == consumption.slot().getUseHand()
            && player.getUseItem().is(consumption.apple());
    }

    /** The portion of the current apple consumed, or -1 when the module has no active use. */
    public float eatingProgress() {
        LocalPlayer player = getMc().player;
        if (!isEating(player)) {
            return -1f;
        }
        int duration = player.getUseItem().getUseDuration(player);
        return duration > 0 ? Mth.clamp((float) player.getTicksUsingItem() / duration, 0f, 1f) : -1f;
    }

    private void finish(LocalPlayer player) {
        Consumption finished = consumption;
        consumption = null;
        SilentHotbar.INSTANCE.resetSlot(this);
        if (player != null && finished != null && finished.previousSlot() >= 0
            && player.getInventory().getSelectedSlot() == finished.slot().getHotbarIndex()) {
            player.getInventory().setSelectedSlot(finished.previousSlot());
        }
    }

    @Override
    public void onDisabled() {
        LocalPlayer player = getMc().player;
        if (isEating(player) && getMc().gameMode != null) {
            getMc().gameMode.releaseUsingItem(player);
        }
        finish(player);
    }

    private record Consumption(HotbarItemSlot slot, Item apple, int previousSlot) {
    }
}
