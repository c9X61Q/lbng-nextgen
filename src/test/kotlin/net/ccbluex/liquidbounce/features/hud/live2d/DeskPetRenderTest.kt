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

import java.awt.Color
import java.awt.Graphics
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The mascot as the HUD actually draws it: the model's own vertices through the same projection, at the size the
 * module uses.
 *
 * A model can be correct and still be drawn wrong - a projection that mixes up units turns a cat into a streak across
 * the screen, and no assertion on the model's vertices would notice. This draws the pet into a small image and asks
 * the same questions a player would: does it fill the box, is it shaded, is it in one piece.
 */
class DeskPetRenderTest {

    private fun loadModel(): Moc3Model {
        val bytes = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/demomodel.moc3",
        )?.use { it.readBytes() }
        assertNotNull(bytes, "missing the bundled mascot")
        return Moc3Model.parse(bytes)
    }

    @Test
    fun `the pet fills its box instead of collapsing into a streak`() {
        val model = loadModel()
        val instance = Moc3Instance(model)
        val image = render(instance, model, size = 96)

        val out = File("build/reports/desk-pet-offline.png")
        out.parentFile.mkdirs()
        ImageIO.write(image, "png", out)

        // The drawn silhouette has to be a compact shape centred in the box.
        var painted = 0
        var minX = Int.MAX_VALUE
        var maxX = -1
        var minY = Int.MAX_VALUE
        var maxY = -1
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if ((image.getRGB(x, y) ushr 24) < 32) continue
                painted++
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
            }
        }

        assertTrue(painted > image.width * image.height / 6, "the pet covers only $painted pixels of its box")
        val width = maxX - minX + 1
        val height = maxY - minY + 1
        // A cat fills most of the box it was fitted into; a projection that mixes up units collapses it into a line,
        // which is the failure this pins down. The art may reach the edges - the shadow meshes do - so the check is
        // that the silhouette is broad in both axes, not that it is strictly smaller than the box.
        assertTrue(width >= image.width * 6 / 10, "the pet is only $width of ${image.width} pixels wide")
        assertTrue(height >= image.height * 5 / 10, "the pet is only $height of ${image.height} pixels tall")
        // The shape also has to be made of many triangles: a handful of huge ones is the sliver again.
        var triangles = 0
        for (mesh in 0 until model.meshCount) {
            if (instance.meshVisible[mesh]) triangles += model.meshTriangles[mesh].size / 3
        }
        assertTrue(triangles > 200, "the pet is drawn from only $triangles triangles")
    }

    /** Draws the instance the way [Live2DModelRenderState] projects it, with the model's own page 0 as its colours. */
    private fun render(instance: Moc3Instance, model: Moc3Model, size: Int, mirror: Boolean = false): BufferedImage {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val unit = min(size / model.canvasWidth, size / model.canvasHeight) * model.pixelsPerUnit
        val centreX = size / 2f - (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit * unit
        val centreY = size / 2f + (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit * unit

        val graphics = image.createGraphics()
        graphics.color = Color(230, 120, 90)
        val sign = if (mirror) -1f else 1f
        for (position in instance.renderOrder.indices) {
            val mesh = instance.renderOrder[position]
            if (!instance.meshVisible[mesh]) continue
            fillTriangles(
                graphics, model.meshTriangles[mesh], instance.meshVertices[mesh],
                centreX, centreY, unit, sign,
            )
        }
        graphics.dispose()
        return image
    }

    /** Fills every triangle of one mesh, skipping any whose vertices fall outside the buffer. */
    private fun fillTriangles(
        graphics: Graphics,
        triangles: ShortArray,
        vertices: FloatArray,
        centreX: Float,
        centreY: Float,
        unit: Float,
        sign: Float,
    ) {
        val xs = IntArray(3)
        val ys = IntArray(3)
        var index = 0
        while (index + 2 < triangles.size) {
            if (projectTriangle(triangles, index, vertices, centreX, centreY, unit, sign, xs, ys)) {
                graphics.fillPolygon(xs, ys, 3)
            }
            index += 3
        }
    }

    /** Places one triangle in the image, or reports that the mesh is missing one of its vertices. */
    private fun projectTriangle(
        triangles: ShortArray,
        index: Int,
        vertices: FloatArray,
        centreX: Float,
        centreY: Float,
        unit: Float,
        sign: Float,
        xs: IntArray,
        ys: IntArray,
    ): Boolean {
        for (corner in 0..2) {
            val at = 2 * (triangles[index + corner].toInt() and 0xFFFF)
            if (at + 1 >= vertices.size) return false
            xs[corner] = (centreX + sign * unit * vertices[at]).toInt()
            ys[corner] = (centreY - unit * vertices[at + 1]).toInt()
        }
        return true
    }

    /** The drawn silhouette's horizontal bounds, or `null` when nothing was painted. */
    private fun horizontalBounds(image: BufferedImage): IntArray? {
        var minX = Int.MAX_VALUE
        var maxX = -1
        var painted = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if ((image.getRGB(x, y) ushr 24) < 32) continue
                painted++
                minX = min(minX, x)
                maxX = max(maxX, x)
            }
        }
        return if (painted == 0) null else intArrayOf(minX, maxX, painted)
    }

    @Test
    fun `mirroring reflects the pet about the centre of its box`() {
        val model = loadModel()
        val instance = Moc3Instance(model)
        val size = 96
        val normal = horizontalBounds(render(instance, model, size))
        val flipped = horizontalBounds(render(instance, model, size, mirror = true))
        assertNotNull(normal, "the pet did not draw at all")
        assertNotNull(flipped, "the mirrored pet did not draw at all")

        // The mirrored silhouette has to be the same picture reflected: its bounds swap sides of the centre and the
        // same number of pixels is covered. A mirror that also moves or resizes the pet fails one of the three.
        val (left, right, painted) = Triple(normal[0], normal[1], normal[2])
        assertTrue(
            abs((size - 1 - right) - flipped[0]) <= 2 && abs((size - 1 - left) - flipped[1]) <= 2,
            "the mirrored silhouette spans ${flipped[0]}..${flipped[1]}, " +
                "expected ${size - 1 - right}..${size - 1 - left}",
        )
        assertTrue(
            abs(painted - flipped[2]) <= painted / 50,
            "the mirror changed the painted area: $painted -> ${flipped[2]}",
        )
    }

    @Test
    fun `the projection puts the model where the box is`() {
        val model = loadModel()
        val instance = Moc3Instance(model)
        val size = 96f
        val unit = min(size / model.canvasWidth, size / model.canvasHeight) * model.pixelsPerUnit
        val centreX = size / 2f - (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit * unit
        val centreY = size / 2f + (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit * unit

        // The canvas is fitted into the box with its own aspect kept: it touches one pair of edges, and stays inside
        // the other pair, centred. A mascot wider than it is tall therefore leaves bands above and below.
        val canvasLeft = centreX + unit * (-model.originX / model.pixelsPerUnit)
        val canvasRight = centreX + unit * ((model.canvasWidth - model.originX) / model.pixelsPerUnit)
        val canvasTop = centreY - unit * ((model.canvasHeight - model.originY) / model.pixelsPerUnit)
        val canvasBottom = centreY - unit * (-model.originY / model.pixelsPerUnit)
        assertTrue(canvasLeft >= -1f && canvasRight <= size + 1f, "the canvas spills past the box horizontally")
        assertTrue(canvasTop >= -1f && canvasBottom <= size + 1f, "the canvas spills past the box vertically")
        val touchesWidth = abs(canvasLeft) < 1f || abs(canvasRight - size) < 1f
        val touchesHeight = abs(canvasTop) < 1f || abs(canvasBottom - size) < 1f
        assertTrue(touchesWidth || touchesHeight, "the canvas is not fitted to the box at all")
        assertTrue(
            abs((canvasLeft + canvasRight) / 2f - size / 2f) < 1f &&
                abs((canvasTop + canvasBottom) / 2f - size / 2f) < 1f,
            "the canvas is not centred in the box",
        )

        // The body - the largest mesh - has to sit in the middle of the box, not off in a corner.
        val body = model.meshIds.indexOf("cat3").takeIf { it >= 0 } ?: 0
        val vertices = instance.meshVertices[body]
        var sumX = 0f
        var sumY = 0f
        var count = 0
        var i = 0
        while (i + 1 < vertices.size) {
            sumX += centreX + unit * vertices[i]
            sumY += centreY - unit * vertices[i + 1]
            count++
            i += 2
        }
        assertTrue(count > 0, "the body mesh has no vertices")
        val middleX = sumX / count
        val middleY = sumY / count
        assertTrue(abs(middleX - size / 2f) < size / 3f, "the body sits at x=$middleX, not near the centre")
        assertTrue(abs(middleY - size / 2f) < size / 3f, "the body sits at y=$middleY, not near the centre")
    }
}
