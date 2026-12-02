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

import java.awt.Font
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.InputStream
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The bundled faces have to be optically compatible.
 *
 * The interface draws Latin with JetBrains Mono Medium and Han with the bundled CJK face in the same row. At the size
 * body text lands on - about 19 screen pixels at GUI scale 2 - a Han stroke is under one pixel wide, so the face that
 * carries it only reads if its strokes are as heavy as the Latin ones. A Regular Han face next to a Medium Latin face
 * measured 0.34 solid coverage against 0.47 and the label came out grey and washed out, which is exactly what a player
 * reports as "the Chinese is blurry".
 *
 * These are properties of the shipped files, so they are checked against the files rather than against a constant that
 * could drift away from them.
 */
class BundledFontWeightTest {

    private val latinResource = "/resources/liquidbounce/fonts/JetBrainsMono-Medium.ttf"
    private val hanResource = "/resources/liquidbounce/fonts/NotoSansSC-Medium.ttf"

    /** The size body text lands on at GUI scale 2, in device pixels. */
    private val sampleSize = 19f

    private fun load(resource: String): Font = run {
        val stream: InputStream = requireNotNull(javaClass.getResourceAsStream(resource)) {
            "The bundled font $resource is missing from the jar"
        }
        stream.use { Font.createFont(Font.TRUETYPE_FONT, it) }.deriveFont(sampleSize)
    }

    /**
     * The share of the drawn pixels that sit at full coverage.
     *
     * A lighter face spends its ink on partially covered edge pixels, so this ratio separates weights even when the
     * two faces have the same bounding box.
     */
    private fun solidFraction(font: Font, text: String): Double {
        val context = FontRenderContext(AffineTransform(), true, true)
        val bounds = font.createGlyphVector(context, text).getGlyphOutline(0).bounds2D
        val width = ceil(bounds.width).toInt() + 8
        val height = ceil(bounds.height).toInt() + 8
        val image = BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY)
        val graphics = image.createGraphics()
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            )
            graphics.setRenderingHint(
                RenderingHints.KEY_FRACTIONALMETRICS,
                RenderingHints.VALUE_FRACTIONALMETRICS_ON,
            )
            graphics.font = font
            graphics.drawString(text, 4 - bounds.minX.toFloat(), 4 - bounds.minY.toFloat())
        } finally {
            graphics.dispose()
        }

        val raster = image.raster
        var drawn = 0
        var solid = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val coverage = raster.getSample(x, y, 0)
                if (coverage == 0) continue
                drawn++
                if (coverage >= 200) solid++
            }
        }
        return solid.toDouble() / drawn.coerceAtLeast(1)
    }

    @Test
    fun `the bundled Han face carries as much ink as the Latin face`() {
        val latin = solidFraction(load(latinResource), "A")
        val han = solidFraction(load(hanResource), "\u79fb")

        assertTrue(
            han >= latin * 0.8,
            "The Han face is much lighter than the Latin one (Han $han vs Latin $latin) - the interface would draw " +
                "Chinese in grey next to solid English",
        )
    }

    @Test
    fun `bold UI rendering strengthens the same Han glyph`() {
        val medium = load(hanResource)
        val bold = medium.deriveFont(Font.BOLD)
        val mediumInk = solidFraction(medium, "\u79fb")
        val boldInk = solidFraction(bold, "\u79fb")

        assertTrue(
            boldInk > mediumInk * 1.03,
            "Bold UI rendering did not strengthen the Han glyph ($mediumInk -> $boldInk)",
        )
    }

    @Test
    fun `the bundled Han face is heavier than plain regular`() {
        val han = solidFraction(load(hanResource), "\u79fb")

        // A 400-weight face sits near 0.335 at this size; the interface needs the 500-weight stroke.
        assertTrue(
            han > 0.37,
            "The bundled Han face resolves to the light weight ($han solid coverage) - Chinese will look washed out",
        )
    }
}
