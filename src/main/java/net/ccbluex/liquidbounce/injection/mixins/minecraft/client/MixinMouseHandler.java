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

package net.ccbluex.liquidbounce.injection.mixins.minecraft.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import net.ccbluex.liquidbounce.additions.MouseHandlerAddition;
import net.ccbluex.liquidbounce.event.EventManager;
import net.ccbluex.liquidbounce.event.events.*;
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleZoom;
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldInputPassthrough;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MixinMouseHandler implements MouseHandlerAddition {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private double xpos;

    @Shadow
    private double ypos;

    @Shadow
    private boolean mouseGrabbed;

    @Shadow
    private boolean ignoreFirstMove;

    @Shadow
    private MouseButtonInfo activeButton;

    @Shadow
    private double mousePressedTime;

    @Unique
    @Override
    public void liquidbounce$setPosition(double x, double y) {
        this.xpos = x;
        this.ypos = y;
        InputConstants.releaseMouse(this.minecraft.getWindow(), this.xpos, this.ypos);
    }

    @Unique
    @Override
    public boolean liquidbounce$isMouseGrabbed() {
        return this.mouseGrabbed;
    }

    /**
     * Grabs the mouse without the stock {@code grabMouse} side effect of closing the open screen: the world ClickGUI
     * needs the camera to turn while its screen stays open.
     */
    @Unique
    @Override
    public void liquidbounce$forceGrabMouse() {
        if (this.mouseGrabbed || !this.minecraft.isWindowActive()) {
            return;
        }
        this.mouseGrabbed = true;
        this.xpos = this.minecraft.getWindow().getScreenWidth() / 2.0;
        this.ypos = this.minecraft.getWindow().getScreenHeight() / 2.0;
        InputConstants.grabMouse(this.minecraft.getWindow(), this.xpos, this.ypos);
        this.minecraft.missTime = 10000;
        this.ignoreFirstMove = true;
    }

    /**
     * Feeds a synthetic press into the open screen through the stock click path, used by the ClickGUI game tests to
     * drive the virtual pointer without a real mouse.
     */
    @Unique
    @Override
    public void liquidbounce$simulateScreenPress(double x, double y, int button) {
        Screen screen = this.minecraft.gui.screen();
        if (screen == null) {
            return;
        }
        this.xpos = x;
        this.ypos = y;
        MouseButtonInfo info = new MouseButtonInfo(button, 0);
        this.activeButton = info;
        this.mousePressedTime = Blaze3D.getTime();
        screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, info), false);
    }

    @Unique
    @Override
    public void liquidbounce$simulateScreenDrag(double deltaX, double deltaY) {
        Screen screen = this.minecraft.gui.screen();
        if (screen == null || this.activeButton == null) {
            return;
        }
        screen.mouseDragged(new net.minecraft.client.input.MouseButtonEvent(this.xpos, this.ypos, this.activeButton), deltaX, deltaY);
    }

    @Unique
    @Override
    public void liquidbounce$simulateScreenRelease() {
        Screen screen = this.minecraft.gui.screen();
        MouseButtonInfo released = this.activeButton;
        this.activeButton = null;
        this.mousePressedTime = 0.0;
        if (screen == null || released == null) {
            return;
        }
        screen.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(this.xpos, this.ypos, released));
    }

    /**
     * Hook mouse button event
     */
    @Inject(method = "onButton", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;overlay()Lnet/minecraft/client/gui/screens/Overlay;", shift = At.Shift.BEFORE, ordinal = 0))
    private void hookMouseButton(long window, MouseButtonInfo input, int action, CallbackInfo ci) {
        final var button = input.button();
        EventManager.INSTANCE.callEvent(new MouseButtonEvent(
                InputConstants.Type.MOUSE.getOrCreate(button),
                button,
                action,
                input.modifiers(),
                this.minecraft.gui.screen()
        ));
    }

    /**
     * The world ClickGUI keeps a screen open while the player plays. Vanilla stops feeding attack/use and the hotbar
     * as soon as any screen exists, so this rewrites the screen check: when the crosshair is not over a card the
     * press is the game's, and only a card actually under the crosshair keeps it.
     */
    @ModifyExpressionValue(method = "onButton", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;screen()Lnet/minecraft/client/gui/screens/Screen;", ordinal = 1))
    private Screen liquidbounce$worldClickGuiReleasesMouse(Screen original) {
        return NativeWorldInputPassthrough.releasesToWorld() ? null : original;
    }

    /**
     * Vanilla checks the screen a second time in front of [KeyMapping.set]/[KeyMapping.click]; without rewriting this
     * one too, a free crosshair would skip the screen dispatch but still never deliver the press to the world. The
     * same [NativeWorldInputPassthrough.ownsMouse] answer keeps both checks consistent.
     */
    @ModifyExpressionValue(method = "onButton", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;screen()Lnet/minecraft/client/gui/screens/Screen;", ordinal = 3))
    private Screen liquidbounce$worldClickGuiReleasesKeyMapping(Screen original) {
        return NativeWorldInputPassthrough.releasesToWorld() ? null : original;
    }

    /**
     * The wheel follows the same rule as the buttons: over a card it scrolls the card's list, anywhere else it keeps
     * switching the hotbar exactly as if no GUI were open.
     */
    @ModifyExpressionValue(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;screen()Lnet/minecraft/client/gui/screens/Screen;", ordinal = 0))
    private Screen liquidbounce$worldClickGuiReleasesWheel(Screen original) {
        return NativeWorldInputPassthrough.releasesToWorld() ? null : original;
    }

    /**
     * Hook mouse scroll event
     */
    @Inject(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;overlay()Lnet/minecraft/client/gui/screens/Overlay;", shift = At.Shift.BEFORE, ordinal = 0), cancellable = true)
    private void hookMouseScroll(long window, double horizontal, double vertical, CallbackInfo callbackInfo) {
        if (EventManager.INSTANCE.callEvent(new MouseScrollEvent(horizontal, vertical)).isCancelled()) {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isSpectator()Z", shift = At.Shift.BEFORE), cancellable = true)
    private void hookMouseScroll(long window, double horizontal, double vertical, CallbackInfo ci, @Local(name = "wheel") int i) {
        if (EventManager.INSTANCE.callEvent(new MouseScrollInHotbarEvent(i)).isCancelled()) {
            ci.cancel();
        }
    }

    /**
     * Hook mouse cursor event
     */
    @Inject(method = "onMove", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z", shift = At.Shift.BEFORE, ordinal = 0))
    private void hookCursorPos(long handle, double xpos, double ypos, double xrel, double yrel, CallbackInfo ci) {
        EventManager.INSTANCE.callEvent(new MouseCursorEvent(xpos, ypos, xrel, yrel));
    }

    @ModifyExpressionValue(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
    private boolean injectZoomCondition1(boolean original) {
        return original || ModuleZoom.INSTANCE.getRunning();
    }

    @ModifyExpressionValue(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isScoping()Z"))
    private boolean injectZoomCondition2(boolean original) {
        return original || ModuleZoom.INSTANCE.getRunning();
    }

    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), require = 1, allow = 1)
    private void modifyMouseRotationInput(LocalPlayer instance, double cursorDeltaX, double cursorDeltaY, Operation<Void> original) {
        final MouseRotationEvent event = new MouseRotationEvent(cursorDeltaX, cursorDeltaY);
        EventManager.INSTANCE.callEvent(event);

        if (!event.isCancelled()) {
            original.call(instance, event.getCursorDeltaX(), event.getCursorDeltaY());
        }
    }

}
