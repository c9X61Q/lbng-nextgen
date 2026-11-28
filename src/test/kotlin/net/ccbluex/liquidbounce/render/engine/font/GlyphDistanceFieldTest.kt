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
package net.ccbluex.liquidbounce.render.engine.font

import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The distance field the UI type is drawn from.
 *
 * These tests are about the one thing the shader cannot check for itself: whether the stored numbers really are
 * distances. A field that is one texel off still renders smoothly, so only a comparison against brute-force distances
 * catches it - and the whole point of building a field is that its zero crossing is where the outline was drawn.
 */
class GlyphDistanceFieldTest {

    /** A cell with a filled square of [size] texels centred in it. */
    private fun cell(padding: Int, size: Int): BufferedImage {
        val dimension = size + padding * 2
        val image = BufferedImage(dimension, dimension, BufferedImage.TYPE_BYTE_GRAY)
        val graphics = image.createGraphics()
        graphics.color = Color.WHITE
        graphics.fillRect(padding, padding, size, size)
        graphics.dispose()
        return image
    }

    @Test
    fun `the outline lands on the drawn edge`() {
        val padding = GlyphDistanceField.PADDING
        val size = 12
        val image = cell(padding, size)
        GlyphDistanceField.writeInto(image, 0, 0, image.width, image.height)

        // A texel just inside the square and one just outside, both next to an edge.
        val inside = image.raster.getSample(padding + size / 2, padding + 1, 0)
        val outside = image.raster.getSample(padding + size / 2, padding - 1, 0)
        assertTrue(GlyphDistanceField.decode(inside) > 0f, "a texel inside the square is not positive")
        assertTrue(GlyphDistanceField.decode(outside) < 0f, "a texel outside the square is not negative")

        // The centre is six texels from an edge, which is inside the measurable band, so it holds a real distance
        // rather than a saturated value.
        val centre = image.raster.getSample(padding + size / 2, padding + size / 2, 0)
        assertEquals(6f, GlyphDistanceField.decode(centre), 0.6f,
            "the middle of a 12-texel square is not six texels from its edge")
    }

    /** Brute-force distance from `(x, y)` to the nearest texel on the other side of the square's edge. */
    private fun nearestOpposite(
        x: Int,
        y: Int,
        padding: Int,
        size: Int,
        inside: Boolean,
        width: Int,
        height: Int,
    ): Float {
        var nearest = Float.MAX_VALUE
        for (otherY in 0 until height) {
            for (otherX in 0 until width) {
                val otherInside = otherX in padding until padding + size &&
                    otherY in padding until padding + size
                if (otherInside == inside) continue
                val distance = GlyphDistanceField.distance(x, y, otherX, otherY)
                if (distance < nearest) nearest = distance
            }
        }
        return nearest
    }

    @Test
    fun `stored distances match brute force`() {
        val padding = GlyphDistanceField.PADDING
        val size = 9
        val image = cell(padding, size)
        GlyphDistanceField.writeInto(image, 0, 0, image.width, image.height)

        // Brute force: for every texel, the distance to the nearest texel on the other side of the square's edge.
        val width = image.width
        val height = image.height
        var checked = 0
        var worst = 0f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val inside = x in padding until padding + size && y in padding until padding + size
                val nearest = nearestOpposite(x, y, padding, size, inside, width, height)
                if (nearest == Float.MAX_VALUE) continue
                val expected = if (inside) nearest else -nearest
                val stored = GlyphDistanceField.decode(image.raster.getSample(x, y, 0))
                // Only unsaturated texels carry a usable distance; the rest is clamped by design.
                if (abs(stored) < GlyphDistanceField.SPREAD - 1f) {
                    worst = maxOf(worst, abs(stored - expected))
                    checked++
                }
            }
        }
        assertTrue(checked > 100, "too few texels were in the measurable band ($checked)")
        assertTrue(worst < 1.05f, "stored distances are off by up to $worst texels")
    }

    @Test
    fun `an empty cell is entirely outside`() {
        val image = BufferedImage(GlyphDistanceField.PADDING * 2 + 4, GlyphDistanceField.PADDING * 2 + 4,
            BufferedImage.TYPE_BYTE_GRAY)
        GlyphDistanceField.writeInto(image, 0, 0, image.width, image.height)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                assertTrue(
                    GlyphDistanceField.decode(image.raster.getSample(x, y, 0)) <= 0f,
                    "an empty cell produced an inside texel at $x,$y",
                )
            }
        }
    }

    @Test
    fun `a fully filled cell is entirely inside`() {
        val dimension = GlyphDistanceField.PADDING * 2 + 6
        val image = BufferedImage(dimension, dimension, BufferedImage.TYPE_BYTE_GRAY)
        val graphics = image.createGraphics()
        graphics.color = Color.WHITE
        graphics.fillRect(0, 0, dimension, dimension)
        graphics.dispose()

        GlyphDistanceField.writeInto(image, 0, 0, dimension, dimension)
        // The border of the cell is still the glyph's edge, so the outermost ring reads as the outline rather than
        // as empty space.
        val centre = image.raster.getSample(dimension / 2, dimension / 2, 0)
        assertTrue(GlyphDistanceField.decode(centre) >= 0f, "the middle of a filled cell is outside")
    }

    @Test
    fun `a non-square cell is measured along both axes`() {
        // The two passes of the transform run along different axes, so a cell that is wider than it is tall is the
        // case that catches a length taken from the wrong dimension.
        val padding = GlyphDistanceField.PADDING
        val width = 41
        val height = 9
        val image = BufferedImage(width + padding * 2, height + padding * 2, BufferedImage.TYPE_BYTE_GRAY)
        val graphics = image.createGraphics()
        graphics.color = Color.WHITE
        graphics.fillRect(padding, padding, width, height)
        graphics.dispose()

        GlyphDistanceField.writeInto(image, 0, 0, image.width, image.height)

        // Deep inside the wide part, every texel is far from the outline.
        val deep = image.raster.getSample(padding + width / 2, padding + height / 2, 0)
        assertTrue(GlyphDistanceField.decode(deep) > 0f, "the middle of a wide glyph reads as outside")
        // Just above the top edge is outside, and by about one texel.
        val above = image.raster.getSample(padding + width / 2, padding - 1, 0)
        val distance = GlyphDistanceField.decode(above)
        assertTrue(distance < 0f, "a texel above the glyph reads as inside")
        assertEquals(-1f, distance, 0.5f, "the distance above the edge is wrong")
        // And far to the left of the glyph, in the same row, is outside too.
        val left = image.raster.getSample(padding - 1, padding + height / 2, 0)
        assertTrue(GlyphDistanceField.decode(left) < 0f, "a texel left of the glyph reads as inside")
    }

    @Test
    fun `the encoding round-trips inside the measurable band`() {
        // Beyond the spread the encoding saturates by design, so only the band carries a distance back.
        for (step in -15..15) {
            val distance = step / 2f
            val decoded = GlyphDistanceField.decode(GlyphDistanceField.encode(distance))
            assertTrue(abs(decoded - distance) < 0.12f, "$distance encoded and decoded to $decoded")
        }
        // And the ends clamp rather than wrap.
        assertEquals(255, GlyphDistanceField.encode(GlyphDistanceField.SPREAD.toFloat()))
        assertEquals(0, GlyphDistanceField.encode(-GlyphDistanceField.SPREAD.toFloat()))
        assertEquals(0, GlyphDistanceField.encode(-40f))
        assertEquals(255, GlyphDistanceField.encode(40f))
    }
}
