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

import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.additions.`liquidbounce$forceGrabMouse`
import net.ccbluex.liquidbounce.additions.`liquidbounce$isMouseGrabbed`
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.MouseScrollEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Tag of the interface card that carries the search field; it is laid out like every other card. */
internal const val SEARCH_CARD = "main"

/** Prefix of a world card tag that carries one module's settings instead of a category's modules. */
internal const val SETTINGS_TAG_PREFIX = "settings:"

/** World card tag that shows [module]'s settings on their own card. */
internal fun settingsTagOf(module: ClientModule): String = SETTINGS_TAG_PREFIX + module.name

/** The module a settings card tag belongs to, or `null` when the module no longer exists. */
internal fun moduleOfSettingsTag(tag: String): ClientModule? =
    ModuleManager[tag.removePrefix(SETTINGS_TAG_PREFIX)]

/**
 * Prefix of a world card that lists the options of one choice setting: `choice:<module>:<value>`.
 *
 * A choice needs a list to pick from, and a settings card has no room for one inline; in world mode the list is its
 * own hologram beside the card it belongs to, which also keeps the settings card's height stable.
 */
internal const val CHOICE_TAG_PREFIX = "choice:"

private const val CHOICE_TAG_SEPARATOR = "/"

internal fun choiceTagOf(module: ClientModule, valueName: String): String =
    CHOICE_TAG_PREFIX + module.name + CHOICE_TAG_SEPARATOR + valueName

/** Module and value name carried by a choice card tag, or `null` for any other tag. */
internal fun parseChoiceTag(tag: String): Pair<String, String>? {
    if (!tag.startsWith(CHOICE_TAG_PREFIX)) return null
    val body = tag.removePrefix(CHOICE_TAG_PREFIX)
    val index = body.indexOf(CHOICE_TAG_SEPARATOR)
    if (index < 0) return null
    return body.substring(0, index) to body.substring(index + CHOICE_TAG_SEPARATOR.length)
}

/**
 * One holographic card in the world.
 *
 * The card is a real object: its [anchor] is fixed when the layout is built, so walking away leaves it behind and
 * walking back finds it again, and ordinary perspective gives the distance scaling because [worldHeight] is derived
 * from the placement distance rather than the current one. Nothing about it is a texture - it is repainted into world
 * space every time it changes, so it stays sharp at any distance and any field of view.
 */
internal class WorldCard(val category: String) {

    /** `true` for the interface card that holds the search field instead of a module list. */
    val isSearch: Boolean get() = category == SEARCH_CARD

    /** Centre of the card in world coordinates, set once when the layout is built. */
    var anchor: Vec3 = Vec3.ZERO

    /** Height of the card in blocks, derived from the distance it was placed at. */
    var worldHeight: Float = 1f

    /** Yaw of the card's face: it looks back along the arc at the player who placed it. */
    var yawDegrees: Float = 0f

    /** Vertical centre offset in blocks, so a card can hover slightly above eye level. */
    var yOffset: Float = 0f

    /** Original eye position and current radial distance, used by the depth control. */
    var orbitCenter: Vec3 = Vec3.ZERO
    var orbitRadius: Double = 1.0

    /** Zero for main; negative columns are to its left and positive columns to its right. */
    var layoutSlot: Int = 0

    /** `true` while the crosshair is over this card. */
    var hovered = false

    /** Design-space pointer on this card, or `null` when the crosshair misses it. */
    var cursor: Pair<Float, Float>? = null

    /** Design size of the last pass, so the hit test uses the same numbers the drawing used. */
    var designWidth: Float = CardLayout.CARD_WIDTH
    var designHeight: Float = CardLayout.CARD_HEIGHT

    /** Fade-in of a newly placed card, so cards arrive instead of popping. */
    var appear: Float = 0f

    fun centre(): Vec3 = anchor.add(0.0, yOffset.toDouble(), 0.0)
}

/**
 * World (VR) mode of the native ClickGUI.
 *
 * The screen opens a ring of holographic cards at [ModuleClickGui.nativeWorldDistance] in front of the player and
 * then lets go: the player keeps walking and looking, the cards stay where they were placed, and distance scaling is
 * ordinary perspective. The crosshair is the pointer - its ray is intersected with each card plane - a short click
 * toggles the module under it and a long press on a header swings the card along its arc.
 *
 * Every card is painted as world geometry through [WorldCardCanvas] rather than rendered into an offscreen target and
 * put on a quad. A texture would have to be resampled whenever the card changed size on screen, which is exactly what
 * made an earlier iteration unreadable: text blurred at one distance and shredded into moire at another. Vector
 * geometry has no such failure mode, so the cost is one mesh per card per frame and nothing to keep in sync.
 */
@Suppress("TooManyFunctions")
internal class NativeWorldClickGuiSession(
    private val screen: NativeClickGuiScreen,
) : EventListener, AutoCloseable {

    val cards = LinkedHashMap<String, WorldCard>()
    private val layout = WorldCardLayout()

    /** `true` while the crosshair points at a card. */
    var hovering: Boolean = false
        private set

    /** Card under the crosshair, or `null`. */
    var hoveredCard: WorldCard? = null
        private set

    /** Design-space pointer on [hoveredCard], or `null` when the crosshair points elsewhere. */
    val pointer: Pair<Float, Float>?
        get() = hoveredCard?.cursor

    /** Test hook: when set, the pointer is forced to this card and position instead of the camera ray. */
    @JvmField
    var aimOverride: Pair<String, Pair<Float, Float>>? = null

    private var layoutBuilt = false
    private var lastFrameNanos = 0L

    /** Card being moved by a held header, or `null`. Its motion is integrated once per frame from the crosshair ray. */
    private var dragging: WorldCard? = null
    private var dragGrab: Pair<Float, Float>? = null
    private var dragDistance = 0.0
    private var dragStartedAt = 0L

    val isActive: Boolean
        get() = ModuleClickGui.nativeWorldSpace && mc.level != null && mc.gui.screen() === screen

    private val hook = on(WorldRenderEvent::class.java) { event ->
        if (!isActive) return@on
        ensureLayout()
        val deltaSeconds = frameDelta()
        // Frost the scene once for every card this frame; each card's glass shader samples the result at its own
        // screen position, so eight cards cost the same background work as one.
        GlassBackdrop.prepare()
        // The crosshair is resolved first, so a card painted this frame already shows the hover state the pointer has
        // now instead of the one it had one frame ago.
        updateAim(event)
        tickDrag()
        renderCards(event, deltaSeconds)
    }

    private val scrollHook = on(MouseScrollEvent::class.java) { event ->
        if (!isActive) return@on
        // While a header is held the wheel is the depth control: it pushes the card away or pulls it closer without
        // the player having to walk. Otherwise it scrolls the list of the card under the crosshair.
        val card = dragging
        if (card != null) {
            push(card.category, (-event.vertical * DEPTH_STEP).toFloat())
            event.cancelEvent()
            return@on
        }
        val hovered = hoveredCard
        if (hovered != null && !hovered.isSearch && screen.worldScroll(hovered.category, event.vertical)) {
            event.cancelEvent()
        }
    }

    /**
     * Starts every world session with main alone. Categories are placed only when the player opens them from main,
     * in a flat grid beside it; saved flat-mode visibility never spawns a ring of cards on entry.
     */
    private fun buildLayout() {
        val camera = mc.gameRenderer.mainCamera()
        val eye = camera.position()
        val forward = camera.forwardVector()
        val yaw = Math.toDegrees(atan2(forward.z().toDouble(), forward.x().toDouble())).toFloat()
        val distance = ModuleClickGui.nativeWorldDistance
        val angle = Math.toRadians(yaw.toDouble())
        val main = WorldCard(SEARCH_CARD)
        main.anchor = Vec3(
            eye.x + cos(angle) * distance,
            eye.y,
            eye.z + sin(angle) * distance,
        )
        main.worldHeight = worldHeightFor(distance)
        main.yawDegrees = yaw + 180f
        main.orbitCenter = eye
        main.orbitRadius = distance.toDouble()
        main.layoutSlot = 0
        cards[SEARCH_CARD] = main
    }

    private fun ensureLayout() {
        if (layoutBuilt) return
        buildLayout()
        layoutBuilt = true
    }

    /**
     * Design height of the interface card as placed.
     *
     * It is at least the height the switches need: the card used to be a fixed 320 units tall, which was shorter than
     * its own list, so it opened on a scroll bar with a couple of rows floating in a tall pane. A taller card keeps
     * every switch reachable by looking at it.
     */
    val mainDesignHeight: Float
        get() = maxOf(
            CardLayout.CARD_HEIGHT,
            ClickGuiMainRows.naturalHeight(ModuleCategories.entries.size + MAIN_EXTRA_ROWS),
        )

    fun visibleCards(): List<String> = layout.cards()

    fun isCategoryVisible(category: String): Boolean = layout.slotOf(category) != null

    /** Opens or closes one category without moving any card that is already placed. */
    fun setCategoryVisible(category: String, visible: Boolean) {
        ensureLayout()
        if (!layout.setVisible(category, visible)) return
        if (!visible) {
            cards.remove(category)
            if (dragging?.category == category) endDrag()
            if (hoveredCard?.category == category) {
                hoveredCard = null
                hovering = false
            }
        }
        reflowCategories()
    }

    /** Keeps the visible categories beside main with no vacant cells after one of them closes. */
    private fun reflowCategories() {
        val main = cards.getValue(SEARCH_CARD)
        val normal = normalOf(main.yawDegrees)
        val right = UP.cross(normal).normalize()
        val unit = main.worldHeight / CardLayout.CARD_HEIGHT
        val spacing = (CardLayout.CARD_WIDTH + WORLD_CARD_GAP) * unit
        layout.cards().drop(1).forEach { category ->
            val slot = layout.slotOf(category) ?: return@forEach
            val card = cards.getOrPut(category) { WorldCard(category) }
            card.anchor = main.anchor.add(right.scale(slot * spacing.toDouble()))
            card.worldHeight = main.worldHeight
            card.yawDegrees = main.yawDegrees
            if (card.appear == 0f) card.yOffset = main.yOffset
            card.orbitCenter = main.orbitCenter
            card.orbitRadius = card.anchor.distanceTo(card.orbitCenter)
            card.layoutSlot = slot
        }
    }

    /**
     * Height in blocks that makes a card cover [SCREEN_FRACTION] of the vertical field of view at [distance].
     *
     * Fixing the height at placement is what makes the cards read as objects in the scene: the projection shrinks a
     * card that the player walks away from, and enlarges the one they walk up to.
     */
    private fun worldHeightFor(distance: Float): Float {
        val verticalFov = Math.toRadians(mc.options.fov().get().toDouble())
        return (2.0 * distance * tan(verticalFov / 2.0) * SCREEN_FRACTION).toFloat()
    }

    /** Frame time in seconds, clamped so a stall does not jump an animation. */
    private fun frameDelta(): Float {
        val now = System.nanoTime()
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now
            return 0f
        }
        val delta = (now - lastFrameNanos) / 1_000_000_000.0
        lastFrameNanos = now
        return delta.coerceIn(0.0, 0.1).toFloat()
    }

    private fun renderCards(event: WorldRenderEvent, deltaSeconds: Float) {
        val camera = mc.gameRenderer.mainCamera()
        val eye = camera.position()
        val time = System.currentTimeMillis()

        cards.values.forEach { card ->
            card.appear = (card.appear + deltaSeconds * APPEAR_SPEED).coerceAtMost(1f)
            val centre = card.centre()
            val normal = normalOf(card.yawDegrees)
            val toEye = eye.subtract(centre)
            val distanceToCamera = toEye.length()
            val facing = normal.dot(toEye) / distanceToCamera.coerceAtLeast(1.0E-4)
            // A pane of glass is a solid object from both sides: walking around it must not make a card vanish.
            // Seen from behind it is drawn as the same material mirrored, which is exactly what a real pane shows -
            // the type reads reversed through the thickness instead of disappearing.
            val backside = facing <= 0.0

            val halfHeight = card.worldHeight / 2f * card.appear.coerceAtLeast(0.001f)
            // One design unit in blocks: the whole card is painted in design coordinates and scaled once.
            card.designWidth = CardLayout.CARD_WIDTH
            card.designHeight = if (card.category == SEARCH_CARD) mainDesignHeight else CardLayout.CARD_HEIGHT
            val unit = halfHeight * 2f / card.designHeight

            val right = UP.cross(normal).normalize().let { if (backside) it.scale(-1.0) else it }

            // Face angle affects detail, never visibility. World geometry is depth-tested against blocks and clipped
            // by the projection's near plane instead of being faded or culled by a custom camera-distance rule.
            val frontality = abs(facing).toFloat()

            event.environment.withPositionRelativeToCamera(centre) {
                poseStack.withPush {
                    // Turn the pose onto the card's own basis. Building the quad from world vectors instead would need
                    // every glyph vertex transformed by hand, and the font renderer emits its own quads.
                    poseStack.mulPose(billboardBasis(right, normal))
                    poseStack.scale(unit, unit, unit)
                    // Centre on the card's own design size, not the fixed one: a card that is taller than
                    // [CardLayout.CARD_HEIGHT] - the interface card is, because it lists every category - was painted
                    // shifted down by half the difference, while the crosshair hit test used its real height. That is
                    // what put the row under the crosshair one or two rows away from the row a click toggled.
                    poseStack.translate(-card.designWidth / 2f, -card.designHeight / 2f, 0f)

                    val canvas = WorldCardCanvas(this@withPositionRelativeToCamera)
                    canvas.decorativeDetails = frontality > 0.75f
                    // The back of the pane is seen through its own thickness, so it is dimmer than the face.
                    val side = if (backside) BACKSIDE_OPACITY else 1f
                    screen.paintWorldCard(canvas, card.category, card.cursor, card.appear * side, time)
                    canvas.flush()
                }
            }
        }
    }

    /**
     * Casts the crosshair ray at every card plane and keeps the nearest hit, which becomes the pointer.
     *
     * The hit point is mapped through the card's own basis into the design space the painter drew with, so a click
     * lands on the row it visually covers whatever the card's size or distance.
     */
    @Suppress("CognitiveComplexMethod")
    private fun updateAim(event: WorldRenderEvent) {
        aimOverride?.let { (category, point) ->
            cards.values.forEach { it.cursor = null; it.hovered = false }
            cards[category]?.let {
                it.cursor = point
                it.hovered = true
                hoveredCard = it
                hovering = true
            }
            return
        }

        val camera = event.camera
        val eye = camera.position()
        val forward = camera.forwardVector()
        val direction = Vec3(forward.x().toDouble(), forward.y().toDouble(), forward.z().toDouble()).normalize()

        var best: WorldCard? = null
        var bestDistance = Double.MAX_VALUE
        cards.values.forEach { it.cursor = null; it.hovered = false }

        cards.values.forEach { card ->
            if (card.appear < 0.5f) return@forEach
            val centre = card.centre()
            val normal = normalOf(card.yawDegrees)
            val denominator = normal.dot(direction)
            if (abs(denominator) < 1.0E-6) return@forEach
            val distance = normal.dot(centre.subtract(eye)) / denominator
            if (distance <= 0.0 || distance >= bestDistance) return@forEach

            val hit = eye.add(direction.scale(distance))
            val local = hit.subtract(centre)
            // The same mirrored basis the painter uses on a card seen from behind, so a click lands on the row it
            // visually covers rather than its mirror image.
            val mirrored = normal.dot(eye.subtract(centre)) < 0.0
            val right = UP.cross(normal).normalize().let { if (mirrored) it.scale(-1.0) else it }
            val halfHeight = card.worldHeight / 2.0 * card.appear
            if (halfHeight <= 0.0) return@forEach
            val designWidthForCard = card.designWidth
            val designHeightForCard = card.designHeight
            val halfWidth = halfHeight * (designWidthForCard / designHeightForCard)
            val localX = local.dot(right)
            val localY = local.y
            if (abs(localX) > halfWidth || abs(localY) > halfHeight) return@forEach

            val designWidth = designWidthForCard
            val designHeight = designHeightForCard
            best = card
            bestDistance = distance
            card.cursor = Pair(
                ((localX + halfWidth) / (2.0 * halfWidth) * designWidth).toFloat(),
                ((1.0 - (localY + halfHeight) / (2.0 * halfHeight)) * designHeight).toFloat(),
            )
            card.hovered = true
        }

        hoveredCard = best
        hovering = best != null
    }

    /**
     * Starts moving a card with a held header. The card follows the crosshair from here on: [tickDrag] integrates the
     * motion once per frame, which is the only place the ray is available.
     */
    fun beginDrag(category: String) {
        val card = cards[category] ?: return
        val camera = mc.gameRenderer.mainCamera()
        val forward = camera.forwardVector()
        val direction = Vec3(forward.x().toDouble(), forward.y().toDouble(), forward.z().toDouble()).normalize()
        val normal = normalOf(card.yawDegrees)
        val denominator = normal.dot(direction)
        dragging = card
        dragGrab = card.cursor ?: (card.designWidth / 2f to CardLayout.HEADER_HEIGHT / 2f)
        dragDistance = if (abs(denominator) > 1.0E-6) {
            normal.dot(card.centre().subtract(camera.position())) / denominator
        } else {
            camera.position().distanceTo(card.centre())
        }.coerceIn(MIN_ORBIT_DISTANCE, MAX_ORBIT_DISTANCE)
        dragStartedAt = System.currentTimeMillis()
    }

    fun endDrag() {
        dragging = null
        dragGrab = null
    }

    val isDragging: Boolean
        get() = dragging != null

    /** Card under the crosshair, or `null`. */
    fun cardOf(category: String): WorldCard? = cards[category]

    /** Keeps the exact header point that was grabbed under the crosshair, including vertical and angled movement. */
    private fun tickDrag() {
        val card = dragging ?: return
        val grab = dragGrab ?: return
        if (System.currentTimeMillis() - dragStartedAt < DRAG_START_MILLIS) return
        val camera = mc.gameRenderer.mainCamera()
        val forward = camera.forwardVector()
        val direction = Vec3(forward.x().toDouble(), forward.y().toDouble(), forward.z().toDouble())
        val pose = WorldCardDrag.solve(
            camera.position(), direction, dragDistance, grab.first, grab.second,
            card.designWidth, card.designHeight, card.worldHeight, card.yawDegrees,
        )
        card.anchor = pose.centre
        card.yOffset = 0f
        card.yawDegrees = pose.yawDegrees
        card.orbitCenter = camera.position()
        card.orbitRadius = dragDistance
    }

    /**
     * Moves a card by [deltaX] design units across its plane and [deltaY] units down. Translation keeps side cards
     * beside main instead of snapping them back onto a radial arc when a drag starts.
     */
    fun dragBy(category: String, deltaX: Float, deltaY: Float) {
        val card = cards[category] ?: return
        // One design unit in blocks, from the card's own height so a tall interface card moves at the same speed as
        // the pointer that drags it.
        val unit = card.worldHeight / card.designHeight.coerceAtLeast(1f)
        val normal = normalOf(card.yawDegrees)
        val eye = mc.gameRenderer.mainCamera().position()
        val mirrored = normal.dot(eye.subtract(card.centre())) < 0.0
        val right = UP.cross(normal).normalize().let { if (mirrored) it.scale(-1.0) else it }
        card.anchor = card.anchor.add(right.scale(deltaX * unit.toDouble()))
        card.yOffset -= deltaY * unit
        card.orbitRadius = card.anchor.distanceTo(card.orbitCenter)
    }

    /** Changes the drag ray's depth, or pushes a stationary card along its existing radial direction. */
    fun push(category: String, blocks: Float) {
        val card = cards[category] ?: return
        if (dragging === card) {
            dragDistance = (dragDistance + blocks).coerceIn(MIN_ORBIT_DISTANCE, MAX_ORBIT_DISTANCE)
            return
        }
        val direction = card.anchor.subtract(card.orbitCenter)
        if (direction.lengthSqr() < 1.0E-6) return
        card.orbitRadius = (card.orbitRadius + blocks).coerceIn(MIN_ORBIT_DISTANCE, MAX_ORBIT_DISTANCE)
        card.anchor = card.orbitCenter.add(direction.normalize().scale(card.orbitRadius))
    }

    /**
     * Keeps the mouse grabbed while the screen is open, so the camera turns with the crosshair and the player can aim
     * at any card. The stock grab would close the screen, hence the dedicated grab.
     */
    fun updateMouseGrab() {
        if (!ModuleClickGui.nativeWorldSpace) return
        val mouseHandler = mc.mouseHandler
        if (!mouseHandler.`liquidbounce$isMouseGrabbed`()) {
            mouseHandler.`liquidbounce$forceGrabMouse`()
        }
    }

    override fun close() {
        hook.close()
        scrollHook.close()
        cards.clear()
        layoutBuilt = false
        hoveredCard = null
        hovering = false
        lastFrameNanos = 0L
        endDrag()
    }

    private companion object {
        /**
         * Part of the vertical field of view a card covers at its placement distance.
         *
         * A card is a menu, so its text has to be as legible as it is in flat mode. The design canvas is
         * [CardLayout.CARD_HEIGHT] units tall with rows of about seven units of type, so the card has to cover most
         * of the screen height for that type to reach a readable size.
         */
        const val SCREEN_FRACTION = 0.84

        /** Gap between neighbouring cards, in the same design units as the flat grid. */
        const val WORLD_CARD_GAP = 14f

        /** Rows the interface card draws beyond one per category: the music switch, the desk pet's and the language. */
        const val MAIN_EXTRA_ROWS = 3

        /** Fade-in rate of a newly placed card, in units of full opacity per second. */
        const val APPEAR_SPEED = 6f

        /** A header has to be held this long before it starts moving the card, so a click is still just a click. */
        const val DRAG_START_MILLIS = 180L

        /** Blocks of depth per wheel notch while a header is held. */
        const val DEPTH_STEP = 0.45

        /** How far a card may be pushed away or pulled in, in blocks. */
        const val MIN_ORBIT_DISTANCE = 1.6
        const val MAX_ORBIT_DISTANCE = 12.0

        /** Opacity of a card painted from behind, seen through its own thickness. */
        const val BACKSIDE_OPACITY = 0.78f

        val UP = Vec3(0.0, 1.0, 0.0)
    }
}

/** Outward normal of a card whose face is turned by [yawDegrees]. */
private fun normalOf(yawDegrees: Float): Vec3 =
    Vec3(cos(Math.toRadians(yawDegrees.toDouble())), 0.0, sin(Math.toRadians(yawDegrees.toDouble())))

/**
 * Rotation whose columns are the card's own axes: [right], world up and [normal].
 *
 * Design space has Y pointing down, so the basis keeps Y up and the painter's poses are mirrored by a negative Y
 * scale where the card is placed; see [NativeWorldClickGuiSession.renderCards].
 */
private fun billboardBasis(right: Vec3, normal: Vec3): Matrix4f = Matrix4f(
    right.x.toFloat(), 0f, right.z.toFloat(), 0f,
    0f, 1f, 0f, 0f,
    normal.x.toFloat(), 0f, normal.z.toFloat(), 0f,
    0f, 0f, 0f, 1f,
).also { matrix ->
    // The painter draws with Y down; flipping it here is cheaper than negating every Y in the card.
    matrix.scale(1f, -1f, 1f)
}

/** Test-facing access to the world session of a screen; production code uses the private field. */
object NativeWorldClickGuiGameTestHook {
    internal fun sessionOf(screen: NativeClickGuiScreen): NativeWorldClickGuiSession = screen.worldSessionForTest()
}
