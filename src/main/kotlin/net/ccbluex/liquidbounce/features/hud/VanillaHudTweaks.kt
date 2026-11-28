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

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.addon.AddonApi

/**
 * The vanilla HUD elements the client may hide or reshape.
 *
 * These used to be theme settings: a web theme declared which parts of the vanilla HUD it wanted out of the way,
 * and the mixins asked the theme manager. Themes are gone, so each tweak is a plain option of the HUD module -
 * same behaviour, one place to configure it, and the mixins ask [VanillaHudTweaks] instead of a browser.
 */
@AddonApi
enum class VanillaHudTweak {
    /** Draw the hotbar as items only, after the overlay has been painted. */
    TWEAK_HOTBAR,
    DISABLE_CROSSHAIR,
    DISABLE_SCOREBOARD,
    DISABLE_STATUS_BAR,
    DISABLE_EXP_BAR,
    DISABLE_HELD_ITEM_TOOL_TIP,
    DISABLE_OVERLAY_MESSAGE,
    DISABLE_STATUS_EFFECT_OVERLAY,
    DISABLE_LOCATOR_BAR,
    DISABLE_SUBTITLE_OVERLAY,
}

/**
 * The tweak switches themselves, hung under the HUD module so they travel with the configuration that uses them.
 *
 * A mixin may be evaluated before the module tree is built, so an unknown state is `false`: with no configuration the
 * vanilla HUD is left exactly as the game drew it.
 */
internal object VanillaHudTweaks : ValueGroup("VanillaHud") {

    fun isEnabled(tweak: VanillaHudTweak): Boolean = when (tweak) {
        VanillaHudTweak.TWEAK_HOTBAR -> hotbar
        VanillaHudTweak.DISABLE_CROSSHAIR -> crosshair
        VanillaHudTweak.DISABLE_SCOREBOARD -> scoreboard
        VanillaHudTweak.DISABLE_STATUS_BAR -> statusBar
        VanillaHudTweak.DISABLE_EXP_BAR -> expBar
        VanillaHudTweak.DISABLE_HELD_ITEM_TOOL_TIP -> heldItemTooltip
        VanillaHudTweak.DISABLE_OVERLAY_MESSAGE -> overlayMessage
        VanillaHudTweak.DISABLE_STATUS_EFFECT_OVERLAY -> statusEffects
        VanillaHudTweak.DISABLE_LOCATOR_BAR -> locatorBar
        VanillaHudTweak.DISABLE_SUBTITLE_OVERLAY -> subtitleOverlay
    }

    // Every switch is off unless the player asks for it: hiding a part of the vanilla HUD by default would surprise
    // anyone who just installed the client.

    private val hotbar by boolean("TweakHotbar", false)
    private val crosshair by boolean("HideCrosshair", false)
    private val scoreboard by boolean("HideScoreboard", false)
    private val statusBar by boolean("HideStatusBar", false)
    private val expBar by boolean("HideExpBar", false)
    private val heldItemTooltip by boolean("HideHeldItemTooltip", false)
    private val overlayMessage by boolean("HideOverlayMessage", false)
    private val statusEffects by boolean("HideStatusEffects", false)
    private val locatorBar by boolean("HideLocatorBar", false)
    private val subtitleOverlay by boolean("HideSubtitleOverlay", false)

}
