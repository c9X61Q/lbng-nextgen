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
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ClickGuiScaleChangeEvent
import net.ccbluex.liquidbounce.event.events.ClickGuiValueChangeEvent
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.integration.screen.nativeui.CLIENT_SETTINGS_PANEL
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.SEARCH_CARD
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc

/**
 * ClickGUI module
 *
 * Shows you an easy-to-use menu to toggle and configure modules.
 *
 * The native screen is the primary interface. [sync] and [invalidate] remain because commands, add-ons and
 * the configuration system call them when they change module state from outside the screen.
 */
@AddonApi
object ModuleClickGui :
    ClientModule("ClickGUI", ModuleCategories.RENDER, bind = InputConstants.KEY_RSHIFT, disableActivation = true) {

    override val running get() = true

    internal val nativeUiScale: Float
        get() = scale

    internal val nativeSearchAutoFocus: Boolean
        get() = searchBarAutoFocus

    internal var nativeWorldSpace by boolean("WorldSpace", false)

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

    /**
     * Kept for configuration compatibility; the native screen keeps its own layout state either way.
     */
    @Suppress("UnusedPrivateProperty", "unused")
    private val cacheScreen by boolean("Cache", true)

    /**
     * The bind toggles the screen, not the module state: `disableActivation` pins `enabled` to `false`, so every press
     * arrives here and this decides whether to open or close.
     */
    override fun onEnabled() {
        if (!LiquidBounce.isInitialized || !inGame) {
            return
        }

        mc.execute {
            if (mc.gui.screen() is NativeClickGuiScreen || mc.gui.screen() is SimpleClickGuiScreen) {
                mc.gui.setScreen(null)
            } else if (nativeWorldSpace && mc.level != null) {
                mc.gui.setScreen(NativeClickGuiScreen())
            } else {
                mc.gui.setScreen(SimpleClickGuiScreen())
            }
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
    }

    /**
     * Called when the screen has to be rebuilt instead of refreshed.
     */
    fun invalidate() {
        (mc.gui.screen() as? SimpleClickGuiScreen)?.requestRefresh()
    }

}
