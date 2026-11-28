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
package net.ccbluex.liquidbounce.render.engine.font

import java.util.Arrays
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Turns glyph coverage into a signed distance field.
 *
 * A coverage bitmap only answers "how much of this texel is ink", and that answer stops meaning anything once the
 * glyph is drawn smaller than it was rasterised: a one-texel stem becomes a fifth of a screen pixel and averages away
 * into grey. A distance field instead answers "how far is the outline", which survives any scale - the zero crossing
 * of the field is still the outline at 4x down or 4x up, and the shader can put a crisp edge there at whatever width
 * the pixel happens to be.
 *
 * The field is stored as one unsigned byte per texel: 0.5 is the outline, values above it are inside, and [SPREAD]
 * texels away from the outline the value saturates at 0 or 1. That is the standard encoding every SDF text renderer
 * uses, so the shader half of this is well understood.
 */
internal object GlyphDistanceField {

    /**
     * Texels a glyph's field reaches past its outline, in each direction.
     *
     * The UI draws this face about five times smaller than it is rasterised, so a screen pixel covers roughly five
     * texels. The field has to stay unsaturated out to at least that distance, otherwise the edge would be
     * reconstructed from clipped values and come out rough. The glyph padding is at least this wide, which is what
     * keeps neighbouring glyphs from bleeding into each other.
     */
    const val SPREAD = 8

    /** Padding an atlas cell needs around its glyph so the field has room; equals [SPREAD]. */
    const val PADDING = SPREAD

    /** The byte value that encodes "on the outline". */
    const val OUTLINE = 0.5f

    /**
     * Replaces the coverage of one cell with its distance field.
     *
     * [image] is the atlas, [x]/[y] the cell's top-left corner and [width]/[height] its size. The cell's coverage is
     * read, the field computed, and the same rectangle rewritten; texels outside the cell are treated as empty, which
     * is true because the cell carries [PADDING] texels of margin on every side.
     */
    fun writeInto(image: BufferedImage, x: Int, y: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        val inside = BooleanArray(width * height)
        for (row in 0 until height) {
            for (column in 0 until width) {
                // Alpha, not luminance: the atlas is TYPE_BYTE_GRAY with the glyph painted white, so both agree, but
                // reading the coverage channel directly says what is meant.
                val coverage = image.getRaster().getSample(x + column, y + row, 0)
                inside[row * width + column] = coverage >= 128
            }
        }

        val toInside = distanceTo(inside, width, height, target = true)
        val toOutside = distanceTo(inside, width, height, target = false)

        val raster = image.raster
        for (row in 0 until height) {
            for (column in 0 until width) {
                val index = row * width + column
                // Positive inside, negative outside, in texels.
                val distance = if (inside[index]) toOutside[index] else -toInside[index]
                val normalized = (OUTLINE + distance / (2f * SPREAD)).coerceIn(0f, 1f)
                raster.setSample(x + column, y + row, 0, (normalized * 255f + 0.5f).toInt().coerceIn(0, 255))
            }
        }
    }

    /**
     * Euclidean distance from every texel to the nearest texel of the opposite class.
     *
     * Two passes of the Felzenszwalb transform: the columns first, then the rows, each solving the one-dimensional
     * problem exactly. The result is the true distance in texels, which is what makes the outline land where the
     * artist drew it rather than where a chamfer approximation says it is.
     */
    // Two sweeps of the Felzenszwalb transform - columns then rows - with the seed pass in front of them. The
    // branches are the transform's own forward/backward scans, so they stay in one function.
    @Suppress("CognitiveComplexMethod")
    private fun distanceTo(inside: BooleanArray, width: Int, height: Int, target: Boolean): FloatArray {
        val infinity = 1e9f
        // Seeds: 0 on texels of the target class, infinity elsewhere.
        val vertical = FloatArray(width * height)
        for (row in 0 until height) {
            for (column in 0 until width) {
                vertical[row * width + column] = if (inside[row * width + column] == target) 0f else infinity
            }
        }

        // Along each column: distance to the nearest seed in that column.
        val column = FloatArray(height)
        val solved = FloatArray(height)
        for (x in 0 until width) {
            for (y in 0 until height) column[y] = vertical[y * width + x]
            solve1d(column, solved)
            for (y in 0 until height) vertical[y * width + x] = solved[y]
        }

        // Along each row: min over columns of (column distance² + horizontal offset²).
        val result = FloatArray(width * height)
        val rowValues = FloatArray(width)
        val rowDistance = FloatArray(width)
        for (y in 0 until height) {
            for (x in 0 until width) rowValues[x] = vertical[y * width + x]
            solve1d(rowValues, rowDistance)
            for (x in 0 until width) result[y * width + x] = rowDistance[x]
        }

        // The passes carry squared distances; the caller wants them in texels.
        for (index in result.indices) result[index] = sqrt(max(0f, result[index]))
        return result
    }

    /** The squared distance at which the parabola from [p] overtakes the one from [q] (q > p). */
    private fun intersect(source: FloatArray, p: Int, q: Int): Float {
        val denominator = 2f * q - 2f * p
        if (denominator == 0f) return Float.MAX_VALUE
        val value = ((source[q] + q.toFloat() * q) - (source[p] + p.toFloat() * p)) / denominator
        // Both seeds are infinitely far, so the division is NaN; such a parabola is never a minimum.
        return if (value.isNaN()) Float.MAX_VALUE else value
    }

    /** The one-dimensional squared-distance transform of [source] into [destination]. */
    private fun solve1d(source: FloatArray, destination: FloatArray) {
        val n = source.size
        if (n == 0) return

        val v = IntArray(n)
        val z = FloatArray(n + 1)
        var k = 0
        var seeded = false

        for (q in 0 until n) {
            // A texel that is infinitely far can be a minimum nowhere, and pushing its parabola would only add
            // degenerate intersections (NaN) to the hull.
            if (!source[q].isFinite()) continue

            if (!seeded) {
                v[0] = q
                z[0] = -Float.MAX_VALUE
                z[1] = Float.MAX_VALUE
                k = 0
                seeded = true
                continue
            }

            var s = intersect(source, v[k], q)
            while (s <= z[k] && k > 0) {
                k--
                s = intersect(source, v[k], q)
            }
            if (s <= z[k]) {
                // The new parabola dominates the current one everywhere: it becomes the only member.
                v[0] = q
                z[0] = -Float.MAX_VALUE
                z[1] = Float.MAX_VALUE
                k = 0
                continue
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = Float.MAX_VALUE
        }

        if (!seeded) {
            Arrays.fill(destination, Float.MAX_VALUE)
            return
        }

        var hull = 0
        for (q in 0 until n) {
            while (hull < k && z[hull + 1] < q) hull++
            val p = v[hull]
            val d = q - p
            destination[q] = d * d.toFloat() + source[p]
        }
    }

    /** The byte a texel of the field should hold, for tests and diagnostics. */
    fun encode(distanceInTexels: Float): Int =
        ((OUTLINE + distanceInTexels / (2f * SPREAD)).coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)

    /** Inverse of [encode]: the signed distance a stored byte stands for. */
    fun decode(stored: Int): Float = (stored / 255f - OUTLINE) * (2f * SPREAD)

    /** Whether [stored] is close enough to the outline to be drawn as an edge rather than a solid or a hole. */
    fun isEdge(stored: Int): Boolean = abs(decode(stored)) <= 1f

    /** Distance in texels between two texels, for tests. */
    fun distance(ax: Int, ay: Int, bx: Int, by: Int): Float {
        val dx = (ax - bx).toFloat()
        val dy = (ay - by).toFloat()
        return sqrt(dx * dx + dy * dy)
    }
}
