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

import java.util.Arrays
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.truncate

/**
 * One evaluated pose of a [Moc3Model].
 *
 * Inputs are parameter values; outputs are the vertices of every art mesh and the order they paint in. [evaluate]
 * runs the whole graph: bindings interpolate each object's keyforms, warp and rotation deformers transform the meshes
 * below them, glue pulls two touching meshes together, and the draw-order groups turn the resulting orders into
 * positions.
 *
 * Keyform interpolation is a weighted sum over the corners of the band that are off their keys, accumulated in
 * ascending corner order, exactly as the reference runtime does it - a deformation chain amplifies the difference
 * between that and a mathematically equal rearrangement.
 */
// The Cubism evaluation core: parameter buffers, deformer grids and the draw-order tables all have to be live at
// once while one frame is evaluated, and splitting them would mean copying a few hundred kilobytes per frame.
// The Cubism evaluation core: parameter buffers, deformer grids and the draw-order tables all have to be live at
// once while one frame is evaluated, and splitting them would mean copying a few hundred kilobytes per frame.
@Suppress("LargeClass", "TooManyFunctions")
internal class Moc3Instance(val model: Moc3Model) {

    private val parameterValues = FloatArray(model.parameterCount) { model.parameterDefault[it] }
    private val savedParameterValues = parameterValues.copyOf()
    private val parameterIndex = HashMap<String, Int>(model.parameterCount * 2).apply {
        model.parameterIds.forEachIndexed { index, id -> putIfAbsent(id, index) }
    }

    private val bindingSegment = IntArray(model.bindingKeys.size)
    private val bindingT = FloatArray(model.bindingKeys.size)
    private val bindingOutOfRange = BooleanArray(model.bindingKeys.size)

    private val bandBase = IntArray(model.bands.size)
    private val bandActiveCount = IntArray(model.bands.size)
    private val bandOutOfRange = BooleanArray(model.bands.size)
    private val bandActiveStride = Array(model.bands.size) { IntArray(0) }
    private val bandActiveT = Array(model.bands.size) { FloatArray(0) }
    private val bandCornerWeight = Array(model.bands.size) { FloatArray(1) }
    private val bandCornerOffset = Array(model.bands.size) { IntArray(1) }

    private val partActive = BooleanArray(model.partIds.size)

    /** Part opacities as set from outside, one per part; Cubism defaults them to the model's initial visibility. */
    private val partOpacities = FloatArray(model.partIds.size) { 1f }

    private val partIndex = HashMap<String, Int>(model.partIds.size * 2).apply {
        model.partIds.forEachIndexed { index, id -> putIfAbsent(id, index) }
    }
    private val partDrawOrder = IntArray(model.partIds.size)

    private val deformerCount = model.deformerIds.size
    private val deformerActive = BooleanArray(deformerCount)
    private val deformerOpacity = FloatArray(deformerCount)
    private val rotationOriginX = FloatArray(deformerCount)
    private val rotationOriginY = FloatArray(deformerCount)
    private val rotationCos = FloatArray(deformerCount)
    private val rotationSin = FloatArray(deformerCount)
    private val rotationWorldScale = FloatArray(deformerCount)
    private val rotationMirrorX = BooleanArray(deformerCount)
    private val rotationMirrorY = BooleanArray(deformerCount)
    private val warpGrid = Array(model.warpRows.size) { FloatArray(2 * model.warpPointCount[it]) }

    private val local = Array(model.meshCount) { FloatArray(2 * model.meshVertexCount[it]) }
    private val meshDrawOrder = IntArray(model.meshCount)
    private val meshPartChain = Array(model.meshCount) { mesh ->
        val chain = ArrayList<Int>()
        var part = model.meshPart[mesh]
        while (part >= 0) {
            chain.add(part)
            part = model.partParent[part]
        }
        chain.toIntArray()
    }

    private val probe = FloatArray(8)

    /** Whether the drawable paints this frame. */
    val meshVisible = BooleanArray(model.meshCount)

    /** Combined opacity of the drawable: its own, its deformers' and the parts above it. */
    val meshOpacity = FloatArray(model.meshCount)

    /** Vertices in output space, two floats per vertex, y pointing up. */
    val meshVertices = Array(model.meshCount) { FloatArray(2 * model.meshVertexCount[it]) }

    /** Paint position of each mesh, matching Cubism's drawable render-order array. */
    val renderOrder = IntArray(model.meshCount)

    /** Mesh at each paint position, the inverse of [renderOrder], used by the renderer. */
    val renderSequence = IntArray(model.meshCount)

    init {
        evaluate()
    }

    fun setParameter(id: String, value: Float): Boolean {
        val index = parameterIndex[id] ?: return false
        setParameter(index, value)
        return true
    }

    fun setParameter(index: Int, value: Float) {
        if (index !in parameterValues.indices) return
        val min = model.parameterMin[index]
        val max = model.parameterMax[index]
        parameterValues[index] = when {
            model.parameterRepeat[index] -> value
            value < min -> min
            value > max -> max
            else -> value
        }
    }

    fun parameter(id: String): Float = parameterIndex[id]?.let { parameterValues[it] } ?: 0f

    fun parameter(index: Int): Float =
        parameterValues.getOrElse(index) { 0f }

    /**
     * The lowest and highest value [id] may hold, as the rig declares them.
     *
     * The reference runtime scales its pointer input by the bound of the side the parameter currently sits on, so a
     * look range the artist authored as 15 degrees turns the head 15 degrees, not the 30 a hardcoded constant assumes.
     */
    fun parameterMin(id: String): Float = parameterIndex[id]?.let { model.parameterMin[it] } ?: 0f

    fun parameterMax(id: String): Float = parameterIndex[id]?.let { model.parameterMax[it] } ?: 0f

    fun saveParameters() {
        System.arraycopy(parameterValues, 0, savedParameterValues, 0, parameterValues.size)
    }

    fun loadParameters() {
        System.arraycopy(savedParameterValues, 0, parameterValues, 0, parameterValues.size)
    }

    /**
     * Writes [value] into the resting pose, without touching the value the current frame holds.
     *
     * [saveParameters] copies the whole frame, which includes everything the animator has added on top of the pose -
     * the head turn, the blink. Restoring a held pose that way would record those additions as part of the pose, and
     * the next frame would add them a second time. This writes one parameter to the pose and leaves the rest alone.
     */
    fun setSavedParameter(index: Int, value: Float) {
        if (index !in savedParameterValues.indices) return
        val min = model.parameterMin[index]
        val max = model.parameterMax[index]
        savedParameterValues[index] = when {
            model.parameterRepeat[index] -> value
            value < min -> min
            value > max -> max
            else -> value
        }
    }

    /**
     * Adds [delta] to a parameter, clamped to its range - Cubism's `AddParameterValue`.
     *
     * The look and the pet's own reactions add rather than set, so a head turn composes with whatever an animation
     * posed instead of overwriting it.
     */
    fun addParameter(id: String, delta: Float): Boolean {
        val index = parameterIndex[id] ?: return false
        val min = model.parameterMin[index]
        val max = model.parameterMax[index]
        setParameter(index, (parameterValues[index] + delta).coerceIn(min, max))
        return true
    }

    fun setPartOpacity(id: String, value: Float): Boolean {
        val index = partIndex[id] ?: return false
        partOpacities[index] = value.coerceIn(0f, 1f)
        return true
    }

    fun partOpacity(id: String): Float = partIndex[id]?.let { partOpacities[it] } ?: 0f

    fun evaluate() {
        locateBindings()
        evaluateParts()
        evaluateDeformers()
        evaluateMeshes()
        applyGlue()
        convertOutput()
        computeRenderOrder()
    }

    // ---------------------------------------------------------------- bindings

    private fun locateBindings() {
        for (b in model.bindingKeys.indices) {
            locateBinding(b)
        }
        for (band in model.bands.indices) {
            locateBand(band)
        }
    }

    /** Places one binding's parameter value in its key list: a segment index and a fraction inside that segment. */
    private fun locateBinding(b: Int) {
        val keys = model.bindingKeys[b]
        val owner = model.bindingOwner[b]
        val value = if (owner >= 0) evaluationValue(owner) else 0f
        val tolerance = keyTolerance(owner)
        var index = 0
        var t = 0f
        var outOfRange = false
        if (keys.isNotEmpty()) {
            val first = keys.first()
            val last = keys.last()
            outOfRange = value < first - tolerance || value >= last + tolerance
            val snapped = keys.indexOfFirst { key -> key - tolerance < value && value < key + tolerance }
            if (snapped >= 0) {
                index = snapped
            } else if (value <= first) {
                index = 0
            } else if (value >= last) {
                index = keys.size - 1
            } else {
                var i = 0
                while (i + 1 < keys.size && !(value < keys[i + 1])) i++
                val key = keys[i]
                index = i
                t = (value - key) / (keys[i + 1] - key)
            }
        }
        bindingSegment[b] = index
        bindingT[b] = t
        bindingOutOfRange[b] = outOfRange
    }

    /** Resolves one band's base offset, active fractions and corner table from its bindings. */
    private fun locateBand(band: Int) {
        val spec = model.bands[band]
        var base = 0
        var active = 0
        var outOfRange = false
        if (bandActiveStride[band].size < spec.bindings.size) {
            bandActiveStride[band] = IntArray(spec.bindings.size)
            bandActiveT[band] = FloatArray(spec.bindings.size)
        }
        val strides = bandActiveStride[band]
        val ts = bandActiveT[band]
        for (j in spec.bindings.indices) {
            val b = spec.bindings[j]
            base += bindingSegment[b] * spec.strides[j]
            val t = bindingT[b]
            if (t != 0f) {
                strides[active] = spec.strides[j]
                ts[active] = t
                active++
            }
            if (bindingOutOfRange[b]) outOfRange = true
        }
        bandBase[band] = base
        bandActiveCount[band] = active
        bandOutOfRange[band] = outOfRange
        val corners = 1 shl active
        if (bandCornerWeight[band].size < corners) {
            bandCornerWeight[band] = FloatArray(corners)
            bandCornerOffset[band] = IntArray(corners)
        }
        fillCorners(band, active)
    }

    private fun fillCorners(band: Int, active: Int) {
        val weights = bandCornerWeight[band]
        val offsets = bandCornerOffset[band]
        val strides = bandActiveStride[band]
        val ts = bandActiveT[band]
        for (corner in 0 until (1 shl active)) {
            var weight = 1f
            var offset = 0
            for (level in 0 until active) {
                val t = ts[level]
                if (corner and (1 shl level) != 0) {
                    weight *= t
                    offset += strides[level]
                } else {
                    weight *= 1f - t
                }
            }
            weights[corner] = weight
            offsets[corner] = offset
        }
    }

    private fun evaluationValue(owner: Int): Float {
        val value = parameterValues[owner]
        if (!model.parameterRepeat[owner]) return value
        val min = model.parameterMin[owner]
        val max = model.parameterMax[owner]
        val range = max - min
        if (!(range > 0f)) return min
        val u = (value - min) / range
        return (u - floor(u)) * range + min
    }

    private fun keyTolerance(owner: Int): Float {
        if (owner < 0) return KEY_EPSILON
        val decimals = model.parameterDecimals[owner].coerceIn(0, 8)
        var tolerance = 1f
        repeat(decimals) { tolerance /= 10f }
        return tolerance
    }

    // ----------------------------------------------------------------- helpers

    /**
     * Weighted sum of a scalar keyform property over a band.
     *
     * [first] is the object's own first keyform: every keyform array is shared by all objects of a kind, so the band's
     * corner offset is relative to that object's run and has to be added to it. Reading from the array's start instead
     * would give every object the first object's data - which still produces finite numbers, and a model that is one
     * part stretched over the whole canvas.
     */
    private fun interpolate(values: FloatArray, band: Int, first: Int): Float {
        val base = first + bandBase[band]
        val active = bandActiveCount[band]
        if (active == 0) return values[base]
        val weights = bandCornerWeight[band]
        val offsets = bandCornerOffset[band]
        var sum = 0f
        for (corner in 0 until (1 shl active)) sum += weights[corner] * values[base + offsets[corner]]
        return sum
    }

    private fun interpolateDrawOrder(values: FloatArray, band: Int, first: Int): Int =
        truncate(interpolate(values, band, first) + DRAW_ORDER_TOLERANCE).toInt()

    private fun interpolatePositions(firstPosition: IntArray, band: Int, first: Int, out: FloatArray) {
        val base = first + bandBase[band]
        val active = bandActiveCount[band]
        val length = out.size
        if (active == 0) {
            System.arraycopy(model.positions, firstPosition[base], out, 0, length)
            return
        }
        val weights = bandCornerWeight[band]
        val offsets = bandCornerOffset[band]
        Arrays.fill(out, 0f)
        for (corner in 0 until (1 shl active)) {
            val weight = weights[corner]
            val at = firstPosition[base + offsets[corner]]
            for (i in 0 until length) out[i] += weight * model.positions[at + i]
        }
    }

    // ------------------------------------------------------------------- parts

    private fun evaluateParts() {
        for (p in model.partIds.indices) {
            val parent = model.partParent[p]
            partActive[p] = model.partEnabled[p] &&
                !bandOutOfRange[model.partBand[p]] &&
                (parent < 0 || partActive[parent])
            partDrawOrder[p] = if (partActive[p]) {
                interpolateDrawOrder(model.partDrawOrder, model.partBand[p], model.partFirstKeyform[p])
            } else {
                0
            }
        }
    }

    // --------------------------------------------------------------- deformers

    private fun evaluateDeformers() {
        for (d in 0 until deformerCount) {
            evaluateDeformer(d)
        }
    }

    /**
     * Evaluates one deformer: whether it is live, its combined opacity, and its geometry.
     *
     * A deformer is skipped when it is disabled, when its band is out of range, when its part is hidden, or when a
     * parent is not live - so each of those is a plain early return rather than a condition on a longer chain.
     */
    private fun evaluateDeformer(d: Int) {
        val kindIndex = model.deformerKindIndex[d]
        val isWarp = model.deformerKind[d] == WARP
        // A deformer's keyform binding comes from its kind-specific record, not from the deformer table.
        val band = if (isWarp) model.warpBand[kindIndex] else model.rotationBand[kindIndex]
        val parent = model.deformerParent[d]
        val part = model.deformerPart[d]
        deformerActive[d] = model.deformerEnabled[d] &&
            !bandOutOfRange[band] &&
            (part < 0 || partActive[part]) &&
            (parent < 0 || deformerActive[parent])
        if (!deformerActive[d]) return

        val first = if (isWarp) model.warpFirstKeyform[kindIndex] else model.rotationFirstKeyform[kindIndex]
        val opacity = interpolate(
            if (isWarp) model.warpOpacity else model.rotationOpacity, band, first,
        )
        deformerOpacity[d] = if (parent >= 0) opacity * deformerOpacity[parent] else opacity

        if (isWarp) {
            evaluateWarp(kindIndex, band, parent, first)
        } else {
            evaluateRotation(d, kindIndex, band, parent, first)
        }
    }

    private fun evaluateDeformer(d: Int, kindIndex: Int, isWarp: Boolean, band: Int, parent: Int, first: Int) {
        if (isWarp) {
            evaluateWarp(kindIndex, band, parent, first)
        } else {
            evaluateRotation(d, kindIndex, band, parent, first)
        }
    }

    private fun evaluateWarp(warp: Int, band: Int, parent: Int, first: Int) {
        val grid = warpGrid[warp]
        interpolatePositions(model.warpFirstPosition, band, first, grid)
        if (parent >= 0) mapThrough(parent, grid, grid, grid.size / 2)
    }

    private fun evaluateRotation(d: Int, rotation: Int, band: Int, parent: Int, first: Int) {
        val keyAngle = interpolate(model.rotationAngle, band, first) + model.rotationBaseAngle[rotation]
        val x = interpolate(model.rotationOriginX, band, first)
        val y = interpolate(model.rotationOriginY, band, first)
        val scale = interpolate(model.rotationScale, band, first)
        val corner = first + bandBase[band]
        rotationMirrorX[d] = model.rotationMirrorX[corner]
        rotationMirrorY[d] = model.rotationMirrorY[corner]

        var originX = x
        var originY = y
        var angle = keyAngle
        var worldScale = scale
        if (parent >= 0) {
            val rotationParent = model.deformerKind[parent] == ROTATION
            probe[0] = x
            probe[1] = y
            probe[2] = x
            probe[3] = y - if (rotationParent) PROBE_ROTATION else PROBE_WARP
            mapThrough(parent, probe, 0, probe, 4, 2)
            originX = probe[4]
            originY = probe[5]
            val parentAngle = Math.toDegrees(atan2(probe[7] - probe[5], probe[6] - probe[4]).toDouble())
                .toFloat() + 90f
            angle = keyAngle + parentAngle
            worldScale = scale * if (rotationParent) rotationWorldScale[parent] else 1f
        }

        val radians = Math.toRadians(angle.toDouble())
        rotationOriginX[d] = originX
        rotationOriginY[d] = originY
        rotationCos[d] = (cos(radians) * worldScale).toFloat()
        rotationSin[d] = (sin(radians) * worldScale).toFloat()
        rotationWorldScale[d] = worldScale
    }

    /**
     * Maps [count] points of [src] (starting at [srcOffset] pairs) through deformer [d] into [dst].
     *
     * `src` and `dst` may be the same array: every point is read before its slot is written.
     */
    private fun mapThrough(d: Int, src: FloatArray, srcOffset: Int, dst: FloatArray, dstOffset: Int, count: Int) {
        if (model.deformerKind[d] == ROTATION) {
            val c = rotationCos[d]
            val s = rotationSin[d]
            val ox = rotationOriginX[d]
            val oy = rotationOriginY[d]
            val mirrorX = rotationMirrorX[d]
            val mirrorY = rotationMirrorY[d]
            for (n in 0 until count) {
                val rawX = src[srcOffset + 2 * n]
                val rawY = src[srcOffset + 2 * n + 1]
                val x = if (mirrorX) -rawX else rawX
                val y = if (mirrorY) -rawY else rawY
                dst[dstOffset + 2 * n] = ox + (c * x - s * y)
                dst[dstOffset + 2 * n + 1] = oy + (s * x + c * y)
            }
            return
        }

        val warp = model.deformerKindIndex[d]
        val grid = warpGrid[warp]
        val rows = model.warpRows[warp]
        val columns = model.warpColumns[warp]
        val bilinear = model.warpBilinear[warp]
        for (n in 0 until count) {
            warpPoint(
                grid, rows, columns, bilinear,
                src[srcOffset + 2 * n], src[srcOffset + 2 * n + 1],
                dst, dstOffset + 2 * n,
            )
        }
    }

    private fun mapThrough(d: Int, src: FloatArray, dst: FloatArray, count: Int) =
        mapThrough(d, src, 0, dst, 0, count)

    // ------------------------------------------------------------ warp mapping

    private fun warpPoint(
        grid: FloatArray,
        rows: Int,
        columns: Int,
        bilinear: Boolean,
        u: Float,
        v: Float,
        out: FloatArray,
        o: Int,
    ) {
        if (u >= 0f && u < 1f && v >= 0f && v < 1f) {
            warpInside(grid, rows, columns, bilinear, u, v, out, o)
        } else {
            warpOutside(grid, rows, columns, u, v, out, o)
        }
    }

    private fun warpInside(
        grid: FloatArray,
        rows: Int,
        columns: Int,
        bilinear: Boolean,
        u: Float,
        v: Float,
        out: FloatArray,
        o: Int,
    ) {
        val x = u * columns
        val y = v * rows
        val c = min(floor(x).toInt(), columns - 1)
        val r = min(floor(y).toInt(), rows - 1)
        val fx = x - c
        val fy = y - r
        val stride = 2 * (columns + 1)
        val i00 = r * stride + 2 * c
        val i10 = i00 + 2
        val i01 = i00 + stride
        val i11 = i01 + 2
        val gx = 1f - fx
        val gy = 1f - fy
        if (bilinear) {
            for (k in 0..1) {
                out[o + k] = gy * (gx * grid[i00 + k]) + gy * (fx * grid[i10 + k]) +
                    fy * (gx * grid[i01 + k]) + fy * (fx * grid[i11 + k])
            }
        } else if (fx + fy <= 1f) {
            val w = gx - fy
            for (k in 0..1) out[o + k] = w * grid[i00 + k] + fx * grid[i10 + k] + fy * grid[i01 + k]
        } else {
            val e = fy - gx
            for (k in 0..1) out[o + k] = e * grid[i11 + k] + gx * grid[i01 + k] + gy * grid[i10 + k]
        }
    }

    private fun warpOutside(
        grid: FloatArray,
        rows: Int,
        columns: Int,
        u: Float,
        v: Float,
        out: FloatArray,
        o: Int,
    ) {
        if (u <= -2f || u >= 3f || v <= -2f || v >= 3f) {
            affineAt(grid, rows, columns, u, v, out, o)
            return
        }
        val axisU = bandAxis(u, columns)
        val axisV = bandAxis(v, rows)
        val corners = probe
        setCorner(grid, rows, columns, corners, 0, axisU.g0, axisV.g0, axisU.t0, axisV.t0)
        setCorner(grid, rows, columns, corners, 2, axisU.g1, axisV.g0, axisU.t1, axisV.t0)
        setCorner(grid, rows, columns, corners, 4, axisU.g0, axisV.g1, axisU.t0, axisV.t1)
        setCorner(grid, rows, columns, corners, 6, axisU.g1, axisV.g1, axisU.t1, axisV.t1)
        if (axisU.x + axisV.x <= 1f) {
            for (k in 0..1) {
                val q00 = corners[k]
                out[o + k] = q00 + axisU.x * (corners[2 + k] - q00) + axisV.x * (corners[4 + k] - q00)
            }
        } else {
            val gx = 1f - axisU.x
            val gy = 1f - axisV.x
            for (k in 0..1) {
                val q11 = corners[6 + k]
                out[o + k] = q11 + gx * (corners[4 + k] - q11) + gy * (corners[2 + k] - q11)
            }
        }
    }

    private fun affineAt(grid: FloatArray, rows: Int, columns: Int, u: Float, v: Float, out: FloatArray, o: Int) {
        val ib = 2 * columns
        val ic = 2 * (rows * (columns + 1))
        val id = 2 * (rows * (columns + 1) + columns)
        for (k in 0..1) {
            val a = grid[k]
            val b = grid[ib + k]
            val c = grid[ic + k]
            val d = grid[id + k]
            val d1 = d - a
            val d2 = b - c
            val bu = (d1 + d2) * 0.5f
            val bv = (d1 - d2) * 0.5f
            val m = (a + b + c + d) * 0.25f
            out[o + k] = ((m - d1 * 0.5f) + u * bu) + v * bv
        }
    }

    private class Axis(val t0: Float, val t1: Float, val g0: Int, val g1: Int, val x: Float)

    private fun bandAxis(t: Float, n: Int): Axis = when {
        t <= 0f -> Axis(-2f, 0f, -1, 0, (t + 2f) / 2f)
        t >= 1f -> Axis(1f, 3f, n, -1, (t - 1f) / 2f)
        else -> {
            val scaled = t * n
            val k = min(floor(scaled).toInt(), n - 1)
            Axis(k.toFloat() / n, (k + 1).toFloat() / n, k, k + 1, scaled - k)
        }
    }

    private fun setCorner(
        grid: FloatArray,
        rows: Int,
        columns: Int,
        corners: FloatArray,
        slot: Int,
        gc: Int,
        gr: Int,
        u: Float,
        v: Float,
    ) {
        if (gc >= 0 && gr >= 0) {
            val i = 2 * (gr * (columns + 1) + gc)
            corners[slot] = grid[i]
            corners[slot + 1] = grid[i + 1]
        } else {
            affineAt(grid, rows, columns, u, v, corners, slot)
        }
    }

    // ------------------------------------------------------------------ meshes

    private fun evaluateMeshes() {
        for (m in 0 until model.meshCount) {
            val band = model.meshBand[m]
            val first = model.meshFirstKeyform[m]
            val part = model.meshPart[m]
            val deformer = model.meshDeformer[m]
            val active = model.meshEnabled[m] &&
                !bandOutOfRange[band] &&
                (part < 0 || partActive[part]) &&
                (deformer < 0 || deformerActive[deformer])
            if (!active) {
                meshVisible[m] = false
                meshOpacity[m] = 0f
                meshDrawOrder[m] = interpolateDrawOrder(model.meshDrawOrder, band, first)
                continue
            }

            val vertices = local[m]
            interpolatePositions(model.meshFirstPosition, band, first, vertices)
            if (deformer >= 0) mapThrough(deformer, vertices, vertices, model.meshVertexCount[m])
            meshDrawOrder[m] = interpolateDrawOrder(model.meshDrawOrder, band, first)

            var opacity = interpolate(model.meshOpacity, band, first)
            if (deformer >= 0) opacity *= deformerOpacity[deformer]
            // A mesh's opacity is its own times every part above it, top-down, as Cubism combines them.
            val chain = meshPartChain[m]
            for (index in chain.indices.reversed()) {
                opacity *= partOpacities[chain[index]]
            }
            meshOpacity[m] = opacity
            // Cubism counts any non-zero opacity as visible: the artwork parks unused variants at 5e-5 rather than at
            // exactly zero, and the reference evaluation confirms those drawables are flagged visible. Thinning the
            // test out here would disagree with the reference and hide whatever the artist left a trace of.
            meshVisible[m] = opacity != 0f
        }
    }

    // ------------------------------------------------------------------- glue

    private fun applyGlue() {
        for (g in model.glueMeshA.indices) {
            val a = model.glueMeshA[g]
            val b = model.glueMeshB[g]
            if (a !in 0 until model.meshCount || b !in 0 until model.meshCount) continue
            if (!meshVisible[a] && !meshVisible[b]) continue
            val intensity = interpolate(model.glueIntensity, model.glueBand[g], model.glueFirstKeyform[g])
            if (intensity == 0f) continue
            val vertexA = model.glueVertexA[g]
            val vertexB = model.glueVertexB[g]
            val weightA = model.glueWeightA[g]
            val weightB = model.glueWeightB[g]
            val verticesA = local[a]
            val verticesB = local[b]
            for (p in vertexA.indices) {
                val ia = 2 * (vertexA[p].toInt() and 0xFFFF)
                val ib = 2 * (vertexB[p].toInt() and 0xFFFF)
                if (ia + 1 >= verticesA.size || ib + 1 >= verticesB.size) continue
                val ax = verticesA[ia]
                val ay = verticesA[ia + 1]
                val bx = verticesB[ib]
                val by = verticesB[ib + 1]
                verticesA[ia] = ax + ((bx - ax) * weightA[p]) * intensity
                verticesA[ia + 1] = ay + ((by - ay) * weightA[p]) * intensity
                verticesB[ib] = bx + ((ax - bx) * weightB[p]) * intensity
                verticesB[ib + 1] = by + ((ay - by) * weightB[p]) * intensity
            }
        }
    }

    // ----------------------------------------------------------------- output

    private fun convertOutput() {
        val flip = model.keepFileOrientation
        for (m in 0 until model.meshCount) {
            val source = local[m]
            val target = meshVertices[m]
            System.arraycopy(source, 0, target, 0, source.size)
            if (flip) {
                var i = 1
                while (i < target.size) {
                    target[i] = -target[i]
                    i += 2
                }
            }
        }
    }

    // Cubism's draw-order tree: groups nest, and the order inside a group is sorted by the evaluated key. The
    // recursion and the two passes (nested groups, then meshes no group reached) are what the format requires.
    @Suppress("CognitiveComplexMethod")
    private fun computeRenderOrder() {
        if (model.groupFirstObject.isEmpty()) {
            val order = (0 until model.meshCount).sortedBy { meshDrawOrder[it] }
            order.forEachIndexed { position, mesh ->
                renderOrder[mesh] = position
                renderSequence[position] = mesh
            }
            return
        }
        var position = 0
        fun emit(group: Int) {
            val first = model.groupFirstObject[group]
            val count = model.groupObjectCount[group]
            val entries = (0 until count).sortedWith(compareBy({ keyOf(group, first + it) }, { it }))
            for (entry in entries) {
                val at = first + entry
                if (model.groupObjectKind[at] == 0) {
                    val mesh = model.groupObjectIndex[at]
                    if (mesh in 0 until model.meshCount) {
                        renderOrder[mesh] = position
                        renderSequence[position] = mesh
                        position++
                    }
                } else {
                    val nested = model.groupObjectNested[at]
                    if (nested in model.groupFirstObject.indices) emit(nested)
                }
            }
        }
        emit(0)
        for (m in 0 until model.meshCount) {
            if (!reachedByGroup(m)) {
                renderOrder[m] = position
                renderSequence[position] = m
                position++
            }
        }
    }

    private fun reachedByGroup(mesh: Int): Boolean =
        model.groupObjectKind.indices.any {
            model.groupObjectKind[it] == 0 && model.groupObjectIndex[it] == mesh
        }

    private fun keyOf(group: Int, at: Int): Int {
        if (model.groupObjectKind[at] == 0) {
            val mesh = model.groupObjectIndex[at]
            if (mesh !in 0 until model.meshCount || !meshVisible[mesh]) return model.groupMinDrawOrder[group]
            return meshDrawOrder[mesh]
        }
        val part = model.groupObjectIndex[at]
        return if (part in model.partIds.indices && partActive[part]) {
            partDrawOrder[part]
        } else {
            model.groupMinDrawOrder[group]
        }
    }

    companion object {
        private const val WARP = 0
        private const val ROTATION = 1
        private const val KEY_EPSILON = 0.001f
        private const val DRAW_ORDER_TOLERANCE = 0.001f
        private const val PROBE_ROTATION = 10f
        private const val PROBE_WARP = 0.1f

    }
}
