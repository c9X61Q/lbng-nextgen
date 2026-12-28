/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.hud.live2d

import org.lwjgl.sdl.SDLGamepad.*
import org.lwjgl.sdl.SDLInit.SDL_INIT_GAMEPAD
import org.lwjgl.sdl.SDLInit.SDL_InitSubSystem
import org.lwjgl.sdl.SDLInit.SDL_QuitSubSystem
import org.lwjgl.sdl.SDLStdinc.SDL_free
import kotlin.math.abs

internal data class BongoCatStick(val x: Float = 0f, val y: Float = 0f, val clicked: Boolean = false) {
    val active get() = clicked || abs(x) > 0.001f || abs(y) > 0.001f
}

/** Polls the first mapped controller without consuming the game's SDL events. */
internal class BongoCatGamepad : AutoCloseable {
    private var device = 0L
    private var initialized = false
    private var nextScanAt = 0L
    private val held = HashSet<String>()

    fun update(pet: DeskPetAnimator, now: Long, onPress: (String) -> Unit) {
        if (device != 0L && !SDL_GamepadConnected(device)) {
            SDL_CloseGamepad(device)
            device = 0L
            reset(pet)
        }
        if (device == 0L && now >= nextScanAt) {
            nextScanAt = now + 1_000_000_000L
            connect()
        }
        if (device == 0L) return

        for ((button, key) in buttons) setButton(pet, key, SDL_GetGamepadButton(device, button), onPress)
        setButton(pet, "LeftTrigger2", axis(SDL_GAMEPAD_AXIS_LEFT_TRIGGER) > 0.05f, onPress)
        setButton(pet, "RightTrigger2", axis(SDL_GAMEPAD_AXIS_RIGHT_TRIGGER) > 0.05f, onPress)
        pet.leftStick = BongoCatStick(
            axis(SDL_GAMEPAD_AXIS_LEFTX), axis(SDL_GAMEPAD_AXIS_LEFTY), "LeftThumb" in held,
        )
        pet.rightStick = BongoCatStick(
            axis(SDL_GAMEPAD_AXIS_RIGHTX), axis(SDL_GAMEPAD_AXIS_RIGHTY), "RightThumb" in held,
        )
    }

    private fun connect() {
        if (!initialized) initialized = SDL_InitSubSystem(SDL_INIT_GAMEPAD)
        if (!initialized) return
        val devices = SDL_GetGamepads() ?: return
        try {
            for (index in devices.position() until devices.limit()) {
                device = SDL_OpenGamepad(devices.get(index))
                if (device != 0L) break
            }
        } finally {
            SDL_free(devices)
        }
    }

    private fun axis(axis: Int): Float {
        val raw = SDL_GetGamepadAxis(device, axis).toInt()
        return raw / (if (raw < 0) 32768f else 32767f)
    }

    private fun setButton(pet: DeskPetAnimator, name: String, pressed: Boolean, onPress: (String) -> Unit) {
        if (if (pressed) held.add(name) else held.remove(name)) {
            pet.setKey(name, pressed)
            if (pressed) onPress(name)
        }
    }

    fun reset(pet: DeskPetAnimator) {
        for (key in held) pet.setKey(key, false)
        held.clear()
        pet.leftStick = BongoCatStick()
        pet.rightStick = BongoCatStick()
    }

    override fun close() {
        if (device != 0L) SDL_CloseGamepad(device)
        if (initialized) SDL_QuitSubSystem(SDL_INIT_GAMEPAD)
        device = 0L
        initialized = false
        nextScanAt = 0L
        held.clear()
    }

    private companion object {
        val buttons = listOf(
            SDL_GAMEPAD_BUTTON_DPAD_UP to "DPadUp", SDL_GAMEPAD_BUTTON_DPAD_DOWN to "DPadDown",
            SDL_GAMEPAD_BUTTON_DPAD_LEFT to "DPadLeft", SDL_GAMEPAD_BUTTON_DPAD_RIGHT to "DPadRight",
            SDL_GAMEPAD_BUTTON_SOUTH to "South", SDL_GAMEPAD_BUTTON_EAST to "East",
            SDL_GAMEPAD_BUTTON_WEST to "West", SDL_GAMEPAD_BUTTON_NORTH to "North",
            SDL_GAMEPAD_BUTTON_LEFT_SHOULDER to "LeftTrigger", SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER to "RightTrigger",
            SDL_GAMEPAD_BUTTON_LEFT_STICK to "LeftThumb", SDL_GAMEPAD_BUTTON_RIGHT_STICK to "RightThumb",
            SDL_GAMEPAD_BUTTON_BACK to "Select", SDL_GAMEPAD_BUTTON_START to "Start", SDL_GAMEPAD_BUTTON_GUIDE to "Mode",
            SDL_GAMEPAD_BUTTON_MISC1 to "Misc1", SDL_GAMEPAD_BUTTON_MISC2 to "Misc2",
            SDL_GAMEPAD_BUTTON_MISC3 to "Misc3", SDL_GAMEPAD_BUTTON_MISC4 to "Misc4",
            SDL_GAMEPAD_BUTTON_MISC5 to "Misc5", SDL_GAMEPAD_BUTTON_MISC6 to "Misc6",
            SDL_GAMEPAD_BUTTON_LEFT_PADDLE1 to "LeftPaddle1", SDL_GAMEPAD_BUTTON_LEFT_PADDLE2 to "LeftPaddle2",
            SDL_GAMEPAD_BUTTON_RIGHT_PADDLE1 to "RightPaddle1", SDL_GAMEPAD_BUTTON_RIGHT_PADDLE2 to "RightPaddle2",
            SDL_GAMEPAD_BUTTON_TOUCHPAD to "Touchpad",
        )
    }
}
