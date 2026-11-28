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

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ccbluex.liquidbounce.render.Render2DKt;
import net.ccbluex.liquidbounce.render.engine.type.Color4b;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Gives chat the same plate the rest of the interface stands on.
 *
 * Vanilla paints chat lines on a hard black strip that runs the full width of its column. With the new typeface that
 * strip is the one place the client still looks like a different application: a solid bar next to translucent panes.
 * The replacement is a rounded, translucent plate in the interface's own cool near-black, inset a few units so the
 * text no longer touches its edge, and light enough to let the world through behind it.
 *
 * The text itself is untouched: positions, wrapping and hover handling all stay vanilla's.
 */
@Mixin(targets = "net.minecraft.client.gui.components.ChatComponent$DrawingBackgroundGraphicsAccess")
public abstract class MixinChatGraphicsAccess {

    /** Horizontal inset of the plate around the text, in GUI units. */
    @org.spongepowered.asm.mixin.Unique
    private static final float CHAT_PLATE_INSET = 6.0F;

    @WrapOperation(
        method = "fill",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V")
    )
    private void drawChatPlate(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color,
                               Operation<Void> original) {
        if (x1 <= x0 || y1 <= y0) {
            return;
        }

        // The per-line alpha vanilla passes already fades older lines out; keeping it means scrollback still dims.
        int alpha = (color >>> 24) & 0xFF;
        if (alpha == 0) {
            return;
        }

        // A step lighter than vanilla: the plate is decoration behind type, not a backdrop panel.
        int shaded = (int) (alpha * 0.38F);
        Color4b plate = new Color4b((shaded << 24) | 0x10141E);

        Render2DKt.drawRoundedRect(
            graphics,
            x0 - CHAT_PLATE_INSET, y0, x1, y1,
            3.0F,
            plate,
            null,
            new Color4b(0x1FFFFFFF),
            1.0F
        );
    }

}
