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
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategory
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import kotlin.math.exp
import net.ccbluex.liquidbounce.integration.screen.nativeui.categoryName

/**
 * The running modules, grouped by category, in one pane at the top right.
 *
 *     MODULES              4
 *     COMBAT
 *     ─────────────────────
 *     │ KillAura
 *     │ AutoArmor
 *     MOVEMENT
 *     ─────────────────────
 *     │ Scaffold
 *
 * One piece of glass with the list inside it. Grouping is what makes the pane readable at a glance: a flat list of
 * eight names says only "these are on", while a grouped one says which part of the client is busy.
 *
 * Colour carries the grouping and nothing else. A category's name, its rule and the bar beside its rows are one hue -
 * combat red, movement blue, world cyan - so the eye can find a group without reading it. The rows themselves stay
 * white: a hue per row, with no meaning behind it, was what made the earlier list look random.
 */
internal object HudArraylist {

    private const val MARGIN = 6f
    private const val PADDING_X = 10f
    private const val PADDING_Y = 9f
    private const val ROW_GAP = 4f
    private const val GROUP_GAP = 5f
    private const val MARKER_WIDTH = HudPaint.MARKER_WIDTH
    private const val MARKER_INSET = 9f
    private const val PANEL_RADIUS = HudPaint.RADIUS_PANEL

    /**
     * Bottom edge of the pane as of the last paint, in GUI units; the notification stack starts below it so the two
     * never overlap whatever the list's height.
     */
    @JvmStatic
    var panelBottom: Float = MARGIN
        private set

    /** How strongly each row is present, keyed by module name, `0..1`. */
    private val presence = HashMap<String, Float>()
    private var lastFrame = 0L

    fun render(paint: HudPaint, now: Long) {
        val delta = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceIn(0f, 0.1f)
        lastFrame = now

        val running = ModuleManager.filter { it.enabled && it.running && !it.hidden }

        // Presence follows the module's state: a disabled module fades out and is dropped once it is gone.
        presence.keys.toList().forEach { name ->
            val target = if (running.any { it.name == name }) 1f else 0f
            presence[name] = approach(presence[name] ?: 0f, target, delta)
        }
        running.forEach { if (!presence.containsKey(it.name)) presence[it.name] = 0f }
        presence.entries.removeIf { it.value <= 0.01f && running.none { module -> module.name == it.key } }

        val groups = running
            .filter { (presence[it.name] ?: 0f) > 0.01f }
            .groupBy { it.category }
            .toList()
            .sortedBy { (category, _) -> category.tag }
        if (groups.isEmpty()) return

        val rowHeight = paint.lineHeight + 4f
        val labelHeight = paint.lineHeight * 0.86f
        val headerHeight = paint.lineHeight * 0.86f

        // The pane is as wide as its longest module name, so the rows share one right edge and the group rules line up.
        val widestRow = groups.maxOf { (_, modules) -> modules.maxOf { paint.width(moduleDisplayName(it.name)) } }
        val widestLabel = groups.maxOf { (category, _) -> paint.width(categoryName(category.tag)) }
        val contentWidth = maxOf(widestRow + MARKER_WIDTH + MARKER_INSET, widestLabel)
        val width = contentWidth + PADDING_X * 2f

        // Whatever does not fit the upper part of the screen is dropped rather than drawn over the notifications.
        val available = paint.screenHeight * 0.56f - PADDING_Y * 2f - headerHeight - 8f
        var used = 0f
        val shown = ArrayList<Pair<ModuleCategory, List<ClientModule>>>()
        for ((category, modules) in groups) {
            val groupHeight = labelHeight + 3f + modules.size * (rowHeight + ROW_GAP) + GROUP_GAP
            if (used + groupHeight > available && shown.isNotEmpty()) break
            shown += category to modules
            used += groupHeight
        }
        if (shown.isEmpty()) return

        val height = PADDING_Y * 2f + headerHeight + 8f + used - GROUP_GAP
        val right = paint.screenWidth - MARGIN
        val left = right - width
        val top = MARGIN
        panelBottom = top + height

        paint.panel(left, top, right, top + height, radius = PANEL_RADIUS)

        val totalRows = shown.sumOf { it.second.size }
        paint.text(ui(Strings.MODULES_HEADING), left + PADDING_X, top + PADDING_Y, HudPaint.INK_MUTED)
        // The count is body-size, not label-size: it is data, and a pane that ends in a tiny number looks unfinished.
        paint.textRight(totalRows.toString(), right - PADDING_X, top + PADDING_Y - 0.5f, HudPaint.INK_SECONDARY)
        paint.divider(left + PADDING_X, right - PADDING_X, top + PADDING_Y + headerHeight + 3f)

        var y = top + PADDING_Y + headerHeight + 8f
        shown.forEach { (category, modules) ->
            val accent = CategoryAccents.accentFor(category.tag)
            // The group name and its rule are the same hue; the rule is always 1px at a fixed 15% so every group has
            // the same weight. Only the hue differs, which is the whole point of colouring a group.
            paint.text(categoryName(category.tag), left + PADDING_X, y, accent.fade(0.85f))
            paint.rule(left + PADDING_X, right - PADDING_X, y + labelHeight + 2f, ruleColor(accent))
            y += labelHeight + 4f

            modules.forEach { module ->
                val present = presence[module.name] ?: 0f
                // A bar rather than a dot: it lines the rows into a column, which is what makes the groups read as
                // one block each. Its height is exactly the text line, so bar and glyphs share a baseline.
                paint.bar(left + PADDING_X, y, paint.lineHeight, accent.fade(present * 0.9f))
                paint.text(
                    moduleDisplayName(module.name), left + PADDING_X + MARKER_INSET, y, HudPaint.INK.fade(present),
                )
                y += rowHeight + ROW_GAP
            }
            y += GROUP_GAP - ROW_GAP
        }
    }

    /**
     * A group's rule in its own hue, weighted so every group reads at the same brightness.
     *
     * A fixed alpha is not enough: pink at 15% is unmistakable and indigo at 15% is nearly invisible, because the two
     * hues carry different luminance. The alpha is therefore solved from the hue itself, which is what makes the rules
     * look like one design instead of one strong line and two accidents.
     */
    private fun ruleColor(accent: Color4b): Color4b {
        val luma = (accent.r * 0.299f + accent.g * 0.587f + accent.b * 0.114f) / 255f
        val alpha = (HudPaint.ACCENT_ALPHA / luma.coerceAtLeast(0.25f)).toInt().coerceIn(6, 0x66)
        return accent.alpha(alpha)
    }

    private fun approach(current: Float, target: Float, delta: Float): Float {
        val speed = if (target > current) 14f else 10f
        return (current + (target - current) * (1f - exp(-speed * delta))).coerceIn(0f, 1f)
    }

}

/**
 * One accent per module category.
 *
 * The same idea as the ClickGUI palette - a single hue at a single alpha - but keyed by category, so a HUD group and
 * the card it belongs to are lit the same way. The hues are the system palette: a red for combat, a blue for movement,
 * a mint for the player, a cyan for the world, an indigo for rendering.
 */
internal object CategoryAccents {

    private val accents = mapOf(
        "COMBAT" to Color4b(0xFFFF375F.toInt()),
        "MOVEMENT" to Color4b(0xFF0A84FF.toInt()),
        "PLAYER" to Color4b(0xFF32D74B.toInt()),
        "WORLD" to Color4b(0xFF40C8E0.toInt()),
        "RENDER" to Color4b(0xFF5E5CE6.toInt()),
        "MISC" to Color4b(0xFFFF9F0A.toInt()),
        "EXPLOIT" to Color4b(0xFFBF5AF2.toInt()),
        "FUN" to Color4b(0xFFFFD60A.toInt()),
    )

    fun accentFor(category: String): Color4b = accents[category.uppercase()] ?: Color4b(0xFF8E8E93.toInt())

}
