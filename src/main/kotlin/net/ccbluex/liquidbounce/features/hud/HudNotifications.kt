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

import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.screen.nativeui.Strings
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.integration.screen.nativeui.ui
import net.ccbluex.liquidbounce.render.engine.type.Color4b

/**
 * What the client reports, as a stack of glass cards in the lower right corner.
 *
 * A notification is pushed by [NotificationEvent]; it slides in from the edge, holds while its timer runs and then
 * fades out, and the ones behind it move up to fill the gap. The queue is small and bounded - a longer burst keeps the
 * newest - so a misbehaving module cannot fill the screen.
 *
 * The severity is one accent on the card's leading edge, never a coloured panel: the material stays glass, the light
 * says what happened.
 */
internal object HudNotifications {

    private const val MARGIN_RIGHT = 6f
    // The hotbar owns the centre of the bottom edge; the notification stack sits above the bottom right corner, clear
    // of the hotbar and clear of the module pane at the top of the same side.
    private const val MARGIN_BOTTOM = 8f
    private const val GAP = 3f

    /** Space between a card's title and its message; a notice with two tight lines reads as a block of text. */
    private const val LINE_GAP = 3f
    private const val PADDING_X = 12f
    private const val PADDING_Y = 6f
    private const val WIDTH = 168f
    private const val SLIDE_MILLIS = 220f

    /** Kept clear of the hotbar, which owns the centre of the bottom edge. */
    private const val HOTBAR_CLEARANCE = 34f

    /** Space between the module pane and the first card. */
    private const val PANE_GAP = 8f

    private class Entry(
        val title: String,
        val message: String,
        val severity: NotificationEvent.Severity,
        val born: Long,
    ) {
        /** `0..1` how far the card has slid in; driven by the clock so it looks the same at any frame rate. */
        var slide: Float = 0f
    }

    private val entries = ArrayDeque<Entry>()

    fun push(title: String, message: String, severity: NotificationEvent.Severity) {
        val settings = ModuleHud.notificationSettings
        val localizedTitle = when (severity) {
            NotificationEvent.Severity.ENABLED -> ui(Strings.ENABLED)
            NotificationEvent.Severity.DISABLED -> ui(Strings.DISABLED)
            else -> title
        }
        val localizedMessage = when (severity) {
            NotificationEvent.Severity.ENABLED, NotificationEvent.Severity.DISABLED -> moduleDisplayName(message)
            else -> message
        }
        entries.addLast(Entry(localizedTitle, localizedMessage, severity, System.currentTimeMillis()))
        while (entries.size > settings.maximum) entries.removeFirst()
    }

    fun render(paint: HudPaint, now: Long) {
        if (entries.isEmpty()) return
        val settings = ModuleHud.notificationSettings
        val lifetime = settings.duration.toLong()
        entries.removeIf { now - it.born > lifetime + SLIDE_MILLIS.toLong() }

        // The stack hangs directly under the module pane: two panes on one side, one above the other, so the right
        // edge reads as a column and the lower left stays free for chat.
        val lowest = paint.screenHeight - MARGIN_BOTTOM - HOTBAR_CLEARANCE
        var cursor = (HudArraylist.panelBottom + PANE_GAP).coerceAtMost(lowest - CARD_HEIGHT)
        entries.toList().takeLast(MAX_VISIBLE).asReversed().forEach { entry ->
            if (cursor + CARD_HEIGHT > lowest) return@forEach
            val age = now - entry.born
            // Slide in on arrival, slide out on expiry: the card never pops, it arrives and leaves.
            val target = when {
                age < SLIDE_MILLIS -> age / SLIDE_MILLIS
                age > lifetime -> 1f - ((age - lifetime) / SLIDE_MILLIS).coerceIn(0f, 1f)
                else -> 1f
            }
            entry.slide = target.coerceIn(0f, 1f)
            val present = ease(entry.slide)
            if (present <= 0.01f) return@forEach

            val titleHeight = paint.lineHeight
            val messageHeight = paint.lineHeight * 0.88f
            val top = cursor
            val bottom = top + CARD_HEIGHT
            val right = paint.screenWidth - MARGIN_RIGHT + (1f - present) * 18f
            val left = right - WIDTH

            // A notification is temporary information, so it is brighter than the module pane: same material, more
            // opacity. That difference in weight is what gives the screen an order to read in.
            paint.panel(left, top, right, bottom, radius = HudPaint.RADIUS_CARD, tint = CARD_TINT)
            // The severity is one accent bar at the leading edge, never a coloured panel. Same width, radius and
            // length rule as every other bar in the HUD.
            paint.bar(left + PADDING_X - 4f, top + PADDING_Y, CARD_HEIGHT - PADDING_Y * 2f,
                severityColor(entry.severity).fade(present))
            // The time the card has left, as a line that drains along its bottom edge.
            if (age <= lifetime) {
                val remaining = 1f - ((age - lifetime) / SLIDE_MILLIS).coerceIn(0f, 1f)
                paint.rule(left + 8f, left + 8f + (WIDTH - 16f) * remaining, bottom - 2f,
                    severityColor(entry.severity).fade(present * 0.5f))
            }
            // Two lines, measured as one block and centred in the card, so the card never looks top-heavy.
            val blockHeight = titleHeight + LINE_GAP + messageHeight
            val textTop = top + (CARD_HEIGHT - blockHeight) / 2f
            // The text column clears the bar by ten units, which is what stops the title from looking glued to it.
            val textLeft = left + PADDING_X + 6f
            paint.text(entry.title, textLeft, textTop, HudPaint.INK.fade(present))
            paint.text(paint.fit(entry.message, WIDTH - PADDING_X - 10f), textLeft,
                textTop + titleHeight + LINE_GAP, HudPaint.INK_SECONDARY.fade(present))

            cursor = bottom + GAP
        }
    }

    /** Height of one card, so the stack can be placed without measuring every entry first. */
    private const val CARD_HEIGHT = 38f

    /** A card is a step brighter than the module pane; it is on screen for four seconds, not for the session. */
    private val CARD_TINT = Color4b(0xE61A1F29.toInt())

    /** How many cards may be on screen at once; more than two is a wall, not a notice. */
    private const val MAX_VISIBLE = 2

    private fun severityColor(severity: NotificationEvent.Severity): Color4b = when (severity) {
        NotificationEvent.Severity.SUCCESS, NotificationEvent.Severity.ENABLED -> Color4b(0xFF32D74B.toInt())
        NotificationEvent.Severity.ERROR -> Color4b(0xFFFF453A.toInt())
        NotificationEvent.Severity.DISABLED -> Color4b(0xFF8E8E93.toInt())
        NotificationEvent.Severity.INFO -> Color4b(0xFF0A84FF.toInt())
    }

    /** Soft ease-out so the slide settles instead of stopping dead. */
    private fun ease(t: Float): Float = 1f - (1f - t) * (1f - t)
}
