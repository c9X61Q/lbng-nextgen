/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.hud.live2d

/** A virtual cursor stays within the Minecraft window while SDL has captured the mouse. */
internal class BongoCatPointer {
    private var x = 0.5f
    private var y = 0.5f

    fun move(dx: Double, dy: Double, width: Int, height: Int) {
        if (width <= 0 || height <= 0 || !dx.isFinite() || !dy.isFinite()) return
        x = (x + dx / width).toFloat().coerceIn(0f, 1f)
        y = (y + dy / height).toFloat().coerceIn(0f, 1f)
    }

    fun capturedLook(sensitivity: Float): Pair<Float, Float> = look(x, y, 0.5f, 0.5f, sensitivity)

    fun reset() {
        x = 0.5f
        y = 0.5f
    }

    companion object {
        fun look(x: Float, y: Float, centreX: Float, centreY: Float, sensitivity: Float): Pair<Float, Float> {
            if (sensitivity == 0f) return 0f to 0f
            return (2f * (centreX - x) * sensitivity).coerceIn(-1f, 1f) to
                (2f * (centreY - y) * sensitivity).coerceIn(-1f, 1f)
        }
    }
}
