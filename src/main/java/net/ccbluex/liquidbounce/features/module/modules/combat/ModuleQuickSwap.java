/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.module.modules.combat;

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace;

import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.features.module.modules.combat.QuickSwapRules.Weapon;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.EnumSet;
import java.util.function.BooleanSupplier;

/** Selects a weapon only for the duration of an existing attack. */
public final class ModuleQuickSwap extends ClientModule {
    public static final ModuleQuickSwap INSTANCE = new ModuleQuickSwap();

    public final ChoiceListValue<Weapon> fromSword = rule(Weapon.Sword, Weapon.Mace);
    public final ChoiceListValue<Weapon> fromMace = rule(Weapon.Mace, Weapon.Off);
    public final ChoiceListValue<Weapon> fromSpear = rule(Weapon.Spear, Weapon.Off);
    public final ChoiceListValue<Weapon> fromEmptyHand = rule(Weapon.EmptyHand, Weapon.Off);
    public final ChoiceListValue<Weapon> fromAxe = rule(Weapon.Axe, Weapon.Off);
    public final ChoiceListValue<Weapon> fromAny = enumChoice("FromAny", Weapon.Off);
    public final Value<Boolean> silent = bool("Silent", true);
    public final Value<Boolean> switchBack = bool("SwitchBack", true);
    public final Value<Boolean> withKillAura = bool("WithKillAura", true);

    private boolean swapping;
    private boolean attacked;

    private ModuleQuickSwap() {
        super("QuickSwap", ModuleCategories.COMBAT);
    }

    private ChoiceListValue<Weapon> rule(Weapon source, Weapon destination) {
        return enumChoice("From" + source.name(), destination, EnumSet.complementOf(EnumSet.of(source)));
    }

    private static Weapon classify(ItemStack stack) {
        if (stack.isEmpty()) return Weapon.EmptyHand;
        if (stack.is(ItemTags.SWORDS)) return Weapon.Sword;
        if (stack.is(Items.MACE)) return Weapon.Mace;
        if (stack.has(DataComponents.PIERCING_WEAPON)) return Weapon.Spear;
        if (stack.is(ItemTags.AXES)) return Weapon.Axe;
        return Weapon.Off;
    }

    private int destination(Entity target, boolean aura) {
        if (!getRunning() || swapping || (aura && !withKillAura.get())
            || !(target instanceof LivingEntity living) || !living.isAlive()
            || ModuleAutoMace.INSTANCE.getOwnsHotbar()) return -1;

        var player = getMc().player;
        if (player == null || getMc().gameMode == null || player == target || player.isSpectator()
            || !player.isAlive() || player.isUsingItem() || player.isHandsBusy()) return -1;

        var inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();
        Weapon source = classify(inventory.getItem(selected));
        Weapon exact = switch (source) {
            case Sword -> fromSword.get();
            case Mace -> fromMace.get();
            case Spear -> fromSpear.get();
            case EmptyHand -> fromEmptyHand.get();
            case Axe -> fromAxe.get();
            case Off -> Weapon.Off;
        };
        int slot = QuickSwapRules.select(selected, exact, fromAny.get(), i -> classify(inventory.getItem(i)));
        if (slot < 0 || !inventory.getItem(slot).isItemEnabled(player.level().enabledFeatures())
            || player.cannotAttackWithItem(inventory.getItem(slot), 0)) return -1;
        if (source == Weapon.Spear) {
            double range = player.entityInteractionRange();
            if (target.getBoundingBox().distanceToSqr(player.getEyePosition()) > range * range) return -1;
        }
        return slot;
    }

    public boolean willSwapForAura(Entity target) {
        return destination(target, true) >= 0;
    }

    public boolean isSwapping() {
        return swapping;
    }

    // Minecraft.startAttack's return value describes mining, not whether an entity was hit.
    public void markAttack() {
        if (swapping) attacked = true;
    }

    public boolean attack(Entity target, boolean aura, BooleanSupplier original) {
        var hotbar = SilentHotbar.INSTANCE;
        if (hotbar.isSlotModified()) return original.getAsBoolean();
        int slot = destination(target, aura);
        if (slot < 0) return original.getAsBoolean();

        var player = getMc().player;
        var gameMode = getMc().gameMode;
        var inventory = player.getInventory();
        int previous = inventory.getSelectedSlot();
        boolean hidden = silent.get();
        if (hidden && !hotbar.selectSlotSilently(this, slot, 1)) return original.getAsBoolean();
        if (!hidden) inventory.setSelectedSlot(slot);
        swapping = true;
        attacked = false;
        boolean keep = false;
        try {
            // Let vanilla or KillAura choose the normal attack or spear stab from the selected stack.
            boolean result = original.getAsBoolean();
            keep = !switchBack.get() && (aura ? result : attacked);
            return result;
        } finally {
            swapping = false;
            boolean owned = hidden ? hotbar.isSlotModifiedBy(this) : !hotbar.isSlotModified();
            if (hidden && owned) hotbar.resetSlot(this);
            if (owned && getMc().player == player && getMc().gameMode == gameMode) {
                if (hidden && keep && inventory.getSelectedSlot() == previous) {
                    inventory.setSelectedSlot(slot);
                } else if (!hidden && !keep && inventory.getSelectedSlot() == slot) {
                    inventory.setSelectedSlot(previous);
                }
                gameMode.ensureHasSentCarriedItem();
            }
        }
    }
}
