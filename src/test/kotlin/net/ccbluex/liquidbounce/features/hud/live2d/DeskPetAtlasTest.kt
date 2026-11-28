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

import java.awt.image.BufferedImage
import java.io.InputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * How the desk pet's atlas is uploaded, and why it is not mipmapped.
 *
 * The desktop original binds its artwork with `GL_LINEAR` and no mip chain. A mip level is built by averaging
 * neighbouring texels, and the average of a transparent texel and an opaque one is a partially transparent texel whose
 * colour is half the opaque one's - which, drawn over the game, is a dark fringe on every edge. The pet is a HUD
 * element the player shrinks into a corner, so it is sampled at a fraction of its size almost all the time.
 *
 * These tests measure the artwork rather than trust that reasoning: they find the transparent margins and reproduce the
 * averaging that a mip chain would do, so the choice of sampler is pinned by something that fails if the artwork or the
 * sampling changes.
 */
class DeskPetAtlasTest {

    private fun artwork(name: String): BufferedImage {
        val stream: InputStream = assertNotNull(
            javaClass.getResourceAsStream("/assets/liquidbounce/live2d/bongocat/$name"),
            "missing the bundled artwork $name",
        )
        return stream.use { ImageIO.read(it) }
    }

    @Test
    fun `the artwork has transparent margins for a mip chain to bleed through`() {
        val image = artwork("standard/resources/background.png")
        var transparent = 0
        var partial = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val alpha = image.getRGB(x, y) ushr 24
                if (alpha == 0) transparent++ else if (alpha < 255) partial++
            }
        }

        assertTrue(
            transparent + partial > 0,
            "the artwork is fully opaque; the transparent-margin premise no longer holds",
        )
    }

    @Test
    fun `averaging across a transparent edge pulls the colour towards black`() {
        val image = artwork("standard/resources/left-keys/keyw.png")
        // The keycap layers leave their margins fully transparent black. Minecraft's mean mip average is a plain
        // arithmetic mean over the four texels with no alpha weighting, so an opaque edge texel averaged with a
        // transparent black neighbour comes out dark. That dark texel is exactly what a fringe is.
        var worstLoss = 0
        var found = false
        for (y in 0 until image.height - 1) {
            for (x in 0 until image.width - 1) {
                val here = image.getRGB(x, y)
                val right = image.getRGB(x + 1, y)
                if ((here ushr 24) == 255 && (right ushr 24) == 0) {
                    found = true
                    val averaged = arithmeticMean(here, right)
                    val before = (here shr 16) and 0xFF
                    val after = (averaged shr 16) and 0xFF
                    worstLoss = maxOf(worstLoss, before - after)
                }
            }
        }

        assertTrue(found, "no opaque/transparent edge was found to average across")
        assertTrue(worstLoss > 100, "an edge averaged with transparent black lost only $worstLoss of its red")
    }

    @Test
    fun `the upload asks for no mip levels`() {
        // The renderer must hand the device exactly one level. A mip chain is what turns the transparent margins above
        // into a fringe, so this is the decision the other two tests justify.
        assertTrue(
            Live2DModel.TEXTURE_LEVELS == 1,
            "the atlas is uploaded with mip levels; the artwork's margins will bleed",
        )
    }

    /** `ARGB.meanLinear` as Minecraft implements it: an unweighted arithmetic mean over the texels. */
    private fun arithmeticMean(first: Int, second: Int): Int {
        fun channel(shift: Int) = (((first shr shift) and 0xFF) + ((second shr shift) and 0xFF)) / 2
        return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
