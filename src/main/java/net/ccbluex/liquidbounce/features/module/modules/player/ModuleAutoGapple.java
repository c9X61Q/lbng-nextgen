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
import net.ccbluex.liquidbounce.event.events.MouseScrollInHotbarEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class ModuleAutoGapple extends ClientModule {
    public static final ModuleAutoGapple INSTANCE = new ModuleAutoGapple();

    public final RangedValue<Float> health = floating("Health", 10f, 1f, 20f, "HP");
    public final Value<Boolean> silent = bool("FullSilent", false);

    private Consumption consumption;
    private int retryDelay;

    private ModuleAutoGapple() {
        super("AutoGapple", ModuleCategories.PLAYER);
        on(GameTickEvent.class, event -> tick());
        on(MouseScrollInHotbarEvent.class, event -> {
            if (isPrivateSingleplayer()) {
                yieldToPlayer(getMc().player);
            }
        });
        on(WorldChangeEvent.class, event -> {
            finish(null);
            retryDelay = 0;
        });
    }

    private void tick() {
        if (!getInGame()) {
            return;
        }

        LocalPlayer player = getPlayer();
        boolean singleplayer = isPrivateSingleplayer();
        if (consumption != null) {
            if (!isEating(player)) {
                finish(player);
            } else if (singleplayer && (getMc().gui.screen() != null
                || player.getInventory().getSelectedSlot() != consumption.visibleSlot()
                || consumption.silent() && consumption.slot().getHotbarIndex() != null
                    && !SilentHotbar.INSTANCE.isSlotModifiedBy(this))) {
                yieldToPlayer(player);
            }
            return;
        }

        if (retryDelay > 0) {
            retryDelay--;
            return;
        }
        if (player.getHealth() >= health.get() || player.isDeadOrDying() || player.isSpectator()
            || player.isUsingItem() || getMc().gui.screen() != null || hasManualInput(player, false)) {
            return;
        }

        HotbarItemSlot slot = findApple(player, Items.GOLDEN_APPLE, singleplayer);
        if (slot == null) {
            slot = findApple(player, Items.ENCHANTED_GOLDEN_APPLE, singleplayer);
        }
        if (slot != null) {
            startEating(player, slot, singleplayer);
        }
    }

    private static HotbarItemSlot findApple(LocalPlayer player, Item apple, boolean singleplayer) {
        HotbarItemSlot offhand = HotbarItemSlot.OFFHAND;
        if (offhand.getItemStack().is(apple)) {
            return offhand;
        }
        if (singleplayer) {
            return SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, apple);
        }
        HotbarItemSlot selected = HotbarItemSlot.of(player.getInventory().getSelectedSlot());
        return selected.getItemStack().is(apple) ? selected : null;
    }

    private void startEating(LocalPlayer player, HotbarItemSlot slot, boolean singleplayer) {
        var gameMode = getMc().gameMode;
        if (gameMode == null || SilentHotbar.INSTANCE.isSlotModified()) {
            return;
        }

        ItemStack stack = slot.getItemStack();
        boolean silentUse = silent.get();
        var inventory = player.getInventory();
        int previousSlot = -1;
        Integer appleSlot = slot.getHotbarIndex();
        if (singleplayer && appleSlot != null) {
            if (silentUse) {
                if (!SilentHotbar.INSTANCE.selectSlotSilently(this, slot, stack.getUseDuration(player) + 2)) {
                    return;
                }
            } else if (inventory.getSelectedSlot() != appleSlot) {
                previousSlot = inventory.getSelectedSlot();
                inventory.setSelectedSlot(appleSlot);
            }
        }

        consumption = new Consumption(slot, stack.getItem(), inventory.getSelectedSlot(), previousSlot, silentUse);
        if (silentUse) {
            gameMode.useItem(player, slot.getUseHand());
        } else {
            InteractionUtilsKt.useItem(slot.getUseHand(), player.getYRot(), player.getXRot(), SwingMode.DO_NOT_HIDE);
        }
        if (!isEating(player)) {
            finish(player);
        }
    }

    public boolean isEating(LocalPlayer player) {
        return consumption != null && player != null && player.isUsingItem()
            && player.getUsedItemHand() == consumption.slot().getUseHand()
            && player.getUseItem().is(consumption.apple());
    }

    public boolean usesSingleplayerEatingControls(LocalPlayer player) {
        return isSilentlyEating(player) && isPrivateSingleplayer();
    }

    public boolean isSilentlyEating(LocalPlayer player) {
        return isEating(player) && consumption.silent();
    }

    public boolean usesSingleplayerOffhandControls(LocalPlayer player) {
        return usesSingleplayerEatingControls(player) && player.getUsedItemHand() == InteractionHand.OFF_HAND;
    }

    private boolean isPrivateSingleplayer() {
        var server = getMc().getSingleplayerServer();
        return server != null && !server.isPublished();
    }

    public ItemStack visibleMainHand(LocalPlayer player, ItemStack fallback) {
        if (player != null && SilentHotbar.INSTANCE.isSlotModifiedBy(this)) {
            var inventory = player.getInventory();
            return inventory.getItem(inventory.getSelectedSlot());
        }
        return fallback;
    }

    public boolean suppressConsumeEffects(LivingEntity entity, ItemStack stack) {
        return entity == getMc().player && isSilentlyEating(getMc().player) && stack.is(consumption.apple());
    }

    public static boolean isEatingSound(SoundEvent sound) {
        return sound.equals(SoundEvents.GENERIC_EAT.value()) || sound.equals(SoundEvents.PLAYER_BURP);
    }

    public boolean suppressCompletionSound(SoundEvent sound, double x, double y, double z) {
        LocalPlayer player = getMc().player;
        return consumption != null && consumption.silent() && player != null && isEatingSound(sound)
            && player.distanceToSqr(x, y, z) < 1.0;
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

    /** Called before vanilla consumes the player's queued clicks. */
    public void yieldForManualInput(LocalPlayer player) {
        if (usesSingleplayerEatingControls(player) && hasManualInput(player, player.getUsedItemHand() == InteractionHand.OFF_HAND)) {
            yieldToPlayer(player);
        }
    }

    private boolean hasManualInput(LocalPlayer player, boolean eatingFromOffhand) {
        Options options = getMc().options;
        if (!eatingFromOffhand && (options.keyAttack.isDown() || options.keyAttack.clickCount > 0)) {
            return true;
        }
        if ((!eatingFromOffhand || !(player.getMainHandItem().getItem() instanceof BlockItem))
            && (options.keyUse.isDown() || options.keyUse.clickCount > 0)) {
            return true;
        }
        if (options.keyDrop.clickCount > 0 || options.keySwapOffhand.clickCount > 0
            || options.keyInventory.clickCount > 0 || options.keyPickItem.clickCount > 0) {
            return true;
        }
        for (KeyMapping key : options.keyHotbarSlots) {
            if (key.clickCount > 0) {
                return true;
            }
        }
        return false;
    }

    private void yieldToPlayer(LocalPlayer player) {
        if (isEating(player)) {
            if (getMc().gameMode != null) {
                getMc().gameMode.releaseUsingItem(player);
            }
            finish(player);
            retryDelay = 4;
        }
    }

    private void finish(LocalPlayer player) {
        Consumption finished = consumption;
        consumption = null;
        SilentHotbar.INSTANCE.resetSlot(this);
        if (player != null && finished != null && finished.previousSlot() >= 0
            && player.getInventory().getSelectedSlot() == finished.visibleSlot()) {
            player.getInventory().setSelectedSlot(finished.previousSlot());
        }
    }

    @Override
    public void onDisabled() {
        LocalPlayer player = getMc().player;
        yieldToPlayer(player);
        finish(player);
        retryDelay = 0;
    }

    private record Consumption(HotbarItemSlot slot, Item apple, int visibleSlot, int previousSlot, boolean silent) {
    }
}
