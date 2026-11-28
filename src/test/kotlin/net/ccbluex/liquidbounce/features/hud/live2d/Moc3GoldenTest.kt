/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.hud.live2d

import com.google.gson.JsonParser
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Compares the runtime against Mochi2D's evaluation of the same model.
 *
 * The golden file was produced by Mochi2D (MIT) running the bundled `demomodel.moc3`: for four parameter sets it holds
 * every drawable's vertices in model space. Agreement to a thousandth of a unit is what separates "the deformation
 * graph is implemented" from "the deformation graph produces plausible-looking numbers" - a missing keyform offset,
 * a wrong band stride or a skipped parent transform all still animate, and only this comparison catches them.
 */
class Moc3GoldenTest {

    private fun loadModel(): Moc3Model {
        val bytes = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/demomodel.moc3",
        )?.use { it.readBytes() }
        assertNotNull(bytes, "missing the bundled mascot")
        return Moc3Model.parse(bytes)
    }

    private fun golden(): List<Map<String, Any>> {
        val stream = javaClass.getResourceAsStream("/golden/mochi_golden.json")
        assertNotNull(stream, "missing the golden snapshot; regenerate it with Mochi2D")
        val cases = JsonParser.parseReader(stream.bufferedReader()).asJsonArray
        return cases.map { case ->
            val obj = case.asJsonObject
            mapOf(
                "label" to obj.get("label").asString,
                "meshes" to obj.getAsJsonArray("meshes").map { mesh ->
                    val m = mesh.asJsonObject
                    Triple(
                        m.get("id").asString,
                        m.getAsJsonArray("vertices").map { it.asFloat },
                        // The snapshot stores the flag as 0/1; Gson's asBoolean would read "1" as a string and
                        // answer false.
                        m.get("visible").asInt != 0,
                    )
                },
            )
        }
    }

    private fun apply(instance: Moc3Instance, label: String) {
        when (label) {
            "default" -> Unit
            "angle" -> {
                instance.setParameter("ParamAngleX", 30f)
                instance.setParameter("ParamAngleY", -20f)
            }
            "paw" -> {
                instance.setParameter("CatParamLeftHandDown", 1f)
                instance.setParameter("ParamMouseLeftDown", 1f)
            }
            "eyes" -> {
                instance.setParameter("ParamEyeLOpen", 0f)
                instance.setParameter("ParamEyeROpen", 0f)
                instance.setParameter("ParamBreath", 1f)
            }
        }
        instance.evaluate()
    }

    @Test
    fun `every drawable matches the reference evaluation`() {
        val model = loadModel()
        var worst = 0f
        var worstAt = ""
        var compared = 0

        for (case in golden()) {
            val label = case["label"] as String
            val instance = Moc3Instance(model)
            apply(instance, label)
            @Suppress("UNCHECKED_CAST")
            val meshes = case["meshes"] as List<Triple<String, List<Float>, Boolean>>

            for ((index, mesh) in meshes.withIndex()) {
                val (id, expected, visible) = mesh
                assertTrue(
                    instance.meshVisible[index] == visible,
                    "$label/$id: visibility ${instance.meshVisible[index]} but the reference says $visible",
                )
                if (!visible) continue
                val actual = instance.meshVertices[index]
                assertTrue(
                    actual.size == expected.size,
                    "$label/$id: ${actual.size} coordinates but the reference has ${expected.size}",
                )
                for (i in actual.indices) {
                    val delta = abs(actual[i] - expected[i])
                    compared++
                    if (delta > worst) {
                        worst = delta
                        worstAt = "$label/$id[$i]"
                    }
                }
            }
        }

        // A tenth of a model unit is well under a pixel on the canvas (354 units per canvas width), so this catches a
        // structural mistake while tolerating the last-bit differences of two float32 implementations.
        assertTrue(worst < 0.001f, "worst deviation $worst at $worstAt over $compared coordinates")
    }
}
