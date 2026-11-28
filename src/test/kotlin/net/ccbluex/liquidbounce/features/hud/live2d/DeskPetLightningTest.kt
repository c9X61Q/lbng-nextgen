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
import kotlin.test.assertTrue

/**
 * The mascot's lightning has to be a flash, not a backdrop.
 *
 * Each bundled model ships a layer of bolts on its own texture page. Its opacity is bound to `Param2` ("闪电划过")
 * and reads backwards at rest - `1` at `0`, `0.00005` at `1` - while the flash clip sweeps that parameter from `0` to
 * `1`. So the pet has to hold `Param2` at `1` while nothing is playing, or the bolts never leave the screen.
 *
 * The check is on the drawn result rather than on the parameter: a model that binds the layer differently, or an art
 * update that flips the keyforms, has to be caught by what reaches the frame, not by a hardcoded constant agreeing
 * with itself.
 */
class DeskPetLightningTest {

    private fun load(folder: String, file: String): Moc3Model = Moc3Model.parse(
        javaClass.getResourceAsStream("/assets/liquidbounce/live2d/bongocat/$folder/$file")!!
            .use { it.readBytes() },
    )

    private fun models(): List<Pair<String, Moc3Model>> = listOf(
        "standard" to load("standard", "demomodel.moc3"),
        "keyboard" to load("keyboard", "demomodel2.moc3"),
        "gamepad" to load("gamepad", "demomodel3.moc3"),
    )

    /** Meshes drawn from the effect sheets: everything that is not the mascot's own body page. */
    private fun effectMeshes(model: Moc3Model, instance: Moc3Instance): List<String> =
        (0 until model.meshCount)
            .filter { model.meshTexture[it] != 0 && instance.meshOpacity[it] > 0.01f }
            .map { model.meshIds[it] }

    @Test
    fun `every bundled mascot rests without its lightning`() {
        for ((folder, model) in models()) {
            val instance = Moc3Instance(model)
            instance.setParameter("Param2", 1f)
            instance.evaluate()

            val lit = effectMeshes(model, instance).filter { it == BOLT_LAYER }
            assertTrue(lit.isEmpty(), "$folder still draws $BOLT_LAYER at rest: $lit")
        }
    }

    @Test
    fun `the effect layer is a real layer that the parameter controls`() {
        // If the bolt were not bound to anything, hiding it would be meaningless and the test above would pass for
        // the wrong reason.
        for ((folder, model) in models()) {
            val instance = Moc3Instance(model)
            instance.setParameter("Param2", 0f)
            instance.evaluate()
            val visible = effectMeshes(model, instance)
            assertTrue(BOLT_LAYER in visible, "$folder does not draw $BOLT_LAYER at Param2 = 0: $visible")
        }
    }

    @Test
    fun `the flash clip still shows the bolt while it plays`() {
        val model = load("standard", "demomodel.moc3")
        val json = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/live2d_motion1.motion3.json",
        )?.bufferedReader()?.use { it.readText() }!!
        val flash = Live2DMotion.parse(
            "CAT_motion_0", JsonParser.parseString(json).asJsonObject,
        )!!

        val instance = Moc3Instance(model)
        instance.setParameter("Param2", 1f)
        instance.saveParameters()

        var peak = 0f
        var steps = 0
        while (steps * 0.05f <= flash.duration) {
            instance.loadParameters()
            flash.apply(instance, steps * 0.05f)
            instance.evaluate()
            peak = maxOf(peak, instance.meshOpacity[boltMeshIndex(model)])
            steps++
        }
        assertTrue(peak > 0.5f, "the flash never lit its own layer (peak opacity $peak)")
    }

    private fun boltMeshIndex(model: Moc3Model): Int {
        val index = model.meshIds.indexOf(BOLT_LAYER)
        assertTrue(index >= 0, "the mascot has no $BOLT_LAYER mesh")
        return index
    }

    private companion object {
        /** The mesh on the effect sheet that carries the bolts. */
        const val BOLT_LAYER = "ArtMesh14"
    }
}
