/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */

package net.ccbluex.liquidbounce.injection.mixins.minecraft.gui;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DOffscreenRenderer;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud;
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen;
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen;
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop;
import net.ccbluex.liquidbounce.render.gui.GuiCircleLutAtlas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import org.jspecify.annotations.NullMarked;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@NullMarked
@Mixin(GuiRenderer.class)
public abstract class MixinGuiRenderer {

    @Inject(
        method = "draw", at = @At("HEAD")
    )
    private void captureGlassBackdrop(CallbackInfo ci) {
        Live2DOffscreenRenderer.onGuiDraw();
        // GUI state is extracted before the level renders, so this - not the screen's extraction callback - is the
        // first point in the frame where the main target holds the scene the glass has to frost.
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof NativeClickGuiScreen clickGui) {
            GlassBackdrop.onGuiDraw(!clickGui.isWorldMode());
            return;
        }
        // The music player is a window over the game: it samples the backdrop like any other pane, but it does not
        // frost the whole frame, because the scene around it is meant to stay visible.
        if (client.gui.screen() instanceof NativeMusicScreen) {
            GlassBackdrop.onGuiDraw(false);
            return;
        }
        // The native HUD floats over the game the same way, and it has no screen to hook, so it asks for the capture
        // from here: one blurred scene per frame serves every pill, and the flat interface would otherwise frost the
        // wrong frame.
        if (ModuleHud.INSTANCE.isVisible()) {
            GlassBackdrop.onGuiDraw(false);
        }
    }

    @Inject(
        method = "draw", at = @At("RETURN")
    )
    private void afterDraw(CallbackInfo ci) {
        GuiCircleLutAtlas.INSTANCE.resetForNextDraw();
    }

}
