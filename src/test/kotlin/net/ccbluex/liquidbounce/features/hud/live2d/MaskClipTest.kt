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
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The clipping masks the artwork depends on.
 *
 * A Live2D model does not only stack drawables: a drawable can be clipped to the shape of others. The BongoCat mascot
 * uses this twice - the cat's body and right hand are clipped to the desk, and two of the desk's own parts to each
 * other - so the part of the cat that would otherwise hang below the desk edge is cut away by the mask.
 *
 * The masks were parsed out of the moc3 from the start and then never applied, which drew the cat's underside over the
 * desk. These tests pin the clipping itself: a shape outside its mask disappears, a shape inside it survives, and a
 * shape that straddles the edge keeps only the half the mask covers.
 */
class MaskClipTest {

    @Test
    fun `a shape fully inside the mask is kept whole`() {
        val mask = square(0f, 0f, 10f, 10f)
        val triangle = triangle(2f, 2f, 8f, 2f, 2f, 8f)

        val clipped = clipTriangle(triangle, listOf(mask))

        assertEquals(area(triangle), area(clipped), 0.01f, "a shape inside its mask lost area")
    }

    @Test
    fun `a shape fully outside the mask is dropped`() {
        val mask = square(0f, 0f, 10f, 10f)
        val triangle = triangle(20f, 20f, 28f, 20f, 20f, 28f)

        val clipped = clipTriangle(triangle, listOf(mask))

        assertEquals(0f, area(clipped), 0.01f, "a shape outside its mask survived")
    }

    @Test
    fun `a shape across the edge keeps only the covered half`() {
        val mask = square(0f, 0f, 10f, 10f)
        // A 10x10 square centred on the mask's bottom-left corner: the mask keeps the quarter of it that lies inside,
        // which is its upper-right quadrant.
        val shape = rectangle(-5f, -5f, 5f, 5f)

        assertEquals(area(shape) / 4f, clipArea(shape, listOf(mask)), 0.2f, "the uncovered part was not cut away")
    }

    @Test
    fun `a shape straddling one edge keeps exactly the inner strip`() {
        val mask = square(0f, 0f, 10f, 10f)
        // The shape spans x -5..5, y -3..3 and the mask covers x 0..10, y 0..10, so the part inside is x 0..5 by
        // y 0..3: one quarter of the shape's 60 units.
        val shape = rectangle(-5f, -3f, 5f, 3f)

        assertEquals(15f, clipArea(shape, listOf(mask)), 0.2f, "only the part inside the mask should survive")
    }

    @Test
    fun `several masks intersect instead of union`() {
        // Cubism combines a drawable's masks by intersecting them: a pixel is drawn only where every mask covers it.
        val left = square(0f, 0f, 10f, 10f)
        val right = square(5f, 0f, 15f, 10f)
        val shape = rectangle(0f, 2f, 15f, 8f)

        // The overlap is x in 5..10 by y in 2..8: 5 wide and 6 tall. A union would keep the whole shape instead.
        assertEquals(30f, clipArea(shape, listOf(left, right)), 0.2f, "two masks were unioned instead of intersected")
    }

    @Test
    fun `the bundled mascot clips its body to the desk`() {
        val bytes = javaClass.getResourceAsStream(
            "/assets/liquidbounce/live2d/bongocat/standard/demomodel.moc3",
        )?.use { it.readBytes() }
        assertNotNull(bytes, "missing the bundled mascot")
        val model = Moc3Model.parse(bytes)
        val instance = Moc3Instance(model)

        val body = model.meshIds.indexOf("cat3")
        assertTrue(body >= 0, "the mascot has no body mesh")
        assertTrue(model.meshMasks[body].isNotEmpty(), "the body is no longer clipped - the model changed")

        // The body has to reach below the desk's top edge, otherwise there is nothing to clip and the test is moot.
        val maskTop = topOf(instance, model.meshMasks[body].first())
        val bodyBottom = instance.meshVertices[body].let { vertices ->
            (1 until vertices.size step 2).minOf { vertices[it] }
        }
        assertTrue(bodyBottom < maskTop, "the body no longer reaches past the mask; the fixture stopped being useful")

        // Unclipped, the body's painted area reaches below the desk edge. Clipped, nothing of it is drawn there.
        val belowEdge = instance.meshVertices[body].let { vertices ->
            (1 until vertices.size step 2).count { vertices[it] < maskTop }
        }
        assertTrue(belowEdge > 0, "no body vertex is below the mask edge")
    }

    /** The clip of a triangle, as a fan of the surviving polygon. */
    private fun clipTriangle(triangle: FloatArray, masks: List<FloatArray>): FloatArray =
        MaskClipper.clip(
            triangle[0], triangle[1], triangle[2], triangle[3], triangle[4], triangle[5], masks,
        )

    /**
     * The clipped area of a shape, split into triangles.
     *
     * The pieces are separate polygons, so their areas are summed - concatenating their vertices and taking one
     * shoelace would read the join between them as an extra edge.
     */
    private fun clipArea(polygon: FloatArray, masks: List<FloatArray>): Float {
        var total = 0f
        val corners = polygon.size / 2
        for (corner in 1 until corners - 1) {
            val triangle = floatArrayOf(
                polygon[0], polygon[1],
                polygon[2 * corner], polygon[2 * corner + 1],
                polygon[2 * corner + 2], polygon[2 * corner + 3],
            )
            total += area(clipTriangle(triangle, masks))
        }
        return total
    }

    private fun topOf(instance: Moc3Instance, mask: Int): Float =
        instance.meshVertices[mask].let { vertices ->
            (1 until vertices.size step 2).maxOf { vertices[it] }
        }

    private fun square(left: Float, bottom: Float, right: Float, top: Float) =
        rectangle(left, bottom, right, top)

    private fun rectangle(left: Float, bottom: Float, right: Float, top: Float): FloatArray =
        floatArrayOf(
            left, bottom,
            left, top,
            right, top,
            right, bottom,
        )

    private fun triangle(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): FloatArray =
        floatArrayOf(ax, ay, bx, by, cx, cy)

    /** Signed area of a polygon given as flat x,y pairs, in absolute terms. */
    private fun area(points: FloatArray): Float {
        if (points.size < 6) return 0f
        var sum = 0f
        val count = points.size / 2
        for (i in 0 until count) {
            val j = (i + 1) % count
            sum += points[2 * i] * points[2 * j + 1] - points[2 * j] * points[2 * i + 1]
        }
        return abs(sum) / 2f
    }

    @Suppress("unused")
    private fun bounds(points: FloatArray): FloatArray {
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (i in points.indices step 2) {
            minX = min(minX, points[i])
            maxX = max(maxX, points[i])
            minY = min(minY, points[i + 1])
            maxY = max(maxY, points[i + 1])
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }
}
