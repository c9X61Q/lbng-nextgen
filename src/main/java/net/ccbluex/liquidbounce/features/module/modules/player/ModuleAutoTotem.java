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

import com.mojang.blaze3d.platform.InputConstants;
import kotlin.ranges.IntRange;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.MouseRotationEvent;
import net.ccbluex.liquidbounce.event.events.MovementInputEvent;
import net.ccbluex.liquidbounce.event.events.PlayerContainerInputEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.features.module.modules.player.offhand.ModuleOffhand;
import net.ccbluex.liquidbounce.utils.input.InputBind;
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction;
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention;
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput;
import net.ccbluex.liquidbounce.utils.network.NetworkUtilsKt;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

public final class ModuleAutoTotem extends ClientModule {
    public static final ModuleAutoTotem INSTANCE = new ModuleAutoTotem();
    private static final long NANOS_PER_MS = 1_000_000L;

    public final Value<Boolean> openInventory = bool("OpenInventory", true);
    public final Value<Boolean> silentOpen = bool("SilentOpen", false);
    public final RangedValue<IntRange> silentMoveDelay = intRange(
        "SilentMoveDelay", new IntRange(100, 120), new IntRange(50, 200), "ms"
    );
    public final Value<Boolean> closeInventory = bool("CloseInventory", true);
    public final Value<Boolean> inventoryOnly = bool("InventoryOnly", false);
    public final Value<Boolean> randomSlot = bool("RandomSlot", true);
    public final RangedValue<IntRange> delay = intRange(
        "Delay", new IntRange(100, 120), new IntRange(50, 200), "ms"
    );
    public final Value<Boolean> extraRandomization = bool("ExtraRandomization", true);
    public final Value<Boolean> showTotemCount = bool("ShowTotemCount", false);

    private final Random random = new Random();
    private final Queue<InventoryAction.Click> clickQueue = new ArrayDeque<>();
    private long delayStartedAt;
    private long delayDuration = -1L;
    private long clickStartedAt;
    private long clickDelay = -1L;
    private boolean closePending;
    private boolean inventoryOpen;
    private boolean silentActive;
    private boolean suppressInput;
    private long suppressUntil;
    private boolean performingClick;
    private Screen lastScreen;

    private ModuleAutoTotem() {
        super(
            "AutoTotem", ModuleCategories.PLAYER, InputConstants.UNKNOWN.getValue(),
            InputBind.BindAction.TOGGLE, false, false, false, true, List.of(), false
        );
        silentOpen.visibleWhen(openInventory::get);
        silentMoveDelay.visibleWhen(() -> openInventory.get() && silentOpen.get());
        closeInventory.visibleWhen(() -> openInventory.get() && !silentOpen.get());
        on(WorldChangeEvent.class, event -> reset());
        on(GameTickEvent.class, event -> tick());
        on(MovementInputEvent.class, EventPriorityConvention.FINAL_DECISION, event -> {
            if (suppressInput) {
                event.setDirectionalInput(DirectionalInput.NONE);
                event.setJump(false);
                event.setSneak(false);
            }
        });
        on(MouseRotationEvent.class, event -> {
            if (suppressInput) {
                event.cancelEvent();
            }
        });
        on(PlayerContainerInputEvent.class, event -> {
            if (silentActive && !performingClick) {
                event.cancelEvent();
            }
        });
    }

    private void tick() {
        if (!getInGame()) {
            return;
        }
        if (suppressInput && System.nanoTime() >= suppressUntil) {
            suppressInput = false;
        }
        if (ModuleOffhand.INSTANCE.isOperating()) {
            clickQueue.clear();
            return;
        }
        trackScreenChange();
        if (getPlayer().isDeadOrDying()) {
            closeInventoryScreen();
            return;
        }

        boolean inInventoryScreen = silentActive || getMc().gui.screen() instanceof InventoryScreen;
        if (openInventory.get() && !inInventoryScreen) {
            clickQueue.clear();
        }
        if (inventoryOnly.get() && !inInventoryScreen) {
            clickQueue.clear();
            return;
        }
        if (!isDelayElapsed()) {
            return;
        }

        InventoryAction.Click queued = clickQueue.peek();
        if (queued != null) {
            if (isClickDelayElapsed()) {
                clickQueue.poll();
                performingClick = true;
                try {
                    queued.performAction();
                } finally {
                    performingClick = false;
                }
                resetClickTimer();
            }
            return;
        }
        if (closePending) {
            closeInventoryScreen();
            return;
        }

        if (getPlayer().getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            if (inventoryOpen) {
                closePending = true;
                resetDelayTimer();
            }
            return;
        }

        ItemSlot totemSlot = findTotemSlot();
        if (totemSlot == null) {
            if (inventoryOpen) {
                closePending = true;
                resetDelayTimer();
            }
            return;
        }
        if (openInventory.get() && !inInventoryScreen) {
            openInventoryScreen();
            return;
        }
        if (inInventoryScreen && !inventoryOpen) {
            inventoryOpen = true;
        }

        clickQueue.add(new InventoryAction.Click(null, totemSlot, 40, ContainerInput.SWAP));
        resetClickTimer();
    }

    private ItemSlot findTotemSlot() {
        List<ItemSlot> totemSlots = new ArrayList<>();
        for (ItemSlot slot : Slots.HotbarAndInventory) {
            if (!slot.getItemStack().is(Items.TOTEM_OF_UNDYING)) {
                continue;
            }
            if (!randomSlot.get()) {
                return slot;
            }
            totemSlots.add(slot);
        }
        if (totemSlots.isEmpty()) {
            return null;
        }
        return totemSlots.get(random.nextInt(totemSlots.size()));
    }

    private int countTotems() {
        int count = getPlayer().getOffhandItem().is(Items.TOTEM_OF_UNDYING)
            ? getPlayer().getOffhandItem().getCount() : 0;
        for (ItemSlot slot : Slots.HotbarAndInventory) {
            if (slot.getItemStack().is(Items.TOTEM_OF_UNDYING)) {
                count += slot.getItemStack().getCount();
            }
        }
        return count;
    }

    private double computeDelay() {
        IntRange range = delay.get();
        double minimum = range.getFirst();
        double maximum = range.getLast();
        double selected = minimum == maximum ? minimum
            : minimum + random.nextDouble() * (maximum - minimum);
        if (!extraRandomization.get() || minimum == maximum) {
            return selected;
        }

        double width = Math.max(1.0, maximum - minimum);
        double center = minimum + width * 0.5;
        double standardDeviation = Math.max(1.0, width / 4.0);
        double result = center + random.nextGaussian() * standardDeviation;
        result = Math.max(minimum, Math.min(maximum, result));
        if (random.nextDouble() < 0.18) {
            double extraMinimum = Math.max(120.0, width * 1.25);
            double extraMaximum = Math.max(350.0, width * 3.25);
            result += extraMinimum + (extraMaximum - extraMinimum) * random.nextDouble();
        }
        return result;
    }

    private boolean isDelayElapsed() {
        if (delayDuration <= 0L) {
            delayDuration = Math.max(1L, Math.round(computeDelay()));
        }
        return System.nanoTime() - delayStartedAt >= delayDuration * NANOS_PER_MS;
    }

    private boolean isClickDelayElapsed() {
        if (clickDelay <= 0L) {
            clickDelay = Math.max(1L, Math.round(computeDelay()));
        }
        return System.nanoTime() - clickStartedAt >= clickDelay * NANOS_PER_MS;
    }

    private void openInventoryScreen() {
        if (silentOpen.get()) {
            silentActive = true;
            suppressInput = true;
            IntRange moveDelay = silentMoveDelay.get();
            long delayMs = moveDelay.getFirst() >= moveDelay.getLast() ? moveDelay.getFirst()
                : ThreadLocalRandom.current().nextLong(moveDelay.getFirst(), moveDelay.getLast() + 1L);
            suppressUntil = System.nanoTime() + delayMs * NANOS_PER_MS;
            NetworkUtilsKt.send1_11_1OpenInventory(getNetwork());
        } else {
            getMc().gui.setScreen(new InventoryScreen(getPlayer()));
        }
        inventoryOpen = true;
        resetDelayTimer();
    }

    private void closeInventoryScreen() {
        if (inventoryOpen) {
            if (silentActive) {
                NetworkUtilsKt.sendCloseInventory(getNetwork());
            } else if (closeInventory.get() && getMc().gui.screen() instanceof InventoryScreen) {
                getPlayer().closeContainer();
            }
        }
        silentActive = false;
        suppressInput = false;
        inventoryOpen = false;
        closePending = false;
    }

    private void trackScreenChange() {
        Screen current = getMc().gui.screen();
        if (current != lastScreen) {
            resetDelayTimer();
            if (lastScreen instanceof InventoryScreen && current == null && !silentActive) {
                inventoryOpen = false;
                closePending = false;
            }
        }
        lastScreen = current;
    }

    private void resetDelayTimer() {
        delayStartedAt = System.nanoTime();
        delayDuration = Math.max(1L, Math.round(computeDelay()));
    }

    private void resetClickTimer() {
        clickStartedAt = System.nanoTime();
        clickDelay = Math.max(1L, Math.round(computeDelay()));
    }

    @Override
    public void onEnabled() {
        resetDelayTimer();
        resetClickTimer();
    }

    @Override
    public void onDisabled() {
        closeInventoryScreen();
        reset();
    }

    private void reset() {
        clickQueue.clear();
        closePending = false;
        inventoryOpen = false;
        silentActive = false;
        suppressInput = false;
        suppressUntil = 0L;
        performingClick = false;
        lastScreen = null;
        delayDuration = -1L;
        clickDelay = -1L;
    }

    @Override
    public String getTag() {
        return showTotemCount.get() ? Integer.toString(countTotems()) : super.getTag();
    }
}
