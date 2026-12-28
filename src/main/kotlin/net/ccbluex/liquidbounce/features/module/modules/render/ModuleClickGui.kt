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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ClickGuiScaleChangeEvent
import net.ccbluex.liquidbounce.event.events.ClickGuiValueChangeEvent
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.integration.screen.nativeui.CLIENT_SETTINGS_PANEL
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.SEARCH_CARD
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.game.isTyping
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.screens.Screen

/**
 * ClickGUI module
 *
 * Shows you an easy-to-use menu to toggle and configure modules.
 *
 * The flat screen uses the bundled theme. WorldSpace uses the native renderer.
 */
@AddonApi
@Suppress("TooManyFunctions")
object ModuleClickGui :
    ClientModule("ClickGUI", ModuleCategories.RENDER, bind = InputConstants.KEY_RSHIFT, disableActivation = true) {

    override val running get() = true

    internal val nativeUiScale: Float
        get() = scale

    internal val nativeSearchAutoFocus: Boolean
        get() = searchBarAutoFocus

    internal var nativeWorldSpace by boolean("WorldSpace", false)

    private enum class WebLayout(override val tag: String) : Tagged {
        PANELS("Panels"), CARD("Card")
    }

    init {
        enumChoice("LayoutMode", WebLayout.PANELS).onChanged {
            EventManager.callEvent(ClickGuiValueChangeEvent(this))
        }
    }

    // Shared by the bundled theme. Keep the seed independent of the current track and the wallpaper.
    internal val themeColor by color("ThemeColor", Color4b.LIQUID_BOUNCE).onChanged {
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }
    internal val monet by boolean("Monet", true).onChanged {
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }
    internal val coldGlass by boolean("ColdGlass", false).onChanged {
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    internal val nativeWorldDistance: Float
        get() = worldDistance

    internal val nativeGridSize: Int
        get() = Snapping.gridSize

    private val worldDistance by float("WorldDistance", 3.2f, 1.5f..6f, "m")

    @Suppress("UnusedPrivateProperty")
    private val scale by float("Scale", 1f, 0.5f..2f).onChanged {
        EventManager.callEvent(ClickGuiScaleChangeEvent(it))
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    @Suppress("UnusedPrivateProperty", "unused")
    private val searchBarAutoFocus by boolean("SearchBarAutoFocus", true).onChanged {
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    val isInSearchBar: Boolean
        get() = when (val screen = mc.gui.screen()) {
            is NativeClickGuiScreen -> screen.isTextInputActive
            is SimpleClickGuiScreen -> screen.isTextInputActive
            is CustomStandaloneMinecraftScreen -> isTyping
            else -> false
        }

    object Snapping : ToggleableValueGroup(this, "Snapping", true) {

        @Suppress("UnusedPrivateProperty", "unused")
        internal val gridSize by int("GridSize", 10, 1..100, "px").onChanged {
            EventManager.callEvent(ClickGuiValueChangeEvent(ModuleClickGui))
        }

        init {
            inner.find { it.name == "Enabled" }?.onChanged {
                EventManager.callEvent(ClickGuiValueChangeEvent(ModuleClickGui))
            }
        }
    }

    /** Which category cards Main has added to the workspace. The key names are retained from the original Main card. */
    internal val categoryVisibility: Map<String, Value<Boolean>>

    /**
     * Where the player dragged each card to, keyed by card tag.
     *
     * The offsets are stored on the module so a reopened GUI puts every card back where the player left it: the row is
     * a workspace, and a workspace that rearranges itself every time it is opened is not one.
     */
    private val cardOffsets = HashMap<String, Pair<Value<Float>, Value<Float>>>()
    private val cardDimensions = HashMap<String, Pair<Value<Float>, Value<Float>>>()
    private val worldCardScales = HashMap<String, Value<Float>>()
    private val panelExpandedStates = HashMap<String, Value<Boolean>>()
    private val moduleExpandedStates = HashMap<String, Value<Boolean>>()
    private lateinit var expandedPanels: ValueGroup
    private lateinit var expandedModules: ValueGroup

    init {
        tree(Snapping)

        val group = tree(ValueGroup("Categories"))
        categoryVisibility = (ModuleCategories.entries.map { it.tag } + CLIENT_SETTINGS_PANEL).associateWith { tag ->
            group.boolean(tag, false).onChanged {
                EventManager.callEvent(ClickGuiValueChangeEvent(ModuleClickGui))
                sync()
            }
        }
        expandedPanels = tree(ValueGroup("ExpandedPanels"))
        expandedModules = tree(ValueGroup("ExpandedModules"))

        val layout = tree(ValueGroup("Layout"))
        (listOf(SEARCH_CARD, CLIENT_SETTINGS_PANEL) + ModuleCategories.entries.map { it.tag }).forEach { tag ->
            cardOffsets[tag] = layout.float("${tag}X", 0f, -4000f..4000f) to
                layout.float("${tag}Y", 0f, -4000f..4000f)
            cardDimensions[tag] = layout.float("${tag}Width", 250f, 200f..520f) to
                layout.float("${tag}Height", 0f, 0f..900f)
            worldCardScales[tag] = layout.float("${tag}WorldScale", 1f, 0.5f..1.8f)
        }
    }

    /** Stored drag offset of the card [tag], in design units. */
    fun cardOffset(tag: String): Pair<Float, Float> =
        cardOffsets[tag]?.let { (x, y) -> x.get() to y.get() } ?: (0f to 0f)

    internal fun cardSize(tag: String): Pair<Float, Float> =
        cardDimensions.getValue(tag).let { (width, height) -> width.get() to height.get() }

    internal fun setCardSize(tag: String, width: Float, height: Float) {
        val (widthValue, heightValue) = cardDimensions.getValue(tag)
        widthValue.set(width)
        heightValue.set(height)
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    internal fun worldCardScale(tag: String): Float = worldCardScales[tag]?.get() ?: 1f

    internal fun setWorldCardScale(tag: String, scale: Float) {
        worldCardScales[tag]?.set(scale)
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    /** Records where the player left the card [tag]. */
    fun setCardOffset(tag: String, x: Float, y: Float) {
        val (xValue, yValue) = cardOffsets[tag] ?: return
        xValue.set(x.coerceIn(-4000f, 4000f))
        yValue.set(y.coerceIn(-4000f, 4000f))
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    /** `true` when Main has added [tag]'s card to the workspace. */
    fun isCategoryVisible(tag: String): Boolean = categoryVisibility[tag]?.get() ?: false

    /** Adds or removes one category card without changing its expanded state. */
    fun setCategoryVisible(tag: String, visible: Boolean) {
        categoryVisibility[tag]?.set(visible)
    }

    fun isPanelExpanded(tag: String): Boolean = panelExpandedStates.getOrPut(tag) {
        expandedPanels.boolean(tag, false)
    }.get()

    fun setPanelExpanded(tag: String, expanded: Boolean) {
        panelExpandedStates.getOrPut(tag) { expandedPanels.boolean(tag, false) }.set(expanded)
    }

    fun isModuleExpanded(name: String): Boolean = moduleExpandedStates.getOrPut(name) {
        expandedModules.boolean(name, false)
    }.get()

    fun setModuleExpanded(name: String, expanded: Boolean) {
        moduleExpandedStates.getOrPut(name) { expandedModules.boolean(name, false) }.set(expanded)
    }

    private val cacheScreen by boolean("Cache", true).onChanged { mc.execute(::invalidate) }
    private var webScreen: CustomStandaloneMinecraftScreen? = null

    @Suppress("unused")
    private val disconnectHandler = handler<DisconnectEvent> {
        webScreen?.close()
        webScreen = null
    }

    /**
     * The bind toggles the screen, not the module state: `disableActivation` pins `enabled` to `false`, so every press
     * arrives here and this decides whether to open or close.
     */
    override fun onEnabled() {
        if (!LiquidBounce.isInitialized || !inGame) {
            return
        }

        mc.execute {
            val current = mc.gui.screen()
            if (current is CustomStandaloneMinecraftScreen) {
                if (!current.isMenu) current.onClose()
                return@execute
            }
            val screen = when {
                current is NativeClickGuiScreen || current is SimpleClickGuiScreen -> null
                nativeWorldSpace && inGame -> NativeClickGuiScreen()
                BrowserBackendManager.isInitialized && !ClientInteropServer.isSkipping -> createWebScreen()
                else -> SimpleClickGuiScreen()
            }
            mc.gui.setScreen(screen)
        }
        super.onEnabled()
    }

    /**
     * Called when module values changed from outside the screen (commands, configs, add-ons).
     */
    fun sync() {
        if (!LiquidBounce.isInitialized) {
            return
        }

        (mc.gui.screen() as? SimpleClickGuiScreen)?.requestRefresh()
        webScreen?.sync()
    }

    /**
     * Called when the screen has to be rebuilt instead of refreshed.
     */
    fun invalidate() {
        (mc.gui.screen() as? SimpleClickGuiScreen)?.requestRefresh()
        val previous = webScreen ?: return
        val wasOpen = mc.gui.screen() === previous
        if (wasOpen) mc.gui.setScreen(null)
        previous.close()
        webScreen = null
        if (wasOpen) mc.gui.setScreen(createWebScreen())
    }

    private fun createWebScreen(): Screen = webScreen ?: runCatching {
        CustomStandaloneMinecraftScreen(cacheScreen).also { if (cacheScreen) webScreen = it }
    }.getOrElse { SimpleClickGuiScreen() }

    internal fun openNativeFallback(screen: CustomStandaloneMinecraftScreen, parent: Screen?) {
        if (webScreen === screen) {
            webScreen = null
            screen.close()
        }
        mc.gui.setScreen(parent ?: SimpleClickGuiScreen())
    }

}
