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

import net.ccbluex.liquidbounce.integration.screen.nativeui.Strings
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.integration.screen.nativeui.ui
import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.render.engine.type.Color4b

/**
 * The keybind pane, low on the left edge.
 *
 * It is the quietest layer of the HUD, and it behaves like one: the pane is small, it carries the wordmark at the head
 * and one row per bound module under it, and after [HOLD_MILLIS] it fades to a single hint line and stays there. A
 * keybind list is something a player reads once when they wonder what a key was; it is not something that deserves a
 * third of the screen for a whole session, which is what a permanent panel in that corner amounted to.
 *
 * The wordmark is the light artwork: it sits on dark glass, so white type is what reads, and the brand blue pill keeps
 * the only saturated colour on the pane.
 */
internal object HudKeybinds {

    private const val MARGIN = 6f
    private const val PADDING_X = 10f
    private const val PADDING_Y = 8f
    private const val ROW_GAP = 3f
    private const val MARKER_INSET = 9f
    private const val KEY_GAP = 16f

    /** Drawn width of the wordmark, in GUI units; the height keeps its aspect. */
    private const val LOGO_WIDTH = 54f

    /** Once the list has faded, only the mark is left, at this width and this opacity. */
    private const val MARK_WIDTH = 40f
    private const val MARK_OPACITY = 0.62f
    private const val LOGO_ASPECT = HudPaint.TEXTURE_HEIGHT.toFloat() / HudPaint.TEXTURE_WIDTH

    /** How long the full list stays on screen after the client starts. */
    private const val HOLD_MILLIS = 6000f

    /** A gap in painting longer than this means the HUD was away, so the greeting starts again. */
    private const val RESTART_GAP_MILLIS = 1000L
    private const val FADE_MILLIS = 700f

    private var openedAt = 0L
    private var lastFrame = 0L

    /** `true` once the pane has collapsed to its wordmark; read by the game test that pins the fade. */
    @JvmStatic
    var collapsed: Boolean = false
        private set

    fun render(paint: HudPaint, now: Long) {
        // The pane is a greeting for the session, so its clock restarts whenever the HUD comes back after a gap - a
        // world join, a menu - instead of running once from the first frame of the process.
        if (openedAt == 0L || now - lastFrame > RESTART_GAP_MILLIS) openedAt = now
        lastFrame = now
        val rows = ModuleManager
            .filter { !it.hidden && it.bind.boundKey != InputConstants.UNKNOWN }
            .sortedBy { it.name }
            .map { module ->
                val key = module.bind.boundKey.displayName.string.uppercase()
                val name = moduleDisplayName(module.name)
                Row(module, key, paint.width(name), paint.width(key))
            }
        if (rows.isEmpty()) return

        // After the hold the pane collapses to its wordmark: the list is still one press away in the ClickGUI, and the
        // corner belongs to the game again.
        val age = (now - openedAt).toFloat()
        collapsed = false
        val presence = (1f - (age - HOLD_MILLIS) / FADE_MILLIS).coerceIn(0f, 1f)
        if (presence <= 0f) {
            collapsed = true
            // Collapsed: the wordmark alone, low in the corner. It is the client's name, not an interface, so it stays
            // without a pane behind it and without competing with anything.
            paint.logo(MARGIN + 2f, (paint.screenHeight - MARK_WIDTH * LOGO_ASPECT) / 2f,
                MARK_WIDTH, MARK_WIDTH * LOGO_ASPECT, Color4b.WHITE.fade(MARK_OPACITY))
            return
        }

        val rowHeight = paint.lineHeight + 4f
        val labelHeight = paint.lineHeight * 0.86f
        val logoHeight = LOGO_WIDTH * LOGO_ASPECT

        val widestRow = rows.maxOf { it.nameWidth + it.keyWidth + KEY_GAP + MARKER_INSET }
        val width = maxOf(widestRow, LOGO_WIDTH) + PADDING_X * 2f
        val height = PADDING_Y * 2f + logoHeight + 8f + labelHeight + 7f +
            rows.size * (rowHeight + ROW_GAP) - ROW_GAP

        val left = MARGIN
        // Low on the left edge, clear of the chat line and the hotbar.
        // Vertically centred on the left edge: the bottom of that column belongs to chat, and the top to nothing the
        // player looks at while walking.
        val top = ((paint.screenHeight - height) / 2f).coerceAtLeast(MARGIN)
        val right = left + width
        val bottom = top + height

        paint.panel(left, top, right, bottom, radius = HudPaint.RADIUS_PANEL, tint = HudPaint.GLASS_TINT.fade(presence))

        paint.logo(left + PADDING_X, top + PADDING_Y, LOGO_WIDTH, logoHeight, Color4b.WHITE.fade(presence))

        val titleY = top + PADDING_Y + logoHeight + 8f
        paint.text(ui(Strings.KEYBINDS_HEADING), left + PADDING_X, titleY, HudPaint.INK_MUTED.fade(presence))
        paint.textRight(rows.size.toString(), right - PADDING_X, titleY - 0.5f,
            HudPaint.INK_SECONDARY.fade(presence))
        paint.divider(left + PADDING_X, right - PADDING_X, titleY + labelHeight + 3f)

        var y = titleY + labelHeight + 7f
        rows.forEach { row ->
            val active = row.module.running
            paint.bar(left + PADDING_X, y, paint.lineHeight,
                if (active) HudPaint.ACCENT.fade(presence * 0.9f) else HudPaint.INK_MUTED.fade(presence * 0.35f))
            paint.text(moduleDisplayName(row.module.name), left + PADDING_X + MARKER_INSET, y,
                (if (active) HudPaint.INK else HudPaint.INK_SECONDARY).fade(presence))
            paint.textRight(row.key, right - PADDING_X, y, HudPaint.INK_MUTED.fade(presence))
            y += rowHeight + ROW_GAP
        }
    }

    /** One row of the pane: the module, its key, and the widths measured once for the layout. */
    private class Row(
        val module: ClientModule,
        val key: String,
        val nameWidth: Float,
        val keyWidth: Float,
    )

}
