package net.ccbluex.liquidbounce.features.hud.live2d

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/** The composed frame must reach the GUI whole, the right way up. */
class Live2DFrameQuadTest {

    @Test
    fun `the top of the quad samples the top of the rendered model`() {
        // A render target's v=0 is its bottom row, but the GUI's first vertex is the top of the box. Sampling v=0
        // there turns the whole pet upside down, including its desk and keyboard.
        assertEquals(1f, Live2DModelRenderState.textureV(top = true))
        assertEquals(0f, Live2DModelRenderState.textureV(top = false))
    }

    @Test
    fun `the layer quad covers its whole rectangle`() {
        // Corners are TL=0, BL=1, BR=2, TR=3. Each triangle has to be half of the rectangle, and together they must
        // use all four corners: dropping one leaves a triangle of untextured background, which on the mascot's desk
        // is a visible corner of missing artwork.
        val corners = LIVE2D_LAYER_CORNERS
        assertEquals(6, corners.size, "a quad is two triangles")
        assertEquals(setOf(0, 1, 2, 3), corners.toSet(), "every corner of the rectangle has to be used")

        fun area(triangle: List<Int>): Float {
            val points = triangle.map { CORNER_POSITIONS[it] }
            val (ax, ay) = points[0]
            val (bx, by) = points[1]
            val (cx, cy) = points[2]
            return abs((bx - ax) * (cy - ay) - (cx - ax) * (by - ay)) / 2f
        }

        val total = area(corners.take(3)) + area(corners.drop(3))
        assertEquals(1f, total, 0.001f, "the two triangles have to cover the rectangle exactly once")
    }

    private companion object {
        /** Corner positions in unit space, `0` the top-left going clockwise through the bottom side. */
        val CORNER_POSITIONS = listOf(
            0f to 0f,
            0f to 1f,
            1f to 1f,
            1f to 0f,
        )
    }
}
