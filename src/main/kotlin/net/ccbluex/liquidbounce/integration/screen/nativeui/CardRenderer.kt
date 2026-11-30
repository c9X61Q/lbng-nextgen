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

import net.ccbluex.liquidbounce.config.types.RangedValue
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategory
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import kotlin.math.min
import kotlin.math.sin

/**
 * Layout of one category card, in design units.
 *
 * A card is a fixed design surface; the flat mode scales it to the window and the world mode puts it on a plane at a
 * fixed distance, so both share one layout and one set of hit tests. The numbers are the spacing of a system list: a
 * roomy header, rows tall enough to hit with a finger, and margins wide enough that the glass rim has room to be seen.
 */
internal object CardLayout {
    const val CARD_WIDTH = 248f

    /**
     * The card height a world-space card keeps. The flat mode stretches its cards to the window height instead, so
     * this is the *design* height: content is laid out against it and the stretched card shows more of the same
     * list rather than a taller version of it.
     */
    const val CARD_HEIGHT = 320f
    const val HEADER_HEIGHT = 60f
    const val MODULE_ROW_HEIGHT = 38f
    const val SETTING_ROW_HEIGHT = 42f
    const val RESET_ROW_HEIGHT = 26f
    const val CARD_RADIUS = LiquidGlass.RADIUS_CARD
    const val PADDING = 16f

    /** Space a setting's control needs on the right of its row. */
    const val CONTROL_LEFT_FRACTION = 0.44f

    /** Vertical scroll viewport of a card. */
    const val VIEWPORT_TOP = HEADER_HEIGHT

    /** Room left under the viewport for the card's own rim. */
    const val VIEWPORT_INSET = 12f

    /**
     * Type steps, as multipliers of a vanilla text line.
     *
     * These are not decorative: a stem thinner than a screen pixel washes out into grey however good the glyph
     * rasteriser is, so body type is kept at the size vanilla text has. The steps exist so every card scales its type
     * the same way, instead of each label picking its own number.
     *
     * A step of 1 is one vanilla *line*, and this face's letters are about three quarters of its line, so body type
     * needs more than 1 to end up at the size vanilla draws its own letters.
     */
    const val TYPE_TITLE = 1.9f
    const val TYPE_BODY = 1.5f
    const val TYPE_LABEL = 1.42f
    const val TYPE_META = 1.32f

    val VIEWPORT_BOTTOM: Float get() = CARD_HEIGHT - VIEWPORT_INSET
    val VIEWPORT_HEIGHT: Float get() = VIEWPORT_BOTTOM - VIEWPORT_TOP
}

/** A row a pointer landed on: a module row, a setting row or the reset row under an expanded module. */
internal sealed class CardRow {
    data class Module(val module: ClientModule) : CardRow()
    data class Setting(val value: Value<*>) : CardRow()
    data class Reset(val module: ClientModule) : CardRow()
}

/**
 * Paints one category card.
 *
 * Shared verbatim by the flat mode and the holographic mode, because it draws against a [CardCanvas] instead of a
 * screen: the only thing that changes between them is which canvas is handed in. The material itself comes from
 * [LiquidGlass], so a card looks like the same object whether it is floating on the screen or hanging in the world.
 *
 * Interaction state arrives as numbers rather than booleans - [rowHover], [rowPress] - so a row can fade in under the
 * pointer instead of switching, and the painter never needs to know how the animation is driven.
 */
// The one painter for every card in the interface - category, settings, choice and the world variants - plus their hit
// tests. The hit tests live beside the paint calls they mirror, which is the only way the two cannot drift apart.
@Suppress("TooManyFunctions", "LargeClass")
internal class CardRenderer {

    data class RowHit(val module: ClientModule, val top: Float)

    /**
     * Height the card currently being drawn is laid out in, in design units.
     *
     * The flat mode stretches a card to the window, so the module list gets the height it is given rather than the
     * designed one; the world mode leaves it at [CardLayout.CARD_HEIGHT]. Everything below reads the viewport from
     * this, so one painter serves both without a second layout.
     */
    private var cardHeight = CardLayout.CARD_HEIGHT

    private val viewportBottom: Float get() = cardHeight - CardLayout.VIEWPORT_INSET
    private val viewportHeight: Float get() = viewportBottom - CardLayout.VIEWPORT_TOP

    /**
     * Draws the card.
     *
     * @param height design-space height of the card; the flat mode passes the window's height in card units.
     * @param opacity overall fade, for the entrance of the whole card.
     */
    @Suppress("LongParameterList", "LongMethod", "CognitiveComplexMethod")
    fun draw(
        canvas: CardCanvas,
        category: ModuleCategory,
        modules: List<ClientModule>,
        selected: ClientModule?,
        settings: List<Value<*>>,
        scrollOffset: Float,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        time: Long,
        tokens: LiquidGlassTokens = LiquidGlass.Light,
        hoverMix: Float = 0f,
        pressMix: Float = 0f,
        selectionMix: Float = 1f,
        elevation: Float = 1.4f,
        height: Float = CardLayout.CARD_HEIGHT,
    ) {
        cardHeight = height.coerceAtLeast(CardLayout.VIEWPORT_TOP + CardLayout.MODULE_ROW_HEIGHT)
        val accent = ClickGuiPalette.accentFor(category.tag)

        // The card is the outermost glass: the highest elevation, so it casts the widest ambient field.
        LiquidGlass.surface(
            canvas, 0f, 0f, CardLayout.CARD_WIDTH, cardHeight,
            CardLayout.CARD_RADIUS, tokens, opacity, elevation, accent,
        )

        drawHeader(canvas, category, modules.size, accent, opacity, time, tokens)

        canvas.clip(CardLayout.PADDING, CardLayout.VIEWPORT_TOP,
            CardLayout.CARD_WIDTH - CardLayout.PADDING, viewportBottom) {
            var y = CardLayout.VIEWPORT_TOP - scrollOffset
            val pointerX = pointer?.first
            val pointerY = pointer?.second

            modules.forEach { module ->
                val rowTop = y
                val rowBottom = y + CardLayout.MODULE_ROW_HEIGHT
                if (rowBottom >= CardLayout.VIEWPORT_TOP && rowTop <= viewportBottom) {
                    val inside = pointerX != null && pointerY != null && pointerY in rowTop..rowBottom &&
                        pointerX in CardLayout.PADDING..(CardLayout.CARD_WIDTH - CardLayout.PADDING)
                    drawModuleRow(
                        canvas, module, rowTop, opacity, accent, time, tokens,
                        hover = if (inside) hoverMix else 0f,
                        press = if (inside) pressMix else 0f,
                    )
                }
                y = rowBottom

                if (selected == module) {
                    settings.forEach { value ->
                        val settingTop = y
                        val settingBottom = y + CardLayout.SETTING_ROW_HEIGHT
                        if (settingBottom >= CardLayout.VIEWPORT_TOP && settingTop <= viewportBottom) {
                            val inside = pointerX != null && pointerY != null &&
                                pointerY in settingTop..settingBottom &&
                                pointerX in CardLayout.PADDING..(CardLayout.CARD_WIDTH - CardLayout.PADDING)
                            drawSettingRow(
                                canvas, value, settingTop, opacity, accent, tokens,
                                hover = if (inside) hoverMix else 0f,
                                press = if (inside) pressMix else 0f,
                                revealed = selectionMix,
                            )
                        }
                        y = settingBottom
                    }
                    val resetTop = y
                    if (resetTop + CardLayout.RESET_ROW_HEIGHT >= CardLayout.VIEWPORT_TOP &&
                        resetTop <= viewportBottom
                    ) {
                        val inside = pointerX != null && pointerY != null &&
                            pointerY in resetTop..(resetTop + CardLayout.RESET_ROW_HEIGHT)
                        drawResetRow(
                            canvas, resetTop, opacity, accent, tokens,
                            hover = if (inside) hoverMix else 0f,
                            press = if (inside) pressMix else 0f,
                            revealed = selectionMix,
                        )
                    }
                    y += CardLayout.RESET_ROW_HEIGHT
                }
            }
        }

        drawScrollbar(canvas, scrollOffset, contentHeight(modules, selected, settings), opacity, tokens)
    }

    private fun drawHeader(
        canvas: CardCanvas,
        category: ModuleCategory,
        count: Int,
        accent: Color4b,
        opacity: Float,
        time: Long,
        tokens: LiquidGlassTokens,
    ) {
        val left = CardLayout.PADDING
        val titleY = 16f

        // The category name, in the accent hue rather than a gradient: one light, one meaning.
        canvas.text(categoryName(category.tag), left, titleY, tokens.text.fade(opacity), CardLayout.TYPE_TITLE)
        canvas.text(ui(Strings.MODULE_COUNT, count), left, titleY + 22f, tokens.textMuted.fade(opacity * 0.9f),
            CardLayout.TYPE_META)

        // A live meter instead of an icon: the shape of the bars is driven by time, and the accent only tints them.
        val bars = FloatArray(5) { index ->
            val phase = (time % 3200L) / 3200f * TAU + index * 0.9f
            (0.55f + 0.45f * sin(phase)) * 0.9f
        }
        meters(canvas, CardLayout.CARD_WIDTH - CardLayout.PADDING - METER_WIDTH, 24f, METER_WIDTH, 15f,
            bars, accent, opacity * 0.85f)

        // A divider that fades at both ends, so the header reads as a separate zone without a box.
        LiquidGlass.divider(canvas, left, CardLayout.CARD_WIDTH - CardLayout.PADDING, HEADER_DIVIDER, tokens, opacity)
    }

    private fun meters(
        canvas: CardCanvas,
        left: Float,
        bottom: Float,
        width: Float,
        height: Float,
        values: FloatArray,
        color: Color4b,
        opacity: Float,
    ) {
        if (values.isEmpty() || width <= 0f) return
        val gap = 2.6f
        val barWidth = ((width - gap * (values.size - 1)) / values.size).coerceAtLeast(1f)
        values.forEachIndexed { index, value ->
            val weight = value.coerceIn(0f, 1f)
            val alpha = (255 * (0.28f + 0.72f * weight) * opacity).toInt().coerceIn(0, 255)
            if (alpha <= 0) return@forEachIndexed
            val barHeight = (height * (0.22f + 0.78f * weight)).coerceAtLeast(1f)
            val x = left + index * (barWidth + gap)
            canvas.roundedRect(x, bottom - barHeight, x + barWidth, bottom, barWidth / 2f,
                color.alpha(alpha), outline = Color4b.TRANSPARENT)
        }
    }

    @Suppress("LongParameterList")
    private fun drawModuleRow(
        canvas: CardCanvas,
        module: ClientModule,
        y: Float,
        opacity: Float,
        accent: Color4b,
        time: Long,
        tokens: LiquidGlassTokens,
        hover: Float,
        press: Float,
    ) {
        val left = CardLayout.PADDING
        val right = CardLayout.CARD_WIDTH - CardLayout.PADDING
        val bottom = y + CardLayout.MODULE_ROW_HEIGHT - 4f

        // An enabled row is a lit pane in the accent's own alpha, not a coloured block; a hovered row lifts instead.
        if (module.enabled) {
            LiquidGlass.surface(
                canvas, left, y, right, bottom, LiquidGlass.RADIUS_ROW, tokens,
                opacity = opacity * (0.85f + 0.15f * press), elevation = 0.35f, accent = accent,
                interactive = 0.25f,
            )
            canvas.roundedRect(left, y, right, bottom, LiquidGlass.RADIUS_ROW, accent.fade(opacity * 0.16f),
                fillBottom = accent.fade(opacity * 0.05f), outline = Color4b.TRANSPARENT)
        } else if (hover > 0.01f) {
            LiquidGlass.surface(
                canvas, left, y, right, bottom, LiquidGlass.RADIUS_ROW, tokens,
                opacity = opacity * hover, elevation = 0.5f, interactive = 0.5f * press.coerceAtLeast(0.4f),
            )
        }

        // State is a light: a lit dot that breathes when on, a hollow ring when off.
        if (module.enabled) {
            val pulse = 0.78f + 0.22f * sin(time / 520.0).toFloat()
            canvas.roundedRect(left + 13f, y + 12.5f, left + 20f, y + 19.5f, 3.5f,
                accent.fade(opacity * pulse))
            canvas.roundedRect(left + 9f, y + 8.5f, left + 24f, y + 23.5f, 7.5f,
                accent.fade(opacity * 0.14f))
        } else {
            canvas.roundedRect(left + 13f, y + 12.5f, left + 20f, y + 19.5f, 3.5f,
                Color4b.TRANSPARENT, outline = tokens.textMuted.fade(opacity * 0.75f),
                outlineWidth = 1.2f)
        }

        canvas.text(moduleDisplayName(module.name), left + 31f, y + 7f,
            (if (module.enabled) tokens.text else tokens.textSecondary).fade(opacity),
            CardLayout.TYPE_BODY, right - left - 52f)

        // A hairline chevron: the drawn disclosure mark, not a glyph that could be mistaken for text.
        val caretX = right - 14f
        val caretY = y + 14f
        canvas.polyline(
            floatArrayOf(caretX - 3f, caretY - 1.8f, caretX, caretY + 1.4f,
                caretX, caretY + 1.4f, caretX + 3f, caretY - 1.8f),
            tokens.textMuted.fade(opacity * (0.7f + 0.3f * hover)),
        )
    }

    @Suppress("LongParameterList")
    private fun drawSettingRow(
        canvas: CardCanvas,
        value: Value<*>,
        y: Float,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
        hover: Float,
        press: Float,
        revealed: Float,
        width: Float = CardLayout.CARD_WIDTH,
    ) {
        val left = CardLayout.PADDING + 10f
        val right = width - CardLayout.PADDING
        val alpha = opacity * revealed.coerceIn(0f, 1f)
        if (alpha <= 0.01f) return

        val bottom = y + CardLayout.SETTING_ROW_HEIGHT - 3f
        if (hover > 0.01f) {
            LiquidGlass.surface(
                canvas, left, y, right, bottom, LiquidGlass.RADIUS_SMALL, tokens,
                opacity = alpha * hover * 0.9f, elevation = 0.25f, interactive = press,
            )
        }

        canvas.text(
            valueDisplayName(value.name), left + 4f, y + 4f, tokens.textSecondary.fade(alpha * 0.92f),
            CardLayout.TYPE_LABEL, width * 0.52f,
        )

        when {
            value is ToggleableValueGroup && value.valueType == ValueType.TOGGLEABLE ->
                drawToggle(canvas, left, right, y, value, alpha, accent, tokens)
            value.valueType == ValueType.BOOLEAN ->
                drawToggle(canvas, left, right, y, value, alpha, accent, tokens)
            value.valueType.isSlider ->
                drawSlider(canvas, left, right, y, value, alpha, accent, tokens, press)
            else -> canvas.text(
                formatValueShort(value), right - 6f, y + 4f, tokens.text.fade(alpha), CardLayout.TYPE_LABEL,
                width * 0.42f, CardTextAlign.END,
            )
        }
    }

    @Suppress("LongParameterList", "UnusedParameter")
    private fun drawToggle(
        canvas: CardCanvas,
        left: Float,
        right: Float,
        y: Float,
        value: Value<*>,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
    ) {
        // The caller only dispatches a toggleable group or a BOOLEAN-typed value here, checked
        // against non-generic runtime facts. The unchecked cast below is therefore safe: a
        // list-typed value (e.g. MULTI_CHOOSE) can never reach this code path.
        @Suppress("UNCHECKED_CAST")
        val on = when {
            value is ToggleableValueGroup -> value.enabled
            value.valueType == ValueType.BOOLEAN -> (value as Value<Boolean>).get()
            else -> false
        }
        val trackWidth = 36f
        val trackHeight = 20f
        val trackLeft = right - 6f - trackWidth
        val trackTop = y + (CardLayout.SETTING_ROW_HEIGHT - 3f - trackHeight) / 2f
        LiquidGlass.toggle(canvas, trackLeft, trackTop, trackLeft + trackWidth, trackTop + trackHeight,
            on, tokens, opacity, accent)
    }

    @Suppress("LongParameterList")
    private fun drawSlider(
        canvas: CardCanvas,
        left: Float,
        right: Float,
        y: Float,
        value: Value<*>,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
        press: Float,
    ) {
        val railLeft = left + (right - left) * CardLayout.CONTROL_LEFT_FRACTION
        val railRight = right - 8f
        val centreY = y + 18f
        val (startFraction, endFraction) = sliderFractions(value)

        LiquidGlass.rail(canvas, railLeft, railRight, centreY, 3f, startFraction, endFraction,
            tokens, opacity, accent, handleScale = 1f + 0.25f * press)

        canvas.text(formatValueShort(value), railLeft - 8f, y + 4f, tokens.text.fade(opacity), CardLayout.TYPE_LABEL,
            (railLeft - left) * 0.94f, CardTextAlign.END)
    }

    @Suppress("LongParameterList", "UnusedParameter")
    private fun drawResetRow(
        canvas: CardCanvas,
        top: Float,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
        hover: Float,
        press: Float,
        revealed: Float,
        width: Float = CardLayout.CARD_WIDTH,
    ) {
        val alpha = opacity * revealed.coerceIn(0f, 1f)
        if (alpha <= 0.01f) return
        val left = CardLayout.PADDING + 10f
        val right = width - CardLayout.PADDING
        val bottom = top + CardLayout.RESET_ROW_HEIGHT - 4f
        if (hover > 0.01f) {
            LiquidGlass.surface(canvas, left, top, right, bottom, LiquidGlass.RADIUS_SMALL, tokens,
                opacity = alpha * hover * 0.85f, elevation = 0.2f, interactive = press)
        }
        canvas.text(ui(Strings.RESET), left + 4f, top + 3f,
            (if (hover > 0.4f) tokens.text else tokens.textMuted).fade(alpha), CardLayout.TYPE_LABEL)
    }

    private fun drawScrollbar(
        canvas: CardCanvas,
        offset: Float,
        contentHeight: Float,
        opacity: Float,
        tokens: LiquidGlassTokens,
        width: Float = CardLayout.CARD_WIDTH,
    ) {
        val viewport = viewportHeight
        if (contentHeight <= viewport) return
        val barHeight = (viewport * viewport / contentHeight).coerceAtLeast(20f)
        val y = CardLayout.VIEWPORT_TOP +
            (viewport - barHeight) * offset / (contentHeight - viewport).coerceAtLeast(1f)
        canvas.roundedRect(width - 4.5f, y, width - 2.5f, y + barHeight, 1f,
            tokens.refract.fade(opacity * 0.55f))
    }

    fun contentHeight(modules: List<ClientModule>, selected: ClientModule?, settings: List<Value<*>>): Float {
        var height = modules.size * CardLayout.MODULE_ROW_HEIGHT
        if (selected != null) {
            height += settings.size * CardLayout.SETTING_ROW_HEIGHT + CardLayout.RESET_ROW_HEIGHT
        }
        return height
    }

    /** Row under a design-space point of this card, for hit testing. */
    fun rowAt(
        point: Pair<Float, Float>,
        modules: List<ClientModule>,
        selected: ClientModule?,
        settings: List<Value<*>>,
        scrollOffset: Float,
    ): RowHit? {
        val rowPosition = point.second - CardLayout.VIEWPORT_TOP + scrollOffset
        var rowTop = 0f
        modules.forEach { module ->
            if (rowPosition in rowTop..(rowTop + CardLayout.MODULE_ROW_HEIGHT)) {
                return RowHit(module, rowTop)
            }
            rowTop += CardLayout.MODULE_ROW_HEIGHT
            if (selected == module) {
                rowTop += settings.size * CardLayout.SETTING_ROW_HEIGHT
                if (rowPosition in rowTop..(rowTop + CardLayout.RESET_ROW_HEIGHT)) {
                    return RowHit(module, rowTop)
                }
                rowTop += CardLayout.RESET_ROW_HEIGHT
            }
        }
        return null
    }

    /** Index of the setting row under [point], or `-1`. */
    fun settingIndexAt(
        point: Pair<Float, Float>,
        modules: List<ClientModule>,
        selected: ClientModule?,
        settings: List<Value<*>>,
        scrollOffset: Float,
    ): Int {
        if (selected == null) return -1
        val rowPosition = point.second - CardLayout.VIEWPORT_TOP + scrollOffset
        var rowTop = 0f
        for (module in modules) {
            rowTop += CardLayout.MODULE_ROW_HEIGHT
            if (selected !== module) continue
            settings.forEachIndexed { index, _ ->
                if (rowPosition in rowTop..(rowTop + CardLayout.SETTING_ROW_HEIGHT)) return index
                rowTop += CardLayout.SETTING_ROW_HEIGHT
            }
            return -1
        }
        return -1
    }

    /** `true` when [point] falls on the reset row of an expanded module. */
    fun resetRowAt(
        point: Pair<Float, Float>,
        modules: List<ClientModule>,
        selected: ClientModule?,
        settings: List<Value<*>>,
        scrollOffset: Float,
    ): ClientModule? {
        if (selected == null) return null
        val rowPosition = point.second - CardLayout.VIEWPORT_TOP + scrollOffset
        var rowTop = 0f
        for (module in modules) {
            rowTop += CardLayout.MODULE_ROW_HEIGHT
            if (selected !== module) continue
            rowTop += settings.size * CardLayout.SETTING_ROW_HEIGHT
            return if (rowPosition in rowTop..(rowTop + CardLayout.RESET_ROW_HEIGHT)) module else null
        }
        return null
    }

    /** Maximum scroll offset for a card. */
    fun maxScroll(modules: List<ClientModule>, selected: ClientModule?, settings: List<Value<*>>): Float =
        (contentHeight(modules, selected, settings) - viewportHeight).coerceAtLeast(0f)

    fun clampScroll(offset: Float, max: Float): Float = min(offset, max).coerceAtLeast(0f)

    /**
     * Draws the dedicated settings card of one module: the module's name in the header and only its setting rows,
     * followed by the reset row. The layout starts at the viewport top, so the hit tests below never depend on which
     * module row a module happened to sit on in its category card.
     */
    @Suppress("LongParameterList")
    fun drawSettingsCard(
        canvas: CardCanvas,
        module: ClientModule,
        settings: List<Value<*>>,
        scrollOffset: Float,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        tokens: LiquidGlassTokens = LiquidGlass.Light,
        hoverMix: Float = 0f,
        pressMix: Float = 0f,
        elevation: Float = 1.4f,
        width: Float = CardLayout.CARD_WIDTH,
        height: Float = CardLayout.CARD_HEIGHT,
    ) {
        cardHeight = height
        val accent = ClickGuiPalette.accentFor(module.category.tag)
        LiquidGlass.surface(
            canvas, 0f, 0f, width, height,
            CardLayout.CARD_RADIUS, tokens, opacity, elevation, accent,
        )

        val left = CardLayout.PADDING
        canvas.text(moduleDisplayName(module.name), left, 16f, tokens.text.fade(opacity), CardLayout.TYPE_TITLE)
        canvas.text(ui(Strings.SETTINGS_COUNT, settings.size), left, 38f,
            tokens.textMuted.fade(opacity * 0.9f), CardLayout.TYPE_META)
        LiquidGlass.divider(canvas, left, width - CardLayout.PADDING, HEADER_DIVIDER, tokens, opacity)

        canvas.clip(CardLayout.PADDING, CardLayout.VIEWPORT_TOP,
            width - CardLayout.PADDING, viewportBottom) {
            drawSettingsRows(
                canvas, settings, scrollOffset, pointer, opacity, accent, tokens, hoverMix, pressMix, width,
            )
        }
        drawScrollbar(canvas, scrollOffset, settingsContentHeight(settings), opacity, tokens, width)
    }

    /** The scrollable body of a settings card: one row per value, then the reset row. */
    @Suppress("LongParameterList")
    private fun drawSettingsRows(
        canvas: CardCanvas,
        settings: List<Value<*>>,
        scrollOffset: Float,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
        hoverMix: Float,
        pressMix: Float,
        width: Float = CardLayout.CARD_WIDTH,
    ) {
        val hover = SettingsHover.of(pointer)
        var y = CardLayout.VIEWPORT_TOP - scrollOffset
        settings.forEach { value ->
            val bottom = y + CardLayout.SETTING_ROW_HEIGHT
            if (visible(y, bottom)) {
                drawSettingRow(
                    canvas, value, y, opacity, accent, tokens,
                    hover = if (hover.inside(y, bottom)) hoverMix else 0f,
                    press = if (hover.inside(y, bottom)) pressMix else 0f,
                    revealed = 1f,
                    width = width,
                )
            }
            y = bottom
        }
        val resetTop = y
        if (visible(resetTop, resetTop + CardLayout.RESET_ROW_HEIGHT)) {
            drawResetRow(
                canvas, resetTop, opacity, accent, tokens,
                hover = if (hover.inside(resetTop, resetTop + CardLayout.RESET_ROW_HEIGHT)) hoverMix else 0f,
                press = 0f,
                revealed = 1f,
                width = width,
            )
        }
    }

    /** `true` when a row spanning [top]..[bottom] intersects the card's scroll viewport. */
    private fun visible(top: Float, bottom: Float): Boolean =
        bottom >= CardLayout.VIEWPORT_TOP && top <= viewportBottom

    /** Pointer resolved against the settings card's horizontal band, so the row tests stay readable. */
    private data class SettingsHover(val y: Float?) {
        fun inside(top: Float, bottom: Float): Boolean = y != null && y in top..bottom

        companion object {
            fun of(pointer: Pair<Float, Float>?): SettingsHover {
                val onCard = pointer != null &&
                    pointer.first in CardLayout.PADDING..(CardLayout.CARD_WIDTH - CardLayout.PADDING)
                return SettingsHover(if (onCard) pointer?.second else null)
            }
        }
    }

    /** Index of the setting row under [point] on a settings card, or `-1`. */
    fun settingsSettingIndexAt(
        point: Pair<Float, Float>,
        settings: List<Value<*>>,
        scrollOffset: Float,
    ): Int {
        var rowPosition = point.second - CardLayout.VIEWPORT_TOP + scrollOffset
        settings.forEachIndexed { index, _ ->
            if (rowPosition in 0f..CardLayout.SETTING_ROW_HEIGHT) return index
            rowPosition -= CardLayout.SETTING_ROW_HEIGHT
        }
        return -1
    }

    /** `true` when [point] falls on the reset row at the end of a settings card. */
    fun settingsResetRowAt(point: Pair<Float, Float>, settings: List<Value<*>>, scrollOffset: Float): Boolean {
        val rowPosition = point.second - CardLayout.VIEWPORT_TOP + scrollOffset
        val resetTop = settings.size * CardLayout.SETTING_ROW_HEIGHT
        return rowPosition in resetTop..(resetTop + CardLayout.RESET_ROW_HEIGHT)
    }

    /**
     * A card that lists one setting's options.
     *
     * It is laid out like a settings card - same glass, same header, same row rhythm - because it is the same kind of
     * thing: a list the player reads and picks from. The selected option carries the accent rail, so which one is
     * active is visible without reading every label.
     */
    @Suppress("LongParameterList")
    fun drawChoiceCard(
        canvas: CardCanvas,
        title: String,
        subtitle: String?,
        options: List<String>,
        selected: String?,
        scrollOffset: Float,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens = LiquidGlass.Light,
        hoverMix: Float = 0f,
        pressMix: Float = 0f,
        elevation: Float = 1.4f,
    ) {
        cardHeight = CardLayout.CARD_HEIGHT
        LiquidGlass.surface(
            canvas, 0f, 0f, CardLayout.CARD_WIDTH, CardLayout.CARD_HEIGHT,
            CardLayout.CARD_RADIUS, tokens, opacity, elevation,
        )

        val left = CardLayout.PADDING
        canvas.text(title, left, 16f, tokens.text.fade(opacity), CardLayout.TYPE_TITLE)
        if (subtitle != null) {
            canvas.text(subtitle, left, 38f, tokens.textMuted.fade(opacity * 0.9f), CardLayout.TYPE_META)
        }
        LiquidGlass.divider(canvas, left, CardLayout.CARD_WIDTH - CardLayout.PADDING, HEADER_DIVIDER, tokens, opacity)

        canvas.clip(CardLayout.PADDING, CardLayout.VIEWPORT_TOP,
            CardLayout.CARD_WIDTH - CardLayout.PADDING, viewportBottom) {
            drawChoiceRows(
                canvas, options, selected, scrollOffset, pointer, opacity, accent, tokens, hoverMix, pressMix,
            )
        }
        drawScrollbar(canvas, scrollOffset, choiceContentHeight(options), opacity, tokens)
    }

    /** The scrollable body of a choice card: one selectable row per option. */
    @Suppress("LongParameterList")
    private fun drawChoiceRows(
        canvas: CardCanvas,
        options: List<String>,
        selected: String?,
        scrollOffset: Float,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
        hoverMix: Float,
        pressMix: Float,
    ) {
        val hover = SettingsHover.of(pointer)
        val left = CardLayout.PADDING
        var y = CardLayout.VIEWPORT_TOP - scrollOffset
        options.forEach { option ->
            val bottom = y + CardLayout.SETTING_ROW_HEIGHT
            if (visible(y, bottom)) {
                drawChoiceRow(canvas, option, option.equals(selected, ignoreCase = true), hover.inside(y, bottom),
                    left, y, bottom, opacity, accent, tokens, hoverMix, pressMix)
            }
            y = bottom
        }
    }

    @Suppress("LongParameterList")
    private fun drawChoiceRow(
        canvas: CardCanvas,
        option: String,
        isSelected: Boolean,
        inside: Boolean,
        left: Float,
        y: Float,
        bottom: Float,
        opacity: Float,
        accent: Color4b,
        tokens: LiquidGlassTokens,
        hoverMix: Float,
        pressMix: Float,
    ) {
        if (inside || isSelected) {
            LiquidGlass.surface(
                canvas, left - 6f, y, CardLayout.CARD_WIDTH - CardLayout.PADDING + 6f,
                bottom - 3f, LiquidGlass.RADIUS_SMALL, tokens,
                opacity = opacity * (if (inside) hoverMix * 0.9f else 0.45f),
                elevation = 0.25f, interactive = if (inside) pressMix else 0f,
            )
        }
        canvas.text(optionDisplayName(option), left + 8f, y + 6f,
            (if (isSelected) tokens.text else tokens.textSecondary).fade(opacity), 0.82f,
            CardLayout.CARD_WIDTH * 0.74f)
        if (isSelected) {
            // A short rail at the right edge, the same mark the module list uses for a running module.
            canvas.roundedRect(
                CardLayout.CARD_WIDTH - CardLayout.PADDING - 4f, y + 10f,
                CardLayout.CARD_WIDTH - CardLayout.PADDING - 1f, bottom - 13f, 1.5f,
                accent.fade(opacity),
            )
        }
    }

    /** Index of the option row under [point] on a choice card, or `-1`. */
    fun choiceIndexAt(point: Pair<Float, Float>, options: List<String>, scrollOffset: Float): Int {
        var rowPosition = point.second - CardLayout.VIEWPORT_TOP + scrollOffset
        options.forEachIndexed { index, _ ->
            if (rowPosition in 0f..CardLayout.SETTING_ROW_HEIGHT) return index
            rowPosition -= CardLayout.SETTING_ROW_HEIGHT
        }
        return -1
    }

    /** Maximum scroll offset of a choice card. */
    fun choiceMaxScroll(options: List<String>): Float =
        (choiceContentHeight(options) - viewportHeight).coerceAtLeast(0f)

    private fun choiceContentHeight(options: List<String>): Float =
        options.size * CardLayout.SETTING_ROW_HEIGHT

    private fun settingsContentHeight(settings: List<Value<*>>): Float =
        settings.size * CardLayout.SETTING_ROW_HEIGHT + CardLayout.RESET_ROW_HEIGHT

    /** Maximum scroll offset of a settings card. */
    fun settingsMaxScroll(settings: List<Value<*>>): Float =
        (settingsContentHeight(settings) - viewportHeight).coerceAtLeast(0f)

    fun moduleCountFor(category: ModuleCategory, query: String): List<ClientModule> {
        val descriptionByModule = if (query.isBlank()) {
            emptyMap()
        } else {
            ModuleManager.associateWith { it.description.get().orEmpty() }
        }
        return ModuleManager.filter { module ->
            module.category == category &&
                matchesModuleQuery(module.name, module.aliases, descriptionByModule[module], query)
        }
    }

    private companion object {
        const val METER_WIDTH = 38f
        const val HEADER_DIVIDER = 51f
        const val TAU = 6.2831855f
    }
}

/**
 * Fraction of the rail where a value's handle sits, as `start to end`; a single handle reports `x to x`.
 *
 * Shared by the drawing and by the drag handling, so what is drawn is what is grabbed.
 */
internal fun sliderFractions(value: Value<*>): Pair<Float, Float> {
    if (!value.valueType.isRangeType) {
        val single = singleFraction(value)
        return single to single
    }
    val ranged = value as? RangedValue<*> ?: return 0f to 1f
    val range = ranged.range
    return when (val current = ranged.get()) {
        is IntRange -> {
            val bounds = range as? IntRange ?: return 0f to 1f
            fraction(current.first.toFloat(), bounds.first.toFloat(), bounds.last.toFloat()) to
                fraction(current.last.toFloat(), bounds.first.toFloat(), bounds.last.toFloat())
        }
        is ClosedFloatingPointRange<*> -> {
            val bounds = range as? ClosedFloatingPointRange<*> ?: return 0f to 1f
            val low = (bounds.start as Number).toFloat()
            val high = (bounds.endInclusive as Number).toFloat()
            fraction((current.start as Number).toFloat(), low, high) to
                fraction((current.endInclusive as Number).toFloat(), low, high)
        }
        else -> 0f to 1f
    }
}

/** Types that a slider can drive: a number or a range of them. */
internal val ValueType.isSlider: Boolean
    get() = this == ValueType.FLOAT || this == ValueType.INT || this.isRangeType

/** Range types, which carry two handles instead of one. */
internal val ValueType.isRangeType: Boolean
    get() = this == ValueType.FLOAT_RANGE || this == ValueType.INT_RANGE

private fun singleFraction(value: Value<*>): Float {
    val ranged = value as? RangedValue<*> ?: return 0f
    return when (val current = ranged.get()) {
        is Int -> {
            val bounds = ranged.range as? IntRange ?: return 0f
            fraction(current.toFloat(), bounds.first.toFloat(), bounds.last.toFloat())
        }
        is Float -> {
            val bounds = ranged.range as? ClosedFloatingPointRange<*> ?: return 0f
            fraction(current, (bounds.start as Number).toFloat(), (bounds.endInclusive as Number).toFloat())
        }
        else -> 0f
    }
}

private fun fraction(value: Float, minValue: Float, maxValue: Float): Float =
    if (maxValue == minValue) 0f else ((value - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
