/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.companion

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.integration.backend.BrowserBackend
import net.ccbluex.liquidbounce.integration.backend.BrowserTexture
import net.ccbluex.liquidbounce.integration.backend.browser.Browser
import net.ccbluex.liquidbounce.integration.backend.browser.BrowserRenderer
import net.ccbluex.liquidbounce.integration.backend.browser.BrowserSettings
import net.ccbluex.liquidbounce.integration.backend.browser.BrowserState
import net.ccbluex.liquidbounce.integration.backend.browser.BrowserViewport
import net.ccbluex.liquidbounce.integration.backend.input.InputAcceptor
import net.ccbluex.liquidbounce.integration.backend.input.InputHandler
import net.ccbluex.liquidbounce.integration.backend.input.InputListener
import net.ccbluex.liquidbounce.integration.companion.CompanionSession.InputType
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.task.TaskManager
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.render.textureSetup
import net.minecraft.client.renderer.texture.DynamicTexture
import kotlin.math.roundToInt

/** Runs the same bundled pages as Wry, with WebView in the paired Android process. */
internal class CompanionBackend : BrowserBackend {
    override val browsers = mutableListOf<CompanionBrowser>()
    override val supportsIncognito = false
    override var isInitialized = false
        private set

    override fun makeDependenciesAvailable(taskManager: TaskManager, whenAvailable: () -> Unit) = whenAvailable()
    override fun start() { isInitialized = true }

    override fun stop() {
        isInitialized = false
        CompanionSession.stop()
    }

    override fun release() {
        browsers.toList().forEach { it.close() }
        stop()
    }

    override fun update() = browsers.forEach { it.pump() }

    override fun createBrowser(
        url: String,
        position: BrowserViewport,
        settings: BrowserSettings,
        priority: Short,
        incognito: Boolean,
        inputAcceptor: InputAcceptor?,
    ): CompanionBrowser {
        require(!incognito) { "Companion only supports bundled pages" }
        val type = CustomScreenType.entries.first { ThemeManager.pageUrl(it) == url }
        return CompanionBrowser(type, position, priority, inputAcceptor) { browsers.remove(it) }.also(browsers::add)
    }
}

internal class CompanionBrowser(
    private val type: CustomScreenType,
    override var viewport: BrowserViewport,
    override var priority: Short,
    acceptor: InputAcceptor?,
    private val remove: (CompanionBrowser) -> Unit,
) : Browser, InputHandler {
    private var view: CompanionSession.Viewport? = null
    private var image: DynamicTexture? = null
    private var dragging = false
    private val renderer = BrowserRenderer(this)
    override val inputListener = acceptor?.let { InputListener(this, this, it) }
    override val isIncognito = false
    override var isInitialized = true
        private set
    override var visible = true
    override var url: String
        get() = ThemeManager.pageUrl(type)
        set(value) { require(value == url) { "Companion cannot navigate outside the selected theme page" } }
    override val state: BrowserState
        get() = if (texture == null) BrowserState.Loading else BrowserState.Stateless
    override var texture: BrowserTexture? = null
        private set

    fun pump() {
        val w = viewport.width
        val h = viewport.height
        if (!visible || w <= 0 || h <= 0) {
            if (view != null) detach()
            return
        }
        val active = view
        if (active == null || !active.matches(w, h) || CompanionSession.viewport(active.id) !== active) {
            if (active != null) detach()
            view = CompanionSession.show(type, w, h)
        }
        if (!CompanionSession.connected) {
            texture = null
            return
        }
        val frame = CompanionSession.takeFrame(checkNotNull(view).id) ?: return
        val current = image
        if (current == null || current.pixels?.width != frame.width || current.pixels?.height != frame.height) {
            current?.close()
            image = DynamicTexture({ "Companion " + type.routeName }, frame)
        } else {
            current.pixels = frame
            current.upload()
        }
        texture = BrowserTexture(checkNotNull(image).textureSetup, frame.width, frame.height, bgra = false)
    }

    private fun detach() {
        view?.let { CompanionSession.hide(it.id) }
        view = null
        texture = null
        dragging = false
    }

    override fun update(width: Int, height: Int) {
        if (viewport.fullScreen) viewport = viewport.copy(width = width, height = height)
    }

    override fun invalidate() = Unit
    override fun toString() = "CompanionBrowser($type, $viewport)"
    override fun forceReload() = reload()
    override fun reload() = detach()
    override fun goForward() = Unit
    override fun goBack() = Unit
    override fun close() {
        if (!isInitialized) return
        isInitialized = false
        inputListener?.close()
        renderer.close()
        detach()
        image?.close()
        image = null
        remove(this)
    }

    private fun pointer(type: InputType, x: Double, y: Double, key: Int = 0) {
        val target = view ?: return
        CompanionSession.input(target, type, (x / viewport.width).toFloat().coerceIn(0f, 1f),
            (y / viewport.height).toFloat().coerceIn(0f, 1f), key)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, mouseButton: Int) {
        when (mouseButton) {
            InputConstants.MOUSE_BUTTON_LEFT -> {
                dragging = true
                pointer(InputType.DOWN, mouseX, mouseY)
            }
            InputConstants.MOUSE_BUTTON_RIGHT -> pointer(InputType.CONTEXT, mouseX, mouseY)
        }
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, mouseButton: Int) {
        if (mouseButton != InputConstants.MOUSE_BUTTON_LEFT || !dragging) return
        dragging = false
        pointer(InputType.UP, mouseX, mouseY)
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) =
        pointer(if (dragging) InputType.MOVE else InputType.HOVER, mouseX, mouseY)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, delta: Double) =
        pointer(InputType.SCROLL, mouseX, mouseY, (delta * 120).roundToInt())

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int) {
        view?.let { CompanionSession.input(it, InputType.KEY_DOWN, key = keyCode) }
    }

    override fun keyReleased(keyCode: Int, scanCode: Int, modifiers: Int) {
        view?.let { CompanionSession.input(it, InputType.KEY_UP, key = keyCode) }
    }

    override fun charTyped(codepoint: Int) {
        view?.let { CompanionSession.input(it, InputType.TEXT, text = Character.toString(codepoint)) }
    }
}
