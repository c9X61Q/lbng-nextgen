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
import net.ccbluex.liquidbounce.config.types.FileValue
import net.ccbluex.liquidbounce.config.types.RangedValue
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.ModuleCategory
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.render.withScissor
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.PreeditEvent
import net.minecraft.util.Util
import java.io.File
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Native ClickGUI.
 *
 * Both modes draw the same liquid-glass cards through [CardRenderer]: the flat mode scales a fixed design canvas onto
 * the window, the world mode hands each card to [NativeWorldClickGuiSession] to hang in the scene. There is one
 * layout engine, one palette and one interaction model, so the two modes cannot drift apart.
 *
 * In world (VR) mode the game keeps running: the player walks and looks, the cards stay where they were placed, and
 * the crosshair is the pointer. A short click toggles the module under it, a long press on a header swings the card
 * along its arc, and clicking the search pill takes the keyboard until escape gives it back to the player.
 */
@Suppress("LargeClass", "TooManyFunctions")
class NativeClickGuiScreen : Screen("LiquidBounce".asPlainText()) {
    private val renderer = NativeGuiRenderer()
    private val cardRenderer = CardRenderer()
    private val worldSession = NativeWorldClickGuiSession(this)
    private val search = TextEditorState()
    private val choiceScroll = ScrollState()

    /** Where the pointer was on the last frame, in GUI units, for the popups that draw their own hover. */
    private var lastPointer: Pair<Float, Float> = 0f to 0f

    /** Per-category scroll offset of the flat layout; the world cards keep their own in [WorldCard]. */
    private val scrolls = HashMap<String, Float>()

    /**
     * Scroll offset of the interface card's rows.
     *
     * The rows are fitted to the card first, so this stays at zero until the window is too short even for the minimum
     * row height - at which point scrolling is the only way to reach the last switches instead of losing them.
     */
    private var mainScroll = 0f

    /** Scroll offset of the world music card's queue. */
    private var musicScroll = 0f

    /**
     * Per-card scale of the flat layout, `1` until the player drags a card's edge.
     *
     * A card grows or shrinks around its own centre, so resizing one never moves the others: the grid stays where the
     * player put it and the card simply occupies more or less of it.
     */
    private val cardScales = HashMap<String, Float>()

    /** Tag of the card whose edge is being held, with the geometry the drag started from. */
    private var resizeCard: String? = null
    private var resizeStartScale = 1f
    private var resizeStartDistance = 0.0

    private val allCategories = ModuleCategories.entries.toList()

    /** The cards this screen shows: every category the interface has not been told to hide. */
    private val cards: List<ModuleCategory>
        get() = allCategories.filter { ModuleClickGui.isCategoryVisible(it.tag) }

    /**
     * Settings cards the player opened from the interface card, by tag.
     *
     * The world mode hangs them as their own hologram; the flat mode appends them to the row. Either way a module's
     * settings are a card of their own rather than a fold inside whatever list the module happened to sit in, which is
     * what keeps the music player's dozen values out of the interface card.
     */
    private val flatSettingsCards = LinkedHashSet<String>()

    private var selectedModule: ClientModule? = null

    /** Scroll offsets of the world's per-module settings cards, keyed by their card tag. */
    private val settingsScrolls = HashMap<String, Float>()

    /** Scroll offsets of the world's choice cards, keyed by their card tag. */
    private val choiceScrolls = HashMap<String, Float>()
    private var editingValue: Value<*>? = null
    private var valueEditor: TextEditorState? = null
    private var bindingValue: BindValue? = null
    private var expandedChoices: ChoicePopup? = null
    private var activeSlider: Pair<Value<*>, RangeHandle>? = null
    private var searchFocused = false
    private var statusMessage: String? = null
    private var statusUntil = 0L

    /**
     * The search field is a floating window of its own, not a bar pinned to the window edge: these offsets move it
     * away from its default centred position, in screen units, and a press on the capsule drags it there.
     */
    private var searchOffsetX = 0f
    private var searchOffsetY = 0f
    private var searchDragging = false
    private var searchDragLastX = 0f
    private var searchDragLastY = 0f

    /** Design unit to screen unit for the flat layout. */
    var layoutScale = 1f
        private set
    var layoutOriginX = 0f
        private set
    var layoutOriginY = 0f
        private set

    /** Columns the flat layout currently uses. */
    private var flatColumns = 1

    /** How far the player pushed the row left when it is wider than the window, and the range it may pan over. */
    private var rowPan = 0f
    private var rowPanRange = 0f

    /** Where the flat layout puts a card, keyed by category tag, in design space. */
    private val cardOrigins = HashMap<String, Pair<Float, Float>>()

    /**
     * Design-space height each flat card is stretched to, keyed by category tag.
     *
     * Every card in a row gets the same height - the window's - so the columns end on one line. A card whose content
     * is taller than that scrolls its own list; the interface itself never scrolls.
     */
    private val cardHeights = HashMap<String, Float>()

    /** Visible, filtered module rows per card, keyed by category tag. */
    private val visibleModules = HashMap<String, List<ClientModule>>()

    /**
     * Test hook: horizontal design distance the last header drag moved a card by, or `null` since the last
     * [resetForTest].
     */
    var lastDraggedPanelDeltaX: Float? = null
        private set

    /** Test hook: scale the last resize drag applied to a flat card, or `null` since the last [resetForTest]. */
    var lastResizedCardScale: Float? = null
        private set

    /** Test hook: the card whose header is currently held, or `null`. */
    internal fun dragTagForTest(): String? = dragCard

    internal fun resetForTest() {
        selectedModule = null
        settingsScrolls.clear()
        choiceScrolls.clear()
        expandedChoices = null
        bindingValue = null
        activeSlider = null
        lastDraggedPanelDeltaX = null
        lastResizedCardScale = null
        dragAccumulated = 0f
        resizeCard = null
        cardDragOffsets.clear()
        worldSession.aimOverride = null
    }

    /** Test-facing view of the holographic card set. */
    internal fun worldCardsForTest(): List<String> = worldCards()

    internal fun worldSessionForTest(): NativeWorldClickGuiSession = worldSession

    /**
     * Test hook: what a press at a point of the interface card would do, as a name - `category:Combat`, `music`,
     * `open-player`, `desk-pet`, `open-desk-pet`, `settings:<module>` - or `null` for a point that belongs to no row.
     */
    internal fun mainTargetNameForTest(
        x: Float,
        y: Float,
        button: Int = InputConstants.MOUSE_BUTTON_LEFT,
    ): String? = when (val target = mainTargetAt(x to y, button)) {
        null -> null
        is MainTarget.Category -> "category:${target.tag}"
        MainTarget.Music -> "music"
        MainTarget.OpenPlayer -> "open-player"
        MainTarget.DeskPet -> "desk-pet"
        MainTarget.OpenDeskPet -> "open-desk-pet"
        is MainTarget.Settings -> "settings:${target.module.name}"
        MainTarget.Language -> "language"
        MainTarget.Positions -> "positions"
    }

    /**
     * Test hook: the interface card's row geometry as drawn right now - the top of the first row, the row height, and
     * the bottom of the last row - so a test can prove the rows still fit inside the card at every resolution.
     */
    /** Test hook: opens the multi-select list for a value, so a screenshot test can reach it without a mouse. */
    internal fun openChoicePopupForTest(popup: ChoicePopup): Boolean {
        expandedChoices = popup
        choiceScroll.reset()
        return true
    }

    /** Test hook: whether a choice list is on screen right now. */
    internal fun choicePopupOpenForTest(): Boolean = expandedChoices != null

    /** Test hook: scrolls the interface card's rows to their end, so a test can reach the last switch. */
    internal fun mainScrollToEndForTest() {
        mainScroll = mainRows().scrollMax
    }

    internal fun mainRowsForTest(): FloatArray {
        val layout = mainRows()
        return floatArrayOf(
            layout.top, layout.rowHeight, layout.viewportTop, layout.viewportBottom,
            layout.contentHeight, layout.scrollMax,
        )
    }

    /** Test hook: how many rows the interface card actually has, including the client's own controls. */
    internal fun mainRowCountForTest(): Int = mainRowEntries().size

    /** Test hook: the current search query, so typing can be verified without reading pixels. */
    internal fun searchTextForTest(): String = search.text

    /** Test hook: whether the platform's text-input channel is actually running, not just focused in our own state. */
    internal fun textInputRunningForTest(): Boolean = textInputStarted

    /** Test-facing access to the rows a card currently shows, so a click's effect can be checked directly. */
    internal fun firstVisibleModule(category: String): ClientModule? = visibleModules[category]?.firstOrNull()

    /** Test-facing second module row of a card, so a test can click two different rows of one category. */
    internal fun secondVisibleModule(category: String): ClientModule? = visibleModules[category]?.getOrNull(1)

    private var preedit: String = ""
    private var textInputStarted = false
    private var searchRect: FloatArray? = null
    private var editorRect: FloatArray? = null
    private val openedAt = Util.getMillis()

    /**
     * Per-card screen offset the player dragged a card to, keyed by tag.
     *
     * A flat card keeps the place it was dragged to across layout re-solves, so a wheel scroll or a search edit does
     * not snap it back into the grid. The offsets are clamped in [cardFrame] so a card can never leave the window,
     * where it would be unreachable - there is no pan to bring it back.
     */
    private val cardDragOffsets = HashMap<String, Pair<Float, Float>>().apply {
        // A card goes back where the player left it: the row is a workspace, and reopening the GUI must not scatter it.
        (listOf(SEARCH_CARD) + ModuleCategories.entries.map { it.tag }).forEach { tag ->
            ModuleClickGui.cardOffset(tag).let { (x, y) -> if (x != 0f || y != 0f) put(tag, x to y) }
        }
    }

    /** Tag of the card being dragged; the interface card is not a category, so this is a tag rather than an entry. */
    private var dragCard: String? = null
    private var dragAccumulated = 0f
    private var dragPointerOrigin: Pair<Float, Float>? = null

    /** Raw screen position the drag started from, so the card follows the mouse one-to-one. */
    private var dragScreenOrigin: Pair<Float, Float>? = null
    private var pressedAt: Long = 0L

    /**
     * Animated interaction state, in `0..1`.
     *
     * The painter takes these as numbers instead of booleans, so a row fades under the pointer and a pressed control
     * compresses over a few frames rather than switching. They are advanced from the render pass with the real frame
     * delta, which is why they stay smooth at any frame rate and cost nothing when nothing is hovered.
     */
    private var hoverMix = 0f
    private var pressMix = 0f
    private var pointerDown = false
    private var lastFrameMillis = 0L

    /** Progress of the expanded module's settings folding open. */
    private var selectionMix = 0f

    val isTextInputActive: Boolean
        get() = searchFocused || valueEditor != null

    val expandedModuleName: String?
        get() = selectedModule?.name

    private val reveal: Float
        get() = ((Util.getMillis() - openedAt) / REVEAL_MILLIS).coerceIn(0f, 1f)

    val isWorldMode: Boolean
        get() = ModuleClickGui.nativeWorldSpace && mc.level != null

    /** `true` while a text field owns the keyboard, so the world passthrough must stay out of the way. */
    internal val capturesKeyboard: Boolean
        get() = isTextInputActive

    /** Design width of one card, exposed so the world billboard can keep its aspect. */
    internal val cardDesignWidth: Float get() = CardLayout.CARD_WIDTH
    internal val cardDesignHeight: Float get() = CardLayout.CARD_HEIGHT
    internal val designAspect: Float get() = CardLayout.CARD_WIDTH / CardLayout.CARD_HEIGHT

    /** Category tags in layout order, so the world session can place one card per category. */
    internal fun categories(): List<String> = cards.map { it.tag }

    /**
     * `true` while the world crosshair sits on a card or a gesture is in progress.
     *
     * This is the single definition of "the interface owns the mouse right now": the input passthrough consults it
     * before handing attack, use and the hotbar back to the game, so a click aimed at empty space never lands on a
     * card, and a click aimed at a card never mines the block behind it.
     */
    internal fun isPointerEngaged(): Boolean = worldSession.isDragging ||
        worldSession.hovering ||
        activeSlider != null ||
        resizeCard != null ||
        expandedChoices != null ||
        bindingValue != null

    /**
     * Shows or hides a world-only card - a module's settings, a choice list - and returns whether [tag] was one.
     */
    private fun setWorldOnlyCardVisible(tag: String, visible: Boolean): Boolean {
        val scrolls = when {
            tag.startsWith(CHOICE_TAG_PREFIX) -> choiceScrolls
            tag.startsWith(SETTINGS_TAG_PREFIX) -> settingsScrolls
            else -> return false
        }
        if (isWorldMode) worldSession.setCategoryVisible(tag, visible)
        if (!visible) scrolls.remove(tag)
        return true
    }

    /** The language card: no config value, no module, but it still sits in the flat row. */
    private fun setLanguageCardVisible(visible: Boolean) {
        if (visible) flatSettingsCards.add(LANGUAGE_CARD) else flatSettingsCards.remove(LANGUAGE_CARD)
        if (isWorldMode) worldSession.setCategoryVisible(LANGUAGE_CARD, visible)
        updateFlatLayout()
    }

    /** A module's own settings card: hung in the world, appended to the flat row. */
    private fun setSettingsCardVisible(tag: String, visible: Boolean) {
        if (visible) flatSettingsCards.add(tag) else flatSettingsCards.remove(tag)
        if (!visible) settingsScrolls.remove(tag)
        if (isWorldMode) worldSession.setCategoryVisible(tag, visible)
        updateFlatLayout()
    }

    /** The music card is not a module category: it has no config value, and the world session owns its place. */
    private fun setMusicCardVisible(visible: Boolean) {
        if (isWorldMode) {
            worldSession.setCategoryVisible(MUSIC_CARD, visible)
        } else if (!visible) {
            ModuleMusic.enabled = false
        }
        if (!visible) musicScroll = 0f
    }

    /** Toggles a category card's visibility and rebuilds the layout around the new set. */
    internal fun setCategoryVisible(tag: String, visible: Boolean) {
        // Cards that exist only in the world layout have no flat-mode config value behind them.
        if (isWorldMode && setWorldOnlyCardVisible(tag, visible)) return
        // The language card is a row card like a module's settings, but it belongs to no module.
        if (tag == LANGUAGE_CARD) {
            setLanguageCardVisible(visible)
            return
        }
        // A module's own settings card: hung in the world, appended to the flat row.
        if (tag.startsWith(SETTINGS_TAG_PREFIX)) {
            setSettingsCardVisible(tag, visible)
            return
        }
        if (tag == MUSIC_CARD) {
            setMusicCardVisible(visible)
            return
        }
        ModuleClickGui.setCategoryVisible(tag, visible)
        if (isWorldMode) {
            worldSession.setCategoryVisible(tag, visible)
        }
        if (!visible) {
            hideCategoryDependents(tag)
        }
        updateFlatLayout()
        refreshVisibleModules()
    }

    /** A hidden category takes its settings cards with it, so no orphaned hologram is left floating. */
    private fun hideCategoryDependents(tag: String) {
        allCategories.firstOrNull { it.tag == tag }?.let { category ->
            ModuleManager.filter { it.category == category }
                .forEach { setCategoryVisible(settingsTagOf(it), false) }
        }
        if (selectedModule?.category?.tag == tag) {
            selectedModule = null
        }
        settingsScrolls.clear()
        choiceScrolls.clear()
    }

    /**
     * Cards of the holographic layout: the interface card first, then every module category.
     *
     * The search field used to be a screen-space capsule floating over the hologram, which read as part of the HUD
     * rather than of the interface. It is a card of its own now - same size, same material, same drag behaviour - so
     * the whole GUI lives in one space.
     */
    internal fun worldCards(): List<String> = worldSession.visibleCards()

    fun requestRefresh() {
        refreshVisibleModules()
        syncTextInput()
    }

    override fun added() {
        super.added()
        refreshVisibleModules()
        // World mode keeps the keyboard for the player; search only takes it once it is clicked.
        searchFocused = ModuleClickGui.nativeSearchAutoFocus && !ModuleClickGui.nativeWorldSpace
        syncTextInput()
        if (isWorldMode) {
            worldSession.updateMouseGrab()
            // The stock screen open released every key; restore the state of keys the player is still holding so
            // walking starts again without a re-press.
            KeyMapping.restoreToggleStatesOnScreenClosed()
        }
    }

    override fun removed() {
        stopTextInput()
        activeSlider = null
        dragCard = null
        worldSession.close()
        super.removed()
    }

    private fun refreshVisibleModules() {
        visibleModules.clear()
        cards.forEach { category ->
            visibleModules[category.tag] = cardRenderer.moduleCountFor(category, search.text)
        }
    }

    // ---- text input plumbing ----

    private fun syncTextInput() {
        // SDL only produces character events while text input is running. The interface card draws the field inside
        // the card, not as a screen-space capsule, so there is no screen rectangle to key this off: the field being
        // edited is what decides, and the IME rectangle is only a placement hint when one exists.
        if (!isTextInputActive) {
            stopTextInput()
            return
        }
        val rect = when {
            valueEditor != null -> editorRect
            searchFocused -> searchRect
            else -> null
        }
        val manager = mc.textInputManager()
        if (!textInputStarted) {
            manager.startTextInput(this)
            textInputStarted = true
        }
        // A world card has no screen rectangle, so only the flat layout tells the IME where it is.
        if (rect == null || isWorldMode) return
        manager.setTextInputArea(
            (layoutOriginX + rect[0] * layoutScale).roundToInt(),
            (layoutOriginY + rect[1] * layoutScale).roundToInt(),
            ((rect[0] + rect[2]) * layoutScale).roundToInt(),
            ((rect[1] + rect[3]) * layoutScale).roundToInt(),
        )
    }

    private fun stopTextInput() {
        if (textInputStarted) {
            mc.textInputManager().stopTextInput(this)
            textInputStarted = false
        }
        preedit = ""
    }

    override fun preeditUpdated(event: PreeditEvent?): Boolean {
        if (!isTextInputActive) return false
        preedit = event?.fullText.orEmpty()
        return true
    }

    override fun isPauseScreen() = false

    override fun isInGameUi() = true

    /**
     * The scene behind the interface is already frosted by the glass backdrop before this pass, so the screen adds
     * nothing to it: dimming here would stack a second scrim on top of the material and flatten the glass.
     */
    override fun extractBackground(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) = Unit

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        lastPointer = mouseX.toFloat() to mouseY.toFloat()
        updateFlatLayout()
        if (isWorldMode) {
            worldSession.updateMouseGrab()
            // A slider is dragged by the crosshair the same way a card is: the pointer is the ray, and the design
            // coordinate it lands on is what the handle follows.
            if (activeSlider != null) {
                worldSession.hoveredCard?.cursor?.let { updateSlider(it.first) }
            }
            // The cards are drawn by the world render pass; only the shared chrome stays on screen. Its glass samples
            // the backdrop the world pass already frosted this frame.
            drawWorldChrome(graphics)
            return
        }
        // The pointer goes in as the raw screen point: `designPoint` maps it through the same card frame the painter
        // translates by, so pre-subtracting the layout origin here shifted every hover by that origin twice and made
        // the row under the cursor light up the row below it.
        drawFlat(graphics, mouseX.toFloat(), mouseY.toFloat())
    }

    /**
     * Paints one card for the world session.
     *
     * The world cards are drawn as vector geometry, so this hands the painter a [WorldCardCanvas] instead of a GUI
     * surface: the layout, the palette and the hit tests are the same ones the flat mode uses.
     */
    internal fun paintWorldCard(
        canvas: CardCanvas,
        category: String,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        time: Long,
    ) {
        if (category == SEARCH_CARD) {
            drawSearchCard(canvas, pointer, opacity, time, height = mainCardHeight)
            return
        }
        if (category == MUSIC_CARD) {
            MusicCardPainter.draw(
                canvas, pointer, opacity, time, tokensFor(backgroundLightness()),
                WorldMusicCard.clampScroll(musicScroll, MusicController.queueTracks.size),
            )
            return
        }
        if (category == LANGUAGE_CARD) {
            drawLanguageCard(canvas, pointer, opacity, tokensFor(backgroundLightness()), CardLayout.CARD_HEIGHT)
            return
        }
        if (category.startsWith(SETTINGS_TAG_PREFIX)) {
            val module = moduleOfSettingsTag(category) ?: return
            cardRenderer.drawSettingsCard(
                canvas, module, flattenValueRows(module),
                settingsScrolls[category] ?: 0f,
                pointer, opacity,
                tokens = tokensFor(backgroundLightness()),
                hoverMix = hoverMix, pressMix = pressMix,
                elevation = 1.2f,
            )
            return
        }
        parseChoiceTag(category)?.let { (moduleName, valueName) ->
            val module = ModuleManager[moduleName] ?: return
            val value = module.settings[valueName] ?: return
            cardRenderer.drawChoiceCard(
                canvas, valueDisplayName(valueName), moduleDisplayName(module.name),
                choiceOptions(value), selectedChoice(value),
                choiceScrolls[category] ?: 0f,
                pointer, opacity,
                accent = ClickGuiPalette.accentFor(module.category.tag),
                tokens = tokensFor(backgroundLightness()),
                hoverMix = hoverMix, pressMix = pressMix,
                elevation = 1.2f,
            )
            return
        }
        val moduleCategory = cards.firstOrNull { it.tag == category } ?: return
        val modules = visibleModules[category] ?: cardRenderer.moduleCountFor(moduleCategory, search.text)
        // The hologram is a light material over the scene, which is what keeps white type legible on grass, stone and
        // sky alike; the level's own sky light decides whether the dark material reads better. A category card in the
        // world does not fold settings open inline - the right button hangs them beside main as their own card.
        cardRenderer.draw(
            canvas, moduleCategory, modules,
            null,
            emptyList(),
            scrolls[category] ?: 0f,
            pointer, opacity, time,
            tokens = tokensFor(backgroundLightness()),
            hoverMix = hoverMix, pressMix = pressMix, selectionMix = selectionMix,
            elevation = 1.2f,
        )
    }

    private fun selectedSettings(category: ModuleCategory): List<Value<*>> =
        selectedModule?.takeIf { it.category == category }?.let(::flattenValueRows).orEmpty()

    /** One hit target on the interface card, resolved from a design-space point. */
    private sealed interface MainTarget {
        data class Category(val tag: String) : MainTarget
        data object Music : MainTarget
        data object OpenPlayer : MainTarget
        data object DeskPet : MainTarget
        data object OpenDeskPet : MainTarget

        /** The settings card of a module that has no row inside a category card, opened with the right button. */
        data class Settings(val module: ClientModule) : MainTarget

        /** The language card: one row per language, drawn like a settings card. */
        data object Language : MainTarget

        /** Opens the position editor: a screen-shaped card where the on-screen modules can be dragged. */
        data object Positions : MainTarget
    }

    /**
     * The row of the interface card under [point], or `null` when the point is not on a row.
     *
     * It walks [mainRowEntries] through [mainRows], the same list and the same geometry the painter uses, so a click
     * lands on the switch the player sees under the pointer, in either mode.
     */
    private fun mainTargetAt(point: Pair<Float, Float>, button: Int = InputConstants.MOUSE_BUTTON_LEFT): MainTarget? {
        if (point.first < 0f || point.first > CardLayout.CARD_WIDTH) return null
        val layout = mainRows()
        // The rows live in the card's scroll band, so a press above or below it belongs to nothing.
        if (point.second !in layout.viewportTop..layout.viewportBottom) return null
        val rows = mainRowEntries()
        val index = ((point.second - layout.viewportTop + mainScroll) / layout.rowHeight).toInt()
        if (index in rows.indices) {
            val row = rows[index]
            // The chevron has its own strip between the label and the toggle, so a press on the toggle still toggles
            // instead of opening a window.
            val chevron = row.open
            if (chevron != null) {
                val toggleLeft = CardLayout.CARD_WIDTH - CardLayout.PADDING - MAIN_TOGGLE_WIDTH
                val chevronRight = toggleLeft - MAIN_CHEVRON_GAP
                val chevronLeft = chevronRight - MAIN_CHEVRON_STRIP
                if (point.first in chevronLeft..chevronRight) return chevron
            }
            // The music player and the desk pet have no row inside a category card, so the right button is the only way
            // to their values: it opens their settings card instead of toggling them.
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                row.settings?.let { return MainTarget.Settings(it) }
            }
            return row.target
        }
        return null
    }

    /** Opens the music player window, in either mode. */
    private fun openMusicPlayer() {
        mc.execute { mc.gui.setScreen(NativeMusicScreen()) }
    }

    /** Opens the desk pet's own window, where its picture and its parameters are on screen together. */
    private fun openDeskPetWindow() {
        mc.execute { mc.gui.setScreen(NativeDeskPetScreen()) }
    }

    /** Test hook: opens the pet's window the way the Desk pet row does. */
    internal fun openDeskPetForTest() {
        mc.gui.setScreen(NativeDeskPetScreen())
    }

    /** Applies a press on one of the interface card's rows. */
    private fun clickMainTarget(target: MainTarget) {
        when (target) {
            is MainTarget.Category -> {
                val visible = if (isWorldMode) {
                    worldSession.isCategoryVisible(target.tag)
                } else {
                    ModuleClickGui.isCategoryVisible(target.tag)
                }
                setCategoryVisible(target.tag, !visible)
            }
            MainTarget.Music -> if (isWorldMode) {
                // In the world the switch is the card itself: turning it on hangs the player beside main and starts
                // the module, turning it off takes the card away again.
                val visible = !worldSession.isCategoryVisible(MUSIC_CARD)
                if (visible) ModuleMusic.enabled = true
                setCategoryVisible(MUSIC_CARD, visible)
            } else {
                ModuleMusic.enabled = !ModuleMusic.enabled
            }
            MainTarget.OpenPlayer -> openMusicPlayer()
            MainTarget.DeskPet -> ModuleDeskPet.enabled = !ModuleDeskPet.enabled
            MainTarget.OpenDeskPet -> openDeskPetWindow()
            is MainTarget.Settings -> toggleSettingsCard(target.module)
            MainTarget.Language -> toggleLanguageCard()
            MainTarget.Positions -> mc.execute { mc.gui.setScreen(NativePositionEditorScreen()) }
        }
    }

    /** Opens or closes the language card. */
    private fun toggleLanguageCard() {
        val tag = LANGUAGE_CARD
        val open = if (isWorldMode) worldSession.isCategoryVisible(tag) else tag in flatSettingsCards
        setCategoryVisible(tag, !open)
    }

    /** The language card is a card of the row like any other; it is not a module, so it has no settings tag. */
    private fun languageCardOpen(): Boolean =
        if (isWorldMode) worldSession.isCategoryVisible(LANGUAGE_CARD) else LANGUAGE_CARD in flatSettingsCards

    /**
     * Opens or closes the settings card of [module].
     *
     * In the world mode it is a hologram beside main; in the flat mode it joins the row. A module whose values are
     * already open closes them again, which is what makes the right button a toggle rather than an accumulating pile of
     * panes.
     */
    private fun toggleSettingsCard(module: ClientModule) {
        val tag = settingsTagOf(module)
        val open = if (isWorldMode) worldSession.isCategoryVisible(tag) else tag in flatSettingsCards
        setCategoryVisible(tag, !open)
        showStatus(if (open) {
            ui(Strings.CLOSED_MODULE, moduleDisplayName(module.name))
        } else {
            ui(Strings.SETTINGS_OF, moduleDisplayName(module.name))
        })
    }

    /**
     * The interface card: a card-sized pane that holds the search field and says what the crosshair does.
     *
     * It is deliberately not a HUD capsule. The world interface is a place the player stands in, so its controls hang
     * in that place like everything else - the field is a control on a card, and the card can be dragged, pushed and
     * read from both sides exactly like a category card.
     */
    @Suppress("CognitiveComplexMethod", "LongParameterList")
    private fun drawSearchCard(
        canvas: CardCanvas,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        time: Long,
        height: Float = CardLayout.CARD_HEIGHT,
        tokens: LiquidGlassTokens = tokensFor(backgroundLightness()),
    ) {
        val accent = ClickGuiPalette.blue
        val left = CardLayout.PADDING
        val right = CardLayout.CARD_WIDTH - CardLayout.PADDING

        LiquidGlass.surface(
            canvas, 0f, 0f, CardLayout.CARD_WIDTH, height,
            CardLayout.CARD_RADIUS, tokens, opacity, 1.2f, accent,
            interactive = if (pointer != null) 1f else 0f,
        )
        canvas.text(ui(Strings.MAIN_CARD).uppercase(), left, 16f, tokens.text.fade(opacity),
            CardLayout.TYPE_TITLE)
        canvas.text(ui(Strings.INTERFACE_SUBTITLE), left, 38f, tokens.textMuted.fade(opacity * 0.9f),
            CardLayout.TYPE_META)

        // The field itself: a sunk capsule with the same optics as the flat one, so it reads as the same control.
        val fieldTop = 64f
        val fieldBottom = fieldTop + 34f
        canvas.roundedRect(left, fieldTop, right, fieldBottom, (fieldBottom - fieldTop) / 2f,
            tokens.absorb.fade(opacity * (if (searchFocused) 0.55f else 0.38f)),
            outline = (if (searchFocused) accent else tokens.refract)
                .fade(opacity * (if (searchFocused) 0.7f else 0.28f)),
            outlineWidth = 1.1f)
        val glassX = left + 12f
        val glassY = fieldTop + 13f
        canvas.roundedRect(glassX, glassY, glassX + 7f, glassY + 7f, 3.5f, Color4b.TRANSPARENT,
            outline = tokens.textMuted.fade(opacity), outlineWidth = 1.2f)
        canvas.polyline(floatArrayOf(glassX + 6f, glassY + 6f, glassX + 10f, glassY + 10f),
            tokens.textMuted.fade(opacity * 0.9f))

        // The hint stays up while the field is empty and focused: an open field with nothing in it reads as a broken
        // control, and the caret after the hint still says where typing goes.
        val empty = search.text.isEmpty()
        val query = when {
            preedit.isNotEmpty() && valueEditor == null -> search.text + preedit
            empty -> ui(Strings.SEARCH_MODULES)
            else -> search.text
        }
        val cursor = if (searchFocused && preedit.isEmpty() && time / 530L % 2L == 0L) "|" else ""
        val fieldColor = if (empty) tokens.textMuted else tokens.text
        canvas.text(
            query + cursor, left + 28f, fieldTop + 8f, fieldColor.fade(opacity), CardLayout.TYPE_BODY,
            right - left - 40f,
        )

        drawMainRows(canvas, pointer, opacity, tokens, left, right)
    }

    /** One row of the interface card: its label, its state, and what clicking it - or its chevron - does. */
    private class MainRow(
        val label: String,
        val on: Boolean,
        val accent: Color4b,
        val target: MainTarget,
        /** A trailing chevron that opens the row's own window, when the row has one. */
        val open: MainTarget? = null,
        /** Module whose settings card the right button opens; `null` for a category, which has a card of its own. */
        val settings: ClientModule? = null,
    )

    /**
     * The interface card's rows, in the order they are drawn.
     *
     * One list feeds both the painter and the hit test, so the switch the player sees under the pointer is the switch
     * that answers the click - two copies of the same arithmetic would drift apart the moment one of them changed.
     */
    private fun mainRowEntries(): List<MainRow> = buildList {
        // The interface card is where the player decides which parts of the client exist on screen. Hiding a card here
        // removes it from the flat grid and from the world ring, so the choice holds in both modes.
        allCategories.forEach { category ->
            val visible = if (isWorldMode) {
                worldSession.isCategoryVisible(category.tag)
            } else {
                ModuleClickGui.isCategoryVisible(category.tag)
            }
            add(
                MainRow(
                    categoryName(category.tag), visible, ClickGuiPalette.accentFor(category.tag),
                    MainTarget.Category(category.tag),
                ),
            )
        }
        // In the world the music switch is the holographic card's existence; in flat mode it is the module. Its
        // chevron opens the player in either mode.
        val musicOn = if (isWorldMode) worldSession.isCategoryVisible(MUSIC_CARD) else ModuleMusic.enabled
        add(
            MainRow(
                ui(Strings.MUSIC), musicOn, ClickGuiPalette.accentFor("RENDER"), MainTarget.Music,
                MainTarget.OpenPlayer,
                settings = ModuleMusic,
            ),
        )
        // The pet is a picture, so it gets a switch and a window instead of a dozen rows in this list.
        add(
            MainRow(
                ui(Strings.DESK_PET), ModuleDeskPet.enabled, ClickGuiPalette.accentFor("RENDER"),
                MainTarget.DeskPet, MainTarget.OpenDeskPet, settings = ModuleDeskPet,
            ),
        )
        // Every on-screen module can be dragged into place, which is a screen of its own rather than a row: the card it
        // opens is a model of the display, and a switch in a list cannot show where something will land.
        add(
            MainRow(
                ui(Strings.POSITIONS), true, ClickGuiPalette.accentFor("RENDER"), MainTarget.Positions,
            ),
        )
        // The language row opens its own card rather than cycling in place: two choices in a row with no visible
        // alternatives makes the player press it to find out what the other one is.
        add(
            MainRow(
                ui(Strings.LANGUAGE), true, ClickGuiPalette.accentFor("MISC"), MainTarget.Language,
            ),
        )
    }

    /** Draws the interface card's rows: one switch per category, then the client's own two controls. */
    private fun drawMainRows(
        canvas: CardCanvas,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        tokens: LiquidGlassTokens,
        left: Float,
        right: Float,
    ) {
        val layout = mainRows()
        mainScroll = mainScroll.coerceIn(0f, layout.scrollMax)
        canvas.text(ui(Strings.CATEGORIES), left, layout.top, tokens.textMuted.fade(opacity * 0.9f),
            CardLayout.TYPE_META, right - left)

        canvas.clip(left - 4f, layout.viewportTop, right + 4f, layout.viewportBottom) {
            drawMainRowList(canvas, pointer, opacity, tokens, left, right, layout)
        }
        drawMainScrollbar(canvas, tokens, opacity, right, layout)
    }

    /** The rows themselves, inside the interface card's scroll band. */
    private fun drawMainRowList(
        canvas: CardCanvas,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        tokens: LiquidGlassTokens,
        left: Float,
        right: Float,
        layout: ClickGuiMainRows.Layout,
    ) {
        mainRowEntries().forEachIndexed { index, row ->
            val y = layout.rowY(index, mainScroll)
            val hovered = pointer != null && pointer.first in left..right &&
                pointer.second in y..(y + layout.rowHeight) &&
                pointer.second in layout.viewportTop..layout.viewportBottom
            if (hovered) {
                canvas.roundedRect(left - 4f, y - 1f, right + 4f, y + layout.rowHeight - 3f, 6f,
                    tokens.refract.fade(opacity * 0.10f))
            }
            val toggleLeft = right - MAIN_TOGGLE_WIDTH
            val chevronRight = toggleLeft - MAIN_CHEVRON_GAP
            val chevronLeft = chevronRight - MAIN_CHEVRON_STRIP
            val labelRoom = if (row.open != null) {
                right - left - (MAIN_TOGGLE_WIDTH + MAIN_CHEVRON_GAP + MAIN_CHEVRON_STRIP) - 10f
            } else {
                right - left - MAIN_TOGGLE_WIDTH - 10f
            }
            // The label is centred in its row: a stretched card gives the rows room, and a label pinned to the top
            // would then float away from the switch it belongs to.
            val rowMiddle = y + layout.rowHeight / 2f
            val labelY = rowMiddle - canvas.lineHeight(CardLayout.TYPE_BODY) / 2f
            canvas.text(row.label, left, labelY, (if (row.on) tokens.text else tokens.textMuted).fade(opacity),
                CardLayout.TYPE_BODY, labelRoom)
            if (row.open != null) {
                drawChevron(canvas, chevronLeft + 4f, chevronRight - 2f, rowMiddle, tokens, opacity)
            }
            val toggleTop = y + (layout.rowHeight - MAIN_TOGGLE_HEIGHT) / 2f
            LiquidGlass.toggle(
                canvas, toggleLeft, toggleTop, right, toggleTop + MAIN_TOGGLE_HEIGHT, row.on, tokens,
                opacity * 0.95f, row.accent, travel = if (row.on) 1f else 0f,
            )
        }
    }

    /** A hairline scrollbar beside the interface card's rows, drawn only when they do not all fit. */
    private fun drawMainScrollbar(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        opacity: Float,
        right: Float,
        layout: ClickGuiMainRows.Layout,
    ) {
        val max = layout.scrollMax
        if (max <= 0f) return
        val height = layout.viewportBottom - layout.viewportTop
        val barHeight = (height * height / (height + max)).coerceAtLeast(18f)
        val y = layout.viewportTop + (height - barHeight) * mainScroll / max
        canvas.roundedRect(right + 6f, y, right + 8f, y + barHeight, 1f, tokens.refract.fade(opacity * 0.5f))
    }

    /** The small chevron that opens a row's own window, drawn inside the strip that answers for it. */
    private fun drawChevron(
        canvas: CardCanvas,
        left: Float,
        right: Float,
        centreY: Float,
        tokens: LiquidGlassTokens,
        opacity: Float,
    ) {
        // The disclosure mark, drawn the way the module rows draw theirs: one hairline chevron pointing right, at the
        // proportions that stay a single mark instead of breaking into segments.
        val x = (left + right) / 2f - 2f
        val color = tokens.textMuted.fade(opacity * 0.9f)
        canvas.polyline(
            floatArrayOf(
                x, centreY - 3.4f,
                x + 3.4f, centreY,
                x + 3.4f, centreY,
                x, centreY + 3.4f,
            ),
            color,
        )
    }


    // ---- flat layout ----

    /**
     * Solves the flat layout: the main card first, then one column per shown category, side by side.
     *
     * The row is fitted to the window, so the interface adapts to any resolution instead of spilling past an edge;
     * when even the readability floor cannot fit it, [rowPan] lets the player push it sideways. The Maths lives in
     * [FlatGridLayout] so it can be tested without a window.
     */
    private fun updateFlatLayout() {
        val settingsTags = flatSettingsTags()
        val count = 1 + cards.size + settingsTags.size
        // The height the cards want, handed to the solver so it can shrink the row to fit it as well as the width.
        val wantedHeight = ClickGuiMainRows.naturalHeight(allCategories.size + MAIN_EXTRA_ROWS)
        val grid = FlatGridLayout.solve(
            width.toFloat(), height.toFloat(), count,
            ModuleClickGui.nativeUiScale, rowPan, wantedHeight,
        )
        layoutScale = grid.scale
        layoutOriginX = grid.originX
        layoutOriginY = grid.originY
        rowPanRange = grid.panRange
        rowPan = rowPan.coerceIn(0f, rowPanRange)

        cardOrigins.clear()
        cardHeights.clear()
        // One height for the whole row, taken from the interface card's own list.
        //
        // Stretching every card to the window left a long empty body under the last row of a short list; sizing each
        // card to its own content made the row end in a ragged edge. The row is one object, so its cards share one
        // height - the height the interface card needs for its switches - and a list longer than that scrolls inside
        // its card, which is what the cards already do.
        // With the row solved for both dimensions the card has the height its switches need; the world mode keeps its
        // own placement height and scrolls a shorter card instead.
        val rowHeight = if (isWorldMode) grid.cardHeight else wantedHeight
        cardOrigins[SEARCH_CARD] = 0f to 0f
        cardHeights[SEARCH_CARD] = rowHeight
        cards.forEachIndexed { index, category ->
            // Slot 0 is the main card, so the first category sits one place to its right.
            cardOrigins[category.tag] = FlatGridLayout.slotX(index + 1) to 0f
            cardHeights[category.tag] = rowHeight
        }
        // A module's settings card follows the categories, in the order the player opened them.
        settingsTags.forEachIndexed { index, tag ->
            cardOrigins[tag] = FlatGridLayout.slotX(1 + cards.size + index) to 0f
            cardHeights[tag] = rowHeight
        }
    }

    /** Settings cards open in the flat row, in the order they were opened. */
    private fun flatSettingsTags(): List<String> {
        flatSettingsCards.removeAll { it != LANGUAGE_CARD && moduleOfSettingsTag(it) == null }
        return flatSettingsCards.toList()
    }


    /** Design-space height of the flat card [tag], or the designed height when it is not shown. */
    private fun heightOf(tag: String): Float = cardHeights[tag] ?: CardLayout.CARD_HEIGHT

    /** Design-space origin of a card in the flat layout, or `null` when it is not shown. */
    private fun flatOrigin(category: ModuleCategory): Pair<Float, Float>? = cardOrigins[category.tag]

    /** Tags of the flat cards in layout order: the main card, then the shown categories. */
    private fun flatTags(): List<String> = listOf(SEARCH_CARD) + cards.map { it.tag }

    private fun drawFlat(graphics: GuiGraphicsExtractor, pointerX: Float, pointerY: Float) {
        val reveal = reveal
        val canvas = GuiCardCanvas(graphics, renderer)
        val tokens = tokensFor(backgroundLightness())

        // The scene behind the whole window is already frosted by GlassBackdrop, which composites it before this pass,
        // so the panels only have to be a denser version of that same material.
        tickAnimation()
        pollFlatPointer()

        // The main card first: it is where the player builds the rest of the row, so it is drawn like any other card
        // and dragged like one, and it never leaves the leftmost slot unless the player moves it.
        drawFlatMainCard(graphics, canvas, tokens, pointerX, pointerY)

        cards.forEach { category ->
            val origin = flatOrigin(category) ?: return@forEach
            val cardHeight = heightOf(category.tag)
            val pointer = designPoint(category.tag, pointerX, pointerY)
            val pointerInside = pointer.first in 0f..CardLayout.CARD_WIDTH &&
                pointer.second in 0f..cardHeight

            graphics.pose().withPush {
                val frame = cardFrame(category.tag, origin)
                // A grid that is taller than the window is panned, so a card can hang past the top or bottom edge.
                // Clipping here keeps the overflow from being painted over the search bar and the status line. The
                // rectangle is dropped when the visible sliver would round to no device pixel at all: the renderer
                // rejects an empty scissor instead of skipping it.
                val clipLeft = maxOf(frame[0], 0f)
                val clipTop = maxOf(frame[1], 0f)
                val clipRight = minOf(frame[0] + CardLayout.CARD_WIDTH * frame[2], width.toFloat())
                val clipBottom = minOf(frame[1] + cardHeight * frame[2], height.toFloat())
                if (clipRight - clipLeft < MIN_CLIP_UNITS || clipBottom - clipTop < MIN_CLIP_UNITS) return@withPush
                graphics.withScissor(clipLeft, clipTop, clipRight, clipBottom) {
                    translate(frame[0], frame[1])
                    scale(frame[2])
                    // The cards rise and settle on a spring instead of sliding in linearly, staggered by column so
                    // the grid assembles itself rather than appearing as one sheet.
                    val column = cards.indexOf(category)
                    val stagger = Motion.progress(
                        (Util.getMillis() - openedAt - column * 24L).toFloat(), Motion.SURFACE,
                    )
                    val arrival = appearCurve(stagger)
                    translate(0f, (1f - arrival) * 14f)
                    scale(0.965f + 0.035f * arrival)
                    val modules = visibleModules[category.tag].orEmpty()
                    cardRenderer.draw(
                        canvas, category, modules,
                        selectedModule?.takeIf { it.category == category },
                        selectedSettings(category),
                        scrolls[category.tag] ?: 0f,
                        pointer.takeIf { pointerInside }, reveal * arrival, Util.getMillis(),
                        tokens = tokens,
                        hoverMix = hoverMix, pressMix = pressMix, selectionMix = selectionMix,
                        elevation = 1.3f,
                        height = cardHeight,
                    )
                    // A held edge is a promise: the pane draws its own resize grip so the affordance is visible
                    // before anyone thinks to look for it.
                    drawResizeGrip(canvas, tokens, reveal, category.tag == resizeCard,
                        cardScales[category.tag] ?: 1f, cardHeight)
                }
            }
        }

        drawFlatSettingsCards(graphics, canvas, tokens, pointerX, pointerY)

        drawChrome(graphics)
        // The popup is drawn last: it is a modal list over the whole window, and the hit test above already gives it
        // the first refusal on every click.
        expandedChoices?.let {
            // The list's own viewport is what bounds its scroll; the popup recomputes it every frame it is open.
            choiceScroll.viewportHeight = height.toFloat() - 88f
            choiceScroll.contentHeight = it.entries.size * 26f
            choiceScroll.clamp()
            drawChoicePopup(canvas, it, tokens)
        }
        if (statusMessage != null && Util.getMillis() > statusUntil) statusMessage = null
    }

    /**
     * Draws the multi-select list the player opened from a settings row.
     *
     * The geometry is the one [clickChoicePopup] hit-tests - one helper for both, so the row under the pointer is the
     * row that toggles. The list is a window-sized sheet rather than a floating card because it is modal: nothing under
     * it answers a click until it closes.
     */
    private fun drawChoicePopup(canvas: CardCanvas, popup: ChoicePopup, tokens: LiquidGlassTokens) {
        val popupWidth = min(300f, width - 40f)
        val rowHeight = 26f
        val popupHeight = (popup.entries.size * rowHeight + 48f).coerceAtMost(height - 40f).coerceAtLeast(90f)
        val left = (width - popupWidth) / 2f
        val top = (height - popupHeight) / 2f

        // A scrim dims the window instead of hiding it: the player can still see which module the list belongs to.
        canvas.quad(0f, 0f, width.toFloat(), height.toFloat(), Color4b(0x66000000))

        canvas.glass(left, top, left + popupWidth, top + popupHeight, 14f, tokens.glassTint,
            density = 0.85f, body = 0.8f)
        canvas.text(popup.title, left + 16f, top + 12f, tokens.text, 0.86f, popupWidth - 32f)
        canvas.quad(left + 16f, top + 32f, left + popupWidth - 16f, top + 33f, tokens.refract.fade(0.35f))

        val bodyTop = top + 36f
        val bodyBottom = top + popupHeight - 12f
        canvas.clip(left + 8f, bodyTop, left + popupWidth - 8f, bodyBottom) {
            for (index in popup.entries.indices) {
                val rowTop = bodyTop + index * rowHeight - choiceScroll.offset
                if (rowTop + rowHeight >= bodyTop && rowTop <= bodyBottom) {
                    drawChoiceRow(canvas, popup, index, left, popupWidth, rowTop, rowHeight, tokens)
                }
            }
        }
    }

    /** One row of the multi-select list: its hover, its checkbox and its label. */
    private fun drawChoiceRow(
        canvas: CardCanvas,
        popup: ChoicePopup,
        index: Int,
        left: Float,
        popupWidth: Float,
        rowTop: Float,
        rowHeight: Float,
        tokens: LiquidGlassTokens,
    ) {
        val entry = popup.entries[index]
        val selected = entry.isSelected()
        val hovered = lastPointer.first in left..(left + popupWidth) &&
            lastPointer.second in rowTop..(rowTop + rowHeight)
        if (hovered) {
            canvas.roundedRect(left + 10f, rowTop + 1f, left + popupWidth - 10f, rowTop + rowHeight - 2f,
                7f, tokens.refract.fade(0.16f))
        }
        // A checkbox, not a switch: the list can hold several answers at once, and a tick is what says so.
        val boxLeft = left + 18f
        val boxTop = rowTop + (rowHeight - 12f) / 2f
        canvas.roundedRect(boxLeft, boxTop, boxLeft + 12f, boxTop + 12f, 3f,
            if (selected) ClickGuiPalette.blue else tokens.absorb.fade(0.35f),
            outline = (if (selected) ClickGuiPalette.blue else tokens.refract).fade(0.7f),
            outlineWidth = 1f)
        if (selected) {
            canvas.roundedRect(boxLeft + 3f, boxTop + 3f, boxLeft + 9f, boxTop + 9f, 1.5f, Color4b.WHITE)
        }
        canvas.text(entry.label, boxLeft + 20f, rowTop + 5f,
            if (selected || hovered) tokens.text else tokens.textSecondary, 0.7f,
            left + popupWidth - boxLeft - 32f)
    }

    /**
     * Draws the module settings cards the player opened from the interface card.
     *
     * They are ordinary cards of the row - same material, same drag, same hit tests - so a setting is edited the same
     * way wherever it lives. The music player and the desk pet, which have no module row of their own in a category
     * card, reach their values through here.
     */
    private fun drawFlatSettingsCards(
        graphics: GuiGraphicsExtractor,
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointerX: Float,
        pointerY: Float,
    ) {
        flatSettingsTags().forEachIndexed { index, tag ->
            val module = moduleOfSettingsTag(tag)
            val origin = cardOrigins[tag] ?: return@forEachIndexed
            if (module == null && tag != LANGUAGE_CARD) return@forEachIndexed
            val cardHeight = heightOf(tag)
            val pointer = designPoint(tag, pointerX, pointerY)
            val pointerInside = pointer.first in 0f..CardLayout.CARD_WIDTH && pointer.second in 0f..cardHeight

            graphics.pose().withPush {
                val frame = cardFrame(tag, origin)
                val clipLeft = maxOf(frame[0], 0f)
                val clipTop = maxOf(frame[1], 0f)
                val clipRight = minOf(frame[0] + CardLayout.CARD_WIDTH * frame[2], width.toFloat())
                val clipBottom = minOf(frame[1] + cardHeight * frame[2], height.toFloat())
                if (clipRight - clipLeft < MIN_CLIP_UNITS || clipBottom - clipTop < MIN_CLIP_UNITS) return@withPush
                graphics.withScissor(clipLeft, clipTop, clipRight, clipBottom) {
                    translate(frame[0], frame[1])
                    scale(frame[2])
                    val stagger = Motion.progress(
                        (Util.getMillis() - openedAt - (cards.size + index) * 24L).toFloat(), Motion.SURFACE,
                    )
                    val arrival = appearCurve(stagger)
                    translate(0f, (1f - arrival) * 14f)
                    scale(0.965f + 0.035f * arrival)
                    if (module == null) {
                        drawLanguageCard(canvas, pointer.takeIf { pointerInside }, reveal * arrival, tokens, cardHeight)
                    } else {
                        cardRenderer.drawSettingsCard(
                            canvas, module, flattenValueRows(module),
                            settingsScrolls[tag] ?: 0f,
                            pointer.takeIf { pointerInside }, reveal * arrival,
                            tokens = tokens,
                            hoverMix = hoverMix, pressMix = pressMix,
                            elevation = 1.3f,
                            width = CardLayout.CARD_WIDTH,
                            height = cardHeight,
                        )
                    }
                    drawResizeGrip(canvas, tokens, reveal, tag == resizeCard,
                        cardScales[tag] ?: 1f, cardHeight)
                }
            }
        }
    }

    /**
     * The language card: one row per language, with the current one carrying the accent.
     *
     * It is drawn like a settings card because it is one - a short list of exclusive choices - so the player reads it
     * with the habits they already have instead of learning a new kind of pane.
     */
    private fun drawLanguageCard(
        canvas: CardCanvas,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        tokens: LiquidGlassTokens,
        height: Float,
    ) {
        val left = CardLayout.PADDING
        val right = CardLayout.CARD_WIDTH - CardLayout.PADDING
        LiquidGlass.surface(
            canvas, 0f, 0f, CardLayout.CARD_WIDTH, height,
            CardLayout.CARD_RADIUS, tokens, opacity, 1.3f, ClickGuiPalette.accentFor("MISC"),
        )
        canvas.text(ui(Strings.LANGUAGE), left, 16f, tokens.text.fade(opacity), CardLayout.TYPE_TITLE)
        canvas.text(ui(Strings.LANGUAGE_HINT), left, 38f, tokens.textMuted.fade(opacity * 0.9f),
            CardLayout.TYPE_META, right - left)
        LiquidGlass.divider(canvas, left, right, 58f, tokens, opacity)

        val rowHeight = CardLayout.SETTING_ROW_HEIGHT
        UILanguageChoice.entries.forEachIndexed { index, choice ->
            val top = 68f + index * rowHeight
            val bottom = top + rowHeight - 4f
            val selected = UILanguage.current == choice
            val hovered = pointer != null && pointer.first in left..right && pointer.second in top..bottom
            if (selected) {
                LiquidGlass.surface(
                    canvas, left, top, right, bottom, LiquidGlass.RADIUS_ROW, tokens,
                    opacity = opacity * 0.85f, elevation = 0.35f, accent = ClickGuiPalette.accentFor("MISC"),
                    interactive = 0.25f,
                )
            } else if (hovered) {
                canvas.roundedRect(left, top, right, bottom, LiquidGlass.RADIUS_ROW,
                    tokens.refract.fade(opacity * 0.12f))
            }
            canvas.text(choice.label, left + 12f, top + (rowHeight - 4f) / 2f - 5f,
                (if (selected) tokens.text else tokens.textSecondary).fade(opacity), CardLayout.TYPE_BODY,
                right - left - 40f)
            if (selected) {
                canvas.roundedRect(right - 16f, top + (rowHeight - 4f) / 2f - 3f, right - 10f,
                    top + (rowHeight - 4f) / 2f + 3f, 3f, ClickGuiPalette.accentFor("MISC").fade(opacity))
            }
        }
    }

    /**
     *
     * It is the same card the world mode hangs beside the player - the search field and one switch per category - so
     * the two modes teach one interface instead of two. In the flat mode it sits at the left of the row, and every
     * category it switches on appears immediately to its right.
     */
    private fun drawFlatMainCard(
        graphics: GuiGraphicsExtractor,
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointerX: Float,
        pointerY: Float,
    ) {
        val origin = cardOrigins[SEARCH_CARD] ?: return
        val cardHeight = heightOf(SEARCH_CARD)
        val pointer = designPoint(SEARCH_CARD, pointerX, pointerY)
        val pointerInside = pointer.first in 0f..CardLayout.CARD_WIDTH && pointer.second in 0f..cardHeight

        graphics.pose().withPush {
            val frame = cardFrame(SEARCH_CARD, origin)
            val clipLeft = maxOf(frame[0], 0f)
            val clipTop = maxOf(frame[1], 0f)
            val clipRight = minOf(frame[0] + CardLayout.CARD_WIDTH * frame[2], width.toFloat())
            val clipBottom = minOf(frame[1] + cardHeight * frame[2], height.toFloat())
            if (clipRight - clipLeft < MIN_CLIP_UNITS || clipBottom - clipTop < MIN_CLIP_UNITS) return@withPush
            graphics.withScissor(clipLeft, clipTop, clipRight, clipBottom) {
                translate(frame[0], frame[1])
                scale(frame[2])
                val stagger = Motion.progress((Util.getMillis() - openedAt).toFloat(), Motion.SURFACE)
                val arrival = appearCurve(stagger)
                translate(0f, (1f - arrival) * 14f)
                scale(0.965f + 0.035f * arrival)
                // The world painter lays the card out against the designed height; the flat card is stretched to the
                // window, so the rows below the search field are given the taller body.
                drawSearchCard(canvas, pointer.takeIf { pointerInside }, reveal * arrival, Util.getMillis(),
                    height = cardHeight, tokens = tokens)
                drawResizeGrip(canvas, tokens, reveal, SEARCH_CARD == resizeCard,
                    cardScales[SEARCH_CARD] ?: 1f, cardHeight)
            }
        }
    }

    /**
     * Screen position and scale of one flat card: `x, y, scale`.
     *
     * A resized card grows around its own centre, so its neighbours keep the cells they were given and the grid never
     * reflows because one card was made bigger.
     */
    private fun cardFrame(tag: String, origin: Pair<Float, Float>): FloatArray {
        val cardScale = cardScales[tag] ?: 1f
        val (dragX, dragY) = cardDragOffsets[tag] ?: (0f to 0f)
        // The drag offset is applied before the resize shrink so a resized card still moves as one block, and it is
        // clamped so the card stays inside the window: a card dragged half off-screen would be unreachable on the
        // half that is not drawn.
        val baseX = (layoutOriginX + origin.first * layoutScale + dragX)
            .coerceIn(0f, (width - CardLayout.CARD_WIDTH * layoutScale * cardScale).coerceAtLeast(0f))
        val cardHeight = heightOf(tag) * cardScale
        val baseY = (layoutOriginY + origin.second * layoutScale + dragY)
            .coerceIn(0f, (height - cardHeight * layoutScale).coerceAtLeast(0f))
        val centreX = CardLayout.CARD_WIDTH / 2f
        val centreY = heightOf(tag) / 2f
        return floatArrayOf(
            baseX + centreX * layoutScale * (1f - cardScale),
            baseY + centreY * layoutScale * (1f - cardScale),
            layoutScale * cardScale,
        )
    }

    /** Design-space point of the card [tag] under the screen point [x]/[y]. */
    private fun designPoint(tag: String, x: Float, y: Float): Pair<Float, Float> {
        val origin = cardOrigins[tag] ?: return x to y
        val frame = cardFrame(tag, origin)
        val scale = frame[2].takeIf { it > 1.0E-4f } ?: return x to y
        return ((x - frame[0]) / scale) to ((y - frame[1]) / scale)
    }

    /**
     * `true` when the screen point [x]/[y] is on the part of the card [tag] that is actually on screen.
     *
     * A panned grid clips its cards at the window edges, so a card scrolled half out of view must not answer a click
     * on the half that is not drawn.
     */
    private fun cardVisibleAt(tag: String, x: Float, y: Float): Boolean {
        val origin = cardOrigins[tag] ?: return false
        val frame = cardFrame(tag, origin)
        val left = maxOf(frame[0], 0f)
        val right = minOf(frame[0] + CardLayout.CARD_WIDTH * frame[2], width.toFloat())
        val top = maxOf(frame[1], 0f)
        val bottom = minOf(frame[1] + heightOf(tag) * frame[2], height.toFloat() - 24f)
        return x >= left && x <= right && y >= top && y <= bottom
    }

    /**
     * Design-space height of the interface card, in whichever mode is being drawn.
     *
     * The flat mode cuts it to the height the row was solved at; the world mode uses the height the card was placed
     * with. Both are at least the height the switches need, because a card too short for its own list shows a scroll
     * bar and a couple of rows floating in a pane - which is what the world card used to look like.
     */
    private val mainCardHeight: Float
        get() = if (isWorldMode) worldSession.mainDesignHeight else heightOf(SEARCH_CARD)

    /**
     * Row geometry of the interface card, fitted to the height the card actually has.
     *
     * One object answers for all of it - the painter, the hit test and the scroll - so a press cannot disagree with
     * what is drawn. [ClickGuiMainRows] holds the arithmetic and its own tests.
     */
    private fun mainRows(): ClickGuiMainRows.Layout =
        ClickGuiMainRows.solve(mainCardHeight, allCategories.size + MAIN_EXTRA_ROWS)

    /** The grip in the bottom-right corner of a card: two hairlines, brighter while the edge is held. */
    private fun drawResizeGrip(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        opacity: Float,
        active: Boolean,
        cardScale: Float,
        cardHeight: Float = CardLayout.CARD_HEIGHT,
    ) {
        val right = CardLayout.CARD_WIDTH - 7f
        val bottom = cardHeight - 7f
        val color = (if (active) tokens.text else tokens.textMuted).fade(opacity * if (active) 0.95f else 0.55f)
        canvas.polyline(floatArrayOf(right - 9f, bottom, right, bottom, right, bottom - 9f), color)
        canvas.polyline(floatArrayOf(right - 4f, bottom, right, bottom, right, bottom - 4f),
            color.fade(opacity * if (active) 0.7f else 0.3f))
        if (cardScale != 1f && active) {
            val label = "${(cardScale * 100).roundToInt()}%"
            canvas.text(label, right - 12f - canvas.textWidth(label, CardLayout.TYPE_META), bottom - 24f,
                tokens.textSecondary.fade(opacity * 0.9f), CardLayout.TYPE_META)
        }
    }

    /** Stores where the card [tag] was left, so a reopened GUI puts it back. */
    private fun commitCardOffset(tag: String) {
        val (x, y) = cardDragOffsets[tag] ?: return
        ModuleClickGui.setCardOffset(tag, x, y)
    }

    /** Distance in screen units from the centre of the card [tag] to [x]/[y]. */
    private fun pointerDistanceToCard(tag: String, x: Float, y: Float): Double {
        val origin = cardOrigins[tag] ?: return 0.0
        val frame = cardFrame(tag, origin)
        val scale = frame[2].takeIf { it > 1.0E-4f } ?: layoutScale
        val halfWidth = CardLayout.CARD_WIDTH / 2f * scale
        val halfHeight = heightOf(tag) / 2f * scale
        val centreX = frame[0] + halfWidth
        val centreY = frame[1] + halfHeight
        val dx = (x - centreX).toDouble()
        val dy = (y - centreY).toDouble()
        return kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1.0)
    }

    /**
     * Advances the interaction animations by the real frame delta.
     *
     * Called from the render pass, so a hover fades in over roughly a tenth of a second whether the game runs at 30 or
     * 300 frames per second, and an idle screen does no work at all beyond the arithmetic.
     */
    private fun tickAnimation() {
        val now = Util.getMillis()
        val delta = if (lastFrameMillis == 0L) 0f else ((now - lastFrameMillis) / 1000f).coerceIn(0f, 0.1f)
        lastFrameMillis = now
        // The hover state follows the pointer, which the painter already resolves per row; this only animates how
        // strongly a hovered row is lit.
        hoverMix = Motion.approach(hoverMix, 1f, delta, 18f)
        pressMix = Motion.approach(pressMix, if (pointerDown) 1f else 0f, delta, 26f)
        selectionMix = Motion.approach(selectionMix, if (selectedModule != null) 1f else 0f, delta, 16f)
    }

    /**
     * Picks the light or dark material from what is behind the interface.
     *
     * The flat mode sits over a dimmed scene, so it uses the dark material; the world mode sits over whatever the
     * player is looking at, and the light material is what keeps a card readable against grass, stone and sky. A cave
     * is the exception, which is why the world session asks the level for its sky light.
     */
    private fun tokensFor(lightness: Float): LiquidGlassTokens =
        if (lightness > 0.42f) LiquidGlass.Frosted else LiquidGlass.Dark

    /**
     * How bright the scene behind the GUI is, `0..1`.
     *
     * Reads the level's sky light rather than sampling pixels: the number already exists, costs nothing, and does not
     * need a framebuffer readback that would stall the pipeline.
     */
    private fun backgroundLightness(): Float {
        val level = mc.level ?: return 0.5f
        val skyDarken = level.skyDarken.toFloat()
        val dayFactor = 1f - (skyDarken / 11f).coerceIn(0f, 1f)
        val ambient = mc.gameRenderer.mainCamera().let { 1f }
        return (dayFactor * 0.85f + ambienceOf(level) * 0.15f) * ambient
    }

    /** Sky light at the player, `0..1`; a cave or a roofed room pulls a card toward the dark material. */
    private fun ambienceOf(level: ClientLevel): Float {
        val player = mc.player ?: return 0.7f
        val light = level.getMaxLocalRawBrightness(player.blockPosition())
        return (light / 15f).coerceIn(0f, 1f)
    }

    /** Screen-space chrome: the floating search field, the hint line and the status message. */
    private fun drawChrome(graphics: GuiGraphicsExtractor) {
        val canvas = GuiCardCanvas(graphics, renderer)
        val tokens = tokensFor(if (isWorldMode) backgroundLightness() else 0.2f)

        // The search field lives on the main card in both modes, so there is no screen-space capsule to draw and no
        // separate rectangle to hit: the card is the only place the keyboard is grabbed from.
        searchRect = null
        drawStatus(canvas, tokens)
    }

    private fun drawStatus(canvas: CardCanvas, tokens: LiquidGlassTokens) {
        statusMessage?.let {
            canvas.text(it, width / 2f, height - 28f, tokens.textSecondary, CardLayout.TYPE_META,
                align = CardTextAlign.CENTER)
        }
    }

    /** World-mode chrome: what the crosshair does and what the last action was. The field itself is a card. */
    private fun drawWorldChrome(graphics: GuiGraphicsExtractor) {
        drawChrome(graphics)
        val canvas = GuiCardCanvas(graphics, renderer)
        val tokens = tokensFor(backgroundLightness())
        val hint = when {
            searchFocused -> ui(Strings.HINT_TYPE)
            worldSession.isDragging -> ui(Strings.HINT_DRAG)
            worldSession.hovering -> ui(Strings.HINT_HOVER)
            else -> ui(Strings.HINT_IDLE)
        }
        canvas.text(hint, width / 2f, height - 22f, tokens.textMuted, 0.6f, align = CardTextAlign.CENTER)
    }

    // ---- pointer plumbing ----

    /** Design-space pointer for the card under [x]/[y], in flat or world mode. */
    private fun pointerFor(x: Float, y: Float): Pair<ModuleCategory, Pair<Float, Float>>? {
        if (isWorldMode) {
            val card = worldSession.hoveredCard ?: return null
            val point = card.cursor ?: return null
            return cards.firstOrNull { it.tag == card.category }?.let { it to point }
        }
        cards.forEach { category ->
            if (!cardVisibleAt(category.tag, x, y)) return@forEach
            val point = designPoint(category.tag, x, y)
            if (point.first in 0f..CardLayout.CARD_WIDTH && point.second in 0f..heightOf(category.tag)) {
                return category to point
            }
        }
        return null
    }

    /**
     * The settings card tag under [x]/[y] in the flat layout, with the design point on it.
     *
     * Settings cards are their own cards in the row, so they need their own hit test: a press on one must edit a value
     * instead of falling through to whatever the row below it happens to be.
     */
    private fun settingsCardPointAt(x: Float, y: Float): Pair<String, Pair<Float, Float>>? {
        if (isWorldMode) return null
        flatSettingsTags().forEach { tag ->
            if (!cardVisibleAt(tag, x, y)) return@forEach
            val point = designPoint(tag, x, y)
            if (point.first in 0f..CardLayout.CARD_WIDTH && point.second in 0f..heightOf(tag)) {
                return tag to point
            }
        }
        return null
    }

    /** Design-space point of the main card under [x]/[y], or `null` when the point is not on it. */
    private fun mainCardPointAt(x: Float, y: Float): Pair<Float, Float>? {
        if (!cardVisibleAt(SEARCH_CARD, x, y)) return null
        val point = designPoint(SEARCH_CARD, x, y)
        if (point.first !in 0f..CardLayout.CARD_WIDTH) return null
        if (point.second !in 0f..heightOf(SEARCH_CARD)) return null
        return point
    }

    /**
     * The card whose resize grip is under [x]/[y] in the flat layout, or `null`.
     *
     * The grip is the bottom-right corner of a card: a corner rather than an edge, because the two axes of a card are
     * both free and a corner is the one place where dragging changes nothing but its size.
     */
    private fun resizeGripAt(x: Float, y: Float): String? {
        mainCardPointAt(x, y)?.let { point ->
            val bottom = heightOf(SEARCH_CARD)
            if (point.first in (CardLayout.CARD_WIDTH - RESIZE_GRIP)..CardLayout.CARD_WIDTH &&
                point.second in (bottom - RESIZE_GRIP)..bottom
            ) {
                return SEARCH_CARD
            }
        }
        cards.forEach { category ->
            if (!cardVisibleAt(category.tag, x, y)) return@forEach
            val point = designPoint(category.tag, x, y)
            val bottom = heightOf(category.tag)
            if (point.first in (CardLayout.CARD_WIDTH - RESIZE_GRIP)..CardLayout.CARD_WIDTH &&
                point.second in (bottom - RESIZE_GRIP)..bottom
            ) {
                return category.tag
            }
        }
        settingsCardPointAt(x, y)?.let { (tag, point) ->
            val bottom = heightOf(tag)
            if (point.first in (CardLayout.CARD_WIDTH - RESIZE_GRIP)..CardLayout.CARD_WIDTH &&
                point.second in (bottom - RESIZE_GRIP)..bottom
            ) {
                return tag
            }
        }
        return null
    }

    // ---- interaction ----

    /**
     * A press that reached the world interface.
     *
     * The world mode keeps the camera grabbed so the player can walk and look, but that does not stop the vanilla
     * `MouseHandler` from handing the press to `screen.mouseClicked`; only the held-item path is skipped for a screen.
     * `mouseClicked` therefore routes presses here, and this is the single entry point for a world click. Nothing else
     * may forward a press to it: doing that from the mouse event as well turned every click into a press-releases-once
     * pair, which toggled a module and immediately toggled it back.
     *
     * Left toggles the module under the crosshair, right opens its settings, a held header picks the card up. Both
     * buttons work on the same hit test, which is why the two modes cannot drift apart.
     */
    @Suppress("ReturnCount")
    internal fun worldPressed(button: Int): Boolean {
        pointerDown = true
        if (consumeWorldPopup(button)) return true

        val card = worldSession.hoveredCard
        if (card == null) {
            if (searchFocused) {
                searchFocused = false
                syncTextInput()
            }
            pointerDown = false
            // No card under the crosshair: the press is not ours, so the game gets it.
            return false
        }
        val point = card.cursor ?: return false

        // A held header moves the card: the session integrates the motion from the crosshair, so it follows wherever
        // the player looks instead of needing a flat pointer. This is also how the interface card is repositioned.
        if (point.second < CardLayout.HEADER_HEIGHT) {
            pressedAt = Util.getMillis()
            dragCard = card.category
            dragPointerOrigin = point
            worldSession.beginDrag(card.category)
            return true
        }

        if (card.isSearch) {
            pressInterfaceCard(button, point)
            return true
        }
        if (card.category == MUSIC_CARD) {
            val target = WorldMusicCard.targetAt(
                point,
                WorldMusicCard.clampScroll(musicScroll, MusicController.queueTracks.size),
            ) ?: return true
            WorldMusicCard.apply(target)
            return true
        }
        if (card.category == LANGUAGE_CARD) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                setCategoryVisible(LANGUAGE_CARD, false)
            } else {
                clickLanguageCard(point)
            }
            return true
        }
        if (card.category.startsWith(SETTINGS_TAG_PREFIX)) {
            pressSettingsCard(button, card.category, point)
            return true
        }
        parseChoiceTag(card.category)?.let { (moduleName, valueName) ->
            ModuleManager[moduleName]?.let { pressChoiceCard(button, it, valueName, card.category, point) }
            return true
        }
        val category = cards.firstOrNull { it.tag == card.category } ?: return false
        pressCategoryCard(button, category, point)
        return true
    }

    /**
     * A world click that belongs to a control rather than a card: an open choice popup, or a key that is being bound.
     * Returns `true` when it was consumed, which is what keeps the click from also toggling whatever is behind it.
     */
    private fun consumeWorldPopup(button: Int): Boolean {
        expandedChoices?.let {
            expandedChoices = null
            return true
        }
        val binding = bindingValue ?: return false
        binding.set(binding.get().copy(
            boundKey = InputConstants.Type.MOUSE.getOrCreate(button),
            modifiers = InputBind.Modifier.fromRawValue(0),
        ))
        bindingValue = null
        return true
    }

    /** A press on the interface card: the switches above the field, or else the search field itself. */
    private fun pressInterfaceCard(button: Int, point: Pair<Float, Float>) {
        mainTargetAt(point, button)?.let {
            clickMainTarget(it)
            return
        }
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) return
        searchFocused = true
        syncTextInput()
    }

    /** A press on a category card: the reset row, a setting, or a module row. */
    private fun pressCategoryCard(button: Int, category: ModuleCategory, point: Pair<Float, Float>) {
        // World mode draws the card without inline settings (they live on their own card), so the hit tests must see
        // the same shape - a stale selection would make rows answer as setting rows of a module nobody can see.
        val selected = if (isWorldMode) null else selectedModule?.takeIf { it.category == category }
        val settings = if (isWorldMode) emptyList() else selectedSettings(category)
        val modules = visibleModules[category.tag].orEmpty()
        val scroll = scrolls[category.tag] ?: 0f

        val reset = cardRenderer.resetRowAt(point, modules, selected, settings, scroll)
        if (reset != null) {
            reset.restore()
            showStatus(ui(Strings.RESTORED_MODULE, reset.name))
            return
        }
        val settingIndex = cardRenderer.settingIndexAt(point, modules, selected, settings, scroll)
        if (settingIndex >= 0) {
            handleSettingsClick(button, point, settings[settingIndex], selected)
            return
        }
        val row = cardRenderer.rowAt(point, modules, selected, settings, scroll)
        if (row != null) {
            handleModuleClick(row.module, point, category, button)
        }
    }

    /** A press on a module's settings card: the reset row, or one of the setting rows. */
    private fun pressSettingsCard(button: Int, tag: String, point: Pair<Float, Float>) {
        val module = moduleOfSettingsTag(tag) ?: return
        val settings = flattenValueRows(module)
        val scroll = settingsScrolls[tag] ?: 0f
        if (cardRenderer.settingsResetRowAt(point, settings, scroll)) {
            settings.forEach { it.restore() }
            showStatus(ui(Strings.RESTORED_MODULE, moduleDisplayName(module.name)))
            return
        }
        val settingIndex = cardRenderer.settingsSettingIndexAt(point, settings, scroll)
        if (settingIndex >= 0) {
            handleSettingsClick(button, point, settings[settingIndex], module)
        }
    }

    /**
     * A press on a choice card: left picks the option under the pointer and closes the card, right closes it without
     * changing anything. Picking is a single action, so the list never lingers after a choice.
     */
    private fun pressChoiceCard(
        button: Int,
        module: ClientModule,
        valueName: String,
        tag: String,
        point: Pair<Float, Float>,
    ) {
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            setCategoryVisible(tag, false)
            return
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return
        val value = module.settings[valueName] ?: return
        val options = choiceOptions(value)
        val index = cardRenderer.choiceIndexAt(point, options, choiceScrolls[tag] ?: 0f)
        if (index < 0) return
        value.setByString(options[index])
        ModuleClickGui.sync()
        setCategoryVisible(tag, false)
        showStatus(ui(Strings.VALUE_SET, valueDisplayName(valueName), optionDisplayName(options[index])))
    }

    /** Ends a world press: whatever was being dragged stops, and a plain click has already been applied. */
    internal fun worldReleased(@Suppress("UNUSED_PARAMETER") button: Int) {
        pointerDown = false
        dragCard = null
        dragPointerOrigin = null
        activeSlider = null
        worldSession.endDrag()
    }

    /**
     * Wheel over a world card: scrolls its list. Returns `false` when the card has nothing to scroll, so the wheel
     * falls through to the game instead of being swallowed.
     */
    internal fun worldScroll(category: String, vertical: Double): Boolean {
        if (category == MUSIC_CARD) {
            val size = MusicController.queueTracks.size
            val before = musicScroll
            musicScroll = WorldMusicCard.clampScroll(musicScroll - vertical.toFloat() * 22f, size)
            return musicScroll != before
        }
        parseChoiceTag(category)?.let { (moduleName, valueName) ->
            val value = ModuleManager[moduleName]?.settings?.get(valueName) ?: return false
            val max = cardRenderer.choiceMaxScroll(choiceOptions(value))
            if (max <= 0f) return false
            choiceScrolls[category] = cardRenderer.clampScroll(
                (choiceScrolls[category] ?: 0f) - vertical.toFloat() * 22f, max,
            )
            return true
        }
        if (category.startsWith(SETTINGS_TAG_PREFIX)) {
            val module = moduleOfSettingsTag(category) ?: return false
            val settings = flattenValueRows(module)
            val max = cardRenderer.settingsMaxScroll(settings)
            if (max <= 0f) return false
            settingsScrolls[category] = cardRenderer.clampScroll(
                (settingsScrolls[category] ?: 0f) - vertical.toFloat() * 22f, max,
            )
            return true
        }
        val moduleCategory = cards.firstOrNull { it.tag == category } ?: return false
        val modules = visibleModules[category].orEmpty()
        val selected = selectedModule?.takeIf { it.category == moduleCategory }
        val max = cardRenderer.maxScroll(modules, selected, selectedSettings(moduleCategory))
        if (max <= 0f) return false
        scrolls[category] = cardRenderer.clampScroll((scrolls[category] ?: 0f) - vertical.toFloat() * 22f, max)
        return true
    }

    @Suppress("ReturnCount", "LongMethod")
    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (isWorldMode) {
            return worldPressed(click.button())
        }
        pointerDown = true
        val popup = expandedChoices
        if (popup != null) return clickChoicePopup(popup, click)

        bindingValue?.let { binding ->
            binding.set(binding.get().copy(
                boundKey = InputConstants.Type.MOUSE.getOrCreate(click.button()),
                modifiers = InputBind.Modifier.fromRawValue(click.modifiers()),
            ))
            bindingValue = null
            return true
        }

        if (searchRect?.let {
                contains(it[0], it[1], it[0] + it[2], it[1] + it[3], click.x.toFloat(), click.y.toFloat())
            } == true) {
            finishEditing(commit = true)
            searchFocused = true
            // Pressing the capsule also arms its drag: moving the pointer moves the window, releasing without moving
            // is just the click that focused it.
            searchDragging = true
            searchDragLastX = click.x.toFloat()
            searchDragLastY = click.y.toFloat()
            syncTextInput()
            return true
        }
        // Clicking anywhere else leaves the search field, which is how the keyboard returns to the player.
        if (searchFocused) {
            searchFocused = false
            syncTextInput()
        }

        // A held grip resizes its card. It comes before the row hit tests so the corner answers as a handle rather
        // than as whatever row happens to be underneath it, and it only starts moving after the same long press a
        // header needs - a click on the corner stays a click.
        resizeGripAt(click.x.toFloat(), click.y.toFloat())?.let { tag ->
            finishEditing(commit = true)
            resizeCard = tag
            resizeStartScale = cardScales[tag] ?: 1f
            resizeStartDistance = pointerDistanceToCard(tag, click.x.toFloat(), click.y.toFloat())
            pressedAt = Util.getMillis()
            return true
        }

        // The main card: one press either takes the search field, switches a category on or off, or starts a drag.
        mainCardPointAt(click.x.toFloat(), click.y.toFloat())?.let { point ->
            if (point.second < CardLayout.HEADER_HEIGHT) {
                pressedAt = Util.getMillis()
                dragCard = SEARCH_CARD
                dragPointerOrigin = point
                dragScreenOrigin = click.x.toFloat() to click.y.toFloat()
                dragAccumulated = 0f
                return true
            }
            mainTargetAt(point, click.button())?.let {
                clickMainTarget(it)
                return true
            }
            // The rest of the card is the search field.
            finishEditing(commit = true)
            if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return true
            searchFocused = true
            syncTextInput()
            return true
        }

        val target = pointerFor(click.x.toFloat(), click.y.toFloat()) ?: run {
            // A module settings card is not a category, so it is resolved before the category fall-through: a press on
            // one edits a value, and a press on its header picks it up.
            val settingsTarget = settingsCardPointAt(click.x.toFloat(), click.y.toFloat())
            if (settingsTarget != null) {
                clickSettingsCard(click, settingsTarget.first, settingsTarget.second)
                return true
            }
            finishEditing(commit = true)
            return true
        }
        val (category, point) = target
        val modules = visibleModules[category.tag].orEmpty()
        val selected = selectedModule?.takeIf { it.category == category }
        val scroll = scrolls[category.tag] ?: 0f

        if (category.tag == SEARCH_CARD) {
            mainTargetAt(point, click.button())?.let {
                clickMainTarget(it)
                return true
            }
        }

        // Header: a long press starts a drag, in both modes.
        if (point.second < CardLayout.HEADER_HEIGHT) {
            pressedAt = Util.getMillis()
            dragCard = category.tag
            dragPointerOrigin = point
            dragScreenOrigin = click.x.toFloat() to click.y.toFloat()
            dragAccumulated = 0f
            return true
        }

        val reset = cardRenderer.resetRowAt(point, modules, selected, selectedSettings(category), scroll)
        if (reset != null) {
            reset.restore()
            showStatus(ui(Strings.RESTORED_MODULE, reset.name))
            return true
        }

        val settingIndex = cardRenderer.settingIndexAt(point, modules, selected, selectedSettings(category), scroll)
        if (settingIndex >= 0) {
            handleSettingsClick(click.button(), point, selectedSettings(category)[settingIndex], selectedModule)
            return true
        }

        val row = cardRenderer.rowAt(point, modules, selected, selectedSettings(category), scroll)
        if (row != null) {
            handleModuleClick(row.module, point, category, click.button())
            return true
        }
        return true
    }

    /** A press on a module's settings card: the reset row, a setting, or the header, which picks the card up. */
    private fun clickSettingsCard(click: MouseButtonEvent, tag: String, point: Pair<Float, Float>) {
        if (point.second < CardLayout.HEADER_HEIGHT) {
            pressedAt = Util.getMillis()
            dragCard = tag
            dragPointerOrigin = point
            dragScreenOrigin = click.x.toFloat() to click.y.toFloat()
            dragAccumulated = 0f
            return
        }
        if (tag == LANGUAGE_CARD) {
            clickLanguageCard(point)
            return
        }
        pressSettingsCard(click.button(), tag, point)
    }

    /** Picks the language under [point], or closes the card on a right press anywhere on it. */
    private fun clickLanguageCard(point: Pair<Float, Float>) {
        if (point.first !in 0f..CardLayout.CARD_WIDTH) return
        if (point.second < LANGUAGE_ROW_TOP) return
        val index = ((point.second - LANGUAGE_ROW_TOP) / CardLayout.SETTING_ROW_HEIGHT).toInt()
        UILanguageChoice.entries.getOrNull(index)?.let {
            UILanguage.set(it)
            showStatus(it.label)
        }
    }

    private fun handleModuleClick(
        module: ClientModule,
        point: Pair<Float, Float>,
        @Suppress("UNUSED_PARAMETER") category: ModuleCategory,
        button: Int = InputConstants.MOUSE_BUTTON_LEFT,
    ) {
        // In the world the crosshair has no right edge to aim at, so the right button is what opens the settings and
        // the left button is what switches the module. The flat layout keeps the edge affordance as well.
        when (button) {
            InputConstants.MOUSE_BUTTON_RIGHT -> toggleModuleSettings(module)
            InputConstants.MOUSE_BUTTON_LEFT -> {
                val nearEdge = point.first > CardLayout.CARD_WIDTH - CardLayout.PADDING - 26f
                if (!isWorldMode && (nearEdge || module.disableActivation)) {
                    toggleModuleSettings(module)
                } else {
                    module.enabled = !module.enabled
                }
            }
        }
    }

    /**
     * Right-button action on a module row.
     *
     * In the world the settings open on their own card beside main, so the category card never grows or shrinks and
     * pressing right on the same module again takes the card away. Flat mode keeps the inline fold it always had.
     */
    private fun toggleModuleSettings(module: ClientModule) {
        if (!isWorldMode) {
            selectedModule = if (selectedModule == module) null else module
            return
        }
        // A settings card replaces the inline fold: the old selection must not survive, or it leaks into the flat
        // layout when the mode switches and folds a module nobody opened.
        val tag = settingsTagOf(module)
        val open = worldSession.isCategoryVisible(tag)
        selectedModule = if (open) null else module
        setCategoryVisible(tag, !open)
    }

    private fun handleSettingsClick(button: Int, point: Pair<Float, Float>, value: Value<*>, owner: ClientModule?) {
        if (value.isImmutable) return
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            value.restore()
            showStatus(ui(Strings.RESTORED_VALUE, valueDisplayName(value.name)))
            return
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return

        // A choice has more options than a row can cycle through comfortably, so it opens a list. In the world that
        // list is its own hologram beside the settings card - world > scaffold > technique > mode - which is the shape
        // the player already navigates in that mode.
        if (isChoiceValue(value)) {
            if (isWorldMode) {
                val module = owner ?: return
                val tag = choiceTagOf(module, value.name)
                setCategoryVisible(tag, !worldSession.isCategoryVisible(tag))
            } else {
                expandedChoices = choicePopupFor(value)?.also { choiceScroll.reset() }
            }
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
                activeSlider = value to nearestHandle(value, point.first)
                updateSlider(point.first)
            }
            ValueType.CHOOSE, ValueType.CHOICE -> cycleChoice(value, 1)
            ValueType.MULTI_CHOOSE, ValueType.NAMED_ITEM_LIST -> choicePopupFor(value)?.let {
                expandedChoices = it
                choiceScroll.reset()
            }
            ValueType.BIND -> bindingValue = value as BindValue
            ValueType.FILE -> chooseFile(value as FileValue)
            ValueType.CONFIGURABLE -> Unit
            else -> beginTextEdit(value)
        }
    }

    /** Rail bounds of a setting row's slider, in card design space. */
    private fun railBounds(): Pair<Float, Float> {
        val usable = CardLayout.CARD_WIDTH - CardLayout.PADDING * 2
        val left = CardLayout.PADDING + usable * CardLayout.CONTROL_LEFT_FRACTION
        return left to (CardLayout.CARD_WIDTH - CardLayout.PADDING - 6f)
    }

    /**
     * Follows the real cursor once per frame while a flat drag, resize or slider hold is in progress.
     *
     * The vanilla drag event only reaches the screen when the mouse handler has accumulated movement, and that
     * accumulation is skipped for windows that report themselves inactive - which is why a card could refuse to follow
     * the pointer. Reading the cursor from the handler every frame is independent of that plumbing.
     */
    @Suppress("ReturnCount", "CognitiveComplexMethod")
    private fun pollFlatPointer() {
        if (isWorldMode) return
        val handler = mc.mouseHandler
        val cursorX = handler.getScaledXPos(mc.window).toFloat()
        val cursorY = handler.getScaledYPos(mc.window).toFloat()

        resizeCard?.let { tag ->
            if (!pointerDown) {
                resizeCard = null
                return
            }
            if (Util.getMillis() - pressedAt < LONG_PRESS_MILLIS) return
            val distance = pointerDistanceToCard(tag, cursorX, cursorY)
            cardScales[tag] = resizedCardScale(resizeStartScale, resizeStartDistance, distance)
            lastResizedCardScale = cardScales[tag]
            return
        }
        if (searchDragging) {
            if (!pointerDown) {
                searchDragging = false
                return
            }
            searchOffsetX += cursorX - searchDragLastX
            searchOffsetY += cursorY - searchDragLastY
            searchDragLastX = cursorX
            searchDragLastY = cursorY
            syncTextInput()
            return
        }
        activeSlider?.let {
            if (!pointerDown) {
                activeSlider = null
                return
            }
            val designX = pointerFor(cursorX, cursorY)?.second?.first ?: return
            updateSlider(designX)
            return
        }

        val dragging = dragCard ?: return
        if (!pointerDown) {
            commitCardOffset(dragging)
            dragCard = null
            dragScreenOrigin = null
            return
        }
        // A card follows the pointer from the moment it is grabbed. The long press only exists in world mode, where
        // there is no pointer and a click has to be told apart from a hold; here the participant has a cursor, and
        // waiting a quarter of a second before the card moves reads as lag.
        val origin = dragScreenOrigin ?: run {
            dragScreenOrigin = cursorX to cursorY
            return
        }
        val dx = cursorX - origin.first
        val dy = cursorY - origin.second
        if (dx == 0f && dy == 0f) return
        val (draggedX, draggedY) = cardDragOffsets[dragging] ?: (0f to 0f)
        cardDragOffsets[dragging] = draggedX + dx to draggedY + dy
        dragAccumulated += dx / layoutScale.coerceAtLeast(1.0E-4f)
        lastDraggedPanelDeltaX = dragAccumulated
        dragScreenOrigin = cursorX to cursorY
    }

    @Suppress("ReturnCount", "CognitiveComplexMethod")
    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (!isWorldMode) {
            // The flat gestures are driven from the real cursor in [pollFlatPointer]; acting here as well would apply
            // the same motion twice.
            return true
        }
        val dragging = dragCard ?: return true
        if (Util.getMillis() - pressedAt < LONG_PRESS_MILLIS) return true

        run {
            // The crosshair is a ray, so a header drag turns the card around the player by how far the view moved and
            // lifts it by how far the view rose. The session integrates the same motion from the ray every frame; this
            // path exists for the synthetic pointer the game tests drive.
            //
            // The pointer is read from the hovered card itself rather than through [pointerFor], which only knows the
            // category cards: the interface card is not one of them, so routing through it left that card undraggable.
            val origin = dragPointerOrigin ?: return@run
            val current = worldSession.hoveredCard
                ?.takeIf { it.category == dragging }
                ?.cursor ?: return@run
            val dx = current.first - origin.first
            val dy = current.second - origin.second
            if (dx == 0f && dy == 0f) return true
            dragAccumulated += dx
            lastDraggedPanelDeltaX = dragAccumulated
            dragPointerOrigin = current
            worldSession.dragBy(dragging, dx, dy)
            return true
        }
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        if (isWorldMode) {
            worldReleased(click.button())
            // A release never acts on the world, but returning false lets the stock path clear its own button state.
            return false
        }
        pointerDown = false
        searchDragging = false
        activeSlider = null
        dragCard?.let(::commitCardOffset)
        dragCard = null
        dragPointerOrigin = null
        dragScreenOrigin = null
        resizeCard = null
        return super.mouseReleased(click)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        @Suppress("UNUSED_PARAMETER") horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        if (expandedChoices != null) {
            choiceScroll.scrollBy(verticalAmount)
            return true
        }
        if (isWorldMode) {
            // Only a card the crosshair actually points at consumes the wheel; empty space leaves it to the game so
            // the hotbar keeps scrolling while the GUI is open.
            val card = worldSession.hoveredCard ?: return false
            worldScroll(card.category, verticalAmount)
            return true
        }
        if (mainCardPointAt(mouseX.toFloat(), mouseY.toFloat()) != null) {
            val max = mainRows().scrollMax
            if (max > 0f) {
                mainScroll = (mainScroll - verticalAmount.toFloat() * 16f).coerceIn(0f, max)
            }
            return true
        }
        settingsCardPointAt(mouseX.toFloat(), mouseY.toFloat())?.let { (tag, _) ->
            val module = moduleOfSettingsTag(tag) ?: return@let
            val settings = flattenValueRows(module)
            val max = cardRenderer.settingsMaxScroll(settings)
            if (max <= 0f) return@let
            settingsScrolls[tag] = cardRenderer.clampScroll(
                (settingsScrolls[tag] ?: 0f) - verticalAmount.toFloat() * 22f, max,
            )
            return true
        }
        val category = pointerFor(mouseX.toFloat(), mouseY.toFloat())?.first
        val modules = category?.let { visibleModules[it.tag].orEmpty() }.orEmpty()
        val selected = category?.let { tag -> selectedModule?.takeIf { it.category == tag } }
        val max = if (category != null) {
            cardRenderer.maxScroll(modules, selected, selectedSettings(category))
        } else {
            0f
        }
        // A card with nothing left to scroll simply keeps the wheel: the interface itself does not pan any more,
        // because every list scrolls inside its own column.
        if (category == null || max <= 0f) return true
        scrolls[category.tag] = cardRenderer.clampScroll(
            (scrolls[category.tag] ?: 0f) - verticalAmount.toFloat() * 22f, max,
        )
        return true
    }

    private fun clickChoicePopup(popup: ChoicePopup, click: MouseButtonEvent): Boolean {
        val popupWidth = min(300f, width - 40f)
        val rowHeight = 26f
        val popupHeight = (popup.entries.size * rowHeight + 48f).coerceAtMost(height - 40f).coerceAtLeast(90f)
        val left = (width - popupWidth) / 2f
        val top = (height - popupHeight) / 2f
        if (click.y < top + 36f || click.x !in left..left + popupWidth) {
            expandedChoices = null
            return true
        }
        val index = ((click.y - top - 36f + choiceScroll.offset) / rowHeight).toInt()
        popup.entries.getOrNull(index)?.toggle()
        return true
    }

    private fun updateSlider(designX: Float) {
        val (value, handle) = activeSlider ?: return
        val (left, right) = railBounds()
        setNumericFromFraction(value, (designX - left) / (right - left), handle)
    }

    /**
     * Picks the handle a click on a range row grabs: the one whose knob is nearest the pointer. A single-value row
     * always reports [RangeHandle.SINGLE].
     */
    private fun nearestHandle(value: Value<*>, pointerX: Float): RangeHandle {
        if (!value.valueType.isRangeType) return RangeHandle.SINGLE
        val (left, right) = railBounds()
        val (start, end) = sliderFractions(value)
        val startX = left + (right - left) * start
        val endX = left + (right - left) * end
        return if (abs(pointerX - startX) <= abs(pointerX - endX)) RangeHandle.START else RangeHandle.END
    }

    private fun beginTextEdit(value: Value<*>) {
        if (!supportsTextEditing(value)) {
            showStatus(ui(Strings.DEDICATED_EDITOR, valueDisplayName(value.name)))
            return
        }
        finishEditing(commit = true)
        editingValue = value
        valueEditor = TextEditorState(formatValue(value))
        searchFocused = false
        preedit = ""
        syncTextInput()
    }

    private fun finishEditing(commit: Boolean) {
        val value = editingValue
        val editor = valueEditor
        if (commit && value != null && editor != null) {
            runCatching { applyTextValue(value, editor.text) }
                .onFailure { showStatus(ui(Strings.INVALID_VALUE, it.message ?: it.javaClass.simpleName)) }
        }
        editingValue = null
        valueEditor = null
        editorRect = null
        preedit = ""
        syncTextInput()
    }

    private fun chooseFile(value: FileValue) {
        value.dialogMode.selectFiles(value.supportedExtensions).thenAccept { paths ->
            val path = paths.firstOrNull() ?: return@thenAccept
            mc.execute { value.set(File(path)) }
        }.exceptionally { throwable ->
            mc.execute { showStatus(ui(Strings.FILE_FAILED, throwable.message ?: "")) }
            null
        }
    }

    // ---- keyboard ----

    @Suppress("ReturnCount")
    override fun keyPressed(input: KeyEvent): Boolean {
        val binding = bindingValue
        if (binding != null) {
            when (input.key) {
                InputConstants.KEY_ESCAPE -> Unit
                InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE -> binding.set(InputBind.UNBOUND)
                else -> binding.set(binding.get().copy(
                    boundKey = InputConstants.Type.KEYBOARD.getOrCreate(input.key),
                    modifiers = InputBind.Modifier.fromRawValue(input.modifiers()),
                ))
            }
            bindingValue = null
            return true
        }
        if (expandedChoices != null && input.key == InputConstants.KEY_ESCAPE) {
            expandedChoices = null
            return true
        }
        val editor = valueEditor
        if (editor != null) {
            when (input.key) {
                InputConstants.KEY_ESCAPE -> finishEditing(commit = false)
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> finishEditing(commit = true)
                InputConstants.KEY_BACKSPACE -> editor.backspace()
                InputConstants.KEY_DELETE -> editor.delete()
                InputConstants.KEY_LEFT -> editor.moveLeft()
                InputConstants.KEY_RIGHT -> editor.moveRight()
                InputConstants.KEY_HOME -> editor.moveHome()
                InputConstants.KEY_END -> editor.moveEnd()
                else -> return handleEditorShortcut(editor, input)
            }
            return true
        }
        // Escape while typing ends the typing session; escape with nothing focused leaves the GUI.
        if (searchFocused) {
            if (input.key == InputConstants.KEY_ESCAPE) {
                searchFocused = false
                syncTextInput()
                return true
            }
            when (input.key) {
                InputConstants.KEY_BACKSPACE -> search.backspace()
                InputConstants.KEY_DELETE -> search.delete()
                InputConstants.KEY_LEFT -> search.moveLeft()
                InputConstants.KEY_RIGHT -> search.moveRight()
                InputConstants.KEY_HOME -> search.moveHome()
                InputConstants.KEY_END -> search.moveEnd()
                else -> return handleEditorShortcut(search, input)
            }
            onSearchChanged()
            return true
        }
        if (input.key == InputConstants.KEY_ESCAPE) {
            if (isWorldMode) {
                // In VR mode escape only ends a typing session; closing goes through the ClickGUI key.
                return true
            }
            onClose()
            return true
        }
        return super.keyPressed(input)
    }

    private fun handleEditorShortcut(editor: TextEditorState, input: KeyEvent): Boolean {
        if (!input.hasControlDown()) return false
        when (input.key) {
            InputConstants.KEY_A -> editor.moveEnd()
            InputConstants.KEY_V -> editor.insert(mc.keyboardHandler.clipboard.orEmpty())
            InputConstants.KEY_C -> mc.keyboardHandler.clipboard = editor.text
            else -> return false
        }
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (!event.isAllowedChatCharacter) return false
        // Typing in the flat layout goes straight to the search field: the keyboard has nothing else to do here, and
        // this is what keeps the field focused after a click somewhere else took it away.
        if (valueEditor == null && !searchFocused) {
            searchFocused = true
            syncTextInput()
        }
        val editor = valueEditor ?: search.takeIf { searchFocused } ?: return false
        editor.insert(event.codepointAsString())
        if (editor === search) onSearchChanged()
        return true
    }

    private fun onSearchChanged() {
        refreshVisibleModules()
        // A narrower list can leave a card scrolled past its new end.
        cards.forEach { category ->
            val modules = visibleModules[category.tag].orEmpty()
            val selected = selectedModule?.takeIf { it.category == category }
            val max = cardRenderer.maxScroll(modules, selected, selectedSettings(category))
            scrolls[category.tag] = cardRenderer.clampScroll(scrolls[category.tag] ?: 0f, max)
        }
    }

    private fun supportsTextEditing(value: Value<*>): Boolean = value.valueType.deserializer != null ||
        value.valueType in setOf(ValueType.VECTOR3_I, ValueType.VECTOR3_D, ValueType.VECTOR2_F,
            ValueType.REGISTRY_LIST, ValueType.REGISTRY_MUTABLE_LIST)

    private fun showStatus(message: String) {
        statusMessage = message
        statusUntil = Util.getMillis() + 3200L
    }

    private fun contains(left: Float, top: Float, right: Float, bottom: Float, x: Float, y: Float) =
        x >= left && x <= right && y >= top && y <= bottom

    private companion object {
        const val REVEAL_MILLIS = 180f

        /** Screen units the flat grid pans per wheel notch when the pointer is not over a scrollable list. */
        const val GRID_SCROLL_STEP = 48f

        val GRID_GAP = FlatGridLayout.GAP
        const val LONG_PRESS_MILLIS = 250L

        /** Rows beyond one per category: music, the desk pet, the position editor and the language card. */
        const val MAIN_EXTRA_ROWS = 4

        /** Tag of the language card; it is not a module, so it is not a settings tag either. */
        const val LANGUAGE_CARD = "language"

        /** Design-space top of the first language row, under the card's header. */
        const val LANGUAGE_ROW_TOP = 68f

        /** Size of a row's switch, and the strip between the label and it that holds the row's chevron. */
        const val MAIN_TOGGLE_WIDTH = 26f
        const val MAIN_TOGGLE_HEIGHT = 14f
        const val MAIN_CHEVRON_STRIP = 20f
        const val MAIN_CHEVRON_GAP = 4f

        /** Size of the corner grip that resizes a flat card, in design units. */
        const val RESIZE_GRIP = 16f

        /**
         * Smallest visible sliver of a card worth drawing, in GUI units.
         *
         * A scissor rectangle that rounds to zero device pixels makes the renderer throw, so a card clipped down to a
         * sub-unit sliver is skipped instead.
         */
        const val MIN_CLIP_UNITS = 1f

        /** Margins, the gap between panels, and the room the tab and search chrome take above them. */
        const val NORMAL_MARGIN_X = 20f
        const val NORMAL_ROW_Y = 20f
        const val NORMAL_PANEL_GAP = 14f
        const val NORMAL_HEADER_SPACE = 120f

        /** Height the design assumes a panel column may take, used only to decide the fit scale. */
        const val NORMAL_BODY_ASSUMED = 560f

        /** Design units of pointer travel to degrees of arc for a dragged world card. */
        const val DESIGN_TO_DEGREES = 0.16f
    }
}
