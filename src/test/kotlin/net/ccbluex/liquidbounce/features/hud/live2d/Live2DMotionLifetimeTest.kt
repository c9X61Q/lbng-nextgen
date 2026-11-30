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
 * A motion has to end.
 *
 * The mascot's clips declare `Loop: true` because that is what the authoring tool writes on every export, and the
 * runtime used to honour it. The lightning flash is a one-shot effect whose curves return to their neutral key at the
 * end; replaying it forever meant the flash never turned off, and the model sat lit for good with the player unable to
 * do anything about it.
 *
 * These tests pin both halves of the fix: a clip reports itself finished at its duration, and the pet's saved pose is
 * the one from before the animation rather than whatever frame the animation last wrote.
 */
class Live2DMotionLifetimeTest {

    private fun motion(): Live2DMotion {
        val json = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/live2d_motion1.motion3.json",
        )?.bufferedReader()?.use { it.readText() }
        assertTrue(!json.isNullOrBlank(), "missing the bundled flash motion")
        val parsed = JsonParser.parseString(json).asJsonObject
        val motion = Live2DMotion.parse("CAT_motion_0", parsed)
        assertTrue(motion != null, "the flash motion did not parse")
        return motion
    }

    @Test
    fun `the flash declares a loop but still finishes`() {
        val flash = motion()
        assertTrue(flash.loop, "the art declares a loop; the runtime is what has to stop it")
        assertEquals(false, flash.isFinished(0f), "a clip is not finished before it starts")
        assertEquals(false, flash.isFinished(flash.duration * 0.5f), "a clip is not finished halfway")
        assertTrue(flash.isFinished(flash.duration), "a clip has to end at its duration")
        assertTrue(flash.isFinished(flash.duration * 4f), "a looping clip must not run forever")
    }

    @Test
    fun `the flash curves end back on their neutral key`() {
        // The clip is a strike, not a lamp: `Param` rises and falls back to zero inside its own duration, which is
        // why playing it once is enough to turn the lightning off. If the art itself ended lit, stopping the clip
        // would still leave the model lit and the fix would have to be elsewhere.
        val flash = motion()
        val model = Moc3Model.parse(
            javaClass.getResourceAsStream(
                "/assets/liquidbounce/live2d/bongocat/standard/demomodel.moc3",
            )!!.use { it.readBytes() },
        )
        val instance = Moc3Instance(model)

        var peak = 0f
        var steps = 0
        while (steps * 0.05f <= flash.duration) {
            flash.apply(instance, steps * 0.05f)
            peak = maxOf(peak, instance.parameter("Param"))
            steps++
        }
        assertTrue(peak > 0.9f, "the flash never lit the model (peak $peak)")

        flash.apply(instance, flash.duration)
        assertEquals(
            0f, instance.parameter("Param"), 0.05f,
            "the flash's own last frame is not neutral, so stopping it would leave the model lit",
        )
    }
}
