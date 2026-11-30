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
 * Rasterises a mascot the same way the GUI element does, and inspects the result.
 *
 * The unit tests on the model prove the numbers are sane; this one proves they are the *right* numbers. A UV offset
 * that points at the wrong part of the sheet, or a mesh drawn with another mesh's texture page, still produces
 * in-range coordinates - but it paints a cat made of the wrong pieces, which only a picture can show. The assertions
 * therefore describe what a correct render looks like: a filled silhouette in the middle of the canvas, with shaded
 * colour rather than one flat tone.
 */
class Moc3RasterTest {

    @Test
    fun `the mascot rasterises into a shaded silhouette`() {
        val model = loadStandard()
        val instance = Moc3Instance(model)
        val pages = loadTextures()
        val image = rasterise(model, instance, pages)

        val out = File("build/reports/live2d.png")
        out.parentFile.mkdirs()
        ImageIO.write(image, "png", out)

        // The silhouette must occupy the middle of the canvas and not be a thin streak or a full rectangle.
        var painted = 0
        var minX = Int.MAX_VALUE
        var maxX = -1
        var minY = Int.MAX_VALUE
        var maxY = -1
        val colours = HashSet<Int>()
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val argb = image.getRGB(x, y)
                if ((argb ushr 24) < 128) continue
                painted++
                colours.add(argb and 0xFFFFFF)
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
            }
        }
        val total = image.width * image.height
        assertTrue(painted > total / 10, "only $painted of $total pixels were painted")
        assertTrue(maxX > minX && maxY > minY, "the silhouette has no area")

        val coveredWidth = (maxX - minX + 1).toFloat() / image.width
        val coveredHeight = (maxY - minY + 1).toFloat() / image.height
        assertTrue(coveredWidth > 0.5f, "the mascot spans only ${coveredWidth * 100}% of the canvas width")
        assertTrue(coveredHeight > 0.4f, "the mascot spans only ${coveredHeight * 100}% of the canvas height")

        // Shading: a model wearing its own art has dozens of tones; a mis-mapped UV bleeds one page's flat colour.
        assertTrue(colours.size > 200, "the render has only ${colours.size} distinct colours")

        // The head is at the top of the canvas and the pad at the bottom: a flipped picture would swap the two.
        val topRows = coloursOfRows(image, 0, image.height / 3)
        val bottomRows = coloursOfRows(image, image.height * 2 / 3, image.height)
        assertTrue(topRows > 400, "the top of the mascot is nearly empty ($topRows pixels)")
        assertTrue(bottomRows > 400, "the bottom of the mascot is nearly empty ($bottomRows pixels)")
    }

    @Test
    fun `a turned head moves the silhouette`() {
        val model = loadStandard()
        val instance = Moc3Instance(model)
        val pages = loadTextures()
        val neutral = rasterise(model, instance, pages)

        instance.setParameter("ParamAngleX", 30f)
        instance.setParameter("ParamAngleY", 20f)
        instance.evaluate()
        val turned = rasterise(model, instance, pages)

        var changed = 0
        for (y in 0 until neutral.height) {
            for (x in 0 until neutral.width) {
                val a = neutral.getRGB(x, y)
                val b = turned.getRGB(x, y)
                if (abs((a ushr 24) - (b ushr 24)) > 8 || (a and 0xFFFFFF) != (b and 0xFFFFFF)) changed++
            }
        }
        assertTrue(changed > 500, "turning the head changed only $changed pixels")
    }

    @Test
    fun `every mesh samples painted texels`() {
        val model = loadStandard()
        val pages = loadTextures()
        val instance = Moc3Instance(model)
        for (mesh in 0 until model.meshCount) {
            if (!instance.meshVisible[mesh]) continue
            val uvs = model.meshUvs[mesh]
            val page = pages[model.meshTexture[mesh]]
            var minU = Float.MAX_VALUE
            var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE
            var maxV = -Float.MAX_VALUE
            var i = 0
            while (i + 1 < uvs.size) {
                minU = min(minU, uvs[i])
                maxU = max(maxU, uvs[i])
                minV = min(minV, uvs[i + 1])
                maxV = max(maxV, uvs[i + 1])
                i += 2
            }
            // A mesh whose UVs point at an empty part of the sheet is a mesh drawn as a hole: the geometry is fine
            // and nothing shows up, which is the failure mode of a wrong UV start index. Soft shadow meshes are
            // nearly transparent by design, so the requirement is "some texels are painted at all", not "most".
            var painted = 0
            var sampled = 0
            var strongest = 0
            val x0 = (minU * page.width).toInt().coerceIn(0, page.width - 1)
            val x1 = (maxU * page.width).toInt().coerceIn(0, page.width - 1)
            val y0 = (minV * page.height).toInt().coerceIn(0, page.height - 1)
            val y1 = (maxV * page.height).toInt().coerceIn(0, page.height - 1)
            for (y in y0..y1) {
                for (x in x0..x1) {
                    sampled++
                    val alpha = page.getRGB(x, y) ushr 24
                    if (alpha > 8) painted++
                    strongest = max(strongest, alpha)
                }
            }
            assertTrue(
                sampled > 0 && painted.toFloat() / sampled > 0.005f && strongest > 32,
                "mesh ${model.meshIds[mesh]} samples a blank region of page ${model.meshTexture[mesh]} " +
                    "($painted of $sampled texels painted, strongest alpha $strongest)",
            )
        }
    }

    private fun coloursOfRows(image: BufferedImage, from: Int, to: Int): Int {
        var painted = 0
        for (y in from until to) {
            for (x in 0 until image.width) if ((image.getRGB(x, y) ushr 24) >= 128) painted++
        }
        return painted
    }

    private fun loadStandard(): Moc3Model {
        val path = "/assets/liquidbounce/live2d/bongocat/standard/"
        val bytes = javaClass.getResourceAsStream("$path" + "demomodel.moc3")?.use { it.readBytes() }
        assertNotNull(bytes, "missing the bundled mascot")
        return Moc3Model.parse(bytes)
    }

    private fun loadTextures(): List<BufferedImage> = (0..2).map { page ->
        val name = "demomodel.1024/texture_0$page.png"
        val stream = javaClass.getResourceAsStream("/assets/liquidbounce/live2d/bongocat/standard/$name")
        assertNotNull(stream, "missing texture page $page")
        stream.use { ImageIO.read(it) }
    }

    /** Draws the instance into a canvas-sized image exactly as the GUI element maps it. */
    private fun rasterise(
        model: Moc3Model,
        instance: Moc3Instance,
        pages: List<BufferedImage>,
    ): BufferedImage {
        val width = model.canvasWidth.toInt().coerceAtLeast(1)
        val height = model.canvasHeight.toInt().coerceAtLeast(1)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        // The canvas centre in output space, mapped to the image centre, y negated.
        val centerX = width / 2f - (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit
        val centerY = height / 2f + (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit
        val unit = model.pixelsPerUnit

        for (position in instance.renderOrder.indices) {
            val mesh = instance.renderOrder[position]
            if (!instance.meshVisible[mesh]) continue
            val triangles = model.meshTriangles[mesh]
            val vertices = instance.meshVertices[mesh]
            val uvs = model.meshUvs[mesh]
            val page = pages[model.meshTexture[mesh].coerceIn(0, pages.lastIndex)]
            val alpha = (instance.meshOpacity[mesh].coerceIn(0f, 1f) * 255).toInt()

            var index = 0
            while (index + 2 < triangles.size) {
                val points = FloatArray(8)
                val tex = FloatArray(6)
                var ok = true
                for (corner in 0..2) {
                    val vertex = triangles[index + corner].toInt() and 0xFFFF
                    val at = 2 * vertex
                    if (at + 1 >= vertices.size) {
                        ok = false
                        break
                    }
                    points[2 * corner] = centerX + unit * vertices[at]
                    points[2 * corner + 1] = centerY - unit * vertices[at + 1]
                    tex[2 * corner] = uvs[at]
                    tex[2 * corner + 1] = uvs[at + 1]
                }
                if (ok) fillTriangle(image, points, tex, page, alpha)
                index += 3
            }
        }
        return image
    }

    private fun fillTriangle(
        image: BufferedImage,
        p: FloatArray,
        uv: FloatArray,
        page: BufferedImage,
        alpha: Int,
    ) {
        val minX = max(0, min(p[0], min(p[2], p[4])).toInt())
        val maxX = min(image.width - 1, max(p[0], max(p[2], p[4])).toInt() + 1)
        val minY = max(0, min(p[1], min(p[3], p[5])).toInt())
        val maxY = min(image.height - 1, max(p[1], max(p[3], p[5])).toInt() + 1)
        if (maxX < minX || maxY < minY) return

        val ax = p[0]
        val ay = p[1]
        val bx = p[2]
        val by = p[3]
        val cx = p[4]
        val cy = p[5]
        val denominator = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if (abs(denominator) < 1e-6f) return

        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val px = x + 0.5f
                val py = y + 0.5f
                val l1 = ((by - cy) * (px - cx) + (cx - bx) * (py - cy)) / denominator
                val l2 = ((cy - ay) * (px - cx) + (ax - cx) * (py - cy)) / denominator
                val l3 = 1f - l1 - l2
                if (l1 < -0.002f || l2 < -0.002f || l3 < -0.002f) continue
                val u = l1 * uv[0] + l2 * uv[2] + l3 * uv[4]
                val v = l1 * uv[1] + l2 * uv[3] + l3 * uv[5]
                val tx = (u * page.width).toInt().coerceIn(0, page.width - 1)
                val ty = (v * page.height).toInt().coerceIn(0, page.height - 1)
                val source = page.getRGB(tx, ty)
                val sourceAlpha = (source ushr 24) * alpha / 255
                if (sourceAlpha == 0) continue
                image.setRGB(x, y, (sourceAlpha shl 24) or (source and 0xFFFFFF))
            }
        }
    }
}
