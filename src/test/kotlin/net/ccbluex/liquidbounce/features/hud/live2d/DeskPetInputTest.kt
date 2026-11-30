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
package net.ccbluex.liquidbounce.features.hud.live2d

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The three input rules the mascot has to follow, each of which is a visible bug when it does not.
 *
 * - A hand that lets go of the key it tapped has to fall back to the key it is still holding.
 * - The mouse's buttons have to show on the artwork's mouse when they are pressed.
 * - The hand holding the mouse has to slide with the pointer.
 *
 * The first is checked on [HandKeys]; the other two are checked on the rig, because they depend on which parameter the
 * artwork binds to which drawable.
 */
class DeskPetInputTest {

    @Test
    fun `a released tap falls back to the key still held`() {
        val hand = HandKeys()
        hand.press("KeyW")
        hand.press("KeyA")
        assertEquals("KeyA", hand.current, "the tap should take the hand")

        hand.release("KeyA")
        assertEquals("KeyW", hand.current, "letting the tap go should put the hand back on the held key")

        hand.release("KeyW")
        assertNull(hand.current, "releasing every key should lift the hand")
    }

    @Test
    fun `a repeated press does not stack up`() {
        // Auto-repeat, or two mappings bound to the same cap, arrive as repeated presses of a key that is already held.
        val hand = HandKeys()
        hand.press("KeyW")
        hand.press("KeyW")
        hand.press("KeyW")
        hand.release("KeyW")
        assertNull(hand.current, "one release has to lift a key that was pressed several times")
    }

    @Test
    fun `releasing a key the hand is not on leaves the hand alone`() {
        val hand = HandKeys()
        hand.press("KeyW")
        hand.press("KeyA")
        hand.release("KeyS")
        assertEquals("KeyA", hand.current)
        hand.release("KeyW")
        assertEquals("KeyA", hand.current, "the key underneath stays until it is released itself")
    }

    @Test
    fun `the mouse buttons drive the artwork that draws them`() {
        val model = model()
        val instance = Moc3Instance(model)

        // Each cap of the mouse is its own two-keyform band, bound to its own parameter. Driving anything else leaves
        // the cap unlit, which is what "pressing the mouse does not turn the button blue" looked like.
        assertBandDrives(model, instance, "mouse_left", "ParamMouseLeftDown")
        assertBandDrives(model, instance, "mouse_right", "ParamMouseRightDown")
    }

    @Test
    fun `the hand holding the mouse slides with the pointer`() {
        val model = model()
        val instance = Moc3Instance(model)

        // `ParamMouseX`/`ParamMouseY` are the paw's slide across the mouse mat. Leaving them at zero is why the cat
        // turned its head but kept its hand nailed to the middle of the mouse.
        val hand = model.meshIds.indexOf("righthand")
        assertEquals(true, hand >= 0, "the mascot has no hand-on-the-mouse mesh")

        for (parameter in listOf("ParamMouseX", "ParamMouseY")) {
            val index = model.parameterIndex(parameter)
            assertEquals(true, index >= 0, "the mascot has no $parameter")

            val before = instance.meshVertices[hand].copyOf()
            instance.setParameter(index, model.parameterMax[index])
            instance.evaluate()
            val after = instance.meshVertices[hand]

            val moved = before.indices.any { abs(after[it] - before[it]) > 0.001f }
            assertEquals(true, moved, "$parameter does not move the hand on the mouse")
        }
    }

    /** Whether [parameter] moves the visible drawable called [meshName]. */
    private fun assertBandDrives(model: Moc3Model, instance: Moc3Instance, meshName: String, parameter: String) {
        val mesh = model.meshIds.indexOf(meshName)
        assertEquals(true, mesh >= 0, "the mascot has no $meshName mesh")
        val index = model.parameterIndex(parameter)
        assertEquals(true, index >= 0, "the mascot has no $parameter")

        val before = instance.meshOpacity[mesh]
        val wasVisible = instance.meshVisible[mesh]
        instance.setParameter(index, if (model.parameterDefault[index] != model.parameterMax[index]) {
            model.parameterMax[index]
        } else {
            model.parameterMin[index]
        })
        instance.evaluate()

        val changed = instance.meshOpacity[mesh] != before || instance.meshVisible[mesh] != wasVisible
        assertEquals(true, changed, "$parameter does not show or hide $meshName")
    }

    private fun model(): Moc3Model = Moc3Model.parse(
        javaClass.getResourceAsStream("/assets/liquidbounce/live2d/bongocat/standard/demomodel.moc3")!!
            .use { it.readBytes() },
    )
}
