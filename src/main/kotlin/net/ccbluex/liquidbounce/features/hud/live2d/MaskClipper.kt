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

import kotlin.math.abs

/**
 * Clips one drawable's triangles to the shape of its masks.
 *
 * Cubism clips a masked drawable per pixel: the mask's silhouette is a coverage buffer and the drawable survives only
 * where that buffer is non-zero. This renderer emits triangles straight into the GUI batch, so the equivalent is to cut
 * each triangle against the mask's outline. The mask meshes of the bundled mascot are low-poly quads and triangles (the
 * desk is five triangles), so clipping a triangle against them is a handful of half-plane cuts, and a clipped triangle
 * stays a convex polygon that the batch draws as a fan.
 *
 * Several masks intersect rather than union, which is what Cubism does and what the artwork expects: a part clipped to
 * both the desk and another part is visible only where the two overlap.
 *
 * The clipping is done in the mask's own coordinate space. Masks deform with the model, so there is no fixed shape to
 * cache; the caller passes the mask's current vertices.
 */
internal object MaskClipper {

    /**
     * Clips the triangle `(ax, ay) (bx, by) (cx, cy)` against every mask in [masks] and returns the surviving polygon.
     *
     * The result is a flat `x, y` list of at least three points - a fan of triangles - or an empty array when nothing
     * survives. A single mask whose outline is not convex is clipped against its convex hull, because the artwork's
     * masks are quads and a concave outline would need a full polygon intersection for no visible gain.
     */
    fun clip(
        ax: Float, ay: Float,
        bx: Float, by: Float,
        cx: Float, cy: Float,
        masks: List<FloatArray>,
    ): FloatArray {
        var polygon = floatArrayOf(ax, ay, bx, by, cx, cy)
        for (mask in masks) {
            if (polygon.size < 6) return EMPTY
            polygon = clipAgainst(polygon, mask)
        }
        return if (polygon.size >= 6) polygon else EMPTY
    }

    /** Clips [polygon] against one convex outline given as flat `x, y` pairs. */
    private fun clipAgainst(polygon: FloatArray, mask: FloatArray): FloatArray {
        val outline = convexOutline(mask)
        if (outline.size < 6) return EMPTY
        var current = polygon
        val edges = outline.size / 2
        for (edge in 0 until edges) {
            if (current.size < 6) return EMPTY
            val fromX = outline[2 * edge]
            val fromY = outline[2 * edge + 1]
            val toIndex = (edge + 1) % edges
            val toX = outline[2 * toIndex]
            val toY = outline[2 * toIndex + 1]
            current = clipAgainstEdge(current, fromX, fromY, toX, toY)
        }
        return current
    }

    /**
     * Clips [polygon] against the half-plane on the inner side of the edge `from -> to`.
     *
     * The outline is normalised to counter-clockwise by [convexOutline], so the inner side is the left of the edge.
     */
    private fun clipAgainstEdge(
        polygon: FloatArray,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
    ): FloatArray {
        val count = polygon.size / 2
        if (count < 3) return EMPTY
        val out = FloatArray(polygon.size + 6)
        var written = 0

        for (i in 0 until count) {
            val currentX = polygon[2 * i]
            val currentY = polygon[2 * i + 1]
            val previousIndex = (i + count - 1) % count
            val previousX = polygon[2 * previousIndex]
            val previousY = polygon[2 * previousIndex + 1]

            val currentSide = side(fromX, fromY, toX, toY, currentX, currentY)
            val previousSide = side(fromX, fromY, toX, toY, previousX, previousY)

            // An edge that crosses the clip line contributes the point where it crosses; only then is the vertex kept
            // if it is on the inner side. Testing the crossing before the side keeps vertices that sit exactly on the
            // line from being lost, which is what a polygon clipped once and then clipped again runs into.
            if ((currentSide > 0f) != (previousSide > 0f)) {
                val t = crossing(
                    fromX, fromY, toX, toY, previousX, previousY, currentX, currentY,
                )
                written = append(
                    out, written,
                    previousX + (currentX - previousX) * t,
                    previousY + (currentY - previousY) * t,
                )
            }
            if (currentSide > 0f) {
                written = append(out, written, currentX, currentY)
            }
        }
        val cleaned = removeConsecutiveDuplicates(out, written)
        return if (cleaned.size >= 6) cleaned else EMPTY
    }

    /**
     * Drops repeated neighbouring points.
     *
     * A vertex that sits exactly on the clip line is both the crossing point and an inner vertex, so it is appended
     * twice. A repeated point makes the polygon's shoelace zero along that edge and, worse, makes the next clip see a
     * degenerate segment - which turns a clipped triangle into a collapse.
     */
    private fun removeConsecutiveDuplicates(points: FloatArray, length: Int): FloatArray {
        if (length < 4) return EMPTY
        val out = FloatArray(length)
        var written = 0
        var previousX = Float.NaN
        var previousY = Float.NaN
        var index = 0
        while (index + 1 < length) {
            val x = points[index]
            val y = points[index + 1]
            val same = abs(x - previousX) < 1.0E-5f && abs(y - previousY) < 1.0E-5f
            if (!same) {
                out[written] = x
                out[written + 1] = y
                written += 2
                previousX = x
                previousY = y
            }
            index += 2
        }
        return if (written >= 6) out.copyOf(written) else EMPTY
    }

    private fun append(buffer: FloatArray, at: Int, x: Float, y: Float): Int {
        if (at + 1 >= buffer.size) return at
        buffer[at] = x
        buffer[at + 1] = y
        return at + 2
    }

    /** Which side of the line `from -> to` the point lies on: positive is left. */
    private fun side(fromX: Float, fromY: Float, toX: Float, toY: Float, x: Float, y: Float): Float =
        (toX - fromX) * (y - fromY) - (toY - fromY) * (x - fromX)

    /** How far along `previous -> current` the clip line is crossed, as a fraction. */
    private fun crossing(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        previousX: Float,
        previousY: Float,
        currentX: Float,
        currentY: Float,
    ): Float {
        // Solve `previous + t * (current - previous)` on the clip line `from + s * (to - from)`.
        // With d = current - previous and e = to - from: t = cross(from - previous, e) / cross(d, e).
        val dx = currentX - previousX
        val dy = currentY - previousY
        val edgeX = toX - fromX
        val edgeY = toY - fromY
        val denominator = dx * edgeY - dy * edgeX
        if (abs(denominator) < 1.0E-9f) return 0f
        val numerator = (fromX - previousX) * edgeY - (fromY - previousY) * edgeX
        return (numerator / denominator).coerceIn(0f, 1f)
    }

    /**
     * The outline of a mask mesh as a convex polygon in counter-clockwise winding.
     *
     * The mask geometry is the model's own triangles, which share their outline vertices; the convex hull of those
     * vertices is the shape the clip needs. Doing it here rather than at parse time keeps the parsed model a plain
     * record of the file, and the hull only costs a few dozen comparisons per frame.
     */
    fun convexOutline(vertices: FloatArray): FloatArray {
        val count = vertices.size / 2
        if (count < 3) return EMPTY
        val points = ArrayList<Pair<Float, Float>>(count)
        for (i in 0 until count) {
            points.add(vertices[2 * i] to vertices[2 * i + 1])
        }
        val sorted = points.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (sorted.size < 3) return EMPTY

        val lower = ArrayList<Pair<Float, Float>>()
        for (point in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], point) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(point)
        }
        val upper = ArrayList<Pair<Float, Float>>()
        for (point in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], point) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(point)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        val hull = lower + upper
        if (hull.size < 3) return EMPTY

        val out = FloatArray(hull.size * 2)
        hull.forEachIndexed { index, point ->
            out[2 * index] = point.first
            out[2 * index + 1] = point.second
        }
        return out
    }

    private fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>): Float =
        (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)

    private val EMPTY = FloatArray(0)
}
