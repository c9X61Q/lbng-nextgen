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
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeDeskPetScreen;
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen;
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativePositionEditorScreen;
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen;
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
        if (client.gui.screen() instanceof SimpleClickGuiScreen clickGui) {
            GlassBackdrop.onGuiDraw(!clickGui.isWorldMode());
            return;
        }
        // These screens blur their own surfaces and keep the rest of the scene sharp.
        if (client.gui.screen() instanceof NativeMusicScreen
            || client.gui.screen() instanceof NativeDeskPetScreen
            || client.gui.screen() instanceof NativePositionEditorScreen) {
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
