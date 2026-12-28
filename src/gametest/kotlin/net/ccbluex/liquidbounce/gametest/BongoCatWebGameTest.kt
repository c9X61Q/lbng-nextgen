/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.gametest

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModel
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import org.lwjgl.sdl.SDLGamepad.SDL_GAMEPAD_AXIS_COUNT
import org.lwjgl.sdl.SDLGamepad.SDL_GAMEPAD_AXIS_LEFTX
import org.lwjgl.sdl.SDLGamepad.SDL_GAMEPAD_BUTTON_COUNT
import org.lwjgl.sdl.SDLGamepad.SDL_GAMEPAD_BUTTON_SOUTH
import org.lwjgl.sdl.SDLInit.SDL_INIT_GAMEPAD
import org.lwjgl.sdl.SDLInit.SDL_InitSubSystem
import org.lwjgl.sdl.SDLInit.SDL_QuitSubSystem
import org.lwjgl.sdl.SDLJoystick.*
import org.lwjgl.sdl.SDL_VirtualJoystickDesc
import org.lwjgl.system.MemoryStack

class BongoCatWebGameTest : SingleplayerGameTest(test@{
    if (client { BrowserBackendManager.backend?.isInitialized != true }) return@test
    context.restoring(ModuleDeskPet) {
        client { ModuleDeskPet.enabled = true }
        for (model in ModuleDeskPet.PetModel.entries) {
            client { ModuleDeskPet.selectModelForTest(model) }
            ticks(100)
            check(client { ModuleDeskPet.webHudForTest() }) { "Web HUD did not draw ${model.tag}" }
            context.takeScreenshot("bongocat-hud-${model.folder}")
            if (model == ModuleDeskPet.PetModel.STANDARD) {
                client { pressAltFour() }
                awaitClient("Alt+4 to lock the waving pose", 60) {
                    ModuleDeskPet.animatorForTest()?.isHolding == true
                }
                client { pressAltFour() }
                awaitClient("Alt+4 to release the waving pose", 60) {
                    ModuleDeskPet.animatorForTest()?.isHolding == false
                }

            }
            if (model == ModuleDeskPet.PetModel.KEYBOARD) {
                context.input.holdKey(InputConstants.KEY_W)
                ticks(6)
                check(client { ModuleDeskPet.animatorForTest()?.activeKey(Live2DModel.Side.LEFT) == "KeyW" })
                context.input.holdKey(InputConstants.KEY_A)
                ticks(6)
                check(client { ModuleDeskPet.animatorForTest()?.activeKey(Live2DModel.Side.LEFT) == "KeyA" })
                context.input.releaseKey(InputConstants.KEY_A)
                ticks(6)
                check(client { ModuleDeskPet.animatorForTest()?.activeKey(Live2DModel.Side.LEFT) == null })
                context.input.releaseKey(InputConstants.KEY_W)
            }
        }

        val (id, handle) = client {
            check(SDL_InitSubSystem(SDL_INIT_GAMEPAD))
            val id = MemoryStack.stackPush().use { stack ->
                val desc = SDL_VirtualJoystickDesc.calloc(stack)
                desc.version(desc.sizeof()).type(SDL_JOYSTICK_TYPE_GAMEPAD.toShort())
                    .naxes(SDL_GAMEPAD_AXIS_COUNT.toShort()).nbuttons(SDL_GAMEPAD_BUTTON_COUNT.toShort())
                    .name(stack.UTF8("BongoCat Virtual Gamepad"))
                SDL_AttachVirtualJoystick(desc)
            }
            check(id != 0)
            id to SDL_OpenJoystick(id).also { check(it != 0L) }
        }
        try {
            client {
                check(SDL_SetJoystickVirtualAxis(handle, SDL_GAMEPAD_AXIS_LEFTX, 24000))
                check(SDL_SetJoystickVirtualButton(handle, SDL_GAMEPAD_BUTTON_SOUTH, true))
                SDL_UpdateJoysticks()
            }
            ticks(40)
            check(client { ModuleDeskPet.animatorForTest()?.leftStick?.x?.let { it > 0.5f } == true }) {
                "BongoCat did not read the virtual SDL stick"
            }
            check(client { ModuleDeskPet.animatorForTest()?.activeKey(Live2DModel.Side.RIGHT) == "South" })
            context.takeScreenshot("bongocat-gamepad-input")
        } finally {
            client {
                SDL_CloseJoystick(handle)
                SDL_DetachVirtualJoystick(id)
                SDL_QuitSubSystem(SDL_INIT_GAMEPAD)
            }
        }
        ticks(30)
        check(client { ModuleDeskPet.animatorForTest()?.rightHandDown == false })
    }
})

private fun pressAltFour() {
    // Fabric's TestInput uses zero for KeyEvent.modifiers, even after holdAlt().
    val scancode = InputConstants.KEY_4
    val key = InputConstants.Type.KEYBOARD.getOrCreate(scancode)
    for (action in listOf(InputConstants.PRESS, InputConstants.RELEASE)) {
        EventManager.callEvent(KeyboardKeyEvent(key, '4'.code, scancode, action, InputConstants.MOD_ALT))
    }
}
