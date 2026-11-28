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
package net.ccbluex.liquidbounce.features.music.lyrics

import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.addVertex
import net.ccbluex.liquidbounce.render.drawCustomMesh
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.setColor
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The frosted-glass card the lyrics float on, in the style of a visionOS window: a translucent body that is a little
 * lighter along its top edge, a luminous rim, and a soft contact shadow lifting the card off the world behind it.
 *
 * Everything is written as a triangle fan/ring in the billboard's local space (where +y points down), so the corners
 * stay perfectly round at any size and no texture has to be allocated. The outline is rebuilt into a reused buffer,
 * never into a fresh list per frame.
 */
internal object WorldLyricsGlass {

    private const val SEGMENTS = 5
    private const val POINTS = 4 * (SEGMENTS + 1)

    /** Interleaved x/y of the rounded outline, reused between the shadow, body and rim of one frame. */
    private val perimeter = FloatArray(POINTS * 2)

    private val shadowColor = Color4b(0, 0, 0, 46)

    /**
     * Draws the card centred on `x = 0`, spanning [centerY] ± [halfHeight].
     *
     * [z] places it just behind the glyphs so depth-tested text reads cleanly on top of the glass.
     */
    fun render(
        environment: WorldRenderEnvironment,
        centerY: Float,
        halfWidth: Float,
        halfHeight: Float,
        radius: Float,
        z: Float,
        alpha: Float,
        depthTest: Boolean,
        amplitude: Float,
        unitScale: Float,
    ) {
        if (alpha <= 0f || halfWidth <= 0f || halfHeight <= 0f) return
        val r = radius.coerceAtMost(min(halfWidth, halfHeight))

        // Contact shadow, a touch larger and lower than the card itself.
        val shadowOffset = 1.1f * unitScale
        val shadowSpread = 1.6f * unitScale
        buildPerimeter(
            centerY + shadowOffset,
            halfWidth + shadowSpread,
            halfHeight + shadowSpread,
            r + shadowSpread,
        )
        fan(
            environment,
            centerY + shadowOffset,
            z - 0.4f * unitScale,
            depthTest,
            shadowColor.alpha((alpha * shadowColor.a).toInt()),
        )

        // Frosted body: brighter at the top, darker at the bottom, like light falling on glass. Kept faint so the
        // words, not the card, stay the subject.
        buildPerimeter(centerY, halfWidth, halfHeight, r)
        fanGradient(
            environment, centerY, z, depthTest, centerY - halfHeight, halfHeight * 2f,
            Color4b(26, 32, 42, (alpha * 58).toInt()),
            Color4b(10, 14, 20, (alpha * 84).toInt()),
        )

        // Luminous rim, stronger along the top edge; a loud passage makes it breathe a little.
        val rimAlpha = (alpha * (30f + 20f * amplitude)).toInt().coerceIn(0, 255)
        if (rimAlpha > 0) {
            ring(
                environment,
                centerY,
                halfWidth,
                halfHeight,
                z + 0.05f * unitScale,
                depthTest,
                rimAlpha,
                unitScale,
            )
        }
    }

    /** Fills [perimeter] with the rounded outline of a rect centred on `x = 0`, [centerY] ± [halfHeight]. */
    private fun buildPerimeter(centerY: Float, halfWidth: Float, halfHeight: Float, r: Float) {
        var index = 0
        for (corner in 0 until 4) {
            val cx = if (corner == 0 || corner == 1) halfWidth - r else -halfWidth + r
            val cy = centerY + if (corner == 0 || corner == 3) -halfHeight + r else halfHeight - r
            val start = Math.toRadians((-90 + corner * 90).toDouble())
            for (step in 0..SEGMENTS) {
                val angle = start + step * Math.PI / 2.0 / SEGMENTS
                perimeter[index++] = (cx + r * cos(angle)).toFloat()
                perimeter[index++] = (cy + r * sin(angle)).toFloat()
            }
        }
    }

    private fun fan(
        environment: WorldRenderEnvironment,
        centerY: Float,
        z: Float,
        depthTest: Boolean,
        color: Color4b,
    ) {
        environment.drawCustomMesh(ClientRenderPipelines.triangles(!depthTest)) { pose ->
            for (i in 0 until POINTS) {
                val next = (i + 1) % POINTS
                addVertex(pose, 0f, centerY, z).setColor(color)
                addVertex(pose, perimeter[i * 2], perimeter[i * 2 + 1], z).setColor(color)
                addVertex(pose, perimeter[next * 2], perimeter[next * 2 + 1], z).setColor(color)
            }
        }
    }

    private fun fanGradient(
        environment: WorldRenderEnvironment,
        centerY: Float,
        z: Float,
        depthTest: Boolean,
        top: Float,
        span: Float,
        topColor: Color4b,
        bottomColor: Color4b,
    ) {
        environment.drawCustomMesh(ClientRenderPipelines.triangles(!depthTest)) { pose ->
            for (i in 0 until POINTS) {
                val next = (i + 1) % POINTS
                val ay = perimeter[i * 2 + 1]
                val by = perimeter[next * 2 + 1]
                addVertex(pose, 0f, centerY, z).setColor(lerp(topColor, bottomColor, 0.5f))
                addVertex(pose, perimeter[i * 2], ay, z)
                    .setColor(lerp(topColor, bottomColor, ((ay - top) / span).coerceIn(0f, 1f)))
                addVertex(pose, perimeter[next * 2], by, z)
                    .setColor(lerp(topColor, bottomColor, ((by - top) / span).coerceIn(0f, 1f)))
            }
        }
    }

    /** A thin ring just inside the outline; the top edge is brighter so the card reads as lit glass. */
    private fun ring(
        environment: WorldRenderEnvironment,
        centerY: Float,
        halfWidth: Float,
        halfHeight: Float,
        z: Float,
        depthTest: Boolean,
        alpha: Int,
        unitScale: Float,
    ) {
        val thickness = 0.6f * unitScale
        val top = centerY - halfHeight
        val span = halfHeight * 2f
        environment.drawCustomMesh(ClientRenderPipelines.triangles(!depthTest)) { pose ->
            for (i in 0 until POINTS) {
                val next = (i + 1) % POINTS
                val ax = perimeter[i * 2]
                val ay = perimeter[i * 2 + 1]
                val bx = perimeter[next * 2]
                val by = perimeter[next * 2 + 1]
                val iax = inset(ax, halfWidth, thickness)
                val iay = centerY + inset(ay - centerY, halfHeight, thickness)
                val ibx = inset(bx, halfWidth, thickness)
                val iby = centerY + inset(by - centerY, halfHeight, thickness)
                val ca = rimColor(top, span, ay, alpha)
                val cb = rimColor(top, span, by, alpha)
                addVertex(pose, ax, ay, z).setColor(ca)
                addVertex(pose, iax, iay, z).setColor(ca)
                addVertex(pose, ibx, iby, z).setColor(cb)
                addVertex(pose, ax, ay, z).setColor(ca)
                addVertex(pose, ibx, iby, z).setColor(cb)
                addVertex(pose, bx, by, z).setColor(cb)
            }
        }
    }

    private fun inset(value: Float, half: Float, thickness: Float): Float = when {
        value > half - thickness -> half - thickness
        value < -half + thickness -> -half + thickness
        else -> value
    }

    private fun rimColor(top: Float, span: Float, y: Float, alpha: Int): Color4b {
        val t = ((y - top) / span).coerceIn(0f, 1f)
        val strength = (alpha * (1.15f - 0.75f * t)).toInt().coerceIn(0, 255)
        return Color4b(235, 244, 255, strength)
    }

    private fun lerp(a: Color4b, b: Color4b, t: Float): Color4b = Color4b(
        (a.r + (b.r - a.r) * t).toInt(),
        (a.g + (b.g - a.g) * t).toInt(),
        (a.b + (b.b - a.b) * t).toInt(),
        (a.a + (b.a - a.a) * t).toInt(),
    )
}
