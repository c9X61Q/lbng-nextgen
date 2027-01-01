/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.flightmodel

import java.io.DataInputStream
import java.io.InputStream

/** Dense predictor with standardized inputs, ReLU hidden layers and linear outputs. */
internal class FlightPredictor private constructor(
    private val widths: IntArray,
    private val mean: FloatArray,
    private val inverseStd: FloatArray,
    private val layers: List<Layer>,
) {
    val inputSize: Int get() = widths.first()
    val outputSize: Int get() = widths.last()

    /** Create a session per thread. A session reuses its scratch arrays across predictions. */
    fun session() = Session()

    inner class Session internal constructor() {
        private val first = FloatArray(widths.max())
        private val second = FloatArray(first.size)

        fun evaluate(input: FloatArray, output: FloatArray) {
            require(input.size == inputSize && output.size == outputSize)
            for (index in input.indices) {
                first[index] = (input[index] - mean[index]) * inverseStd[index]
            }

            var current = first
            var next = second
            for (layerIndex in layers.indices) {
                val layer = layers[layerIndex]
                val columns = widths[layerIndex]
                val last = layerIndex == layers.lastIndex
                val destination = if (last) output else next
                for (row in layer.bias.indices) {
                    var value = layer.bias[row]
                    val offset = row * columns
                    for (column in 0 until columns) {
                        value += layer.weights[offset + column] * current[column]
                    }
                    destination[row] = if (last) value else maxOf(0f, value)
                }
                val previous = current
                current = next
                next = previous
            }
        }
    }

    private class Layer(val weights: FloatArray, val bias: FloatArray)

    companion object {
        private const val FILE_MAGIC = 0x4c424631 // LBF1

        /** Takes ownership of the input stream. Values are stored as big-endian Float32. */
        fun load(source: InputStream): FlightPredictor = DataInputStream(source.buffered()).use { input ->
            require(input.readInt() == FILE_MAGIC) { "Unsupported flight model format" }
            val count = input.readInt()
            require(count in 2..6) { "Invalid flight model layer count" }
            val widths = IntArray(count) { input.readInt().also { require(it in 1..256) } }
            val mean = input.readVector(widths[0])
            val inverse = input.readVector(widths[0])
            require(inverse.all { it > 0f }) { "Invalid flight model input scaling" }
            val layers = List(count - 1) { index ->
                val size = widths[index + 1]
                Layer(input.readVector(widths[index] * size), input.readVector(size))
            }
            require(input.read() == -1) { "Trailing bytes in flight model" }
            FlightPredictor(widths, mean, inverse, layers)
        }

        private fun DataInputStream.readVector(size: Int) = FloatArray(size) {
            readFloat().also { require(it.isFinite()) { "Non-finite flight model coefficient" } }
        }
    }
}
