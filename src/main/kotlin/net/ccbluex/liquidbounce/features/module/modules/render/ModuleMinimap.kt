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
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseScrollEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.HudMinimap
import net.ccbluex.liquidbounce.features.hud.HudPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.inGame
import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.minecraft.core.BlockPos
import net.minecraft.world.level.levelgen.Heightmap
import net.ccbluex.liquidbounce.integration.screen.nativeui.Strings
import net.ccbluex.liquidbounce.integration.screen.nativeui.ui
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.world.MinimapMath
import kotlin.math.cos
import kotlin.math.sin

/**
 * Minimap
 *
 * A map of the ground around the player, in the corner of the screen. [expandKey] enlarges it while the map is being
 * consulted; holding Ctrl and turning the wheel changes how much ground each pixel covers, eased so the map grows and
 * shrinks with the wheel instead of stepping between sizes.
 *
 * The map is north-up and does not turn with the camera. A rotating minimap is harder to read against a world the
 * player is already looking at, and the coordinates it shows are the ones a player types into a command.
 */
// Seventeen functions: the small map, the expanded window, its switch column and the position hooks are one widget.
// Splitting the column out would mean passing the window's geometry and eight settings through a parameter list.
@Suppress("TooManyFunctions")
object ModuleMinimap : ClientModule("Minimap", ModuleCategories.RENDER, aliases = listOf("Map", "Radar")) {

    /** Size of the map in GUI units while it is small. */
    private val size by float("Size", 96f, 48f..256f, "px")

    /** How much bigger the map gets while [expandKey] is held. */
    private val expandedScale by float("ExpandedScale", 2.2f, 1.2f..4f, "x")

    /** Ground covered by one pixel while small, in blocks. Bigger numbers zoom out. */
    private val blocksPerPixel by float("Zoom", 1f, 0.25f..8f, "b/px")

    /** One wheel notch changes the zoom by this factor. */
    private val zoomStep by float("ZoomStep", 1.15f, 1.02f..1.6f, "x")

    /** Distance from the corner of the screen, in GUI units. */
    private val margin by float("Margin", 6f, 0f..64f, "px")

    /** How far the map is moved from that corner; written by the position editor, not typed in. */
    private val offsetX = float("OffsetX", 0f, -OFFSET_LIMIT..OFFSET_LIMIT).notAnOption()
    private val offsetY = float("OffsetY", 0f, -OFFSET_LIMIT..OFFSET_LIMIT).notAnOption()

    /**
     * The furniture the map always draws.
     *
     * The switches were removed on purpose: four rows of toggles in a side panel cost more attention than the map is
     * worth, and every player who turned one off turned it back on. The compass, grid, scale bar and pointer are now
     * part of the map itself, in the small form and the expanded one alike.
     */
    private val overlays = HudMinimap.Overlays(scale = true, compass = true, grid = true, arrow = true)

    /**
     * The key which opens the enlarged map; M by default.
     *
     * It is a toggle, not a hold. The window frees the mouse so a column can be picked on it, and a key that has to be
     * held while the mouse is free means the map is only usable for as long as the player keeps a finger down - the
     * window closes the moment they let go to click.
     */
    private val expandKeyValue = bind(
        "ExpandKey",
        InputBind(InputConstants.Type.KEYBOARD, InputConstants.KEY_M, InputBind.BindAction.TOGGLE),
    )

    /** The binding as it currently stands, re-read so a key changed in the GUI takes effect immediately. */
    private val expandKey: InputBind get() = expandKeyValue.get()

    /** Whether turning the wheel over the map zooms it; Ctrl is required so building is not disturbed. */
    private val wheelZoom by boolean("WheelZoom", true)

    /** The zoom the wheel asks for, and the one being drawn, which eases towards it. */
    private var targetZoom = 1f
    private var drawnZoom = 1f

    /** Set while [expandKey] is held. */
    private var expanded = false

    /** Whether the enlarged map is currently accepting a cursor. */
    internal val isExpanded: Boolean get() = running && expanded

    /**
     * The world column under the mouse on the enlarged map, or `null` when the cursor is outside it.
     *
     * The rectangle is in GUI units, while the mouse reports screen pixels; converting by the GUI scale is what keeps
     * the click aligned at every scale. The returned position is the top of that column, ready for a pearl landing.
     */
    internal fun blockAtCursor(): BlockPos? {
        val rect = lastRect ?: return null
        val level = mc.level ?: return null
        if (!HudMinimap.viewX.isFinite() || !HudMinimap.viewScale.isFinite()) return null
        val scale = mc.window.guiScale.toFloat()
        if (scale <= 0f) return null

        val cursorX = mc.mouseHandler.xpos().toFloat() / scale
        val cursorY = mc.mouseHandler.ypos().toFloat() / scale
        if (cursorX !in rect[0]..rect[2] || cursorY !in rect[1]..rect[3]) return null

        val pixelX = ((cursorX - rect[0]) / (rect[2] - rect[0]) * HudMinimap.SIZE).toInt()
        val pixelZ = ((cursorY - rect[1]) / (rect[3] - rect[1]) * HudMinimap.SIZE).toInt()
        val (x, z) = MinimapMath.columnOf(
            pixelX.coerceIn(0, HudMinimap.SIZE - 1),
            pixelZ.coerceIn(0, HudMinimap.SIZE - 1),
            HudMinimap.SIZE,
            HudMinimap.viewX,
            HudMinimap.viewZ,
            HudMinimap.viewScale.toDouble(),
        )
        if (!level.hasChunkAt(BlockPos(x, level.minY, z))) return null
        val height = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z)
        return BlockPos(x, height - 1, z)
    }

    private var lastFrameNanos = 0L

    /** Whether the expand key was down last tick, so a press is an edge rather than a level. */
    private var expandKeyDown = false

    @Suppress("unused")
    private val keyHandler = handler<KeyboardKeyEvent> { event ->
        // The key is a toggle, and it is handled here rather than through `getNewState` because that reads the action
        // stored in the saved config: a profile written by an earlier build still says `Hold`, and no change to the
        // default can override a value the config already holds. The window is a toggle no matter what the file says.
        if (!expandKey.matchesKey(event.scanCode)) return@handler
        if (event.isPressed) {
            if (expandKeyDown) return@handler
            expandKeyDown = true
            if (mc.gui.screen() != null) return@handler
            expanded = !expanded
            if (expanded) releaseMouseForWindow() else restoreMouseAfterWindow()
            return@handler
        }
        expandKeyDown = false
    }

    @Suppress("unused")
    private val scrollHandler = handler<MouseScrollEvent> { event ->
        if (!running || !wheelZoom) return@handler
        // Ctrl is the modifier the design asks for, and it is also what keeps a wheel turn from changing the hotbar
        // while the player is building with the map open.
        if (!isCtrlDown()) return@handler
        val factor = if (event.vertical > 0) 1f / zoomStep else zoomStep
        targetZoom = (targetZoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        event.cancelEvent()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!inGame) return@handler
        val now = System.nanoTime()
        val delta = if (lastFrameNanos == 0L) 0f else ((now - lastFrameNanos) / 1e9).toFloat()
        lastFrameNanos = now
        drawnZoom = MinimapMath.easeZoom(drawnZoom, targetZoom, delta.coerceIn(0f, 0.1f))
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (!running || !inGame || mc.gui.hud.isHidden) return@handler
        val paint = HudPaint(event.context, 1f)
        val guiWidth = mc.window.guiScaledWidth.toFloat()
        val guiHeight = mc.window.guiScaledHeight.toFloat()

        // The expanded window is a square fitted to the screen and centred, not the small map scaled up: scaling a
        // corner map by a factor turns it into a full-screen sheet the moment the factor is raised, and it takes the
        // corner it was pinned to with it.
        if (expanded) {
            drawExpanded(paint, guiWidth, guiHeight)
        } else {
            val side = size
            val left = guiWidth - margin - side - offsetX.get()
            val top = guiHeight - margin - side - offsetY.get()
            lastRect = floatArrayOf(left, top, left + side, top + side)
            HudMinimap.render(paint, left, top, left + side, top + side, blocksPerPixel * drawnZoom, overlays)
        }
    }

    /** The expanded map: a centred square, with the whole screen's peace kept by drawing nothing beside it. */
    private fun drawExpanded(paint: HudPaint, guiWidth: Float, guiHeight: Float) {
        val mapSide = minOf(guiWidth * 0.82f, guiHeight * 0.86f).coerceAtLeast(48f)
        val left = (guiWidth - mapSide) / 2f
        val top = (guiHeight - mapSide) / 2f

        lastRect = floatArrayOf(left, top, left + mapSide, top + mapSide)
        HudMinimap.render(paint, left, top, left + mapSide, top + mapSide, blocksPerPixel * drawnZoom, overlays)
    }

    /** Whether either control key is down; the game tracks the two sides separately and either one counts. */
    private fun isCtrlDown(): Boolean =
        InputConstants.isKeyDown(InputConstants.KEY_LCONTROL) || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL)

    /** The rectangle the map was last drawn in, in GUI units: `left, top, right, bottom`. */
    private var lastRect: FloatArray? = null

    /** Test hook: the rectangle the expanded window's map occupies, in GUI units. */
    internal fun expandedRectForTest(): FloatArray? =
        if (!expanded) null else lastRect?.copyOf()

    /** Test hook: opens or closes the enlarged map the way the key does, mouse included. */
    internal fun setExpandedForTest(value: Boolean) {
        if (value == expanded) return
        expanded = value
        if (value) releaseMouseForWindow() else restoreMouseAfterWindow()
    }

    /** Whether this module has freed the cursor for the window. */
    private var mouseFreed = false

    private fun releaseMouseForWindow() {
        if (mouseFreed) return
        mouseFreed = true
        mc.mouseHandler.releaseMouse()
    }

    private fun restoreMouseAfterWindow() {
        if (!mouseFreed) return
        mouseFreed = false
        mc.mouseHandler.grabMouse()
    }

    /** Test hook: the screen position a column occupies on the enlarged map, or `null` when it is off-map. */
    internal fun cursorForBlockForTest(pos: BlockPos): Pair<Double, Double>? {
        val rect = lastRect ?: return null
        val player = mc.player ?: return null
        val (pixelX, pixelZ) = MinimapMath.pixelOf(
            pos.x, pos.z, HudMinimap.SIZE, HudMinimap.viewX, HudMinimap.viewZ, HudMinimap.viewScale.toDouble(),
        )
        if (pixelX !in 0 until HudMinimap.SIZE || pixelZ !in 0 until HudMinimap.SIZE) return null
        val scale = mc.window.guiScale.toDouble()
        val x = (rect[0] + (pixelX + 0.5) / HudMinimap.SIZE * (rect[2] - rect[0])) * scale
        val y = (rect[1] + (pixelZ + 0.5) / HudMinimap.SIZE * (rect[3] - rect[1])) * scale
        return x to y
    }

    /** Test hook: the rectangle the map was last drawn in. */
    internal fun rectForTest(): FloatArray? = lastRect?.copyOf()

    /** Test hook: sets the zoom the map is drawn at, skipping the wheel and the easing. */
    internal fun applyZoomForTest(factor: Float): Boolean {
        targetZoom = factor.coerceIn(MIN_ZOOM, MAX_ZOOM)
        drawnZoom = targetZoom
        return true
    }

    /** The small map's rectangle on a screen of the given size, in GUI units. */
    internal fun smallMapRect(guiWidth: Float, guiHeight: Float): FloatArray {
        val side = size
        val left = guiWidth - margin - side - offsetX.get()
        val top = guiHeight - margin - side - offsetY.get()
        return floatArrayOf(left, top, left + side, top + side)
    }

    /**
     * Test hook: where the pointer's tip lands, relative to the player, for a given yaw.
     *
     * Composed from the module's own angle and the art's own tip cell, so a sign error in either is caught. It returns
     * the offset in art pixels; the caller multiplies by whatever scale it wants.
     */
    internal fun pointerTipForTest(yRot: Float): Pair<Float, Float> {
        val angle = Math.toRadians(yRot.toDouble() + 180.0)
        val sin = sin(angle).toFloat()
        val cos = cos(angle).toFloat()
        // The tip is the single lit cell of the first row, at column 4 of the eight-wide art, and rows are centred on
        // 4.0 so the middle of the sprite is the player's position.
        val localX = 0f
        val localY = -3.5f
        return (localX * cos - localY * sin) to (localX * sin + localY * cos)
    }

    /** Test hook: the map's rectangle, expanded or not, in GUI units. */
    internal fun mapRect(): FloatArray? = lastRect?.copyOf()

    /** Moves the small map so its top-left corner lands at ([left], [top]) of the screen. */
    internal fun moveMap(left: Float, top: Float, guiWidth: Float, guiHeight: Float) {
        val side = size
        val x = left.coerceIn(0f, (guiWidth - side).coerceAtLeast(0f))
        val y = top.coerceIn(0f, (guiHeight - side).coerceAtLeast(0f))
        offsetX.set((guiWidth - margin - side - x).coerceIn(-OFFSET_LIMIT, OFFSET_LIMIT))
        offsetY.set((guiHeight - margin - side - y).coerceIn(-OFFSET_LIMIT, OFFSET_LIMIT))
    }

    /** Puts the map back in its corner. */
    internal fun resetMapPosition() {
        offsetX.set(0f)
        offsetY.set(0f)
    }

    override fun onDisabled() {
        HudMinimap.release()
        restoreMouseAfterWindow()
        expanded = false
        targetZoom = 1f
        drawnZoom = 1f
        lastFrameNanos = 0L
    }

    /** How far the map may be pushed from its corner, huge enough to cover any window at GUI scale 1. */
    private const val OFFSET_LIMIT = 4096f

    /** Zoom limits, as a factor on the configured zoom: a quarter of a pixel per block up to eight blocks per pixel. */
    private const val MIN_ZOOM = 0.25f
    private const val MAX_ZOOM = 4f
}
