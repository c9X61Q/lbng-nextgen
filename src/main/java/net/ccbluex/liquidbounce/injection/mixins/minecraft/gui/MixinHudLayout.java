/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.injection.mixins.minecraft.gui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ccbluex.liquidbounce.features.hud.VanillaHudLayout;
import net.ccbluex.liquidbounce.features.hud.VanillaHudLayout.Element;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.contextualbar.ContextualBar;
import net.minecraft.client.gui.components.spectator.SpectatorGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Hud.class)
public abstract class MixinHudLayout {
    @WrapMethod(method = "extractCrosshair")
    private void liquidbounce$crosshair(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.CROSSHAIR, graphics, () -> original.call(graphics, delta));
    }

    @WrapMethod(method = "extractItemHotbar")
    private void liquidbounce$hotbar(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.HOTBAR, graphics, () -> original.call(graphics, delta));
    }

    @WrapOperation(method = "extractHotbarAndDecorations", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/spectator/SpectatorGui;extractHotbar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void liquidbounce$spectatorHotbar(SpectatorGui spectator, GuiGraphicsExtractor graphics, Operation<Void> original) {
        VanillaHudLayout.render(Element.HOTBAR, graphics, () -> original.call(spectator, graphics));
    }

    @WrapMethod(method = {"extractPlayerHealth", "extractVehicleHealth"})
    private void liquidbounce$status(GuiGraphicsExtractor graphics, Operation<Void> original) {
        VanillaHudLayout.render(Element.STATUS, graphics, () -> original.call(graphics));
    }

    @WrapOperation(method = "extractHotbarAndDecorations", at = {
        @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/contextualbar/ContextualBar;extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V"),
        @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/contextualbar/ContextualBar;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V")
    })
    private void liquidbounce$contextualBar(ContextualBar bar, GuiGraphicsExtractor graphics, DeltaTracker delta,
                                           Operation<Void> original) {
        VanillaHudLayout.render(Element.EXPERIENCE, graphics, () -> original.call(bar, graphics, delta));
    }

    @WrapOperation(method = "extractHotbarAndDecorations", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/contextualbar/ContextualBar;extractExperienceLevel(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;I)V"))
    private void liquidbounce$experienceLevel(GuiGraphicsExtractor graphics, Font font, int level, Operation<Void> original) {
        VanillaHudLayout.render(Element.EXPERIENCE, graphics, () -> original.call(graphics, font, level));
    }

    @WrapMethod(method = "extractScoreboardSidebar")
    private void liquidbounce$scoreboard(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.SCOREBOARD, graphics, () -> original.call(graphics, delta));
    }

    @WrapMethod(method = "extractEffects")
    private void liquidbounce$effects(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.EFFECTS, graphics, () -> original.call(graphics, delta));
    }

    @WrapMethod(method = "extractBossOverlay")
    private void liquidbounce$bossBars(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.BOSS_BAR, graphics, () -> original.call(graphics, delta));
    }

    @WrapMethod(method = "extractOverlayMessage")
    private void liquidbounce$actionBar(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.ACTION_BAR, graphics, () -> original.call(graphics, delta));
    }

    @WrapMethod(method = "extractTitle")
    private void liquidbounce$titles(GuiGraphicsExtractor graphics, DeltaTracker delta, Operation<Void> original) {
        VanillaHudLayout.render(Element.TITLES, graphics, () -> original.call(graphics, delta));
    }

    @WrapMethod(method = "extractSelectedItemName")
    private void liquidbounce$itemName(GuiGraphicsExtractor graphics, Operation<Void> original) {
        VanillaHudLayout.render(Element.ITEM_NAME, graphics, () -> original.call(graphics));
    }
}
