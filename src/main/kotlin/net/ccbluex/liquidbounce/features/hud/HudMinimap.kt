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
package net.ccbluex.liquidbounce.features.hud

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.AddressMode
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.drawTriangle
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.gui.element.TexQuadGuiElementRenderState
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.world.MinimapMath
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.phys.Vec2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.floor

/**
 * The minimap: the ground around the player, sampled into a texture and drawn as one quad.
 *
 * The sampling is deliberately coarse in time rather than in space. Every pixel asks the level for a column, which is a
 * heightmap lookup plus a block state read, so at 128 pixels across that is sixteen thousand lookups; doing it every
 * frame would cost more than the terrain it draws. The texture is therefore rebuilt only when the player has moved far
 * enough for the picture to change, and the quad is drawn from the last one in between.
 */
// Composing, sampling, recording, uploading and the paper furniture are one map; they share the texture, the record of
// seen ground and the sample clock. Extracting any of them would mean an object that owns nothing.
@Suppress("TooManyFunctions")
internal object HudMinimap {

    /** Resolution of the sampled texture. Doubling it quarters the ground each pixel covers. */
    const val SIZE = 128

    /**
     * The furniture drawn over the map.
     *
     * All of it is optional because each one answers a different question: the scale bar says how far away something
     * is, the compass says which way is which, the grid turns the picture into coordinates, and the arrow says where
     * the player is facing. On the small map they crowd the pixels, so the expanded window is where they belong.
     */
    data class Overlays(
        val scale: Boolean = false,
        val compass: Boolean = false,
        val grid: Boolean = false,
        val arrow: Boolean = true,
    )

    /** The selected world column, and the colour its outline should use; both set by PearlTeleport. */
    var selection: BlockPos? = null
    var selectionColour: Color4b = Color4b.WHITE

    private var setup: TextureSetup? = null
    private var texture: GpuTexture? = null
    private var image: NativeImage? = null

    /**
     * What the player has actually seen, in world blocks.
     *
     * The map is sampled at whatever zoom it is shown at, so a zoomed-out view cannot ask "have I been here" of a
     * chunk: a chunk being *loaded* means nothing - the game loads the ring around the player whether or not they ever
     * looked at it. Keeping the seen blocks in their own map is what lets a zoomed-out map show the country the player
     * has walked through instead of erasing everything outside the current view to paper.
     */
    private val explored = LinkedHashMap<Long, IntArray>()

    /**
     * How many columns the record keeps.
     *
     * Walking a long way at one block per pixel would otherwise grow the record without bound. The cap is far past
     * anything a session reaches on foot - a hundred thousand columns is a square about three hundred blocks on a side
     * - and when it is reached the oldest entries go first, so the ground the player is near is always the ground kept.
     */
    private const val MAX_EXPLORED = 131_072

    /** The exact centre and scale of the currently drawn texture, used by cursor picking and the marker. */
    internal var viewX = Double.NaN
    internal var viewZ = Double.NaN
    internal var viewScale = Float.NaN

    /** Where and at what scale the last sample was taken, so an unchanged view is not sampled twice. */
    private var sampledX = Double.NaN
    private var sampledZ = Double.NaN
    private var sampledScale = Float.NaN
    private var sampledDimension = ""

    /**
     * Draws the map into [left]..[right] by [top]..[bottom], sampling again only when the view has moved.
     *
     * The frame is drawn first and the map inset inside it, which is what makes the picture read as a paper map rather
     * than as a live camera: the map item in the game is a sheet with a border, and a borderless minimap looks like a
     * second view of the world bolted onto the HUD.
     */
    fun render(
        paint: HudPaint,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        blocksPerPixel: Float,
        overlays: Overlays = Overlays(),
    ) {
        if (right - left <= 1f || bottom - top <= 1f) return
        val player = mc.player ?: return
        val level = mc.level ?: return

        paint.paperFrame(left, top, right, bottom)
        refresh(level, player.x, player.z, blocksPerPixel)
        val binding = setup ?: return
        val mapLeft = left + FRAME
        val mapTop = top + FRAME
        val mapRight = right - FRAME
        val mapBottom = bottom - FRAME
        paint.textured(mapLeft, mapTop, mapRight, mapBottom, binding)

        if (overlays.grid) drawGrid(paint, mapLeft, mapTop, mapRight, mapBottom, blocksPerPixel)
        drawSelection(paint, left, top, right, bottom)
        if (overlays.arrow) {
            drawPlayerMarker(paint, mapLeft, mapTop, mapRight, mapBottom, player.yRot)
        }
        if (overlays.compass) drawCompass(paint, mapLeft, mapTop, mapRight, mapBottom)
        if (overlays.scale) drawScaleBar(paint, mapLeft, mapRight, mapBottom, blocksPerPixel)

        paint.paperCorners(left, top, right, bottom)
    }

    /**
     * Latitude and longitude lines every [step] blocks, labelled with their world coordinate.
     *
     * The lines are placed from the world grid rather than from the window, so they slide with the map as the player
     * walks - a grid pinned to the window would look like a table of contents instead of coordinates.
     */
    private fun drawGrid(
        paint: HudPaint,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        blocksPerPixel: Float,
    ) {
        if (blocksPerPixel <= 0f) return
        val step = chooseGridStep(blocksPerPixel)
        val pixelsPerBlockX = (right - left) / (SIZE * blocksPerPixel)
        val pixelsPerBlockZ = (bottom - top) / (SIZE * blocksPerPixel)
        val colour = Color4b(0x2E3A46).alpha(70)
        val labelColour = Color4b(0x3E4A56).alpha(170)

        // The world coordinate of the map's left and top edges, which is where the lines are counted from.
        val westEdge = viewX - SIZE / 2.0 * blocksPerPixel
        val northEdge = viewZ - SIZE / 2.0 * blocksPerPixel

        var worldX = ceil(westEdge / step) * step
        while (worldX < westEdge + SIZE * blocksPerPixel) {
            val x = left + ((worldX - westEdge) * pixelsPerBlockX).toFloat()
            if (x in left..right) {
                paint.graphics.drawRoundedRect(x - 0.4f, top, x + 0.4f, bottom, 0f, colour)
                paint.text(worldX.toInt().toString(), x + 2f, top + 2f, labelColour)
            }
            worldX += step
        }

        var worldZ = ceil(northEdge / step) * step
        while (worldZ < northEdge + SIZE * blocksPerPixel) {
            val y = top + ((worldZ - northEdge) * pixelsPerBlockZ).toFloat()
            if (y in top..bottom) {
                paint.graphics.drawRoundedRect(left, y - 0.4f, right, y + 0.4f, 0f, colour)
                paint.text(worldZ.toInt().toString(), left + 2f, y + 1f, labelColour)
            }
            worldZ += step
        }
    }

    /** A grid step which keeps the lines readable instead of drowning the map in them. */
    private fun chooseGridStep(blocksPerPixel: Float): Int {
        val visible = SIZE * blocksPerPixel
        return when {
            visible <= 64f -> 8
            visible <= 160f -> 16
            visible <= 320f -> 32
            else -> 64
        }
    }

    /**
     * An arrow at the player's position, pointing where they look.
     *
     * The map is centred on the player, so the arrow sits in the middle - but the size of the map is a setting and the
     * centre is what stays true, so the arrow is placed from the view rather than assumed to be the window centre.
     */
    /**
     * The player pointer, drawn to the reference artwork.
     *
     * Proportions are measured from the supplied vector: width is 0.745 of the height, and the tail is notched 0.37 of
     * the height up its own centre line. Anything else - a shallower notch, a wider body - stops reading as that shape.
     */
    private fun drawPlayerMarker(
        paint: HudPaint,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        yRot: Float,
    ) {
        val centreX = left + (right - left) / 2f
        val centreY = top + (bottom - top) / 2f
        val scale = pointerScale(right - left, bottom - top)

        paint.graphics.pose().withPush {
            translate(centreX, centreY)
            rotate(pointerAngle(yRot))
            // Runs of one colour are drawn as a single rectangle, and each is grown by half a pixel on every side.
            // Drawing cell by cell left hairline seams between neighbours - the cells round to different sub-pixel
            // positions - and through those seams the map showed as light gaps inside the marker.
            val bleed = (scale * 0.16f).coerceAtLeast(0.45f)
            for (row in PLAYER_POINTER.indices) {
                val line = PLAYER_POINTER[row]
                var col = 0
                while (col < line.length) {
                    val ink = pointerInk(line[col])
                    if (ink == null) {
                        col++
                        continue
                    }
                    var end = col
                    while (end + 1 < line.length && pointerInk(line[end + 1]) == ink) end++

                    val x0 = (col - POINTER_COLUMNS / 2f) * scale - bleed
                    val x1 = (end + 1 - POINTER_COLUMNS / 2f) * scale + bleed
                    val y0 = (row - POINTER_ROWS / 2f) * scale - bleed
                    val y1 = (row + 1 - POINTER_ROWS / 2f) * scale + bleed
                    paint.graphics.drawRoundedRect(x0, y0, x1, y1, 0f, ink)
                    col = end + 1
                }
            }
        }
    }

    /**
     * The pointer art, copied from the game's own `textures/map/decorations/player.png`.
     *
     * `.` is transparent, `K` the opaque black outline and `b`, `e`, `w` the three interior greys the sprite uses.
     * Reusing the artwork rather than drawing a shape is what makes it read as a map pointer: the players who read this
     * map have seen this exact 8x8 arrow on every map item they have ever carried.
     */
    private val PLAYER_POINTER = arrayOf(
        "....K...",
        "...KbK..",
        "...KeK..",
        "..KeweK.",
        "..KwwwK.",
        "..KeweK.",
        "..KbebK.",
        "...KKK..",
    )

    /** The colour of one cell of [PLAYER_POINTER], or `null` where the sprite is transparent. */
    private fun pointerInk(cell: Char): Color4b? = when (cell) {
        'K' -> POINTER_OUTLINE
        'b' -> POINTER_DIM
        'e' -> POINTER_MID
        'w' -> POINTER_BRIGHT
        else -> null
    }

    /**
     * The angle the pointer is turned by, in radians.
     *
     * The art points north, and this game's yaw is zero facing south and grows to the left, so the turn is the yaw plus
     * a half turn. At yaw 90 (west) that is a quarter turn clockwise from north, which lands the tip on the left of the
     * map - where west is.
     */
    private fun pointerAngle(yRot: Float): Float = Math.toRadians(yRot.toDouble() + 180.0).toFloat()

    /** Size of one art pixel, in GUI units; the sprite is eight of them tall. */
    private fun pointerScale(width: Float, height: Float): Float =
        (minOf(width, height) * 0.016f).coerceIn(0.7f, 2.6f)

    /** N, E, S, W at the four edges, so the picture can be read without a compass in hand. */
    private fun drawCompass(paint: HudPaint, left: Float, top: Float, right: Float, bottom: Float) {
        val colour = Color4b(0x2E3A46).alpha(210)
        val centreX = left + (right - left) / 2f
        val centreY = top + (bottom - top) / 2f
        paint.textCentred("N", centreX, top + 2f, colour)
        paint.textCentred("S", centreX, bottom - 12f, colour)
        paint.text("W", left + 3f, centreY - 4f, colour)
        paint.textRight("E", right - 3f, centreY - 4f, colour)
    }

    /**
     * A bar showing a round number of blocks, with its length in blocks written on it.
     *
     * The step is chosen so the bar is a comfortable fraction of the map, not a fixed length: at a wide zoom a fixed
     * bar would say "8 m" across a region hundreds of blocks wide.
     */
    private fun drawScaleBar(
        paint: HudPaint,
        left: Float,
        right: Float,
        bottom: Float,
        blocksPerPixel: Float,
    ) {
        if (blocksPerPixel <= 0f) return
        val targetWidth = (right - left) * 0.28f
        val targetBlocks = targetWidth / blocksPerPixel
        val step = niceStep(targetBlocks)
        val width = step / blocksPerPixel

        val x0 = left + 6f
        val y = bottom - 14f
        val colour = Color4b(0x2E3A46).alpha(215)
        paint.graphics.drawRoundedRect(x0, y, x0 + width, y + 2f, 0f, colour)
        paint.graphics.drawRoundedRect(x0, y - 3f, x0 + 1f, y + 5f, 0f, colour)
        paint.graphics.drawRoundedRect(x0 + width - 1f, y - 3f, x0 + width, y + 5f, 0f, colour)
        paint.text("${step.toInt()} m", x0, y - 12f, colour)
    }

    /** The nearest "round" number of blocks to [blocks]: 1, 2, 5, 10, 20, 50 and so on. */
    private fun niceStep(blocks: Float): Float {
        if (blocks <= 0f) return 1f
        val magnitude = Math.pow(10.0, kotlin.math.floor(log10(blocks.toDouble()))).toFloat()
        val normalised = blocks / magnitude
        val nice = when {
            normalised < 1.5f -> 1f
            normalised < 3.5f -> 2f
            normalised < 7.5f -> 5f
            else -> 10f
        }
        return nice * magnitude
    }

    /**
     * Outlines the selected block in the map's own coordinates.
     *
     * The same scale and centre as the sampled map are used, so the marker follows the selected column when the map
     * scrolls or zooms instead of sitting on the screen where it was clicked.
     */
    private fun drawSelection(paint: HudPaint, left: Float, top: Float, right: Float, bottom: Float) {
        val selected = selection ?: return
        if (!viewX.isFinite() || !viewZ.isFinite() || !viewScale.isFinite()) return
        val (pixelX, pixelZ) = MinimapMath.pixelOf(
            selected.x, selected.z, SIZE, viewX, viewZ, viewScale.toDouble(),
        )
        if (pixelX !in 0 until SIZE || pixelZ !in 0 until SIZE) return
        val width = (right - left - FRAME * 2) / SIZE
        val height = (bottom - top - FRAME * 2) / SIZE
        val x0 = left + FRAME + pixelX * width
        val y0 = top + FRAME + pixelZ * height
        paint.graphics.drawRoundedRect(
            x0, y0, x0 + width, y0 + height, 1f,
            outlineColor = selectionColour, outlineWidth = 1f,
        )
    }

    /** Index of the height in a column's recorded pair. */
    private const val HEIGHT = 0

    /** Index of the map-colour id in a column's recorded pair. */
    private const val COLOUR = 1

    /** Width of the paper border around the map, in GUI units. */
    private const val FRAME = 3f
    /** The pointer art's size, which is the sprite's own 8 by 8. */
    private const val POINTER_COLUMNS = 8f
    private const val POINTER_ROWS = 8f

    /** The sprite's palette: a black outline and three interior greys, exactly as the game ships them. */
    private val POINTER_OUTLINE = Color4b(0x000000).alpha(255)
    private val POINTER_DIM = Color4b(0xBCBCBC).alpha(255)
    private val POINTER_MID = Color4b(0xE0E0E0).alpha(255)
    private val POINTER_BRIGHT = Color4b(0xFFFFFF).alpha(255)

    /** The paper tone the border and the unexplored cells share. */
    private val PAPER_COLOR = Color4b(0xF1, 0xE4, 0xC3)

    /** The border: a pale sheet, with a thin darker seam where the map sits on it. */
    private fun HudPaint.paperFrame(left: Float, top: Float, right: Float, bottom: Float) {
        graphics.drawRoundedRect(left, top, right, bottom, 2f, PAPER_COLOR)
        graphics.drawRoundedRect(
            left + FRAME - 1f, top + FRAME - 1f, right - FRAME + 1f, bottom - FRAME + 1f, 1f,
            Color4b(0xB9, 0xA8, 0x84),
        )
    }

    /** The fold marks: four short ticks in the border, as a folded paper map carries. */
    private fun HudPaint.paperCorners(left: Float, top: Float, right: Float, bottom: Float) {
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val seam = Color4b(0xC8, 0xB9, 0x97)
        graphics.drawRoundedRect(cx - 0.5f, top + 0.5f, cx + 0.5f, top + FRAME - 0.5f, 0f, seam)
        graphics.drawRoundedRect(cx - 0.5f, bottom - FRAME + 0.5f, cx + 0.5f, bottom - 0.5f, 0f, seam)
        graphics.drawRoundedRect(left + 0.5f, cy - 0.5f, left + FRAME - 0.5f, cy + 0.5f, 0f, seam)
        graphics.drawRoundedRect(right - FRAME + 0.5f, cy - 0.5f, right - 0.5f, cy + 0.5f, 0f, seam)
    }

    /** Rebuilds the texture when the player has moved enough, or the zoom changed. */
    private fun refresh(level: Level, centreX: Double, centreZ: Double, blocksPerPixel: Float) {
        val moved = !sampledX.isFinite() ||
            (centreX - sampledX) * (centreX - sampledX) + (centreZ - sampledZ) * (centreZ - sampledZ) >
            RESAMPLE_DISTANCE * RESAMPLE_DISTANCE ||
            blocksPerPixel != sampledScale ||
            sampledDimension != level.dimension().toString()

        if (!moved) return
        sampledX = centreX
        sampledZ = centreZ
        sampledScale = blocksPerPixel
        if (sampledDimension != level.dimension().toString()) explored.clear()
        sampledDimension = level.dimension().toString()
        viewX = centreX
        viewZ = centreZ
        viewScale = blocksPerPixel

        val target = image ?: NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, false).also { image = it }
        sample(level, target, centreX, centreZ, blocksPerPixel)
        upload(target)
    }

    /**
     * Fills [target] with the columns around ([centreX], [centreZ]).
     *
     * The colours are the game's own: a column's block is asked for its `MapColor`, and that colour is looked up in
     * the vanilla map palette with one of four brightness steps. Doing it this way rather than blending a source
     * colour is what makes the picture look like the map a player carries - the same palette, the same steps, the
     * same beige paper wherever the map has not been explored yet.
     *
     * Two passes, because the relief is relative: every height has to be known before a column can be compared to its
     * neighbours.
     */
    private fun sample(level: Level, target: NativeImage, centreX: Double, centreZ: Double, blocksPerPixel: Float) {
        val heights = IntArray(SIZE * SIZE)
        val colours = IntArray(SIZE * SIZE)
        val seen = collect(level, centreX, centreZ, blocksPerPixel.toDouble(), heights, colours)

        for (pixelZ in 0 until SIZE) {
            for (pixelX in 0 until SIZE) {
                val index = pixelX + pixelZ * SIZE
                val argb = if (seen[index]) {
                    pixelColour(colours[index], MinimapMath.relief(heights, pixelX, pixelZ, SIZE))
                } else {
                    PAPER
                }
                target.setPixel(pixelX, pixelZ, argb)
            }
        }
    }

    /**
     * Fills [heights] and [colours] with the recorded columns under each pixel, and returns which pixels had one.
     *
     * A *seen* block is one this map has sampled before, which is what the paper stands in for. A chunk merely being
     * loaded says nothing - the game keeps a ring of them around the player whether or not they ever looked.
     */
    private fun collect(
        level: Level,
        centreX: Double,
        centreZ: Double,
        blocksPerPixel: Double,
        heights: IntArray,
        colours: IntArray,
    ): BooleanArray {
        val seen = BooleanArray(SIZE * SIZE)
        val pos = BlockPos.MutableBlockPos()
        for (pixelZ in 0 until SIZE) {
            for (pixelX in 0 until SIZE) {
                val (x, z) = MinimapMath.columnOf(pixelX, pixelZ, SIZE, centreX, centreZ, blocksPerPixel)
                val index = pixelX + pixelZ * SIZE
                val recorded = if (level.hasChunkAt(BlockPos(x, level.minY, z))) {
                    sampleColumn(level, x, z, pos)
                } else {
                    explored[chunkKey(x, z)]
                } ?: continue
                seen[index] = true
                heights[index] = recorded[HEIGHT]
                colours[index] = recorded[COLOUR]
            }
        }
        return seen
    }

    /**
     * The colour one map pixel is drawn in.
     *
     * `MapColor.NONE` - glass, a barrier, air - has no colour of its own and answers with a fully transparent pixel,
     * which would punch a hole in the map; those columns keep the paper instead.
     */
    private fun pixelColour(colourId: Int, relief: Double): Int {
        val colour = MapColor.byId(colourId)
        val brightness = MinimapMath.brightness(relief)
        return MapColor.getColorFromPackedId(colour.getPackedId(brightness).toInt() and 0xFF)
            .takeIf { it ushr 24 != 0 } ?: PAPER
    }

    /**
     * The height and map colour of one column, recorded for later zooms; `null` when the chunk is not loaded here.
     *
     * The record is the whole point of the map: it is what a zoomed-out view falls back to for ground the player has
     * walked but is no longer standing in.
     */
    private fun sampleColumn(level: Level, x: Int, z: Int, pos: BlockPos.MutableBlockPos): IntArray? {
        if (!level.hasChunkAt(BlockPos(x, level.minY, z))) {
            val key = chunkKey(x, z)
            return explored[key]?.also {
                // Touched again, so it is not the oldest: eviction stays least-recently-*used*, and the ground around
                // the player is the last to go.
                explored.remove(key)
                explored[key] = it
            }
        }
        val height = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z)
        pos.set(x, height - 1, z)
        val colour = level.getBlockState(pos).getMapColor(level, pos).id
        val record = intArrayOf(height, colour)
        val key = chunkKey(x, z)
        explored[key] = record
        if (explored.size > MAX_EXPLORED) {
            explored.keys.firstOrNull()?.let(explored::remove)
        }
        return record
    }

    /** A world column's key, so a seen block can be found again after the player walks away from it. */
    private fun chunkKey(x: Int, z: Int): Long = (x.toLong() shl 32) xor (z.toLong() and 0xFFFFFFFFL)

    /** Creates the texture once, then rewrites it in place; the binding stays valid for the quad's lifetime. */
    private fun upload(image: NativeImage) {
        val device = RenderSystem.getDevice()
        val existing = texture
        if (existing == null) {
            val created = device.createTexture(
                "LiquidBounce minimap",
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM,
                SIZE,
                SIZE,
                1,
                1,
            )
            texture = created
            val sampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, false,
            )
            setup = TextureSetup.singleTexture(device.createTextureView(created), sampler)
        }
        device.createCommandEncoder().writeToTexture(texture!!, image, 0, 0, 0, 0)
    }

    /** Drops the texture, for the module's disable path. */
    fun release() {
        texture?.close()
        texture = null
        setup = null
        image?.close()
        image = null
        sampledX = Double.NaN
        sampledZ = Double.NaN
        sampledScale = Float.NaN
        sampledDimension = ""
        viewX = Double.NaN
        viewZ = Double.NaN
        viewScale = Float.NaN
        explored.clear()
        selection = null
    }

    /** How far the player may move before the map is sampled again, in blocks. */
    private const val RESAMPLE_DISTANCE = 2.0

    /**
     * What an unexplored column looks like: the same beige the map item's paper is.
     *
     * The game leaves those cells to the item's own background; drawing the paper here keeps the look and, more
     * usefully, tells the player at a glance which part of the map they have actually seen.
     */
    private val PAPER = 0xFFF1E4C3.toInt()
}

/** Draws [binding] over the rectangle, unshaded and in one quad. */
internal fun HudPaint.textured(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    binding: TextureSetup,
    tint: Color4b = Color4b.WHITE,
) {
    graphics.guiRenderState.addGuiElement(
        TexQuadGuiElementRenderState(
            left, top, right, bottom,
            0f, 0f, 1f, 1f, tint.argb,
            ClientRenderPipelines.GUI.SmoothTexture, binding,
            graphics.copyPosePooled(), graphics.scissorStack.peek(),
            graphics.getBounds(left, top, right, bottom),
        ),
    )
}
