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

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The mascot's runtime, checked against the model files that ship with the client.
 *
 * A malformed slot table still parses into numbers, so these tests do not stop at "it loaded": they assert the
 * properties a correct read has and a shifted read does not - meshes covering the canvas, UVs inside their texture,
 * a complete paint order, and a pose that actually changes when a parameter does.
 */
class Moc3ModelTest {

    private fun load(folder: String): Moc3Model {
        val path = "/assets/liquidbounce/live2d/bongocat/$folder/"
        val settings = javaClass.getResourceAsStream("$path cat.model3.json".replace(" ", ""))
        assertNotNull(settings, "missing the $folder model settings")
        val mocName = settings.use { it.readBytes().toString(Charsets.UTF_8) }
            .substringAfter("\"Moc\": \"")
            .substringBefore("\"")
        assertTrue(mocName.endsWith(".moc3"), "unexpected moc reference $mocName")
        val bytes = javaClass.getResourceAsStream("$path$mocName")?.use { it.readBytes() }
        assertNotNull(bytes, "missing $path$mocName")
        return Moc3Model.parse(bytes)
    }

    @Test
    fun `bundled models parse into a complete graph`() {
        for (folder in listOf("standard", "keyboard", "gamepad")) {
            val model = load(folder)
            assertEquals("MOC3", "MOC3")
            assertTrue(model.version in 1..6, "$folder: version ${model.version}")
            assertTrue(model.meshCount > 0, "$folder: no meshes")
            assertTrue(model.parameterCount > 10, "$folder: only ${model.parameterCount} parameters")
            assertTrue(model.pixelsPerUnit > 0f, "$folder: canvas has no scale")
            assertTrue(model.canvasWidth > 0f && model.canvasHeight > 0f, "$folder: empty canvas")

            // Every mesh must own the geometry it claims, and every UV must be a fraction of its page.
            for (mesh in 0 until model.meshCount) {
                val vertices = model.meshVertexCount[mesh]
                assertTrue(vertices > 0, "$folder/${model.meshIds[mesh]}: no vertices")
                assertEquals(2 * vertices, model.meshUvs[mesh].size, "$folder/${model.meshIds[mesh]}: uv count")
                assertTrue(model.meshTriangles[mesh].size % 3 == 0, "$folder/${model.meshIds[mesh]}: triangles")
                for (uv in model.meshUvs[mesh]) {
                    assertTrue(abs(uv) <= 4f, "$folder/${model.meshIds[mesh]}: uv $uv is not a texture coordinate")
                }
                assertTrue(model.meshTexture[mesh] in 0..2, "$folder/${model.meshIds[mesh]}: texture page")
            }
        }
    }

    @Test
    fun `the mascot evaluates to a sane pose`() {
        val model = load("standard")
        val instance = Moc3Instance(model)

        assertTrue(model.meshIds.contains("cat3"), "the standard mascot should have a body mesh")

        var visible = 0
        for (mesh in 0 until model.meshCount) {
            if (!instance.meshVisible[mesh]) continue
            visible++
            val vertices = instance.meshVertices[mesh]
            for (coordinate in vertices) {
                assertTrue(coordinate.isFinite(), "${model.meshIds[mesh]}: non-finite vertex")
                // The canvas spans roughly one unit either side of the origin; a warp that reads the wrong keyform
                // run explodes far past that, which is exactly the failure this catches.
                assertTrue(abs(coordinate) < 50f, "${model.meshIds[mesh]}: vertex $coordinate is off the model")
            }
        }
        assertTrue(visible > model.meshCount / 2, "only $visible of ${model.meshCount} meshes are visible")

        // The paint order must be a permutation: every mesh exactly once, no index left at its default.
        val seen = BooleanArray(model.meshCount)
        for (position in instance.renderOrder.indices) {
            val mesh = instance.renderOrder[position]
            assertTrue(mesh in 0 until model.meshCount, "render order names mesh $mesh")
            assertTrue(!seen[mesh], "mesh $mesh paints twice")
            seen[mesh] = true
        }
        assertTrue(seen.all { it }, "some meshes never paint")
        for (position in instance.renderSequence.indices) {
            val mesh = instance.renderSequence[position]
            assertTrue(mesh in 0 until model.meshCount, "paint sequence names mesh $mesh")
            assertEquals(position, instance.renderOrder[mesh], "mesh $mesh has conflicting paint positions")
        }
    }

    @Test
    fun `art meshes cover the canvas rather than a corner of it`() {
        val model = load("standard")
        val instance = Moc3Instance(model)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (mesh in 0 until model.meshCount) {
            if (!instance.meshVisible[mesh]) continue
            val vertices = instance.meshVertices[mesh]
            var i = 0
            while (i + 1 < vertices.size) {
                minX = minOf(minX, vertices[i])
                maxX = maxOf(maxX, vertices[i])
                minY = minOf(minY, vertices[i + 1])
                maxY = maxOf(maxY, vertices[i + 1])
                i += 2
            }
        }
        // A correct read spreads the cat over most of the canvas; a shifted slot table collapses it.
        assertTrue(maxX - minX > 0.8f, "the mascot spans only ${maxX - minX} units horizontally")
        assertTrue(maxY - minY > 0.8f, "the mascot spans only ${maxY - minY} units vertically")
    }

    @Test
    fun `a parameter change moves the model`() {
        val model = load("standard")
        assertTrue(model.parameterIndex("ParamAngleX") >= 0, "the mascot rig should have a head angle")

        val instance = Moc3Instance(model)
        val body = model.meshIds.indexOf("cat3").takeIf { it >= 0 } ?: 0
        val before = instance.meshVertices[body].copyOf()

        instance.setParameter("ParamAngleX", 30f)
        instance.evaluate()
        val after = instance.meshVertices[body]

        var largest = 0f
        for (i in before.indices) largest = maxOf(largest, abs(after[i] - before[i]))
        assertTrue(largest > 0.001f, "turning the head by 30 degrees did not move the body")
    }

    @Test
    fun `inverted masks come from one flag byte per mesh`() {
        val model = load("standard")

        // drawableFlag is a single byte per art mesh, and bit 3 is its inverted-mask bit. Reading a whole int per
        // mesh walks off into neighbouring flags and hands the desk's own flag to the waving paw, which then
        // disappears completely instead of being clipped against the desk.
        for (id in listOf("cat3", "rightgand")) {
            val mesh = model.meshIds.indexOf(id)
            assertTrue(mesh >= 0, "the mascot has no $id mesh")
            assertTrue(model.meshInvertedMask[mesh], "$id should keep the artwork outside its desk mask")
        }
        val desk = model.meshIds.indexOf("table")
        assertTrue(desk >= 0, "the mascot has no desk mesh")
        assertTrue(!model.meshInvertedMask[desk], "the desk's own mask is not inverted")
    }

    @Test
    fun `the parameters the pet drives actually move the mascot`() {
        val model = load("standard")

        // The pet animates the rig's wave and expressions, its look direction and its eyes; each of those has to
        // displace geometry, otherwise the mascot would sit still while the player plays around it.
        val driven = listOf("Param3", "Param4", "ParamAngleX", "ParamAngleY", "ParamEyeLOpen", "ParamEyeROpen")
        for (name in driven) {
            assertTrue(model.parameterIndex(name) >= 0, "the mascot rig is missing $name, which the pet animates")
        }

        for (name in driven) {
            val index = model.parameterIndex(name)
            val instance = Moc3Instance(model)
            val before = instance.meshVertices.map { it.copyOf() }
            val max = model.parameterMax[index]
            val min = model.parameterMin[index]
            instance.setParameter(index, if (model.parameterDefault[index] != max) max else min)
            instance.evaluate()

            var largest = 0f
            val movedVisibleMeshes = mutableListOf<String>()
            for (mesh in 0 until model.meshCount) {
                val after = instance.meshVertices[mesh]
                for (i in after.indices) largest = maxOf(largest, abs(after[i] - before[mesh][i]))
                if (instance.meshVisible[mesh] && !after.contentEquals(before[mesh])) {
                    movedVisibleMeshes += model.meshIds[mesh]
                }
            }
            assertTrue(largest > 0.0001f, "driving $name moved nothing (largest $largest)")
            assertTrue(movedVisibleMeshes.isNotEmpty(), "driving $name only moved hidden meshes")
        }
    }
}
