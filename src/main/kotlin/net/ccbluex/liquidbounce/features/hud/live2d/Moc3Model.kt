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

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * A Cubism 3/4 model as stored in a `.moc3` file.
 *
 * The file is a header, a table of section offsets and a table of element counts; every array is a run of elements
 * starting at its slot's offset. Slots are read exactly as the format defines them - the meaning of slot 43 is the
 * vertex count of an art mesh, not anything that "looks about right" - because one wrong slot shifts every later
 * section and the model still parses, just into nonsense.
 *
 * Only what a mascot needs is kept: the canvas, the deformation graph, the meshes with their UVs and triangles, and
 * the draw-order groups. Motions, physics and expressions are editor-side files and are not part of a moc3.
 */
internal class Moc3Model private constructor(
    val version: Int,
    val pixelsPerUnit: Float,
    val originX: Float,
    val originY: Float,
    val canvasWidth: Float,
    val canvasHeight: Float,
    /** Bit 0 set means the file keeps y pointing down; otherwise the evaluator flips it. */
    val keepFileOrientation: Boolean,

    val parameterIds: Array<String>,
    val parameterMin: FloatArray,
    val parameterMax: FloatArray,
    val parameterDefault: FloatArray,
    val parameterRepeat: BooleanArray,
    val parameterDecimals: IntArray,

    /** Keys of every parameter binding, ascending. */
    val bindingKeys: Array<FloatArray>,
    val bindingOwner: IntArray,
    val bands: Array<Band>,

    val partIds: Array<String>,
    val partBand: IntArray,
    val partFirstKeyform: IntArray,
    val partKeyformCount: IntArray,
    val partInitiallyVisible: BooleanArray,
    val partEnabled: BooleanArray,
    val partParent: IntArray,

    val deformerIds: Array<String>,
    val deformerBand: IntArray,
    val deformerEnabled: BooleanArray,
    val deformerPart: IntArray,
    val deformerParent: IntArray,
    /** 0 = warp, 1 = rotation. */
    val deformerKind: IntArray,
    val deformerKindIndex: IntArray,

    val warpBand: IntArray,
    val warpFirstKeyform: IntArray,
    val warpKeyformCount: IntArray,
    val warpRows: IntArray,
    val warpColumns: IntArray,
    val warpPointCount: IntArray,
    val warpBilinear: BooleanArray,

    val rotationBand: IntArray,
    val rotationFirstKeyform: IntArray,
    val rotationKeyformCount: IntArray,
    val rotationBaseAngle: FloatArray,

    val meshIds: Array<String>,
    val meshBand: IntArray,
    val meshFirstKeyform: IntArray,
    val meshKeyformCount: IntArray,
    val meshEnabled: BooleanArray,
    val meshPart: IntArray,
    val meshDeformer: IntArray,
    val meshTexture: IntArray,
    val meshInvertedMask: BooleanArray,
    val meshVertexCount: IntArray,
    val meshFirstUv: IntArray,
    val meshTriangleCount: IntArray,
    val meshMasks: Array<IntArray>,

    val partDrawOrder: FloatArray,
    val warpOpacity: FloatArray,
    val warpFirstPosition: IntArray,
    val rotationOpacity: FloatArray,
    val rotationAngle: FloatArray,
    val rotationOriginX: FloatArray,
    val rotationOriginY: FloatArray,
    val rotationScale: FloatArray,
    val rotationMirrorX: BooleanArray,
    val rotationMirrorY: BooleanArray,
    val meshOpacity: FloatArray,
    val meshDrawOrder: FloatArray,
    val meshFirstPosition: IntArray,

    val glueFirstKeyform: IntArray,
    val glueBand: IntArray,
    val glueIntensity: FloatArray,
    val glueMeshA: IntArray,
    val glueMeshB: IntArray,
    val glueVertexA: Array<ShortArray>,
    val glueWeightA: Array<FloatArray>,
    val glueVertexB: Array<ShortArray>,
    val glueWeightB: Array<FloatArray>,

    val groupFirstObject: IntArray,
    val groupObjectCount: IntArray,
    val groupMinDrawOrder: IntArray,
    val groupObjectKind: IntArray,
    val groupObjectIndex: IntArray,
    val groupObjectNested: IntArray,

    /** Keyform positions, two floats per point. */
    val positions: FloatArray,
    /** UV pairs per mesh vertex, already sliced per mesh, v top-down. */
    val meshUvs: Array<FloatArray>,
    /** Triangle indices per mesh. */
    val meshTriangles: Array<ShortArray>,
) {

    /** A parameter binding band: which bindings multiply, and how their keyform corners are laid out. */
    class Band(val bindings: IntArray, val strides: IntArray, val keyformCount: Int)

    val parameterCount: Int get() = parameterIds.size
    val meshCount: Int get() = meshIds.size

    fun parameterIndex(id: String): Int = parameterIds.indexOf(id)

    class Moc3FormatException(message: String) : Exception(message)

    companion object {

        private const val HEADER_SIZE = 0x40

        // Slot numbers, as the format defines them.
        private const val SLOT_COUNT_TABLE = 0
        private const val SLOT_CANVAS = 1
        private const val SLOT_PART_ID = 3
        private const val SLOT_PART_BAND = 4
        private const val SLOT_PART_FIRST_KEYFORM = 5
        private const val SLOT_PART_KEYFORM_COUNT = 6
        private const val SLOT_PART_VISIBLE = 7
        private const val SLOT_PART_ENABLED = 8
        private const val SLOT_PART_PARENT = 9
        private const val SLOT_DEFORMER_ID = 11
        private const val SLOT_DEFORMER_BAND = 12
        private const val SLOT_DEFORMER_ENABLED = 14
        private const val SLOT_DEFORMER_PART = 15
        private const val SLOT_DEFORMER_PARENT = 16
        private const val SLOT_DEFORMER_KIND = 17
        private const val SLOT_DEFORMER_KIND_INDEX = 18
        private const val SLOT_WARP_BAND = 19
        private const val SLOT_WARP_FIRST_KEYFORM = 20
        private const val SLOT_WARP_KEYFORM_COUNT = 21
        private const val SLOT_WARP_POINT_COUNT = 22
        private const val SLOT_WARP_ROWS = 23
        private const val SLOT_WARP_COLUMNS = 24
        private const val SLOT_WARP_BILINEAR = 101
        private const val SLOT_ROTATION_BAND = 25
        private const val SLOT_ROTATION_FIRST_KEYFORM = 26
        private const val SLOT_ROTATION_KEYFORM_COUNT = 27
        private const val SLOT_ROTATION_BASE_ANGLE = 28
        private const val SLOT_MESH_ID = 33
        private const val SLOT_MESH_BAND = 34
        private const val SLOT_MESH_FIRST_KEYFORM = 35
        private const val SLOT_MESH_KEYFORM_COUNT = 36
        private const val SLOT_MESH_ENABLED = 38
        private const val SLOT_MESH_PART = 39
        private const val SLOT_MESH_DEFORMER = 40
        private const val SLOT_MESH_TEXTURE = 41
        private const val SLOT_MESH_INVERTED_MASK = 42
        private const val INVERTED_MASK_FLAG = 0x8
        private const val SLOT_MESH_VERTEX_COUNT = 43
        private const val SLOT_MESH_FIRST_UV = 44
        private const val SLOT_MESH_FIRST_TRIANGLE = 45
        private const val SLOT_MESH_TRIANGLE_COUNT = 46
        private const val SLOT_MESH_FIRST_MASK = 47
        private const val SLOT_MESH_MASK_COUNT = 48
        private const val SLOT_PARAMETER_ID = 50
        private const val SLOT_PARAMETER_MAX = 51
        private const val SLOT_PARAMETER_MIN = 52
        private const val SLOT_PARAMETER_DEFAULT = 53
        private const val SLOT_PARAMETER_REPEAT = 54
        private const val SLOT_PARAMETER_DECIMALS = 55
        private const val SLOT_PARAMETER_FIRST_BINDING = 56
        private const val SLOT_PARAMETER_BINDING_COUNT = 57
        private const val SLOT_PART_KEYFORM_DRAW_ORDER = 58
        private const val SLOT_WARP_KEYFORM_OPACITY = 59
        private const val SLOT_WARP_KEYFORM_FIRST_POSITION = 60
        private const val SLOT_ROTATION_KEYFORM_OPACITY = 61
        private const val SLOT_ROTATION_KEYFORM_ANGLE = 62
        private const val SLOT_ROTATION_KEYFORM_ORIGIN_X = 63
        private const val SLOT_ROTATION_KEYFORM_ORIGIN_Y = 64
        private const val SLOT_ROTATION_KEYFORM_SCALE = 65
        private const val SLOT_ROTATION_KEYFORM_MIRROR_X = 66
        private const val SLOT_ROTATION_KEYFORM_MIRROR_Y = 67
        private const val SLOT_MESH_KEYFORM_OPACITY = 68
        private const val SLOT_MESH_KEYFORM_DRAW_ORDER = 69
        private const val SLOT_MESH_KEYFORM_FIRST_POSITION = 70
        private const val SLOT_POSITIONS = 71
        private const val SLOT_BINDING_INDEX = 72
        private const val SLOT_BAND_FIRST_ENTRY = 73
        private const val SLOT_BAND_ENTRY_COUNT = 74
        private const val SLOT_BINDING_FIRST_KEY = 75
        private const val SLOT_BINDING_KEY_COUNT = 76
        private const val SLOT_KEYS = 77
        private const val SLOT_UVS = 78
        private const val SLOT_TRIANGLES = 79
        private const val SLOT_MASK_ENTRIES = 80
        private const val SLOT_GROUP_FIRST_OBJECT = 81
        private const val SLOT_GROUP_OBJECT_COUNT = 82
        private const val SLOT_GROUP_MIN_DRAW_ORDER = 85
        private const val SLOT_GROUP_OBJECT_KIND = 86
        private const val SLOT_GROUP_OBJECT_INDEX = 87
        private const val SLOT_GROUP_OBJECT_NESTED = 88
        private const val SLOT_GLUE_BAND = 91
        private const val SLOT_GLUE_FIRST_KEYFORM = 92
        private const val SLOT_GLUE_KEYFORM_COUNT = 93
        private const val SLOT_GLUE_MESH_A = 94
        private const val SLOT_GLUE_MESH_B = 95
        private const val SLOT_GLUE_FIRST_INFO = 96
        private const val SLOT_GLUE_INFO_COUNT = 97
        private const val SLOT_GLUE_INFO_WEIGHT = 98
        private const val SLOT_GLUE_INFO_VERTEX = 99
        private const val SLOT_GLUE_KEYFORM_INTENSITY = 100

        // Count-table indices.
        private const val COUNT_PARTS = 0
        private const val COUNT_DEFORMERS = 1
        private const val COUNT_WARPS = 2
        private const val COUNT_ROTATIONS = 3
        private const val COUNT_MESHES = 4
        private const val COUNT_PARAMETERS = 5
        private const val COUNT_PART_KEYFORMS = 6
        private const val COUNT_WARP_KEYFORMS = 7
        private const val COUNT_ROTATION_KEYFORMS = 8
        private const val COUNT_MESH_KEYFORMS = 9
        private const val COUNT_POSITIONS = 10
        private const val COUNT_BINDING_ENTRIES = 11
        private const val COUNT_BANDS = 12
        private const val COUNT_BINDINGS = 13
        private const val COUNT_KEYS = 14
        private const val COUNT_UVS = 15
        private const val COUNT_TRIANGLES = 16
        private const val COUNT_MASKS = 17
        private const val COUNT_GROUPS = 18
        private const val COUNT_GROUP_OBJECTS = 19
        private const val COUNT_GLUES = 20
        private const val COUNT_GLUE_INFOS = 21
        private const val COUNT_GLUE_KEYFORMS = 22

        private const val SLOT_TABLE_LENGTH = 480
        private const val COUNT_TABLE_LENGTH = 32

        /**
         * Reads a `.moc3` file.
         *
         * Anything the runtime would index out of bounds is rejected here instead, with the section named: a model
         * that passed this call can be evaluated without further range checks, which is what keeps the per-frame path
         * free of them.
         */
        @JvmStatic
        // The MOC3 binary reader: a section table, then one block per table, each with its own bounds checks. The
        // length and the throws are the format's own validation, and are what turns a corrupt file into a clear error.
        @Suppress("CognitiveComplexMethod", "LongMethod", "ThrowsCount")
        fun parse(bytes: ByteArray): Moc3Model {
            val r = Reader(bytes)
            require(bytes.size >= HEADER_SIZE) { "moc3 is ${bytes.size} bytes, shorter than its header" }
            val magic = String(bytes, 0, 4, StandardCharsets.US_ASCII)
            if (magic != "MOC3") throw Moc3FormatException("bad magic '$magic'")
            val version = bytes[4].toInt() and 0xFF
            if (version !in 1..6) throw Moc3FormatException("unsupported moc3 version $version")
            val bigEndian = bytes[5].toInt() != 0
            if (bigEndian) throw Moc3FormatException("big-endian moc3 files are not supported")

            val slots = IntArray(SLOT_TABLE_LENGTH) { r.i32(HEADER_SIZE + 4 * it) }
            val counts = IntArray(COUNT_TABLE_LENGTH) { r.i32(slots[SLOT_COUNT_TABLE] + 4 * it) }

            fun count(index: Int): Int = counts[index].also {
                if (it < 0) throw Moc3FormatException("negative count $it at $index")
            }

            val canvas = slots[SLOT_CANVAS]
            val ppu = r.f32(canvas)
            val originX = r.f32(canvas + 4)
            val originY = r.f32(canvas + 8)
            val canvasWidth = r.f32(canvas + 12)
            val canvasHeight = r.f32(canvas + 16)
            val canvasFlags = bytes[canvas + 20].toInt() and 0xFF

            fun names(slot: Int, n: Int): Array<String> = Array(n) { index ->
                val at = slots[slot] + 64 * index
                val raw = r.slice(at, 64)
                val end = raw.indexOf(0.toByte()).let { if (it < 0) 64 else it }
                String(raw, 0, end, StandardCharsets.UTF_8)
            }

            // ---- parameters and their bindings ----
            val parameterCount = count(COUNT_PARAMETERS)
            val parameterIds = names(SLOT_PARAMETER_ID, parameterCount)
            val parameterMax = r.f32Array(slots[SLOT_PARAMETER_MAX], parameterCount)
            val parameterMin = r.f32Array(slots[SLOT_PARAMETER_MIN], parameterCount)
            val parameterDefault = r.f32Array(slots[SLOT_PARAMETER_DEFAULT], parameterCount)
            val parameterRepeat = r.i32Array(slots[SLOT_PARAMETER_REPEAT], parameterCount)
                .let { values -> BooleanArray(parameterCount) { values[it] != 0 } }
            val parameterDecimals = r.i32Array(slots[SLOT_PARAMETER_DECIMALS], parameterCount)
            val parameterFirstBinding = r.i32Array(slots[SLOT_PARAMETER_FIRST_BINDING], parameterCount)
            val parameterBindingCount = r.i32Array(slots[SLOT_PARAMETER_BINDING_COUNT], parameterCount)

            val bindingCount = count(COUNT_BINDINGS)
            val keyValues = r.f32Array(slots[SLOT_KEYS], count(COUNT_KEYS))
            val bindingFirstKey = r.i32Array(slots[SLOT_BINDING_FIRST_KEY], bindingCount)
            val bindingKeyCount = r.i32Array(slots[SLOT_BINDING_KEY_COUNT], bindingCount)
            val bindingKeys = Array(bindingCount) { b ->
                val first = bindingFirstKey[b]
                val n = bindingKeyCount[b]
                if (n < 1 || first < 0 || first + n > keyValues.size) {
                    throw Moc3FormatException("binding $b has an unusable key range ($first, $n)")
                }
                keyValues.copyOfRange(first, first + n)
            }
            val bindingOwner = IntArray(bindingCount) { -1 }
            for (p in 0 until parameterCount) {
                val first = parameterFirstBinding[p]
                val n = parameterBindingCount[p]
                if (n == 0) continue
                if (first < 0 || first + n > bindingCount) {
                    throw Moc3FormatException("parameter $p owns bindings outside the table")
                }
                for (b in first until first + n) bindingOwner[b] = p
            }

            // ---- bands ----
            val bandCount = count(COUNT_BANDS)
            val bandFirstEntry = r.i32Array(slots[SLOT_BAND_FIRST_ENTRY], bandCount)
            val bandEntryCount = r.i32Array(slots[SLOT_BAND_ENTRY_COUNT], bandCount)
            val bindingIndex = r.i32Array(slots[SLOT_BINDING_INDEX], count(COUNT_BINDING_ENTRIES))
            val bands = Array(bandCount) { b ->
                val first = bandFirstEntry[b]
                val n = bandEntryCount[b]
                if (first < 0 || first + n > bindingIndex.size) {
                    throw Moc3FormatException("band $b lists bindings outside the table")
                }
                val list = IntArray(n) { bindingIndex[first + it] }
                val strides = IntArray(n)
                var size = 1
                for (j in 0 until n) {
                    if (list[j] !in 0 until bindingCount) {
                        throw Moc3FormatException("band $b names binding ${list[j]}")
                    }
                    strides[j] = size
                    size *= bindingKeys[list[j]].size
                }
                Band(list, strides, size)
            }

            // ---- parts ----
            val partCount = count(COUNT_PARTS)
            val partIds = names(SLOT_PART_ID, partCount)
            val partBand = r.i32Array(slots[SLOT_PART_BAND], partCount)
            val partFirstKeyform = r.i32Array(slots[SLOT_PART_FIRST_KEYFORM], partCount)
            val partKeyformCount = r.i32Array(slots[SLOT_PART_KEYFORM_COUNT], partCount)
            val partInitiallyVisible = r.i32Array(slots[SLOT_PART_VISIBLE], partCount)
                .let { v -> BooleanArray(partCount) { v[it] != 0 } }
            val partEnabled = r.i32Array(slots[SLOT_PART_ENABLED], partCount)
                .let { v -> BooleanArray(partCount) { v[it] != 0 } }
            val partParent = r.i32Array(slots[SLOT_PART_PARENT], partCount)

            // ---- deformers ----
            val deformerCount = count(COUNT_DEFORMERS)
            val deformerIds = names(SLOT_DEFORMER_ID, deformerCount)
            val deformerBand = r.i32Array(slots[SLOT_DEFORMER_BAND], deformerCount)
            val deformerEnabled = r.i32Array(slots[SLOT_DEFORMER_ENABLED], deformerCount)
                .let { v -> BooleanArray(deformerCount) { v[it] != 0 } }
            val deformerPart = r.i32Array(slots[SLOT_DEFORMER_PART], deformerCount)
            val deformerParent = r.i32Array(slots[SLOT_DEFORMER_PARENT], deformerCount)
            val deformerKind = r.i32Array(slots[SLOT_DEFORMER_KIND], deformerCount)
            val deformerKindIndex = r.i32Array(slots[SLOT_DEFORMER_KIND_INDEX], deformerCount)

            // ---- warps ----
            val warpCount = count(COUNT_WARPS)
            val warpBand = r.i32Array(slots[SLOT_WARP_BAND], warpCount)
            val warpFirstKeyform = r.i32Array(slots[SLOT_WARP_FIRST_KEYFORM], warpCount)
            val warpKeyformCount = r.i32Array(slots[SLOT_WARP_KEYFORM_COUNT], warpCount)
            val warpPointCount = r.i32Array(slots[SLOT_WARP_POINT_COUNT], warpCount)
            val warpRows = r.i32Array(slots[SLOT_WARP_ROWS], warpCount)
            val warpColumns = r.i32Array(slots[SLOT_WARP_COLUMNS], warpCount)
            val warpBilinear = if (version >= 2) {
                r.i32Array(slots[SLOT_WARP_BILINEAR], warpCount).let { v -> BooleanArray(warpCount) { v[it] != 0 } }
            } else {
                BooleanArray(warpCount)
            }
            for (w in 0 until warpCount) {
                val rows = warpRows[w]
                val columns = warpColumns[w]
                if (rows < 1 || columns < 1 || warpPointCount[w] != (rows + 1) * (columns + 1)) {
                    throw Moc3FormatException("warp $w has an inconsistent grid")
                }
            }

            // ---- rotations ----
            val rotationCount = count(COUNT_ROTATIONS)
            val rotationBand = r.i32Array(slots[SLOT_ROTATION_BAND], rotationCount)
            val rotationFirstKeyform = r.i32Array(slots[SLOT_ROTATION_FIRST_KEYFORM], rotationCount)
            val rotationKeyformCount = r.i32Array(slots[SLOT_ROTATION_KEYFORM_COUNT], rotationCount)
            val rotationBaseAngle = r.f32Array(slots[SLOT_ROTATION_BASE_ANGLE], rotationCount)

            // ---- art meshes ----
            val meshCount = count(COUNT_MESHES)
            val meshIds = names(SLOT_MESH_ID, meshCount)
            val meshBand = r.i32Array(slots[SLOT_MESH_BAND], meshCount)
            val meshFirstKeyform = r.i32Array(slots[SLOT_MESH_FIRST_KEYFORM], meshCount)
            val meshKeyformCount = r.i32Array(slots[SLOT_MESH_KEYFORM_COUNT], meshCount)
            val meshEnabled = r.i32Array(slots[SLOT_MESH_ENABLED], meshCount)
                .let { v -> BooleanArray(meshCount) { v[it] != 0 } }
            val meshPart = r.i32Array(slots[SLOT_MESH_PART], meshCount)
            val meshDeformer = r.i32Array(slots[SLOT_MESH_DEFORMER], meshCount)
            val meshTexture = r.i32Array(slots[SLOT_MESH_TEXTURE], meshCount)
            val meshInvertedMask = BooleanArray(meshCount) {
                bytes[slots[SLOT_MESH_INVERTED_MASK] + it].toInt() and INVERTED_MASK_FLAG != 0
            }
            val meshVertexCount = r.i32Array(slots[SLOT_MESH_VERTEX_COUNT], meshCount)
            val meshFirstUv = r.i32Array(slots[SLOT_MESH_FIRST_UV], meshCount)
            val meshFirstTriangle = r.i32Array(slots[SLOT_MESH_FIRST_TRIANGLE], meshCount)
            val meshTriangleCount = r.i32Array(slots[SLOT_MESH_TRIANGLE_COUNT], meshCount)
            val meshFirstMask = r.i32Array(slots[SLOT_MESH_FIRST_MASK], meshCount)
            val meshMaskCount = r.i32Array(slots[SLOT_MESH_MASK_COUNT], meshCount)

            val positionCount = count(COUNT_POSITIONS)
            val positions = r.f32Array(slots[SLOT_POSITIONS], positionCount)
            val uvFloats = r.f32Array(slots[SLOT_UVS], count(COUNT_UVS))
            val triangleIndices = r.u16Array(slots[SLOT_TRIANGLES], count(COUNT_TRIANGLES))
            val maskEntries = r.i32Array(slots[SLOT_MASK_ENTRIES], count(COUNT_MASKS))

            // ---- keyforms ----
            val partKeyformTotal = count(COUNT_PART_KEYFORMS)
            val warpKeyformTotal = count(COUNT_WARP_KEYFORMS)
            val rotationKeyformTotal = count(COUNT_ROTATION_KEYFORMS)
            val meshKeyformTotal = count(COUNT_MESH_KEYFORMS)

            val partDrawOrder = r.f32Array(slots[SLOT_PART_KEYFORM_DRAW_ORDER], partKeyformTotal)
            val warpOpacity = r.f32Array(slots[SLOT_WARP_KEYFORM_OPACITY], warpKeyformTotal)
            val warpFirstPosition = r.i32Array(slots[SLOT_WARP_KEYFORM_FIRST_POSITION], warpKeyformTotal)
            val rotationOpacity = r.f32Array(slots[SLOT_ROTATION_KEYFORM_OPACITY], rotationKeyformTotal)
            val rotationAngle = r.f32Array(slots[SLOT_ROTATION_KEYFORM_ANGLE], rotationKeyformTotal)
            val rotationOriginX = r.f32Array(slots[SLOT_ROTATION_KEYFORM_ORIGIN_X], rotationKeyformTotal)
            val rotationOriginY = r.f32Array(slots[SLOT_ROTATION_KEYFORM_ORIGIN_Y], rotationKeyformTotal)
            val rotationScale = r.f32Array(slots[SLOT_ROTATION_KEYFORM_SCALE], rotationKeyformTotal)
            val rotationMirrorX = r.i32Array(slots[SLOT_ROTATION_KEYFORM_MIRROR_X], rotationKeyformTotal)
                .let { v -> BooleanArray(rotationKeyformTotal) { v[it] != 0 } }
            val rotationMirrorY = r.i32Array(slots[SLOT_ROTATION_KEYFORM_MIRROR_Y], rotationKeyformTotal)
                .let { v -> BooleanArray(rotationKeyformTotal) { v[it] != 0 } }
            val meshOpacity = r.f32Array(slots[SLOT_MESH_KEYFORM_OPACITY], meshKeyformTotal)
            val meshDrawOrder = r.f32Array(slots[SLOT_MESH_KEYFORM_DRAW_ORDER], meshKeyformTotal)
            val meshFirstPosition = r.i32Array(slots[SLOT_MESH_KEYFORM_FIRST_POSITION], meshKeyformTotal)

            // One guard per way a keyform table can be inconsistent; each throw names what failed.
            // One guard per way a keyform table can be inconsistent; each throw names what failed.
            @Suppress("ThrowsCount")
            fun checkKeyforms(first: Int, n: Int, total: Int, band: Int, what: String) {
                if (band !in 0 until bandCount) throw Moc3FormatException("$what names band $band")
                if (first < 0 || first + n > total) throw Moc3FormatException("$what has keyforms outside its table")
                if (n != bands[band].keyformCount) {
                    throw Moc3FormatException("$what has $n keyforms but its band needs ${bands[band].keyformCount}")
                }
            }

            for (p in 0 until partCount) {
                checkKeyforms(partFirstKeyform[p], partKeyformCount[p], partKeyformTotal, partBand[p], "part $p")
            }
            for (w in 0 until warpCount) {
                checkKeyforms(warpFirstKeyform[w], warpKeyformCount[w], warpKeyformTotal, warpBand[w], "warp $w")
                for (k in warpFirstKeyform[w] until warpFirstKeyform[w] + warpKeyformCount[w]) {
                    if (warpFirstPosition[k] < 0 || warpFirstPosition[k] + 2 * warpPointCount[w] > positionCount) {
                        throw Moc3FormatException("warp $w keyform $k reads positions outside the pool")
                    }
                }
            }
            for (rotation in 0 until rotationCount) {
                checkKeyforms(
                    rotationFirstKeyform[rotation], rotationKeyformCount[rotation], rotationKeyformTotal,
                    rotationBand[rotation], "rotation $rotation",
                )
            }
            val meshUvs = Array(meshCount) { null as FloatArray? }
            val meshTriangles = Array(meshCount) { null as ShortArray? }
            val meshMasks = Array(meshCount) { IntArray(0) }
            for (m in 0 until meshCount) {
                checkKeyforms(meshFirstKeyform[m], meshKeyformCount[m], meshKeyformTotal, meshBand[m], "mesh $m")
                if (meshVertexCount[m] < 0) throw Moc3FormatException("mesh $m has a negative vertex count")
                for (k in meshFirstKeyform[m] until meshFirstKeyform[m] + meshKeyformCount[m]) {
                    val at = meshFirstPosition[k]
                    if (at < 0 || at + 2 * meshVertexCount[m] > positionCount) {
                        throw Moc3FormatException("mesh $m keyform $k reads positions outside the pool")
                    }
                }
                val uvFirst = meshFirstUv[m]
                val uvs = uvFloats.copyOfRange(uvFirst, uvFirst + 2 * meshVertexCount[m])
                meshUvs[m] = uvs
                val triFirst = meshFirstTriangle[m]
                val triCount = meshTriangleCount[m]
                if (triCount % 3 != 0) throw Moc3FormatException("mesh $m has $triCount triangle indices")
                val triangle = ShortArray(triCount) { triangleIndices[triFirst + it] }
                for (index in triangle) {
                    if ((index.toInt() and 0xFFFF) >= meshVertexCount[m]) {
                        throw Moc3FormatException("mesh $m indexes a vertex it does not have")
                    }
                }
                meshTriangles[m] = triangle
                val maskFirst = meshFirstMask[m]
                val masks = IntArray(meshMaskCount[m]) { maskEntries[maskFirst + it] }.filter { it >= 0 }
                masks.forEach {
                    if (it >= meshCount) throw Moc3FormatException("mesh $m is masked by mesh $it")
                }
                meshMasks[m] = masks.toIntArray()
            }

            // ---- glue ----
            val glueCount = count(COUNT_GLUES)
            val glueBand = r.i32Array(slots[SLOT_GLUE_BAND], glueCount)
            val glueFirstKeyform = r.i32Array(slots[SLOT_GLUE_FIRST_KEYFORM], glueCount)
            val glueKeyformCount = r.i32Array(slots[SLOT_GLUE_KEYFORM_COUNT], glueCount)
            val glueMeshA = r.i32Array(slots[SLOT_GLUE_MESH_A], glueCount)
            val glueMeshB = r.i32Array(slots[SLOT_GLUE_MESH_B], glueCount)
            val glueFirstInfo = r.i32Array(slots[SLOT_GLUE_FIRST_INFO], glueCount)
            val glueInfoCount = r.i32Array(slots[SLOT_GLUE_INFO_COUNT], glueCount)
            val glueInfoWeight = r.f32Array(slots[SLOT_GLUE_INFO_WEIGHT], count(COUNT_GLUE_INFOS))
            val glueInfoVertex = r.u16Array(slots[SLOT_GLUE_INFO_VERTEX], count(COUNT_GLUE_INFOS))
            val glueIntensity = r.f32Array(slots[SLOT_GLUE_KEYFORM_INTENSITY], count(COUNT_GLUE_KEYFORMS))
            val glueVertexA = Array(glueCount) { null as ShortArray? }
            val glueWeightA = Array(glueCount) { null as FloatArray? }
            val glueVertexB = Array(glueCount) { null as ShortArray? }
            val glueWeightB = Array(glueCount) { null as FloatArray? }
            for (g in 0 until glueCount) {
                if (glueFirstKeyform[g] < 0 || glueFirstKeyform[g] + glueKeyformCount[g] > glueIntensity.size) {
                    throw Moc3FormatException("glue $g has keyforms outside its table")
                }
                val pairs = glueInfoCount[g] / 2
                if (glueInfoCount[g] % 2 != 0) throw Moc3FormatException("glue $g has an odd info count")
                val first = glueFirstInfo[g]
                glueVertexA[g] = ShortArray(pairs) { glueInfoVertex[first + 2 * it] }
                glueWeightA[g] = FloatArray(pairs) { glueInfoWeight[first + 2 * it] }
                glueVertexB[g] = ShortArray(pairs) { glueInfoVertex[first + 2 * it + 1] }
                glueWeightB[g] = FloatArray(pairs) { glueInfoWeight[first + 2 * it + 1] }
            }

            // ---- draw-order groups ----
            val groupCount = count(COUNT_GROUPS)
            val groupFirstObject = r.i32Array(slots[SLOT_GROUP_FIRST_OBJECT], groupCount)
            val groupObjectCount = r.i32Array(slots[SLOT_GROUP_OBJECT_COUNT], groupCount)
            val groupMinDrawOrder = r.i32Array(slots[SLOT_GROUP_MIN_DRAW_ORDER], groupCount)
            val groupObjectTotal = count(COUNT_GROUP_OBJECTS)
            val groupObjectKind = r.i32Array(slots[SLOT_GROUP_OBJECT_KIND], groupObjectTotal)
            val groupObjectIndex = r.i32Array(slots[SLOT_GROUP_OBJECT_INDEX], groupObjectTotal)
            val groupObjectNested = r.i32Array(slots[SLOT_GROUP_OBJECT_NESTED], groupObjectTotal)

            return Moc3Model(
                version, ppu, originX, originY, canvasWidth, canvasHeight, canvasFlags and 1 == 0,
                parameterIds, parameterMin, parameterMax, parameterDefault, parameterRepeat, parameterDecimals,
                bindingKeys, bindingOwner, bands,
                partIds, partBand, partFirstKeyform, partKeyformCount, partInitiallyVisible, partEnabled, partParent,
                deformerIds, deformerBand, deformerEnabled, deformerPart, deformerParent, deformerKind,
                deformerKindIndex,
                warpBand, warpFirstKeyform, warpKeyformCount, warpRows, warpColumns, warpPointCount, warpBilinear,
                rotationBand, rotationFirstKeyform, rotationKeyformCount, rotationBaseAngle,
                meshIds, meshBand, meshFirstKeyform, meshKeyformCount, meshEnabled, meshPart, meshDeformer,
                meshTexture, meshInvertedMask, meshVertexCount, meshFirstUv, meshTriangleCount, meshMasks,
                partDrawOrder, warpOpacity, warpFirstPosition,
                rotationOpacity, rotationAngle, rotationOriginX, rotationOriginY, rotationScale,
                rotationMirrorX, rotationMirrorY,
                meshOpacity, meshDrawOrder, meshFirstPosition,
                glueFirstKeyform, glueBand, glueIntensity, glueMeshA, glueMeshB,
                glueVertexA.map { it!! }.toTypedArray(), glueWeightA.map { it!! }.toTypedArray(),
                glueVertexB.map { it!! }.toTypedArray(), glueWeightB.map { it!! }.toTypedArray(),
                groupFirstObject, groupObjectCount, groupMinDrawOrder,
                groupObjectKind, groupObjectIndex, groupObjectNested,
                positions, meshUvs.map { it!! }.toTypedArray(), meshTriangles.map { it!! }.toTypedArray(),
            )
        }

        /** Little-endian reads with bounds described by the file itself. */
        private class Reader(private val bytes: ByteArray) {

            private val buffer: ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            fun slice(offset: Int, length: Int): ByteArray {
                if (offset < 0 || offset + length > bytes.size) {
                    throw Moc3FormatException("section at $offset of $length bytes is past the end of the file")
                }
                return bytes.copyOfRange(offset, offset + length)
            }

            fun i32(offset: Int): Int {
                if (offset < 0 || offset + 4 > bytes.size) {
                    throw Moc3FormatException("i32 at $offset is past the end of the file")
                }
                return buffer.getInt(offset)
            }

            fun f32(offset: Int): Float {
                if (offset < 0 || offset + 4 > bytes.size) {
                    throw Moc3FormatException("f32 at $offset is past the end of the file")
                }
                return buffer.getFloat(offset)
            }

            fun i32Array(offset: Int, count: Int): IntArray {
                if (count == 0) return IntArray(0)
                if (offset < 0 || offset + 4L * count > bytes.size) {
                    throw Moc3FormatException("i32 section at $offset of $count entries is past the end of the file")
                }
                return IntArray(count) { buffer.getInt(offset + 4 * it) }
            }

            fun f32Array(offset: Int, count: Int): FloatArray {
                if (count == 0) return FloatArray(0)
                if (offset < 0 || offset + 4L * count > bytes.size) {
                    throw Moc3FormatException("f32 section at $offset of $count entries is past the end of the file")
                }
                return FloatArray(count) { buffer.getFloat(offset + 4 * it) }
            }

            fun u16Array(offset: Int, count: Int): ShortArray {
                if (count == 0) return ShortArray(0)
                if (offset < 0 || offset + 2L * count > bytes.size) {
                    throw Moc3FormatException("u16 section at $offset of $count entries is past the end of the file")
                }
                return ShortArray(count) { buffer.getShort(offset + 2 * it) }
            }
        }
    }
}
