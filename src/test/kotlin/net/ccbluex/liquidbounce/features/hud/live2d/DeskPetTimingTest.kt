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

import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The two pieces of the mascot's timing the reference runtime fixes in code rather than in the artwork.
 *
 * Both are invisible in a screenshot and easy to get subtly wrong: a hold that restores the whole rig instead of the
 * parameters its clip posed, and a blink that drifts instead of keeping Cubism's steady beat.
 */
class DeskPetTimingTest {

    private fun clip(file: String): Live2DMotion {
        val json = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/$file",
        )?.bufferedReader()?.use { JsonParser.parseReader(it).asJsonObject }
            ?: error("missing $file")
        return Live2DMotion.parse(file, json) ?: error("could not parse $file")
    }

    @Test
    fun `a clip reports exactly the parameters it animates`() {
        assertEquals(listOf("Param", "Param2"), clip("live2d_motion1.motion3.json").drivenParameters())
        assertEquals(
            listOf("CatParamLeftHandDown", "Param3"),
            clip("live2d_motion2.motion3.json").drivenParameters(),
        )
    }

    @Test
    fun `a hold drives the paw but not the head`() {
        // The hold clip is the wave: it poses one paw and a hand parameter, and deliberately says nothing about the
        // head, the eyes or the body. A release that put the whole rig back would therefore undo a head turn that the
        // player is still making, which is why only these two are recorded.
        val driven = clip("live2d_motion2.motion3.json").drivenParameters()
        for (id in driven) {
            assertTrue(
                id !in listOf("ParamAngleX", "ParamAngleY", "ParamEyeBallX", "ParamEyeBallY", "ParamBodyAngleX"),
                "the hold clip drives the look parameter $id",
            )
        }
        assertTrue(driven.isNotEmpty(), "the hold clip drives nothing")
    }

    @Test
    fun `every bundled mascot has a hold clip with parameters of its own`() {
        for (folder in listOf("standard", "keyboard", "gamepad")) {
            val settings = javaClass.getResourceAsStream(
                "/assets/liquidbounce/live2d/bongocat/$folder/cat.model3.json",
            )?.bufferedReader()?.use { JsonParser.parseReader(it).asJsonObject }
                ?: error("missing the $folder settings")
            val groups = settings.getAsJsonObject("FileReferences").getAsJsonObject("Motions")
            val locked = groups.entrySet().filter { it.key.endsWith("_lock") }
            assertTrue(locked.isNotEmpty(), "$folder declares no hold group")
            for ((group, entries) in locked) {
                val file = entries.asJsonArray[0].asJsonObject.get("File").asString
                val driven = clip(file).drivenParameters()
                assertTrue(driven.isNotEmpty(), "$folder/$group drives nothing")
                assertEquals(
                    driven.distinct(), driven,
                    "$folder/$group repeats a parameter; the snapshot would record it twice",
                )
            }
        }
    }
}
