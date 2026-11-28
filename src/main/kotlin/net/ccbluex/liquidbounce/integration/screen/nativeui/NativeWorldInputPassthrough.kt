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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.KeyMapping

/**
 * Lets the movement keys reach the game while the world ClickGUI is open.
 *
 * `KeyboardHandler.keyPress` only writes a key into [KeyMapping] when no screen is open, because an open screen is
 * assumed to own the keyboard. The world ClickGUI is the opposite: it stays open while the player walks, so the keys
 * it does not consume have to be forwarded. The decision lives here instead of in the mixin so the GUI and the test
 * share one definition of "the player keeps the controls".
 *
 * Typing is unaffected: while the search pill or a value editor owns the keyboard the screen consumes its key events
 * before this is consulted, so letters go to the text field rather than to the player.
 */
object NativeWorldInputPassthrough {

    /** `true` while the open screen is the world ClickGUI and it is not holding the keyboard for text entry. */
    @JvmStatic
    fun isActive(): Boolean {
        val screen = mc.gui.screen()
        if (mc.player == null || mc.level == null) return false
        return screen is NativeClickGuiScreen && screen.isWorldMode && !screen.capturesKeyboard
    }

    /**
     * `true` while the crosshair is over a card, or the GUI is mid-gesture.
     *
     * Only then does the interface own the mouse: a press, a wheel notch or a hotbar key must not reach the world
     * through a card the player is aiming at. Anywhere else the crosshair is free space, so the game keeps its input -
     * an open GUI that silences the whole world turns mining and hotbar use off just because a menu is open somewhere
     * behind the player.
     */
    @JvmStatic
    fun ownsMouse(): Boolean {
        if (!isActive()) return false
        val screen = mc.gui.screen() as NativeClickGuiScreen
        return screen.isPointerEngaged()
    }

    /**
     * `true` when this screen's check should be rewritten for the game's: only the world ClickGUI open with a free
     * crosshair hands its input back.
     *
     * Any other screen - a menu, a loading overlay, a world that is unloading - must keep vanilla's answer, so a
     * mixin calls this instead of assuming the passthrough applies to every screen.
     */
    @JvmStatic
    fun releasesToWorld(): Boolean {
        val screen = mc.gui.screen() as? NativeClickGuiScreen ?: return false
        // The screen can outlive the player while a world unloads; vanilla's own checks assume a live player once the
        // screen check answers "no screen", so stay out of the way until there is one.
        if (mc.player == null || mc.level == null) return false
        return screen.isWorldMode && !screen.isPointerEngaged()
    }

    /**
     * Keys the player keeps while the GUI is open: walking, jumping, sneaking and sprinting.
     *
     * Attack, use and the hotbar are left to the GUI only while the crosshair is over a card; elsewhere
     * [ownsMouse] releases them back to the world.
     */
    @JvmStatic
    fun allows(key: InputConstants.Key): Boolean = when (key) {
        mc.options.keyUp.key,
        mc.options.keyDown.key,
        mc.options.keyLeft.key,
        mc.options.keyRight.key,
        mc.options.keyJump.key,
        mc.options.keyShift.key,
        mc.options.keySprint.key,
        -> true

        else -> !ownsMouse() && key.isHotbarOrAction()
    }

    private fun InputConstants.Key.isHotbarOrAction(): Boolean {
        val options = mc.options
        return when (this) {
            options.keyAttack.key,
            options.keyUse.key,
            options.keyPickItem.key,
            options.keySwapOffhand.key,
            options.keyDrop.key,
            -> true

            else -> options.keyHotbarSlots.any { it.key == this }
        }
    }

    /** `true` when [key] must be written into [KeyMapping] despite the open screen. */
    @JvmStatic
    fun shouldPass(key: InputConstants.Key): Boolean = isActive() && allows(key)

}
