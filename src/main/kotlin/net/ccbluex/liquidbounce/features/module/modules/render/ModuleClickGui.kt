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
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.SEARCH_CARD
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
            else -> false
        }

    object Snapping : ToggleableValueGroup(this, "Snapping", true) {

        @Suppress("UnusedPrivateProperty", "unused")
        private val gridSize by int("GridSize", 10, 1..100, "px").onChanged {
            EventManager.callEvent(ClickGuiValueChangeEvent(ModuleClickGui))
        }

        init {
            inner.find { it.name == "Enabled" }?.onChanged {
                EventManager.callEvent(ClickGuiValueChangeEvent(ModuleClickGui))
            }
        }
    }

    /**
     * Which category cards the interface shows.
     *
     * This lives on the ClickGUI rather than on the screen because it is a preference, not a layout: it survives
     * reopening the GUI, it is saved with the configuration, and both the flat grid and the world ring read it, so a
     * hidden category is hidden in both modes and never spawns a hologram card.
     *
     * Every card starts hidden. The interface opens on the main card alone, and the player builds the row they want
     * from there: a fresh profile showing nine categories at once is a wall of text nobody asked for.
     */
    internal val categoryVisibility: Map<String, Value<Boolean>>

    /**
     * Where the player dragged each card to, keyed by card tag.
     *
     * The offsets are stored on the module so a reopened GUI puts every card back where the player left it: the row is
     * a workspace, and a workspace that rearranges itself every time it is opened is not one.
     */
    private val cardOffsets = HashMap<String, Pair<Value<Float>, Value<Float>>>()

    init {
        tree(Snapping)

        val group = tree(ValueGroup("Categories"))
        categoryVisibility = ModuleCategories.entries.associate { category ->
            category.tag to group.boolean(category.tag, false).onChanged {
                EventManager.callEvent(ClickGuiValueChangeEvent(ModuleClickGui))
                sync()
            }
        }

        val layout = tree(ValueGroup("Layout"))
        (listOf(SEARCH_CARD) + ModuleCategories.entries.map { it.tag }).forEach { tag ->
            cardOffsets[tag] = layout.float("${tag}X", 0f, -4000f..4000f) to
                layout.float("${tag}Y", 0f, -4000f..4000f)
        }
    }

    /** Stored drag offset of the card [tag], in design units. */
    fun cardOffset(tag: String): Pair<Float, Float> =
        cardOffsets[tag]?.let { (x, y) -> x.get() to y.get() } ?: (0f to 0f)

    /** Records where the player left the card [tag]. */
    fun setCardOffset(tag: String, x: Float, y: Float) {
        val (xValue, yValue) = cardOffsets[tag] ?: return
        xValue.set(x.coerceIn(-4000f, 4000f))
        yValue.set(y.coerceIn(-4000f, 4000f))
        EventManager.callEvent(ClickGuiValueChangeEvent(this))
    }

    /** `true` when [tag]'s card is shown. An unknown tag is shown: a card nobody can hide cannot disappear silently. */
    fun isCategoryVisible(tag: String): Boolean = categoryVisibility[tag]?.get() ?: true

    /** Shows or hides one category card. */
    fun setCategoryVisible(tag: String, visible: Boolean) {
        categoryVisibility[tag]?.set(visible)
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
            if (mc.gui.screen() is NativeClickGuiScreen) {
                mc.gui.setScreen(null)
            } else {
                mc.gui.setScreen(NativeClickGuiScreen())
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

        (mc.gui.screen() as? NativeClickGuiScreen)?.requestRefresh()
    }

    /**
     * Called when the screen has to be rebuilt instead of refreshed.
     */
    fun invalidate() {
        val screen = mc.gui.screen() as? NativeClickGuiScreen ?: return
        screen.requestRefresh()
    }

}
