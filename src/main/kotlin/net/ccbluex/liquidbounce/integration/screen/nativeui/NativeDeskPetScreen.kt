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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.BindValue
import net.ccbluex.liquidbounce.config.types.RangedValue
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import kotlin.math.min

/**
 * The desk pet's window: one 4:3 pane that owns the pet's parameters, opened from the ClickGUI's main card.
 *
 * The pet itself is a HUD element - it hangs over the game and is meant to be looked at, not clicked. Tuning it from
 * a list of rows alone is guesswork, because every row changes a picture. So this window shows the picture: the
 * preview on the left is the same renderer and the same animator the HUD uses, and the parameter rows on the right
 * are the module's own `Value`s, written straight into [ModuleDeskPet]. What is tuned here is exactly what is drawn
 * in the game.
 *
 * The preview keeps the artwork's own aspect ratio (612x354) instead of a square box, and the readout under it is the
 * pet's live state - which keys its paws are on, which clip is playing - so the left column answers "what is it doing"
 * while the right column answers "what should it do".
 */
// One window: layout, the two columns it paints, and the input path for the settings card inside it. Splitting it
// would mean handing the card's scroll and drag state to a second object for no gain.
@Suppress("TooManyFunctions", "ReturnCount")
class NativeDeskPetScreen : Screen(ui(Strings.DESK_PET_TITLE).asPlainText()) {

    private val renderer = NativeGuiRenderer()
    private val cardRenderer = CardRenderer()

    /** The module whose values this window edits; the window is a view of it, never a copy. */
    private val module: ClientModule get() = ModuleDeskPet

    /** Scroll of the settings card, in card units. */
    private var scroll = 0f
    private var draggingSlider: Value<*>? = null
    private var bindingValue: BindValue? = null
    private var expandedChoices: ChoicePopup? = null
    private val choiceScroll = ScrollState()

    override fun isPauseScreen() = false

    override fun isInGameUi() = true

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    private companion object {
        /** Design size of the window: exactly 4:3, so every measurement below is in this space. */
        const val WIDTH = 548f
        const val HEIGHT = 411f
        const val PADDING = 16f

        /** The artwork's own aspect, which the preview keeps so the pet is never letterboxed inside a square. */
        const val ART_ASPECT = 612f / 354f

        /** The left column: the pet, then where it sits on screen. */
        const val PREVIEW_LEFT = PADDING
        const val PREVIEW_TOP = 56f
        const val PREVIEW_WIDTH = 224f
        const val PREVIEW_HEIGHT = PREVIEW_WIDTH / ART_ASPECT

        /** The readout under the preview: the pet's live state, in two short lines. */
        const val READOUT_TOP = PREVIEW_TOP + PREVIEW_HEIGHT + 8f
        const val READOUT_HEIGHT = 30f

        /**
         * The screen thumbnail: the whole display drawn 16:9, with the pet on it.
         *
         * This replaces the two offset sliders. A number in a list cannot tell a player where a picture will land, so
         * the placement is done the way it is done to the picture itself - by dragging it.
         */
        const val PAD_LEFT = PREVIEW_LEFT
        const val PAD_LABEL_Y = READOUT_TOP + READOUT_HEIGHT + 10f
        const val PAD_TOP = PAD_LABEL_Y + 14f
        const val PAD_WIDTH = PREVIEW_WIDTH
        const val PAD_HEIGHT = PAD_WIDTH * 9f / 16f

        /** The settings card sits right of the preview, against the window's right edge. */
        const val COLUMN_LEFT = WIDTH - PADDING - CardLayout.CARD_WIDTH
        const val COLUMN_TOP = PREVIEW_TOP
        const val COLUMN_HEIGHT = HEIGHT - COLUMN_TOP - 54f

        const val ROW_HEIGHT = 26f
        const val FOOTER_Y = HEIGHT - 15f

        /** Smallest the pet may be drawn in the thumbnail, so a small pet is still something to aim at. */
        const val PAD_MIN_PET = 22f
    }

    private var scale = 1f
    private var originX = 0f
    private var originY = 0f

    override fun init() {
        ModuleDeskPet.refreshModels()
        super.init()
    }

    private fun updateLayout() {
        val fit = min(width / WIDTH, height / HEIGHT) * 0.94f
        scale = fit.coerceAtLeast(0.2f)
        originX = (width - WIDTH * scale) / 2f
        originY = (height - HEIGHT * scale) / 2f
    }

    /** A screen point in the window's own design space. */
    private fun designPoint(x: Double, y: Double): Pair<Float, Float> =
        ((x.toFloat() - originX) / scale) to ((y.toFloat() - originY) / scale)

    /** A screen point in the settings card's space, or `null` when it is not on the card. */
    private fun cardPoint(x: Double, y: Double): Pair<Float, Float>? {
        val point = designPoint(x, y)
        val local = (point.first - COLUMN_LEFT) to (point.second - COLUMN_TOP)
        return local.takeIf {
            it.first in 0f..CardLayout.CARD_WIDTH && it.second in 0f..COLUMN_HEIGHT
        }
    }

    private fun settings(): List<Value<*>> = flattenValueRows(module)

    // ---- the pet's place on screen ----

    /** `true` while the pet is being dragged in the thumbnail. */
    private var draggingPet = false

    /** A point of the window's design space in the thumbnail, or `null` when it is not on it. */
    private fun padPoint(x: Double, y: Double): Pair<Float, Float>? {
        val point = designPoint(x, y)
        val local = (point.first - PAD_LEFT) to (point.second - PAD_TOP)
        return local.takeIf { it.first in 0f..PAD_WIDTH && it.second in 0f..PAD_HEIGHT }
    }

    private fun guiWidth(): Float = mc.window.guiScaledWidth.toFloat()
    private fun guiHeight(): Float = mc.window.guiScaledHeight.toFloat()

    /**
     * Moves the pet so its centre lands on [point] of the thumbnail.
     *
     * The thumbnail is the screen, so a point on it is a fraction of the display in each direction; the pet's corner
     * that produces that fraction is worked out here, and the module clamps it so the pet can never be parked outside
     * the screen it is drawn on.
     */
    private fun movePetInPad(point: Pair<Float, Float>) {
        val guiWidth = guiWidth()
        val guiHeight = guiHeight()
        val size = ModuleDeskPet.petSize
        val centreX = point.first / PAD_WIDTH * guiWidth
        val centreY = point.second / PAD_HEIGHT * guiHeight
        ModuleDeskPet.movePet(centreX - size / 2f, centreY - size / 2f, guiWidth, guiHeight)
    }

    // ---- painting ----

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        updateLayout()
        val canvas = GuiCardCanvas(graphics, renderer)
        val tokens = LiquidGlass.Window
        val all = settings()
        scroll = scroll.coerceIn(0f, cardRenderer.settingsMaxScroll(all))

        graphics.pose().withPush {
            translate(originX, originY)
            scale(scale)

            canvas.glass(0f, 0f, WIDTH, HEIGHT, 16f, tokens.glassTint, density = 0.8f, body = 0.84f)

            canvas.text(ui(Strings.DESK_PET_TITLE), PADDING, 14f, tokens.text, CardLayout.TYPE_TITLE)
            canvas.text(ui(Strings.DESK_PET_SUBTITLE), PADDING, 34f,
                tokens.textMuted, CardLayout.TYPE_META, WIDTH - PADDING * 2)

            // The preview, inside a well cut to the artwork's own aspect so the pet fills it edge to edge.
            canvas.roundedRect(
                PREVIEW_LEFT, PREVIEW_TOP, PREVIEW_LEFT + PREVIEW_WIDTH, PREVIEW_TOP + PREVIEW_HEIGHT, 10f,
                tokens.field, outline = tokens.refract.fade(0.20f), outlineWidth = 1f,
            )
            canvas.clip(
                PREVIEW_LEFT, PREVIEW_TOP, PREVIEW_LEFT + PREVIEW_WIDTH, PREVIEW_TOP + PREVIEW_HEIGHT,
            ) {
                ModuleDeskPet.drawPreview(graphics, PREVIEW_LEFT, PREVIEW_TOP, PREVIEW_WIDTH, PREVIEW_HEIGHT)
            }

            drawReadout(canvas, tokens)
            drawPositionPad(graphics, canvas, tokens)

            // The parameter card, in its own translated frame so the card's own hit arithmetic stays in card units.
            graphics.pose().withPush {
                translate(COLUMN_LEFT, COLUMN_TOP)
                cardRenderer.drawSettingsCard(
                    canvas, module, all, scroll, cardPoint(mouseX.toDouble(), mouseY.toDouble()),
                    opacity = 1f, tokens = tokens, elevation = 1.2f,
                    width = CardLayout.CARD_WIDTH, height = COLUMN_HEIGHT,
                )
            }

            canvas.text(footerHint(), PADDING, FOOTER_Y, tokens.textMuted, CardLayout.TYPE_META,
                WIDTH - PADDING * 2)

            expandedChoices?.let { popup ->
                graphics.pose().withPush {
                    translate(COLUMN_LEFT, COLUMN_TOP)
                    drawChoicePopup(canvas, popup, tokens, mouseX.toDouble(), mouseY.toDouble())
                }
            }
        }
    }

    /**
     * The display, drawn as one 16:9 thumbnail with the pet on it.
     *
     * The pet is drawn with the same renderer as the HUD, at the box it really occupies, so the thumbnail answers the
     * question the old offset sliders could not: where will it actually sit, and how big will it be there. Dragging it
     * is the whole control; a right click puts it back in the corner.
     */
    private fun drawPositionPad(
        graphics: GuiGraphicsExtractor,
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
    ) {
        canvas.text(ui(Strings.SCREEN_SECTION), PAD_LEFT, PAD_LABEL_Y, tokens.textMuted, CardLayout.TYPE_META)
        canvas.text(ui(Strings.SCREEN_HINT), PAD_LEFT + PAD_WIDTH, PAD_LABEL_Y,
            tokens.textMuted.fade(0.7f), CardLayout.TYPE_META, PAD_WIDTH, align = CardTextAlign.END)

        val right = PAD_LEFT + PAD_WIDTH
        val bottom = PAD_TOP + PAD_HEIGHT
        canvas.roundedRect(
            PAD_LEFT, PAD_TOP, right, bottom, 10f, tokens.field.fade(0.55f),
            outline = tokens.refract.fade(if (draggingPet) 0.62f else 0.22f), outlineWidth = 1f,
        )

        val guiWidth = guiWidth()
        val guiHeight = guiHeight()
        val rect = ModuleDeskPet.screenRect(guiWidth, guiHeight)
        val scaleX = PAD_WIDTH / guiWidth
        val scaleY = PAD_HEIGHT / guiHeight
        // The footprint is exact; the artwork is grown to a legible minimum around it when the pet is small, so a pet
        // scaled down to 30 px on a 4K display is still something the player can grab.
        val footprintWidth = rect[2] * scaleX
        val footprintHeight = rect[2] * scaleY
        val drawnWidth = maxOf(footprintWidth, PAD_MIN_PET)
        val drawnHeight = maxOf(footprintHeight, PAD_MIN_PET)
        val petLeft = PAD_LEFT + rect[0] * scaleX - (drawnWidth - footprintWidth) / 2f
        val petTop = PAD_TOP + rect[1] * scaleY - (drawnHeight - footprintHeight) / 2f

        canvas.clip(PAD_LEFT, PAD_TOP, right, bottom) {
            canvas.roundedRect(
                PAD_LEFT + rect[0] * scaleX, PAD_TOP + rect[1] * scaleY,
                PAD_LEFT + rect[0] * scaleX + footprintWidth, PAD_TOP + rect[1] * scaleY + footprintHeight, 4f,
                tokens.selection.fade(0.85f),
            )
            ModuleDeskPet.drawPreview(graphics, petLeft, petTop, drawnWidth, drawnHeight)
            // The outline goes on after the artwork, so the pet reads as a placed object rather than a sticker that
            // happens to be in the corner.
            canvas.roundedRect(
                petLeft, petTop, petLeft + drawnWidth, petTop + drawnHeight, 5f,
                tokens.selection.fade(0f), outline = ClickGuiPalette.accentFor("render").fade(0.75f),
                outlineWidth = 1f,
            )
        }
    }

    /**
     * The pet's live state under the preview.
     *
     * Not a second copy of the settings: it reads the running animator, so it shows what the pet is actually reacting
     * to right now. A row that says nothing is a working control; a row that never changes is a setting that is not
     * reaching the model.
     */
    private fun drawReadout(canvas: CardCanvas, tokens: LiquidGlassTokens) {
        val left = PREVIEW_LEFT
        val right = PREVIEW_LEFT + PREVIEW_WIDTH
        canvas.roundedRect(left, READOUT_TOP, right, READOUT_TOP + READOUT_HEIGHT, 10f, tokens.field.fade(0.35f),
            outline = tokens.refract.fade(0.12f), outlineWidth = 1f)

        val paws = ModuleDeskPet.readout()
        val leftPaw = paws.getOrNull(0)?.second ?: "-"
        val rightPaw = paws.getOrNull(1)?.second ?: "-"
        val motion = paws.getOrNull(2)?.second ?: "-"
        canvas.text("L $leftPaw", left + 10f, READOUT_TOP + 6f, tokens.textSecondary, CardLayout.TYPE_META, 100f)
        canvas.text("R $rightPaw", left + 112f, READOUT_TOP + 6f, tokens.textSecondary, CardLayout.TYPE_META, 100f)
        canvas.text(motion, left + 10f, READOUT_TOP + 17f, tokens.textMuted, CardLayout.TYPE_META,
            right - left - 20f)
    }

    private fun footerHint(): String = when {
        bindingValue != null -> ui(Strings.PRESS_KEY)
        expandedChoices != null -> ui(Strings.PICK_OPTION)
        else -> ui(Strings.EDIT_VALUE)
    }

    private fun drawChoicePopup(
        canvas: CardCanvas,
        popup: ChoicePopup,
        tokens: LiquidGlassTokens,
        mx: Double,
        my: Double,
    ) {
        val rowHeight = 26f
        val headerHeight = 42f
        val width = CardLayout.CARD_WIDTH
        val height = headerHeight + popup.entries.size * rowHeight + 10f
        val top = CardLayout.VIEWPORT_TOP

        canvas.glass(0f, top, width, top + height, LiquidGlass.RADIUS_POPUP, tokens.glassTint,
            density = 0.96f, body = 0.9f)
        canvas.text(popup.title, CardLayout.PADDING, top + 12f, tokens.text, CardLayout.TYPE_LABEL,
            width - CardLayout.PADDING * 2)

        choiceScroll.contentHeight = popup.entries.size * rowHeight
        choiceScroll.viewportHeight = height - headerHeight
        choiceScroll.clamp()

        val local = cardPoint(mx, my)
        canvas.clip(CardLayout.PADDING, top + headerHeight, width - CardLayout.PADDING, top + height - 6f) {
            popup.entries.forEachIndexed { index, entry ->
                val y = top + headerHeight + index * rowHeight - choiceScroll.offset
                val hovered = local != null && local.second in y..(y + rowHeight)
                if (hovered) {
                    canvas.roundedRect(CardLayout.PADDING, y, width - CardLayout.PADDING, y + rowHeight - 2f, 6f,
                        tokens.selection)
                }
                canvas.text(entry.label, CardLayout.PADDING + 8f, y + 3f,
                    if (entry.isSelected()) tokens.text else tokens.textSecondary,
                    CardLayout.TYPE_BODY, width - CardLayout.PADDING * 2 - 30f)
                if (entry.isSelected()) {
                    val mark = width - CardLayout.PADDING - 22f
                    canvas.polyline(floatArrayOf(mark, y + 10f, mark + 4f, y + 15f, mark + 11f, y + 4f),
                        tokens.text)
                }
            }
        }
    }

    // ---- input ----

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        updateLayout()
        if (consumeModalPress(click)) return true

        padPoint(click.x, click.y)?.let { point ->
            when (click.button()) {
                InputConstants.MOUSE_BUTTON_RIGHT -> ModuleDeskPet.resetPosition()
                InputConstants.MOUSE_BUTTON_LEFT -> {
                    draggingPet = true
                    movePetInPad(point)
                }
                else -> Unit
            }
            return true
        }

        val local = cardPoint(click.x, click.y) ?: return true
        val all = settings()
        if (cardRenderer.settingsResetRowAt(local, all, scroll)) {
            all.forEach { it.restore() }
            return true
        }
        val index = cardRenderer.settingsSettingIndexAt(local, all, scroll)
        if (index < 0) return true
        val value = all[index]
        if (value.isImmutable) return true

        if (click.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            value.restore()
            return true
        }
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return true

        applyClick(value, local)
        return true
    }

    /**
     * A press that belongs to whatever has the window's attention: an open choice list, or a key waiting to be bound.
     *
     * Both take the click before any row sees it, which is why they are answered in one place instead of at the top of
     * the click handler.
     */
    private fun consumeModalPress(click: MouseButtonEvent): Boolean {
        expandedChoices?.let { popup ->
            clickChoicePopup(popup, click)
            return true
        }
        val binding = bindingValue ?: return false
        binding.set(binding.get().copy(
            boundKey = InputConstants.Type.MOUSE.getOrCreate(click.button()),
            modifiers = InputBind.Modifier.fromRawValue(click.modifiers()),
        ))
        bindingValue = null
        return true
    }

    private fun applyClick(value: Value<*>, local: Pair<Float, Float>) {
        if (isChoiceValue(value)) {
            expandedChoices = choicePopupFor(value)?.also { choiceScroll.reset() }
            return
        }
        when (value.valueType) {
            ValueType.BOOLEAN -> {
                @Suppress("UNCHECKED_CAST")
                val booleanValue = value as Value<Boolean>
                booleanValue.set(!booleanValue.get())
            }
            ValueType.TOGGLEABLE -> (value as? ToggleableValueGroup)?.let { it.enabled = !it.enabled }
            ValueType.FLOAT, ValueType.INT, ValueType.FLOAT_RANGE, ValueType.INT_RANGE -> {
                draggingSlider = value
                updateSlider(value, local.first)
            }
            ValueType.CHOOSE, ValueType.CHOICE -> cycleChoice(value, 1)
            ValueType.MULTI_CHOOSE, ValueType.NAMED_ITEM_LIST ->
                expandedChoices = choicePopupFor(value)?.also { choiceScroll.reset() }
            ValueType.BIND -> bindingValue = value as BindValue
            else -> Unit
        }
    }

    private fun clickChoicePopup(popup: ChoicePopup, click: MouseButtonEvent) {
        val local = cardPoint(click.x, click.y) ?: run {
            expandedChoices = null
            return
        }
        val rowHeight = 26f
        val headerHeight = 42f
        val position = local.second - CardLayout.VIEWPORT_TOP - headerHeight + choiceScroll.offset
        val index = (position / rowHeight).toInt()
        if (index in popup.entries.indices) popup.entries[index].toggle()
        expandedChoices = null
    }

    private fun updateSlider(value: Value<*>, designX: Float) {
        @Suppress("UNCHECKED_CAST")
        val ranged = value as RangedValue<Any>
        // The card's rail: same constants as the row painter, so the knob follows the pointer exactly.
        val left = CardLayout.PADDING + 10f
        val right = CardLayout.CARD_WIDTH - CardLayout.PADDING
        val railLeft = left + (right - left) * CardLayout.CONTROL_LEFT_FRACTION
        val railRight = right - 8f
        val fraction = ((designX - railLeft) / (railRight - railLeft)).coerceIn(0f, 1f)
        val current = ranged.get()
        val handle = if (current is ClosedFloatingPointRange<*> || current is IntRange) {
            if (fraction < 0.5f) RangeHandle.START else RangeHandle.END
        } else {
            RangeHandle.SINGLE
        }
        setNumericFromFraction(value, fraction, handle)
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        updateLayout()
        if (draggingPet) {
            // Past the thumbnail's edge the pointer keeps steering the pet, and the module clamps it to the screen, so
            // dragging to a corner does not have to end inside a 224 px rectangle.
            val point = designPoint(click.x, click.y)
            movePetInPad(
                (point.first - PAD_LEFT).coerceIn(0f, PAD_WIDTH) to
                    (point.second - PAD_TOP).coerceIn(0f, PAD_HEIGHT),
            )
            return true
        }
        val value = draggingSlider ?: return super.mouseDragged(click, offsetX, offsetY)
        val local = cardPoint(click.x, click.y) ?: return true
        updateSlider(value, local.first)
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        val wasDragging = draggingSlider != null || draggingPet
        draggingSlider = null
        draggingPet = false
        return if (wasDragging) true else super.mouseReleased(click)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        updateLayout()
        if (cardPoint(mouseX, mouseY) == null) {
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        }
        if (expandedChoices != null) {
            choiceScroll.scrollBy(verticalAmount)
        } else {
            val all = settings()
            scroll = (scroll - verticalAmount.toFloat() * 28f)
                .coerceIn(0f, cardRenderer.settingsMaxScroll(all))
        }
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        if (input.key == InputConstants.KEY_ESCAPE) {
            when {
                expandedChoices != null -> expandedChoices = null
                bindingValue != null -> bindingValue = null
                else -> mc.gui.setScreen(null)
            }
            return true
        }
        val binding = bindingValue
        if (binding != null) {
            when (input.key) {
                InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE -> binding.set(InputBind.UNBOUND)
                else -> binding.set(binding.get().copy(
                    boundKey = InputConstants.Type.KEYBOARD.getOrCreate(input.key),
                    modifiers = InputBind.Modifier.fromRawValue(input.modifiers()),
                ))
            }
            bindingValue = null
            return true
        }
        return super.keyPressed(input)
    }

    // ---- test hooks ----

    internal fun windowFrameForTest(): FloatArray = floatArrayOf(originX, originY, scale)

    /** The preview well in design space: `left, top, width, height`. */
    internal fun previewRectForTest(): FloatArray =
        floatArrayOf(PREVIEW_LEFT, PREVIEW_TOP, PREVIEW_WIDTH, PREVIEW_HEIGHT)

    /** The screen thumbnail in design space: `left, top, width, height`. */
    internal fun padRectForTest(): FloatArray = floatArrayOf(PAD_LEFT, PAD_TOP, PAD_WIDTH, PAD_HEIGHT)

    /** The pet's box on screen in GUI units, as `left, top, size`. */
    internal fun petRectForTest(): FloatArray = ModuleDeskPet.screenRect()

    internal fun choiceCentreForTest(label: String): FloatArray? {
        val popup = expandedChoices ?: return null
        val index = popup.entries.indexOfFirst { it.label == label }
        if (index < 0) return null
        return floatArrayOf(
            COLUMN_LEFT + CardLayout.CARD_WIDTH / 2f,
            COLUMN_TOP + CardLayout.VIEWPORT_TOP + 42f + index * 26f + 13f - choiceScroll.offset,
        )
    }

    /** The design-space point on the row of [name] that its control answers to. */
    internal fun rowCentreForTest(name: String): FloatArray? {
        val index = settings().indexOfFirst { it.name == name }
        if (index < 0) return null
        val y = COLUMN_TOP + CardLayout.VIEWPORT_TOP - scroll +
            index * CardLayout.SETTING_ROW_HEIGHT + CardLayout.SETTING_ROW_HEIGHT / 2f
        // The rail is the row's control: a press there drags the slider instead of only selecting the row.
        val railLeft = COLUMN_LEFT + CardLayout.PADDING + 10f +
            (CardLayout.CARD_WIDTH - CardLayout.PADDING * 2 - 10f) * CardLayout.CONTROL_LEFT_FRACTION
        val railRight = COLUMN_LEFT + CardLayout.CARD_WIDTH - CardLayout.PADDING - 8f
        return floatArrayOf((railLeft + railRight) / 2f, y)
    }
}
