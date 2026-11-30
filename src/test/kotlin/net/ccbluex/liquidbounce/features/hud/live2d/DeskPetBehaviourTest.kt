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

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.ccbluex.liquidbounce.features.module.modules.render.deskPetLook
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The mascot's behaviour as the reference desktop runtime defines it, checked on the rig and the settings file.
 *
 * Three things decide whether the pet looks like the original: which way it turns when the camera does, how far it
 * turns - the rig's own range, not a constant - and what it is allowed to do on its own. All three are checked here,
 * where a wrong sign or an invented range shows up as a failing assertion instead of as a cat that stares at the sky.
 */
class DeskPetBehaviourTest {

    private fun model(folder: String, file: String): Moc3Model = Moc3Model.parse(
        javaClass.getResourceAsStream("/assets/liquidbounce/live2d/bongocat/$folder/$file")!!
            .use { it.readBytes() },
    )

    private fun settingsJson(folder: String): JsonObject =
        javaClass.getResourceAsStream("/assets/liquidbounce/live2d/bongocat/$folder/cat.model3.json")!!
            .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    @Test
    fun `looking right turns the head right and looking down turns it down`() {
        // Minecraft's yaw grows to the left, its pitch grows downwards. The artwork's head is the other way round
        // vertically, so the two horizontal axes share a sign and the vertical one must not.
        val left = deskPetLook(yRot = 90f, xRot = 0f)
        assertTrue(left.first > 0f, "turning left should aim the head left, got ${left.first}")

        val right = deskPetLook(yRot = -90f, xRot = 0f)
        assertTrue(right.first < 0f, "turning right should aim the head right, got ${right.first}")

        val up = deskPetLook(yRot = 0f, xRot = -90f)
        assertTrue(up.second > 0f, "looking up should lift the head, got ${up.second}")

        val down = deskPetLook(yRot = 0f, xRot = 90f)
        assertTrue(down.second < 0f, "looking down should drop the head, got ${down.second}")
    }

    @Test
    fun `a half turn and straight down reach the ends of the input range`() {
        assertEquals(1f, deskPetLook(180f, 0f).first)
        assertEquals(-1f, deskPetLook(-180f, 0f).first)
        assertEquals(1f, deskPetLook(0f, -90f).second)
        assertEquals(-1f, deskPetLook(0f, 90f).second)
    }

    @Test
    fun `look sensitivity scales and clamps both axes`() {
        val gentle = deskPetLook(90f, 45f, 0.5f)
        assertEquals(0.25f, gentle.first)
        assertEquals(-0.25f, gentle.second)
        assertEquals(0f to 0f, deskPetLook(90f, 45f, 0f))
        assertEquals(1f to -1f, deskPetLook(180f, 90f, 2f))
    }

    @Test
    fun `the rig declares its own look range`() {
        for ((folder, file) in MASCOTS) {
            val moc = model(folder, file)
            val instance = Moc3Instance(moc)
            for (id in LOOK_PARAMETERS) {
                val min = instance.parameterMin(id)
                val max = instance.parameterMax(id)
                assertTrue(max > min, "$folder declares no range for $id: [$min, $max]")
            }
            // The head angle is the one the viewer look scales by, so it has to be a real range rather than a pin.
            val headMax = instance.parameterMax("ParamAngleX")
            assertTrue(headMax >= 10f, "$folder's head barely moves: max $headMax")
        }
    }

    @Test
    fun `an unknown parameter has no range instead of a made up one`() {
        val instance = Moc3Instance(model("standard", "demomodel.moc3"))
        assertEquals(0f, instance.parameterMin("ThereIsNoSuchParameter"))
        assertEquals(0f, instance.parameterMax("ThereIsNoSuchParameter"))
    }

    @Test
    fun `the look is scaled by the rig range and never leaves it`() {
        val moc = model("standard", "demomodel.moc3")
        val instance = Moc3Instance(moc)
        instance.setParameter("ParamAngleX", 0f)

        val max = instance.parameterMax("ParamAngleX")
        // Half of the way, gained - the reference runtime's 1.2 - so 0.6 of the range, and still inside it.
        instance.addParameter("ParamAngleX", 0.5f * max * 1.2f)
        assertEquals(0.6f * max, instance.parameter("ParamAngleX"), 0.01f)

        instance.addParameter("ParamAngleX", max)
        assertEquals(max, instance.parameter("ParamAngleX"), "the look overshot the rig's own maximum")
    }

    @Test
    fun `the bundled mascots do not animate themselves`() {
        // The reference runtime only starts motions from a group named `Idle`. The bundled mascots name their groups
        // after their content, so the pet must sit still rather than firing the lightning clip every few seconds.
        for ((folder, file) in MASCOTS) {
            val references = settingsJson(folder).getAsJsonObject("FileReferences")
                .getAsJsonObject("Motions")
            assertNull(references.get("Idle"), "$folder grew an Idle group; the idle check needs updating")
        }
    }

    @Test
    fun `the lock groups are the motions the shortcut toggles`() {
        for ((folder, _) in MASCOTS) {
            val groups = settingsJson(folder).getAsJsonObject("FileReferences").getAsJsonObject("Motions")
            val locked = groups.entrySet().filter { it.key.endsWith("_lock") }
            assertTrue(locked.isNotEmpty(), "$folder has no hold group, so the toggle path is never exercised")
            for ((group, entries) in locked) {
                assertTrue(
                    entries.asJsonArray.size() > 0,
                    "$folder declares $group without any motion in it",
                )
            }
        }
    }

    @Test
    fun `a clip that only poses the cat leaves the head free for the look`() {
        // The hold clip pins the left paw but touches nothing the look writes, which is what lets the two compose.
        val json = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/live2d_motion2.motion3.json",
        )?.bufferedReader()?.use { it.readText() }
        assertNotNull(json, "missing the bundled hold clip")
        val curves = JsonParser.parseString(json).asJsonObject.getAsJsonArray("Curves")
        val driven = curves.map { it.asJsonObject.get("Id").asString }
        assertTrue(driven.none { it in LOOK_PARAMETERS }, "the hold clip drives the look: $driven")
    }

    @Test
    fun `the look covers exactly the parameters the reference runtime moves`() {
        // Kept as data so a rig that renames them is caught here rather than by a pet that stops following the camera.
        assertEquals(
            listOf("ParamAngleX", "ParamAngleY", "ParamEyeBallX", "ParamEyeBallY", "ParamBodyAngleX"),
            LOOK_PARAMETERS,
        )
        val instance = Moc3Instance(model("standard", "demomodel.moc3"))
        for (id in LOOK_PARAMETERS) {
            assertTrue(abs(instance.parameterMax(id)) > 0f, "the mascot has no $id to drive")
        }
    }

    private companion object {
        val MASCOTS = listOf(
            "standard" to "demomodel.moc3",
            "keyboard" to "demomodel2.moc3",
            "gamepad" to "demomodel3.moc3",
        )

        val LOOK_PARAMETERS = listOf(
            "ParamAngleX", "ParamAngleY", "ParamEyeBallX", "ParamEyeBallY", "ParamBodyAngleX",
        )
    }
}
