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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.clientLogger

/**
 * QR codes for the music sign-in, encoded once and drawn as vector squares.
 *
 * The window has no texture pipeline of its own and does not need one: a QR code is a grid of squares, and the canvas
 * already draws rectangles. Encoding is pure CPU work on the payload string, so it is cached by that string - the code
 * only changes when the service issues a new key.
 */
internal object QrCodePainter {

    private val logger = clientLogger("QrCode")

    /** Last payload and its matrix; a poll does not re-encode, a new key does. */
    private var cachedText: String? = null
    private var cachedModules: ArrayList<IntArray>? = null

    /**
     * Draws [text] as a QR code inside the square at [left]/[top] sized [size].
     *
     * The quiet zone is part of the symbol as far as a scanner is concerned, so it is drawn as part of the code rather
     * than left to the caller to guess at.
     */
    fun draw(canvas: CardCanvas, text: String, left: Float, top: Float, size: Float, ink: Color4b = Color4b.WHITE) {
        val modules = matrixFor(text) ?: return
        if (modules.isEmpty()) return
        val quiet = 2
        val total = modules.size + quiet * 2
        val cell = size / total
        // One rectangle per run of dark modules along a row: a QR code is mostly white, so run-length drawing costs a
        // fraction of drawing every module and the result is pixel-identical.
        for (row in modules.indices) {
            val y = top + (row + quiet) * cell
            var column = 0
            while (column < modules[row].size) {
                if (modules[row][column] == 0) {
                    column++
                    continue
                }
                val start = column
                while (column < modules[row].size && modules[row][column] != 0) column++
                canvas.quad(
                    left + (start + quiet) * cell, y,
                    left + (column + quiet) * cell, y + cell,
                    ink,
                )
            }
        }
    }

    /** The module grid of [text], `1` for a dark cell; `null` when encoding failed. */
    private fun matrixFor(text: String): ArrayList<IntArray>? {
        if (text == cachedText) return cachedModules
        val encoded = runCatching { encode(text) }
            .onFailure { logger.warn("Could not encode the sign-in QR code", it) }
            .getOrNull()
        cachedText = text
        cachedModules = encoded
        return encoded
    }

    private fun encode(text: String): ArrayList<IntArray> {
        val matrix: BitMatrix = QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 0,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            ),
        )
        return ArrayList<IntArray>(matrix.height).apply {
            for (row in 0 until matrix.height) {
                add(IntArray(matrix.width) { column -> if (matrix.get(column, row)) 1 else 0 })
            }
        }
    }
}
