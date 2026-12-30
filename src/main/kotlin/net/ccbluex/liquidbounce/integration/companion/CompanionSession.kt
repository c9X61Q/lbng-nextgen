/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.companion

import com.mojang.blaze3d.platform.NativeImage
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import java.security.SecureRandom
import kotlin.math.sqrt

/** Only live, visible pages are published. A new id invalidates in-flight frames after a resize or reopen. */
internal object CompanionSession {
    const val MAX_PNG_BYTES = 4 * 1024 * 1024
    private const val LEGACY_MAX_WIDTH = 1280
    private const val LEGACY_MAX_HEIGHT = 900
    private const val MAX_FRAME_EDGE = 2880
    private const val MAX_FRAME_PIXELS = 2880 * 1440
    private const val MAX_INPUT_EVENTS = 128
    private const val PAIR_RETRY_NANOS = 500_000_000L
    private const val TIMEOUT_NANOS = 10_000_000_000L

    private val views = linkedMapOf<Long, Viewport>()
    private val frames = mutableMapOf<Long, NativeImage>()
    private val inputEvents = ArrayDeque<InputEvent>()
    private var sequence = 0L
    private var nextPairAttempt = 0L
    private var startup: Viewport? = null
    private var lz4Frames = false

    @Volatile
    private var lastPoll = 0L

    @Volatile
    var pairingCode: String? = null
        private set

    val connected get() = lastPoll != 0L && System.nanoTime() - lastPoll < TIMEOUT_NANOS

    @Synchronized
    fun prepareTitle(width: Int, height: Int) {
        if (pairingCode == null) {
            pairingCode = SecureRandom().nextInt(100_000_000).toString().padStart(8, '0')
        }
        val old = startup
        if (old != null && old.matches(width, height)) return
        old?.let { hide(it.id) }
        startup = create(CustomScreenType.TITLE, width, height)
    }

    @Synchronized
    fun titleReady() = startup?.id in frames

    @Synchronized
    fun cancelTitle() {
        startup?.let { hide(it.id) }
        startup = null
    }

    @Synchronized
    fun show(type: CustomScreenType, width: Int, height: Int): Viewport {
        // Transfer the decoded first frame to the actual title screen, without a second page load.
        if (type == CustomScreenType.TITLE) {
            val existing = startup
            startup = null
            if (existing != null) {
                if (existing.matches(width, height)) return existing
                hide(existing.id)
            }
        }
        return create(type, width, height)
    }

    private fun create(type: CustomScreenType, width: Int, height: Int): Viewport {
        val scale = if (lz4Frames) {
            minOf(1.0, MAX_FRAME_EDGE.toDouble() / maxOf(width, height),
                sqrt(MAX_FRAME_PIXELS.toDouble() / width / height))
        } else {
            minOf(1.0, LEGACY_MAX_WIDTH.toDouble() / width, LEGACY_MAX_HEIGHT.toDouble() / height)
        }
        val view = Viewport(++sequence, type.routeName, (width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1), width, height)
        views[view.id] = view
        return view
    }

    @Synchronized
    fun hide(id: Long) {
        views.remove(id)
        frames.remove(id)?.close()
        inputEvents.removeAll { it.view == id }
    }

    @Synchronized
    fun stop() {
        views.clear()
        frames.values.forEach { it.close() }
        frames.clear()
        inputEvents.clear()
        startup = null
        lz4Frames = false
        pairingCode = null
        lastPoll = 0L
    }

    @Synchronized
    fun pair(code: String?, supportsLz4: Boolean): Boolean {
        val now = System.nanoTime()
        val expected = pairingCode ?: return false
        if (nextPairAttempt != 0L && now - nextPairAttempt < 0) return false
        nextPairAttempt = now + PAIR_RETRY_NANOS
        if (code != expected) return false
        if (lz4Frames != supportsLz4) {
            lz4Frames = supportsLz4
            views.keys.toList().forEach(::hide)
            startup = startup?.let { create(CustomScreenType.TITLE, it.sourceWidth, it.sourceHeight) }
        }
        return true
    }

    @Synchronized
    fun viewport(id: Long) = views[id]

    @Synchronized
    fun submitFrame(view: Viewport, image: NativeImage): Boolean {
        if (views[view.id] !== view || image.width != view.width || image.height != view.height) {
            image.close()
            return false
        }
        frames.put(view.id, image)?.close()
        return true
    }

    @Synchronized
    fun takeFrame(id: Long) = frames.remove(id)

    @Synchronized
    fun input(view: Viewport, type: InputType, x: Float = 0f, y: Float = 0f, key: Int = 0, text: String? = null) {
        if (views[view.id] !== view) return
        val last = inputEvents.lastOrNull()
        if ((type == InputType.MOVE || type == InputType.HOVER) && last?.type == type && last.view == view.id) {
            inputEvents.removeLast()
        }
        if (inputEvents.size == MAX_INPUT_EVENTS) inputEvents.removeFirst()
        inputEvents.addLast(InputEvent(++sequence, view.id, type, x, y, key, text))
    }

    @Synchronized
    fun state(after: Long): State {
        lastPoll = System.nanoTime()
        while (inputEvents.firstOrNull()?.let { it.sequence <= after } == true) inputEvents.removeFirst()
        return State(views.values.toList(), inputEvents.toList())
    }

    data class State(val views: List<Viewport>, val events: List<InputEvent>)
    data class Viewport(val id: Long, val route: String, val width: Int, val height: Int,
                        val sourceWidth: Int, val sourceHeight: Int) {
        fun matches(w: Int, h: Int) = sourceWidth == w && sourceHeight == h
    }
    enum class InputType { DOWN, UP, MOVE, HOVER, CONTEXT, SCROLL, KEY_DOWN, KEY_UP, TEXT }
    data class InputEvent(val sequence: Long, val view: Long, val type: InputType, val x: Float, val y: Float,
                          val key: Int, val text: String?)
}
