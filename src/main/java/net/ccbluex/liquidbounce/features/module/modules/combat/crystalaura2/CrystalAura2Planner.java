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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.ComboMode;
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.Stage;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockOffsetOptions;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTargetFindingOptions;
import net.ccbluex.liquidbounce.utils.block.targetfinding.ClickableCenterTargetPositionFactory;
import net.ccbluex.liquidbounce.utils.block.targetfinding.FaceHandlingOptions;
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlayerLocationOnPlacement;
import net.ccbluex.liquidbounce.utils.combat.CombatManager;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

public final class CrystalAura2Planner {
    private static Stage reason = Stage.Searching;

    private CrystalAura2Planner() {
    }

    public static Stage tick() {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        ComboMode mode = module.comboMode();
        boolean anchorCommitted = CrystalAura2Combos.ownsAnchorSequence(mode);
        if (CombatManager.INSTANCE.getShouldPauseCombat() || Minecraft.getInstance().gui.screen() != null) {
            CrystalAura2ActionController.reset();
            if (!anchorCommitted) {
                CrystalAura2Combos.reset();
            }
            module.targetTracker.reset();
            return reason = Stage.Idle;
        }

        LivingEntity previous = module.targetTracker.getTarget();
        LivingEntity target = previous != null && previous.isAlive()
            && CrystalAura2Combos.keepsTarget(previous, mode)
            && (CrystalAura2Combos.awaitingSwordFollowUp() || module.targetTracker.validate(previous))
            ? previous : module.targetTracker.selectFirst(LivingEntity::isAlive);
        CrystalAura2ActionController.updateTarget(target);
        if (target == null && !anchorCommitted) {
            CrystalAura2Combos.reset();
            return reason = Stage.NoTarget;
        }

        if (mode != ComboMode.None) {
            Stage comboStage = CrystalAura2Combos.tick(target, mode);
            if (comboStage != null && comboBlocksNormalLoop(comboStage)) {
                if (comboStage == Stage.Acting || !CrystalAura2Combos.awaitingSwordFollowUp()) {
                    CrystalAura2ActionController.cancelPendingAction();
                }
                return reason = comboStage;
            }
        } else {
            CrystalAura2Combos.reset();
        }

        reason = CrystalAura2ActionController.tick();
        return reason;
    }

    public static boolean comboBlocksNormalLoop(Stage stage) {
        return stage == Stage.Rotating || stage == Stage.Acting || stage == Stage.Waiting || stage == Stage.TimedOut;
    }

    public static Stage lastReasonForTest() {
        return reason;
    }

    static BlockPlacementTargetFindingOptions placementOptions(HotbarItemSlot slot, double range) {
        return new BlockPlacementTargetFindingOptions(
            BlockOffsetOptions.Default,
            new FaceHandlingOptions(ClickableCenterTargetPositionFactory.INSTANCE, false),
            slot.getItemStack(),
            new PlayerLocationOnPlacement(),
            range
        );
    }
}
