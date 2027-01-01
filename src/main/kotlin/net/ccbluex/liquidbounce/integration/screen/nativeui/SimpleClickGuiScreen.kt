/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.PursuitOrder

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.BindValue
import net.ccbluex.liquidbounce.config.types.FileValue
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.global.GlobalManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.ccbluex.liquidbounce.utils.text.asPlainText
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
import net.ccbluex.liquidbounce.integration.screen.nativeui.FlatClickGuiColors as FlatColors
import net.ccbluex.liquidbounce.integration.screen.nativeui.WorldClickGuiStyle as WorldStyle

internal data class CardRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    fun contains(x: Float, y: Float) = x >= left && x <= right && y >= top && y <= bottom
}

internal data class ActionRegion(val panel: String, val id: String, val rect: CardRect)

internal fun actionAt(regions: List<ActionRegion>, panel: String, x: Float, y: Float): ActionRegion? =
    regions.firstOrNull { it.panel == panel && it.rect.contains(x, y) }

private typealias Rect = CardRect

/** ClickGUI workspace, shared by the flat interface and world-space placement. */
@Suppress(
    "LargeClass", "TooManyFunctions", "CognitiveComplexMethod", "LongMethod", "NestedBlockDepth", "ReturnCount",
)
open class SimpleClickGuiScreen(private val forceWorld: Boolean = false) : Screen("LiquidBounce".asPlainText()) {
    private data class ValueRegion(
        val panel: String,
        val value: Value<*>,
        val row: Rect,
        val control: Rect,
        val owner: ClientModule? = null,
    )
    private data class SliderDrag(val value: Value<*>, val handle: RangeHandle, val left: Float, val width: Float)
    private data class PanelDrag(val panel: OriginalPanelState, val grabX: Float, val grabY: Float)
    private data class PanelResize(val panel: OriginalPanelState, val grabX: Float, val grabY: Float)
    private data class MainRow(
        val id: String,
        val label: String,
        val on: Boolean? = null,
        val categoryTag: String? = null,
    )

    private val renderer = NativeGuiRenderer()
    private val search = TextEditorState()
    private val categories = ModuleCategories.entries.toList()
    private val panels = LinkedHashMap<String, OriginalPanelState>()
    private val mainPanel = OriginalPanelState(SEARCH_CARD, 0).apply {
        val (offsetX, offsetY) = ModuleClickGui.cardOffset(SEARCH_CARD)
        left += offsetX
        top += offsetY
        expanded = true
    }
    private val modules = ModuleManager.toList()
    private val modulesByCategory = modules.groupBy { it.category.tag }
    private val actions = listOf("hud", "english", "chinese", "positions", "music", "world")

    private var filteredModules = emptyList<ClientModule>()
    private var selectedResult = 0
    private var searchScroll = 0f
    private var mainScroll = 0f
    private var searchFocused = false
    private val expandedModules = modules.filterTo(mutableSetOf()) { ModuleClickGui.isModuleExpanded(it.name) }
    private var expandedModule: ClientModule? = expandedModules.lastOrNull()
    private var highlightedModule: ClientModule? = null
    private var editingValue: Value<*>? = null
    private var valueEditor: TextEditorState? = null
    private var bindingValue: BindValue? = null
    private var activeSlider: SliderDrag? = null
    private var panelDrag: PanelDrag? = null
    private var panelResize: PanelResize? = null
    private var popup: ChoicePopup? = null
    private var popupAnchor = Rect(0f, 0f, 0f, 0f)
    private var popupScroll = 0f
    private var status = ""
    private var statusUntil = 0L
    private var preedit = ""
    private var textInputStarted = false
    private var pointerX = 0f
    private var pointerY = 0f
    private var uiScale = 1f
    private var designWidth = 1280f
    private var designHeight = 720f
    private var zCounter = 0
    private var hoveredPanel: OriginalPanelState? = null
    private var tooltip: String? = null
    private var tooltipX = 0f
    private var tooltipY = 0f
    private val valueRegions = ArrayList<ValueRegion>()
    private val actionRegions = ArrayList<ActionRegion>()
    private val worldValueRegions = ArrayList<ValueRegion>()
    private val worldActionRegions = ArrayList<ActionRegion>()
    private val worldAuxPanels = HashMap<String, OriginalPanelState>()
    private val worldChoicePopups = HashMap<String, ChoicePopup>()
    private val worldChoiceCloseOnSelect = HashMap<String, Boolean>()
    private var paintingWorld = false
    private var worldOpacity = 1f
    private var worldFocus = 0f
    private val activeValueRegions: ArrayList<ValueRegion>
        get() = if (paintingWorld) worldValueRegions else valueRegions
    private val activeActionRegions: ArrayList<ActionRegion>
        get() = if (paintingWorld) worldActionRegions else actionRegions
    private val worldSession = NativeWorldClickGuiSession(this)

    val isTextInputActive: Boolean get() = searchFocused || valueEditor != null
    val isWorldMode: Boolean get() = (forceWorld || ModuleClickGui.nativeWorldSpace) && mc.level != null
    val usesColdGlass: Boolean get() = ModuleClickGui.coldGlass
    internal val capturesKeyboard: Boolean get() = isTextInputActive
    internal val expandedModuleName: String? get() = expandedModule?.name

    init {
        categories.forEachIndexed { index, category ->
            val state = OriginalPanelState(category.tag, index + 1)
            val (offsetX, offsetY) = ModuleClickGui.cardOffset(category.tag)
            state.left += offsetX
            state.top += offsetY
            state.expanded = ModuleClickGui.isPanelExpanded(category.tag)
            panels[category.tag] = state
        }
        panels[CLIENT_SETTINGS_PANEL] = OriginalPanelState(CLIENT_SETTINGS_PANEL, categories.size + 1).apply {
            val (offsetX, offsetY) = ModuleClickGui.cardOffset(CLIENT_SETTINGS_PANEL)
            left += offsetX
            top += offsetY
            expanded = ModuleClickGui.isPanelExpanded(CLIENT_SETTINGS_PANEL)
        }
        if (!isWorldMode) {
            (panels.values + mainPanel).forEach { panel ->
                val (width, height) = ModuleClickGui.cardSize(panel.tag)
                panel.width = width
                panel.customHeight = height
            }
        }
        filterSearch()
    }

    override fun added() {
        super.added()
        searchFocused = ModuleClickGui.nativeSearchAutoFocus && !isWorldMode
        syncTextInput()
        if (isWorldMode) {
            worldSession.updateMouseGrab()
            KeyMapping.restoreToggleStatesOnScreenClosed()
        }
    }

    override fun removed() {
        stopTextInput()
        activeSlider = null
        panelDrag = null
        finishResize()
        worldSession.close()
        super.removed()
    }

    fun requestRefresh() = Unit
    override fun isPauseScreen() = false
    override fun isInGameUi() = true
    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        solveLayout()
        if (isWorldMode) {
            worldSession.updateMouseGrab()
            activeSlider?.let { slider ->
                worldSession.pointer?.let { pointer ->
                    setNumericFromFraction(slider.value, (pointer.first - slider.left) / slider.width, slider.handle)
                }
            }
            syncTextInput()
            return
        }
        pointerX = mouseX / uiScale
        pointerY = mouseY / uiScale
        hoveredPanel = panelAt(pointerX, pointerY)
        valueRegions.clear()
        actionRegions.clear()
        tooltip = null
        graphics.pose().withPush {
            scale(uiScale)
            orderedPanels().forEach { panel -> drawPanel(graphics, panel) }
            drawPopup(graphics)
            drawTooltip(graphics)
            if (status.isNotEmpty() && Util.getMillis() < statusUntil) {
                val canvas = GuiCardCanvas(graphics, renderer)
                canvas.text(status, 20f, designHeight - 24f, SimpleUiTheme.secondary, 0.9f, 500f)
            }
        }
        syncTextInput()
    }

    private fun solveLayout() {
        uiScale = min(ModuleClickGui.nativeUiScale, min(width / 960f, height / 600f)).coerceAtLeast(0.25f)
        designWidth = width / uiScale
        designHeight = height / uiScale
        (panels.values + mainPanel).forEach { it.heightLimit = if (isWorldMode) Float.MAX_VALUE else designHeight }
        mainPanel.moveTo(mainPanel.left, mainPanel.top, designWidth, designHeight, contentHeight(mainPanel),
            snapping = false, gridSize = 10)
        mainScroll = mainScroll.coerceIn(0f, mainRows().scrollMax)
        panels.values.forEach { panel ->
            panel.moveTo(panel.left, panel.top, designWidth, designHeight, contentHeight(panel),
                snapping = false, gridSize = 10)
            panel.scroll = panel.scroll.coerceIn(0f, maxPanelScroll(panel))
        }
        searchScroll = searchScroll.coerceIn(0f, maxSearchScroll())
    }

    private fun drawPanel(graphics: GuiGraphicsExtractor, panel: OriginalPanelState) {
        graphics.pose().withPush {
            translate(panel.left, panel.top)
            val canvas = GuiCardCanvas(graphics, renderer)
            drawPanelCanvas(canvas, panel, panel.left, panel.top)
            if (panel.expanded) drawResizeGrip(canvas, panel.width, panel.height(contentHeight(panel)))
        }
    }

    private fun drawResizeGrip(canvas: CardCanvas, width: Float, height: Float) {
        val color = if (paintingWorld) WorldStyle.text.fade(worldOpacity) else FlatColors.secondary
        canvas.roundedRect(width - 13f, height - 6f, width - 4f, height - 4f, 1f, color)
        canvas.roundedRect(width - 6f, height - 13f, width - 4f, height - 4f, 1f, color)
    }

    private fun onResizeGrip(x: Float, y: Float, width: Float, height: Float): Boolean =
        x in (width - 15f)..width && y in (height - 15f)..height

    private fun finishResize() {
        panelResize?.panel?.let { ModuleClickGui.setCardSize(it.tag, it.width, it.customHeight) }
        panelResize = null
    }

    private fun drawPanelCanvas(
        canvas: CardCanvas,
        panel: OriginalPanelState,
        originX: Float,
        originY: Float,
    ) {
        if (panel.tag == SEARCH_CARD) {
            drawMainCanvas(canvas, panel, originX, originY)
            return
        }
        val title = if (panel.tag == CLIENT_SETTINGS_PANEL) ui(Strings.SETTINGS) else categoryName(panel.tag)
        val contentHeight = contentHeight(panel)
        if (paintingWorld) {
            canvas.worldPanelChrome(panel, title, contentHeight, panel.tag, worldOpacity, worldFocus)
        } else {
            canvas.flatPanelChrome(panel, title, contentHeight, hoveredPanel == panel)
        }
        if (!panel.expanded) return
        val inset = if (paintingWorld) 9f else 0f
        val bottomInset = if (paintingWorld) 4f else 0f
        canvas.clip(inset, 40f, panel.width - inset, panel.height(contentHeight) - bottomInset) {
            if (panel.tag == CLIENT_SETTINGS_PANEL) {
                drawClientSettings(canvas, panel, originX, originY)
            } else {
                drawModules(canvas, panel, originX, originY)
            }
        }
    }

    private fun drawModules(canvas: CardCanvas, panel: OriginalPanelState, originX: Float, originY: Float) {
        val panelModules = modulesByCategory[panel.tag].orEmpty()
        if (paintingWorld) {
            forEachVisibleCardRow(panelModules.size, MODULE_ROW, panel.scroll,
                OriginalClickGuiMetrics.MAX_MODULE_VIEWPORT) { index, rowTop ->
                drawWorldModuleRow(canvas, panel, panelModules[index], rowTop, originX, originY)
            }
            return
        }
        val bottom = panel.height(contentHeight(panel))
        var y = 40f - panel.scroll
        panelModules.forEach { module ->
            val rowTop = y
            if (rowTop + MODULE_ROW > 40f && rowTop < bottom) {
                drawModuleRow(canvas, panel, module, rowTop, originX, originY)
            }
            y += MODULE_ROW
            if (module in expandedModules) {
                val settings = settingsOf(module)
                val height = settingsHeight(settings)
                if (y + height > 40f && y < bottom) {
                    canvas.roundedRect(9f, y, panel.width - 10f, y + height, 5f, FlatColors.input,
                        outline = FlatColors.border)
                    var settingY = y
                    settings.forEach { value ->
                        val heightOfSetting = settingHeight(value)
                        if (settingY + heightOfSetting > 40f && settingY < bottom) {
                            drawSetting(canvas, panel, value, 14f, settingY, panel.width - 32f,
                                originX, originY, module)
                        }
                        settingY += heightOfSetting
                    }
                }
                y += height
            }
        }
    }

    private fun drawModuleRow(
        canvas: CardCanvas,
        panel: OriginalPanelState,
        module: ClientModule,
        rowTop: Float,
        originX: Float,
        originY: Float,
    ) {
        val hovered = hoveredPanel == panel &&
            pointerX >= originX && pointerX <= originX + panel.width &&
            pointerY >= originY + maxOf(40f, rowTop) &&
            pointerY < originY + min(panel.height(contentHeight(panel)), rowTop + MODULE_ROW)
        val expanded = module in expandedModules
        val selected = module == highlightedModule || expanded
        val fill = when {
            selected -> FlatColors.selected
            hovered -> FlatColors.hover
            else -> FlatColors.row
        }
        canvas.roundedRect(9f, rowTop + 3f, panel.width - 10f, rowTop + MODULE_ROW - 2f, 5f, fill,
            outline = if (selected) FlatColors.activeBorder else Color4b.TRANSPARENT)
        if (selected) canvas.roundedRect(10f, rowTop + 8f, 12f, rowTop + 26f, 1f, FlatColors.accent)
        if (hovered) {
            tooltip = module.description.get().orEmpty() + module.aliases.takeIf { it.isNotEmpty() }
                ?.let { aliases -> " (aka ${aliases.joinToString(", ")})" }.orEmpty()
            tooltipX = originX + panel.width + 20f
            tooltipY = originY + rowTop + 17f
            if (tooltipX + 320f > designWidth) tooltipX = originX - 320f
        }
        canvas.text(moduleDisplayName(module.name), 16f, rowTop + 10f,
            if (selected) FlatColors.accent else FlatColors.text, 1.6f, panel.width - 90f)
        if (!module.disableActivation) {
            canvas.flatSwitch(panel.width - 69f, rowTop + 11f, module.enabled)
        }
        if (hasSettings(module)) {
            canvas.flatChevron(panel.width - 30f, rowTop + 13f, expanded)
        }
    }

    private fun drawWorldModuleRow(
        canvas: CardCanvas,
        panel: OriginalPanelState,
        module: ClientModule,
        rowTop: Float,
        originX: Float,
        originY: Float,
    ) {
        val hovered = pointerX in originX..(originX + panel.width) &&
            pointerY in (originY + rowTop)..(originY + rowTop + MODULE_ROW)
        val selected = module == highlightedModule || module == expandedModule
        val fill = when {
            selected -> WorldStyle.selected
            hovered -> WorldStyle.hover
            else -> WorldStyle.field.fade(0.55f)
        }
        canvas.roundedRect(11f, rowTop + 3f, panel.width - 11f, rowTop + MODULE_ROW - 3f, 11f,
            fill.fade(worldOpacity))
        canvas.text(moduleDisplayName(module.name), 20f, rowTop + 10f,
            (if (module.enabled || selected) WorldStyle.text else WorldStyle.secondary).fade(worldOpacity),
            1.55f, panel.width - 91f)
        if (!module.disableActivation) canvas.worldSwitch(panel.width - 70f, rowTop + 10f, module.enabled, worldOpacity)
        if (hasSettings(module)) canvas.worldChevron(panel.width - 29f, rowTop + 13f, worldOpacity)
    }

    private fun drawClientSettings(
        canvas: CardCanvas,
        panel: OriginalPanelState,
        originX: Float,
        originY: Float,
    ) {
        var y = 40f - panel.scroll
        actions.forEach { id ->
            val label = actionLabel(id)
            if (paintingWorld) {
                val hovered = pointerY in (y + 3f)..(y + 30f)
                canvas.roundedRect(11f, y + 3f, panel.width - 11f, y + 30f, 12f,
                    (if (hovered) WorldStyle.hover else WorldStyle.field).fade(worldOpacity))
                canvas.text(label, 20f, y + 10f, WorldStyle.text.fade(worldOpacity), 1.4f, panel.width - 56f)
                canvas.worldChevron(panel.width - 31f, y + 12f, worldOpacity)
            } else {
                canvas.roundedRect(7f, y + 3f, panel.width - 11f, y + 30f, 5f, FlatColors.row)
                canvas.text(label, 16f, y + 11f, FlatColors.text, 1.25f, panel.width - 54f)
                canvas.flatChevron(panel.width - 34f, y + 12f, false)
            }
            activeActionRegions += ActionRegion(panel.tag, id, Rect(originX + if (paintingWorld) 11f else 7f, originY + y + 3f,
                originX + panel.width - 11f, originY + y + 30f))
            y += 34f
        }
        flattenValueRows(GlobalManager).forEach { value ->
            drawSetting(canvas, panel, value, 11f, y, panel.width - 22f, originX, originY)
            y += settingHeight(value)
        }
    }

    private fun drawSetting(
        canvas: CardCanvas,
        panel: OriginalPanelState,
        value: Value<*>,
        left: Float,
        y: Float,
        width: Float,
        originX: Float,
        originY: Float,
        owner: ClientModule? = null,
    ) {
        val color = if (paintingWorld) {
            (if (value.isImmutable) WorldStyle.muted else WorldStyle.text).fade(worldOpacity)
        } else {
            if (value.isImmutable) FlatColors.muted else FlatColors.text
        }
        val accent = if (paintingWorld) WorldStyle.accent.fade(worldOpacity) else FlatColors.accent
        val row = Rect(originX + left, originY + y, originX + left + width,
            originY + y + settingHeight(value))
        val pursuitOrder = value.get() as? PursuitOrder
        when {
            pursuitOrder != null -> {
                val step = width / pursuitOrder.slots.size
                val fill = if (paintingWorld) WorldStyle.field.fade(worldOpacity) else FlatColors.row
                pursuitOrder.slots.forEachIndexed { index, option ->
                    val start = left + step * index
                    canvas.roundedRect(start + 1f, y + 4f, start + step - 8f, y + 30f, 5f, fill)
                    canvas.text(optionDisplayName(option?.label ?: PursuitOrder.EMPTY), start + (step - 7f) / 2f,
                        y + 12f, color, 0.98f, step - 12f, CardTextAlign.CENTER)
                    if (index < pursuitOrder.slots.lastIndex) {
                        canvas.text("→", start + step - 3f, y + 12f, color, 0.98f, 10f, CardTextAlign.CENTER)
                    }
                }
                activeValueRegions += ValueRegion(panel.tag, value, row, row, owner)
            }
            value is ToggleableValueGroup || value.valueType == ValueType.BOOLEAN -> {
                val enabled = if (value is ToggleableValueGroup) value.enabled else value.get() == true
                if (paintingWorld) {
                    canvas.text(valueDisplayName(value.name), left + 4f, y + 8f, color, 1.45f, width - 40f)
                    canvas.worldSwitch(left + width - 27f, y + 7f, enabled, worldOpacity)
                } else {
                    canvas.text(valueDisplayName(value.name), left + 4f, y + 8f, color, 1.5f, width - 39f)
                    canvas.flatSwitch(left + width - 26f, y + 8f, enabled)
                }
                activeValueRegions += ValueRegion(panel.tag, value, row, row, owner)
            }
            value.valueType.isSlider -> {
                canvas.text(valueDisplayName(value.name), left, y + 7f, color, 1.25f, width * 0.62f)
                canvas.text(formatValueShort(value), left + width, y + 7f, if (paintingWorld) color else accent, 1.25f,
                    width * 0.38f, CardTextAlign.END)
                val (start, end) = sliderFractions(value)
                if (paintingWorld) {
                    LiquidGlass.rail(canvas, left, left + width - 8f, y + 35f, 3f,
                        if (value.valueType.isRangeType) start else 0f, end,
                        WorldStyle.controls, worldOpacity, WorldStyle.accent,
                        showStartHandle = value.valueType.isRangeType)
                } else {
                    canvas.flatSlider(left, y + 34f, width - 8f, start, end, value.valueType.isRangeType)
                }
                activeValueRegions += ValueRegion(panel.tag, value, row,
                    Rect(row.left, originY + y + 24f, row.right - 8f, originY + y + 44f), owner)
            }
            isChoiceValue(value) -> {
                val label = "${valueDisplayName(value.name)} • ${formatValueShort(value)}"
                canvas.roundedRect(left, y + 4f, left + width, y + 30f, if (paintingWorld) 12f else 5f,
                    if (paintingWorld) WorldStyle.field.fade(worldOpacity) else FlatColors.row)
                canvas.text(label, left + 10f, y + 12f, color, 0.98f, width - 38f)
                if (paintingWorld) {
                    canvas.worldChevron(left + width - 19f, y + 14f, worldOpacity, vertical = true)
                } else {
                    canvas.flatChevron(left + width - 19f, y + 13f, false, vertical = true)
                }
                activeValueRegions += ValueRegion(panel.tag, value, row, row, owner)
            }
            value.valueType == ValueType.BIND -> {
                canvas.roundedRect(left, y + 4f, left + width, y + 30f, 3f,
                    Color4b.TRANSPARENT, outline = accent, outlineWidth = 1f)
                val label = if (bindingValue == value) {
                    "Press any key…"
                } else {
                    "${valueDisplayName(value.name)}  ${formatValueShort(value)}"
                }
                canvas.text(label, left + width / 2f, y + 12f, color, 0.98f, width - 12f, CardTextAlign.CENTER)
                activeValueRegions += ValueRegion(panel.tag, value, row, row, owner)
            }
            value.valueType == ValueType.COLOR -> {
                canvas.text(valueDisplayName(value.name), left, y + 10f, color, 1.25f, width - 100f)
                canvas.text(formatValueShort(value), left + width - 38f, y + 10f, color,
                    0.8f, 72f, CardTextAlign.END)
                val swatch = value.get() as? Color4b ?: accent
                canvas.roundedRect(left + width - 30f, y + 5f, left + width, y + 28f, 3f,
                    if (paintingWorld) swatch.fade(worldOpacity) else swatch)
                activeValueRegions += ValueRegion(panel.tag, value, row, row, owner)
            }
            value.valueType == ValueType.CONFIGURABLE -> {
                canvas.text(valueDisplayName(value.name), left, y + 10f, color, 0.9f, width - 20f)
            }
            else -> {
                canvas.text(valueDisplayName(value.name), left, y + 4f, color, 0.98f, width)
                val text = if (editingValue == value) valueEditor?.text + preedit else formatValue(value)
                canvas.roundedRect(left, y + 18f, left + width, y + 42f, 3f,
                    if (paintingWorld) WorldStyle.field.fade(worldOpacity) else FlatColors.row,
                    outline = if (paintingWorld && editingValue == value) accent else Color4b.TRANSPARENT)
                if (!paintingWorld) canvas.quad(left, y + 40f, left + width, y + 42f, accent)
                canvas.text(text, left + 5f, y + 25f, color, 0.82f, width - 10f)
                activeValueRegions += ValueRegion(panel.tag, value, row,
                    Rect(row.left, originY + y + 18f, row.right, originY + y + 42f), owner)
            }
        }
    }

    private fun drawMainCanvas(canvas: CardCanvas, panel: OriginalPanelState, originX: Float, originY: Float) {
        val contentHeight = contentHeight(panel)
        val height = panel.height(contentHeight)
        val title = ui(Strings.MAIN_CARD)
        if (paintingWorld) {
            canvas.worldPanelChrome(panel, title, contentHeight, SEARCH_CARD, worldOpacity, worldFocus)
        } else {
            canvas.flatPanelChrome(panel, title, contentHeight, hoveredPanel == panel)
        }
        val inset = if (paintingWorld) 9f else 0f
        val bottomInset = if (paintingWorld) 4f else 0f
        canvas.clip(inset, 40f, panel.width - inset, height - bottomInset) {
            if (paintingWorld) {
                val searchHovered = pointerY in 48f..84f
                val fill = if (searchHovered) WorldStyle.hover else WorldStyle.field
                val outline = if (searchFocused) WorldStyle.accent.fade(worldOpacity) else
                    WorldStyle.rim.fade(worldOpacity * 0.27f)
                canvas.roundedRect(11f, 49f, panel.width - 11f, 83f, 17f, fill.fade(worldOpacity), outline = outline)
                canvas.worldSearchIcon(22f, 60f, worldOpacity)
            } else {
                canvas.roundedRect(11f, 48f, panel.width - 11f, 84f, 6f, FlatColors.input,
                    outline = if (searchFocused) FlatColors.accent else FlatColors.activeBorder)
                canvas.flatSearchIcon(21f, 60f)
            }
            val query = when {
                preedit.isNotEmpty() && valueEditor == null -> search.text + preedit
                search.text.isEmpty() -> ui(Strings.SEARCH_MODULES)
                else -> search.text
            }
            val cursor = if (searchFocused && preedit.isEmpty() && Util.getMillis() / 500L % 2L == 0L) "|" else ""
            if (paintingWorld) {
                canvas.text(query + cursor, 43f, 59f,
                    (if (search.text.isEmpty()) WorldStyle.muted else WorldStyle.text).fade(worldOpacity),
                    1.55f, panel.width - 65f)
            } else {
                canvas.text(query + cursor, 42f, 59f,
                    if (search.text.isEmpty()) FlatColors.muted else FlatColors.text, 1.6f, panel.width - 62f)
            }

            if (search.text.isNotBlank()) {
                drawMainSearchResults(canvas, panel)
            } else {
                drawMainRows(canvas, panel, originX, originY)
            }
        }
    }

    private fun drawMainSearchResults(canvas: CardCanvas, panel: OriginalPanelState) {
        val bottom = panel.height(contentHeight(panel))
        canvas.clip(8f, if (paintingWorld) 94f else 96f, panel.width - 8f, bottom) {
            if (filteredModules.isEmpty()) {
                canvas.text(ui(Strings.NO_RESULTS_YET), 16f, 104f,
                    if (paintingWorld) WorldStyle.secondary.fade(worldOpacity) else FlatColors.secondary,
                    1f, panel.width - 32f)
                return@clip
            }
            filteredModules.forEachIndexed { index, module ->
                val y = 96f + index * 36f - searchScroll
                if (y + 36f <= 94f || y >= bottom) return@forEachIndexed
                val selected = index == selectedResult
                if (paintingWorld) {
                    val hovered = pointerY in y..(y + 34f)
                    val fill = when {
                        selected -> WorldStyle.selected
                        hovered -> WorldStyle.hover
                        else -> WorldStyle.field
                    }
                    canvas.roundedRect(11f, y + 2f, panel.width - 11f, y + 34f, 12f, fill.fade(worldOpacity))
                    canvas.text(moduleDisplayName(module.name), 20f, y + 4f, WorldStyle.text.fade(worldOpacity),
                        1.45f, panel.width - 69f)
                    canvas.text(categoryName(module.category.tag), 20f, y + 20f,
                        WorldStyle.muted.fade(worldOpacity), 1f, panel.width - 69f)
                    if (!module.disableActivation) {
                        canvas.worldSwitch(panel.width - 46f, y + 11f, module.enabled, worldOpacity)
                    }
                } else {
                    canvas.roundedRect(10f, y + 1f, panel.width - 10f, y + 34f, 5f,
                        if (selected) FlatColors.selected else FlatColors.row)
                    canvas.text(moduleDisplayName(module.name), 18f, y + 5f,
                        if (selected) FlatColors.accent else FlatColors.text, 1.3f, panel.width - 68f)
                    canvas.text(categoryName(module.category.tag), 18f, y + 21f,
                        FlatColors.muted, 0.85f, panel.width - 68f)
                    if (!module.disableActivation) canvas.flatSwitch(panel.width - 45f, y + 11f, module.enabled)
                }
            }
        }
    }

    private fun drawMainRows(canvas: CardCanvas, panel: OriginalPanelState, originX: Float, originY: Float) {
        val layout = mainRows()
        canvas.text(ui(Strings.CATEGORIES), 12f, layout.top,
            if (paintingWorld) WorldStyle.muted.fade(worldOpacity) else FlatColors.muted, 1.15f, panel.width - 24f)
        canvas.clip(8f, layout.viewportTop, panel.width - 8f, layout.viewportBottom) {
            if (!paintingWorld) {
                val sectionTop = layout.rowY(categoryRowCount, mainScroll) - ClickGuiMainRows.SECTION_GAP
                canvas.quad(12f, sectionTop + 5f, panel.width - 12f, sectionTop + 6f, FlatColors.border)
                canvas.text(ui(Strings.CLICK_GUI_CLIENT), 12f, sectionTop + 12f,
                    FlatColors.muted, 1.15f, panel.width - 24f)
            }
            mainRowEntries().forEachIndexed { index, row ->
                val y = layout.rowY(index, mainScroll)
                if (y + layout.rowHeight <= layout.viewportTop || y >= layout.viewportBottom) {
                    return@forEachIndexed
                }
                val hovered = (paintingWorld || hoveredPanel == panel) &&
                    pointerX >= originX + 8f && pointerX <= originX + panel.width - 8f &&
                    pointerY >= originY + y && pointerY <= originY + y + layout.rowHeight &&
                    pointerY >= originY + layout.viewportTop && pointerY <= originY + layout.viewportBottom
                if (paintingWorld) {
                    drawWorldMainRow(canvas, panel.width, row, y, layout.rowHeight, hovered)
                } else {
                    drawFlatMainRow(canvas, panel.width, row, y, layout.rowHeight, hovered)
                }
                activeActionRegions += ActionRegion(panel.tag, "main:${row.id}", Rect(originX + 8f, originY + y,
                    originX + panel.width - 8f, originY + y + layout.rowHeight))
            }
        }
    }

    private fun drawWorldMainRow(canvas: CardCanvas, width: Float, row: MainRow, y: Float, height: Float, hovered: Boolean) {
        val fill = when {
            hovered -> WorldStyle.hover
            row.on == true && row.categoryTag != null -> WorldStyle.selected
            else -> Color4b.TRANSPARENT
        }
        canvas.roundedRect(10f, y + 1f, width - 10f, y + height - 1f, (height - 2f) / 2f, fill.fade(worldOpacity))
        row.categoryTag?.let { tag ->
            val icon = if (row.on == true) WorldStyle.accent else WorldStyle.secondary
            originalCategoryIcon(canvas, tag, 16f, y + 4f, icon.fade(worldOpacity))
        }
        val textLeft = if (row.categoryTag == null) 17f else 40f
        canvas.text(row.label, textLeft, y + 6f,
            (if (row.on == false) WorldStyle.secondary else WorldStyle.text).fade(worldOpacity), 1.55f,
            width - textLeft - 47f)
        if (row.on == null) {
            canvas.worldChevron(width - 30f, y + 8f, worldOpacity)
        } else {
            canvas.worldSwitch(width - 45f, y + 6f, row.on, worldOpacity)
        }
    }

    private fun drawFlatMainRow(canvas: CardCanvas, width: Float, row: MainRow, y: Float, height: Float, hovered: Boolean) {
        if (hovered || row.on == true && row.categoryTag != null) {
            canvas.roundedRect(9f, y + 1f, width - 10f, y + height - 1f, 5f,
                if (hovered) FlatColors.hover else FlatColors.selected)
        }
        row.categoryTag?.let { tag ->
            originalCategoryIcon(canvas, tag, 15f, y + 4f, if (row.on == true) FlatColors.accent else FlatColors.muted)
        }
        val textLeft = if (row.categoryTag == null) 15f else 38f
        canvas.text(row.label, textLeft, y + 6f,
            if (row.on == false) FlatColors.secondary else FlatColors.text, 1.55f, width - textLeft - 48f)
        if (row.on == null) {
            canvas.flatChevron(width - 32f, y + 8f, false)
        } else {
            canvas.flatSwitch(width - 43f, y + 6f, row.on)
        }
    }

    private val categoryRowCount: Int get() = categories.size + 1
    private val mainRowCount: Int get() = categoryRowCount + actions.size
    private val mainSectionAfter: Int? get() = categoryRowCount.takeUnless { isWorldMode }

    private fun mainRows(): ClickGuiMainRows.Layout = ClickGuiMainRows.solve(
        mainPanel.height(contentHeight(mainPanel)), mainRowCount, mainSectionAfter,
    )

    private fun mainRowEntries(): List<MainRow> = buildList {
        (categories.map { it.tag } + CLIENT_SETTINGS_PANEL).forEach { tag ->
            val label = if (tag == CLIENT_SETTINGS_PANEL) ui(Strings.SETTINGS) else categoryName(tag)
            add(MainRow("category:$tag", label, ModuleClickGui.isCategoryVisible(tag), tag))
        }
        actions.forEach { id ->
            val on = when (id) {
                "english" -> UILanguage.current == UILanguageChoice.ENGLISH
                "chinese" -> UILanguage.current == UILanguageChoice.CHINESE
                "world" -> isWorldMode
                else -> null
            }
            add(MainRow(id, actionLabel(id), on))
        }
    }

    private fun actionLabel(id: String): String = when (id) {
        "hud" -> hudEditorLabel()
        "english" -> "English"
        "chinese" -> "中文"
        "positions" -> ui(Strings.POSITIONS)
        "music" -> ui(Strings.MUSIC)
        else -> if (UILanguage.current == UILanguageChoice.CHINESE) {
            "世界模式：${if (isWorldMode) "开" else "关"}"
        } else {
            "WorldSpace: ${if (isWorldMode) "On" else "Off"}"
        }
    }

    private fun mainCardHeight(): Float = if (search.text.isBlank()) {
        ClickGuiMainRows.naturalHeight(mainRowCount, mainSectionAfter)
    } else {
        40f + 56f + filteredModules.size.coerceAtLeast(1) * 36f + 10f
    }

    private fun drawTooltip(graphics: GuiGraphicsExtractor) {
        val text = tooltip?.takeIf { it.isNotBlank() } ?: return
        val canvas = GuiCardCanvas(graphics, renderer)
        val shown = canvas.fit(text, 0.9f, 300f)
        val width = canvas.textWidth(shown, 0.9f) + 20f
        val top = tooltipY - 15f
        canvas.roundedRect(tooltipX, top, tooltipX + width, top + 30f, 5f, FlatColors.input, outline = FlatColors.border)
        canvas.text(shown, tooltipX + 10f, top + 10f, FlatColors.text, 0.9f, 300f)
    }

    private fun popupRect(): Rect {
        val popup = popup ?: return Rect(0f, 0f, 0f, 0f)
        val height = (popup.entries.size * 25f + 12f).coerceAtMost(220f)
        return Rect(popupAnchor.left, popupAnchor.bottom, popupAnchor.right, popupAnchor.bottom + height)
    }

    private fun drawPopup(graphics: GuiGraphicsExtractor) {
        val popup = popup ?: return
        val rect = popupRect()
        val canvas = GuiCardCanvas(graphics, renderer)
        canvas.roundedRect(rect.left, rect.top, rect.right, rect.bottom, 5f, FlatColors.panel,
            outline = FlatColors.activeBorder)
        popupScroll = popupScroll.coerceIn(0f, (popup.entries.size * 25f - (rect.bottom - rect.top - 12f))
            .coerceAtLeast(0f))
        canvas.clip(rect.left, rect.top, rect.right, rect.bottom) {
            popup.entries.forEachIndexed { index, entry ->
                val y = rect.top + 6f + index * 25f - popupScroll
                canvas.text(entry.label, rect.left + 8f, y + 6f,
                    if (entry.isSelected()) FlatColors.accent else FlatColors.secondary,
                    0.98f, rect.width - 16f)
            }
        }
    }

    internal fun worldPanelTags(): List<String> = listOf(SEARCH_CARD) + panels.keys

    internal fun worldDesignSize(tag: String): Pair<Float, Float> = when (tag) {
        SEARCH_CARD -> mainPanel.width to mainPanel.height(worldContentHeight(tag))
        else -> {
            val panel = panels[tag] ?: worldAuxPanel(tag)
            panel.width to panel.height(worldContentHeight(tag))
        }
    }

    private fun worldContentHeight(tag: String): Float = when {
        tag == SEARCH_CARD -> contentHeight(mainPanel)
        tag.startsWith(SETTINGS_TAG_PREFIX) -> {
            val module = moduleOfSettingsTag(tag)
            if (module == null) 0f else settingsHeight(settingsOf(module))
        }
        tag.startsWith(CHOICE_TAG_PREFIX) -> (worldChoicePopups[tag]?.entries?.size ?: 0) * 25f + 12f
        else -> contentHeight(panels.getValue(tag))
    }

    private fun worldAuxPanel(tag: String): OriginalPanelState = worldAuxPanels.getOrPut(tag) {
        OriginalPanelState(tag, panels.size + worldAuxPanels.size).apply { expanded = true }
    }

    internal fun beginWorldFrame() {
        worldValueRegions.clear()
        worldActionRegions.clear()
    }

    internal fun paintWorldCard(
        canvas: CardCanvas,
        category: String,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        focus: Float,
    ) {
        paintingWorld = true
        worldOpacity = opacity
        worldFocus = focus
        pointerX = pointer?.first ?: -1f
        pointerY = pointer?.second ?: -1f
        try {
            when {
                category == SEARCH_CARD -> drawPanelCanvas(canvas, mainPanel, 0f, 0f)
                category.startsWith(CHOICE_TAG_PREFIX) -> drawWorldChoice(canvas, category)
                category.startsWith(SETTINGS_TAG_PREFIX) -> drawWorldSettings(canvas, category)
                else -> panels[category]?.let { drawPanelCanvas(canvas, it, 0f, 0f) }
            }
            val panel = if (category == SEARCH_CARD) mainPanel else panels[category] ?: worldAuxPanels[category]
            if (panel?.expanded == true) drawResizeGrip(canvas, panel.width, panel.height(worldContentHeight(category)))
        } finally {
            paintingWorld = false
        }
    }

    private fun drawWorldSettings(canvas: CardCanvas, tag: String) {
        val module = moduleOfSettingsTag(tag) ?: return
        val panel = worldAuxPanel(tag)
        val contentHeight = worldContentHeight(tag)
        canvas.worldPanelChrome(panel, moduleDisplayName(module.name), contentHeight, CLIENT_SETTINGS_PANEL,
            worldOpacity, worldFocus)
        canvas.clip(9f, 40f, panel.width - 9f, panel.height(contentHeight) - 4f) {
            var y = 40f - panel.scroll
            settingsOf(module).forEach { value ->
                drawSetting(canvas, panel, value, 11f, y, panel.width - 22f, 0f, 0f, module)
                y += settingHeight(value)
            }
        }
    }

    private fun drawWorldChoice(canvas: CardCanvas, tag: String) {
        val popup = worldChoicePopups[tag] ?: return
        val panel = worldAuxPanel(tag)
        val contentHeight = worldContentHeight(tag)
        canvas.worldPanelChrome(panel, popup.title, contentHeight, CLIENT_SETTINGS_PANEL, worldOpacity, worldFocus)
        canvas.clip(9f, 40f, panel.width - 9f, panel.height(contentHeight) - 4f) {
            popup.entries.forEachIndexed { index, entry ->
                val y = 46f + index * 25f - panel.scroll
                val selected = entry.isSelected()
                if (selected || pointerY in y..(y + 25f)) {
                    val fill = if (selected) WorldStyle.selected else WorldStyle.hover
                    canvas.roundedRect(10f, y, panel.width - 10f, y + 23f, 11.5f, fill.fade(worldOpacity))
                }
                canvas.text(entry.label, 18f, y + 5f,
                    (if (selected) WorldStyle.accent else WorldStyle.text).fade(worldOpacity),
                    1.35f, panel.width - 61f)
                if (selected) {
                    val x = panel.width - 30f
                    canvas.polyline(floatArrayOf(x, y + 12f, x + 4f, y + 16f, x + 11f, y + 8f),
                        WorldStyle.accent.fade(worldOpacity))
                }
            }
        }
    }

    internal fun worldScroll(category: String, vertical: Double): Boolean {
        if (category == SEARCH_CARD) {
            if (search.text.isBlank()) {
                val before = mainScroll
                mainScroll = (mainScroll - vertical.toFloat() * 25f).coerceIn(0f, mainRows().scrollMax)
                return mainScroll != before
            }
            val before = searchScroll
            searchScroll = (searchScroll - vertical.toFloat() * 30f).coerceIn(0f, maxSearchScroll())
            return searchScroll != before
        }
        val panel = panels[category] ?: worldAuxPanels[category] ?: return false
        val max = (worldContentHeight(category) - OriginalClickGuiMetrics.MAX_MODULE_VIEWPORT).coerceAtLeast(0f)
        val before = panel.scroll
        panel.scroll = (panel.scroll - vertical.toFloat() * 30f).coerceIn(0f, max)
        return panel.scroll != before
    }

    internal fun worldPressed(button: Int): Boolean {
        val card = worldSession.hoveredCard ?: return false
        val point = worldSession.pointer ?: return false
        val tag = card.category
        val resizePanel = if (tag == SEARCH_CARD) mainPanel else panels[tag] ?: worldAuxPanels[tag]
        if (resizePanel?.expanded == true && onResizeGrip(point.first, point.second, card.designWidth, card.designHeight)) {
            when (button) {
                InputConstants.MOUSE_BUTTON_LEFT -> worldSession.beginResize(tag)
                InputConstants.MOUSE_BUTTON_RIGHT -> worldSession.resetSize(tag)
            }
            return true
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT &&
            button != InputConstants.MOUSE_BUTTON_MIDDLE) {
            return true
        }
        when {
            tag == SEARCH_CARD -> {
                if (point.second < 40f) {
                    if (button == InputConstants.MOUSE_BUTTON_LEFT) worldSession.beginDrag(tag)
                    return true
                }
                if (point.second in 48f..84f) {
                    if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                        searchFocused = true
                        syncTextInput()
                    }
                    return true
                }
                if (search.text.isNotBlank() && point.second >= 96f) {
                    val index = ((point.second - 96f + searchScroll) / 36f).toInt()
                    filteredModules.getOrNull(index)?.let { module ->
                        if (button == InputConstants.MOUSE_BUTTON_RIGHT) locateModule(module) else toggleModule(module)
                    }
                    return true
                }
            }
            tag.startsWith(CHOICE_TAG_PREFIX) -> {
                val popup = worldChoicePopups[tag] ?: return true
                if (point.second < 40f) {
                    if (button == InputConstants.MOUSE_BUTTON_RIGHT ||
                        button == InputConstants.MOUSE_BUTTON_LEFT && point.first >= OriginalClickGuiMetrics.PANEL_WIDTH - 40f
                    ) {
                        setCategoryVisible(tag, false)
                    } else {
                        worldSession.beginDrag(tag)
                    }
                    return true
                }
                if (button == InputConstants.MOUSE_BUTTON_LEFT && point.second >= 46f) {
                    val index = ((point.second - 46f + worldAuxPanel(tag).scroll) / 25f).toInt()
                    popup.entries.getOrNull(index)?.toggle()
                    if (worldChoiceCloseOnSelect[tag] == true) setCategoryVisible(tag, false)
                }
                return true
            }
            point.second < 40f -> {
                val panel = panels[tag]
                if (button == InputConstants.MOUSE_BUTTON_RIGHT ||
                    button == InputConstants.MOUSE_BUTTON_LEFT && point.first >= OriginalClickGuiMetrics.PANEL_WIDTH - 40f
                ) {
                    if (panel != null) togglePanel(panel) else setCategoryVisible(tag, false)
                } else {
                    worldSession.beginDrag(tag)
                }
                return true
            }
        }
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            worldValueRegions.firstOrNull { it.panel == tag && it.row.contains(point.first, point.second) }?.let {
                it.value.restore()
                return true
            }
        }
        actionAt(worldActionRegions, tag, point.first, point.second)?.let {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) runAction(it.id)
            return true
        }
        worldValueRegions.firstOrNull { it.panel == tag && it.row.contains(point.first, point.second) }?.let {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) clickSetting(it, point.first)
            return true
        }
        if (tag.startsWith(SETTINGS_TAG_PREFIX)) return true
        val panel = panels[tag] ?: return true
        val contentY = point.second - 40f + panel.scroll
        var cursor = 0f
        modulesByCategory[tag].orEmpty().forEach { module ->
            if (contentY >= cursor && contentY < cursor + 34f) {
                if (button == InputConstants.MOUSE_BUTTON_RIGHT ||
                    button == InputConstants.MOUSE_BUTTON_LEFT &&
                    (module.disableActivation || hasSettings(module) && point.first >= panel.width - 40f)
                ) {
                    val settingsTag = settingsTagOf(module)
                    setCategoryVisible(settingsTag, !worldSession.isCategoryVisible(settingsTag))
                    expandedModule = module
                } else {
                    toggleModule(module)
                }
                return true
            }
            cursor += 34f
        }
        return true
    }

    internal fun setCategoryVisible(tag: String, visible: Boolean) {
        if (panels.containsKey(tag)) ModuleClickGui.setCategoryVisible(tag, visible)
        if (tag.startsWith(CHOICE_TAG_PREFIX) && !visible) worldChoicePopups.remove(tag)
        worldSession.setCategoryVisible(tag, visible)
    }

    internal fun isPointerEngaged(): Boolean = worldSession.hovering || worldSession.isDragging ||
        activeSlider != null || bindingValue != null

    internal fun worldSessionForTest(): NativeWorldClickGuiSession = worldSession
    internal fun firstVisibleModule(category: String): ClientModule? =
        modules.firstOrNull { it.category.tag == category }
    internal fun secondVisibleModule(category: String): ClientModule? =
        modules.filter { it.category.tag == category }.getOrNull(1)

    private fun contentHeight(panel: OriginalPanelState): Float {
        if (panel.tag == SEARCH_CARD) return mainCardHeight() - OriginalClickGuiMetrics.HEADER_HEIGHT
        if (panel.tag == CLIENT_SETTINGS_PANEL) {
            return actions.size * 34f + settingsHeight(flattenValueRows(GlobalManager))
        }
        var height = 0f
        modulesByCategory[panel.tag].orEmpty().forEach { module ->
            height += 34f
            if (module in expandedModules && !isWorldMode) height += settingsHeight(settingsOf(module))
        }
        return height
    }

    private fun settingsOf(module: ClientModule): List<Value<*>> = flattenValueRows(module)

    private fun hasSettings(module: ClientModule): Boolean =
        settingsOf(module).any { it.name != "Bind" && it.name != "Hidden" }

    private fun settingsHeight(settings: List<Value<*>>): Float =
        settings.sumOf { settingHeight(it).toDouble() }.toFloat()

    private fun settingHeight(value: Value<*>): Float = when {
        value.valueType.isSlider -> 46f
        value is ToggleableValueGroup || value.valueType == ValueType.BOOLEAN -> 28f
        value.valueType == ValueType.CONFIGURABLE -> 28f
        isChoiceValue(value) || value.valueType == ValueType.BIND || value.valueType == ValueType.COLOR -> 34f
        else -> 48f
    }

    private fun maxPanelScroll(panel: OriginalPanelState) =
        (contentHeight(panel) - panel.viewportHeight(contentHeight(panel))).coerceAtLeast(0f)

    private fun maxSearchScroll(): Float {
        val viewport = (mainPanel.height(contentHeight(mainPanel)) - 96f).coerceAtLeast(0f)
        return (filteredModules.size * 36f - viewport).coerceAtLeast(0f)
    }

    private fun filterSearch() {
        val query = search.text.trim().replace(" ", "")
        filteredModules = if (query.isEmpty()) {
            modules
        } else {
            modules.filter { module ->
                module.name.replace(" ", "").contains(query, true) ||
                    moduleDisplayName(module.name).replace(" ", "").contains(query, true) ||
                    module.aliases.any { it.replace(" ", "").contains(query, true) }
            }
        }
        selectedResult = selectedResult.coerceIn(0, (filteredModules.size - 1).coerceAtLeast(0))
        searchScroll = searchScroll.coerceIn(0f, maxSearchScroll())
    }

    private fun orderedPanels(): List<OriginalPanelState> = originalPanelOrder(
        listOf(mainPanel) + panels.values.filter { ModuleClickGui.isCategoryVisible(it.tag) },
    )

    private fun panelAt(x: Float, y: Float): OriginalPanelState? = orderedPanels()
        .lastOrNull { x >= it.left && x <= it.left + it.width &&
            y >= it.top && y <= it.top + it.height(contentHeight(it)) }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        solveLayout()
        val x = (click.x / uiScale).toFloat()
        val y = (click.y / uiScale).toFloat()
        val button = click.button()
        popup?.let {
            clickPopup(it, x, y, button)
            return true
        }
        bindingValue?.let { binding ->
            binding.set(binding.get().copy(boundKey = InputConstants.Type.MOUSE.getOrCreate(button),
                modifiers = InputBind.Modifier.fromRawValue(click.modifiers())))
            bindingValue = null
            return true
        }
        if (isWorldMode) {
            return worldPressed(button)
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT &&
            button != InputConstants.MOUSE_BUTTON_MIDDLE) {
            return true
        }
        finishEditing(true)
        searchFocused = false
        syncTextInput()
        val panel = panelAt(x, y) ?: return true
        panel.zIndex = ++zCounter
        val cardHeight = panel.height(contentHeight(panel))
        if (panel.expanded && onResizeGrip(x - panel.left, y - panel.top, panel.width, cardHeight)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                panelResize = PanelResize(panel, panel.left + panel.width - x, panel.top + cardHeight - y)
            } else if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                panel.width = OriginalClickGuiMetrics.PANEL_WIDTH
                panel.customHeight = 0f
                ModuleClickGui.setCardSize(panel.tag, panel.width, panel.customHeight)
            }
            return true
        }
        if (y <= panel.top + 40f) {
            if (panel.tag != SEARCH_CARD &&
                (button == InputConstants.MOUSE_BUTTON_RIGHT ||
                    (button == InputConstants.MOUSE_BUTTON_LEFT && x >= panel.left + panel.width - 40f))
            ) {
                togglePanel(panel)
            } else if (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_MIDDLE) {
                panelDrag = PanelDrag(panel, x - panel.left, y - panel.top)
            }
            return true
        }
        if (!panel.expanded) return true
        if (panel.tag == SEARCH_CARD) {
            val localY = y - panel.top
            if (localY in 48f..84f) {
                if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                    searchFocused = true
                    syncTextInput()
                }
                return true
            }
            if (search.text.isNotBlank()) {
                val index = ((localY - 96f + searchScroll) / 36f).toInt()
                if (localY >= 96f) {
                    filteredModules.getOrNull(index)?.let { module ->
                        if (button == InputConstants.MOUSE_BUTTON_RIGHT) locateModule(module) else toggleModule(module)
                    }
                }
                return true
            }
            val layout = mainRows()
            if (localY !in layout.viewportTop..layout.viewportBottom) return true
        }
        actionAt(actionRegions, panel.tag, x, y)?.let {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) runAction(it.id)
            return true
        }
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            valueRegions.firstOrNull { it.panel == panel.tag && it.row.contains(x, y) }?.let {
                it.value.restore()
                return true
            }
        }
        valueRegions.firstOrNull { it.panel == panel.tag && it.row.contains(x, y) }?.let { region ->
            if (button == InputConstants.MOUSE_BUTTON_LEFT) clickSetting(region, x)
            return true
        }
        if (panel.tag != CLIENT_SETTINGS_PANEL) {
            val contentY = y - panel.top - 40f + panel.scroll
            var cursor = 0f
            modulesByCategory[panel.tag].orEmpty().forEach { module ->
                if (contentY >= cursor && contentY < cursor + 34f) {
                    if (button == InputConstants.MOUSE_BUTTON_RIGHT || x >= panel.left + panel.width - 40f ||
                        module.disableActivation) {
                        expandModule(module)
                    } else {
                        toggleModule(module)
                    }
                    return true
                }
                cursor += 34f
                if (module in expandedModules) cursor += settingsHeight(settingsOf(module))
            }
        }
        return true
    }

    private fun togglePanel(panel: OriginalPanelState) {
        panel.expanded = !panel.expanded
        panel.zIndex = ++zCounter
        ModuleClickGui.setPanelExpanded(panel.tag, panel.expanded)
        panel.moveTo(panel.left, panel.top, designWidth, designHeight, contentHeight(panel),
            snapping = false, gridSize = 10)
    }

    private fun toggleModule(module: ClientModule) {
        if (!module.disableActivation) module.enabled = !module.enabled
    }

    private fun expandModule(module: ClientModule) {
        val expanded = module !in expandedModules
        if (expanded) expandedModules += module else expandedModules -= module
        expandedModule = if (expanded) module else expandedModules.lastOrNull()
        ModuleClickGui.setModuleExpanded(module.name, expanded)
        highlightedModule = null
    }

    private fun locateModule(module: ClientModule) {
        val panel = panels[module.category.tag] ?: return
        panel.expanded = true
        ModuleClickGui.setPanelExpanded(panel.tag, true)
        setCategoryVisible(panel.tag, true)
        panel.zIndex = ++zCounter
        highlightedModule = module
        expandedModule = null
        var top = 0f
        for (candidate in modulesByCategory[panel.tag].orEmpty()) {
            if (candidate == module) break
            top += MODULE_ROW
            if (candidate in expandedModules) top += settingsHeight(settingsOf(candidate))
        }
        panel.scroll = (top - 120f).coerceIn(0f, maxPanelScroll(panel))
    }

    private fun runAction(id: String) {
        if (id.startsWith("main:")) {
            val target = id.removePrefix("main:")
            if (target.startsWith("category:")) {
                val tag = target.removePrefix("category:")
                setCategoryVisible(tag, !ModuleClickGui.isCategoryVisible(tag))
            } else {
                runAction(target)
            }
            return
        }
        when (id) {
            "hud" -> {
                val world = isWorldMode
                mc.execute { mc.gui.setScreen(NativeHudEditorScreen(world)) }
            }
            "english" -> UILanguage.set(UILanguageChoice.ENGLISH)
            "chinese" -> UILanguage.set(UILanguageChoice.CHINESE)
            "positions" -> mc.execute { mc.gui.setScreen(NativePositionEditorScreen()) }
            "music" -> mc.execute {
                if (ModuleMusic.enabled) ModuleMusic.openPlayer() else ModuleMusic.enabled = true
            }
            "world" -> {
                val world = !isWorldMode
                ModuleClickGui.nativeWorldSpace = world
                mc.execute { mc.gui.setScreen(if (world) NativeClickGuiScreen() else SimpleClickGuiScreen()) }
            }
        }
    }

    private fun clickSetting(region: ValueRegion, x: Float) {
        val value = region.value
        if (value.isImmutable) return
        when {
            value is ToggleableValueGroup -> value.enabled = !value.enabled
            value.valueType == ValueType.BOOLEAN -> {
                @Suppress("UNCHECKED_CAST")
                val boolean = value as Value<Boolean>
                boolean.set(!boolean.get())
            }
            value.valueType.isSlider -> {
                val handle = nearestHandle(value, x, region.control)
                activeSlider = SliderDrag(value, handle, region.control.left, region.control.width)
                setNumericFromFraction(value, (x - region.control.left) / region.control.width, handle)
            }
            isChoiceValue(value) || value.valueType == ValueType.MULTI_CHOOSE ||
                value.valueType == ValueType.NAMED_ITEM_LIST -> {
                val order = value.get() as? PursuitOrder
                val choices = if (order == null) {
                    choicePopupFor(value)
                } else {
                    val fraction = (x - region.control.left) / region.control.width
                    val index = (fraction * order.slots.size).toInt().coerceIn(order.slots.indices)
                    pursuitSlotPopup(value, order, index)
                }
                if (isWorldMode && region.owner != null && choices != null) {
                    val tag = choiceTagOf(region.owner, value.name)
                    worldChoicePopups[tag] = choices
                    worldChoiceCloseOnSelect[tag] = value.valueType != ValueType.MULTI_CHOOSE &&
                        value.valueType != ValueType.NAMED_ITEM_LIST
                    setCategoryVisible(tag, true)
                } else {
                    popup = choices
                    popupAnchor = region.control
                    popupScroll = 0f
                }
            }
            value.valueType == ValueType.BIND -> bindingValue = value as BindValue
            value.valueType == ValueType.FILE -> chooseFile(value as FileValue)
            value.valueType == ValueType.CONFIGURABLE -> Unit
            else -> beginTextEdit(value, region.control)
        }
    }

    private fun nearestHandle(value: Value<*>, x: Float, control: Rect): RangeHandle {
        if (!value.valueType.isRangeType) return RangeHandle.SINGLE
        val (start, end) = sliderFractions(value)
        return if (abs(x - (control.left + control.width * start)) <=
            abs(x - (control.left + control.width * end))
        ) {
            RangeHandle.START
        } else {
            RangeHandle.END
        }
    }

    private fun clickPopup(popup: ChoicePopup, x: Float, y: Float, button: Int) {
        val rect = popupRect()
        if (button == InputConstants.MOUSE_BUTTON_RIGHT || !rect.contains(x, y)) {
            this.popup = null
            return
        }
        val index = ((y - rect.top - 6f + popupScroll) / 25f).toInt()
        popup.entries.getOrNull(index)?.toggle()
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (isWorldMode) {
            activeSlider?.let { slider ->
                worldSession.pointer?.let { pointer ->
                    setNumericFromFraction(slider.value, (pointer.first - slider.left) / slider.width, slider.handle)
                }
            }
            return true
        }
        panelResize?.let { resize ->
            val panel = resize.panel
            panel.width = (click.x.toFloat() / uiScale + resize.grabX - panel.left)
                .coerceIn(200f, (designWidth - panel.left).coerceIn(200f, 520f))
            panel.customHeight = (click.y.toFloat() / uiScale + resize.grabY - panel.top)
                .coerceIn(120f, (designHeight - panel.top).coerceIn(120f, 900f))
            return true
        }
        activeSlider?.let { slider ->
            val x = (click.x / uiScale).toFloat()
            setNumericFromFraction(slider.value, (x - slider.left) / slider.width, slider.handle)
        }
        panelDrag?.let { drag ->
            drag.panel.moveTo((click.x / uiScale).toFloat() - drag.grabX,
                (click.y / uiScale).toFloat() - drag.grabY, designWidth, designHeight,
                contentHeight(drag.panel), snapping = shouldSnapToGrid(), gridSize = ModuleClickGui.nativeGridSize)
        }
        return true
    }

    private fun shouldSnapToGrid(): Boolean = ModuleClickGui.Snapping.enabled &&
        !InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) && !InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        activeSlider = null
        if (isWorldMode) {
            if (worldSession.endDrag() && searchFocused) {
                searchFocused = false
                syncTextInput()
            }
            return true
        }
        if (panelResize != null) {
            finishResize()
            return true
        }
        panelDrag?.let { drag ->
            val index = if (drag.panel.tag == SEARCH_CARD) 0 else panels.values.indexOf(drag.panel) + 1
            val baseLeft = 20f + index * (OriginalClickGuiMetrics.PANEL_WIDTH + 12f)
            ModuleClickGui.setCardOffset(drag.panel.tag, drag.panel.left - baseLeft, drag.panel.top - 20f)
        }
        panelDrag = null
        return super.mouseReleased(click)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double,
        verticalAmount: Double): Boolean {
        val x = (mouseX / uiScale).toFloat()
        val y = (mouseY / uiScale).toFloat()
        popup?.let {
            val rect = popupRect()
            popupScroll = (popupScroll - verticalAmount.toFloat() * 25f).coerceIn(0f,
                (it.entries.size * 25f - (rect.bottom - rect.top - 12f)).coerceAtLeast(0f))
            return true
        }
        panelAt(x, y)?.let { panel ->
            if (panel.tag == SEARCH_CARD) {
                if (search.text.isNotBlank()) {
                    searchScroll = (searchScroll - verticalAmount.toFloat() * 30f).coerceIn(0f, maxSearchScroll())
                } else {
                    mainScroll = (mainScroll - verticalAmount.toFloat() * 25f).coerceIn(0f, mainRows().scrollMax)
                }
            } else {
                panel.scroll = (panel.scroll - verticalAmount.toFloat() * 30f).coerceIn(0f, maxPanelScroll(panel))
            }
        }
        return true
    }

    private fun beginTextEdit(value: Value<*>, rect: Rect) {
        if (!supportsTextEditing(value)) return
        editingValue = value
        valueEditor = TextEditorState(formatValue(value))
        searchFocused = false
        preedit = ""
        syncTextInput(rect)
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
        preedit = ""
    }

    private fun supportsTextEditing(value: Value<*>) = value.valueType.deserializer != null ||
        value.valueType in setOf(ValueType.VECTOR3_I, ValueType.VECTOR3_D, ValueType.VECTOR2_F,
            ValueType.REGISTRY_LIST, ValueType.REGISTRY_MUTABLE_LIST)

    private fun chooseFile(value: FileValue) {
        value.dialogMode.selectFiles(value.supportedExtensions).thenAccept { paths ->
            val path = paths.firstOrNull() ?: return@thenAccept
            mc.execute { value.set(File(path)) }
        }.exceptionally { throwable ->
            mc.execute { showStatus(ui(Strings.FILE_FAILED, throwable.message ?: "")) }
            null
        }
    }

    private fun showStatus(message: String) {
        status = message
        statusUntil = Util.getMillis() + 3000L
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        bindingValue?.let { binding ->
            when (input.key) {
                InputConstants.KEY_ESCAPE -> Unit
                InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE -> binding.set(InputBind.UNBOUND)
                else -> binding.set(binding.get().copy(boundKey = InputConstants.Type.KEYBOARD.getOrCreate(input.key),
                    modifiers = InputBind.Modifier.fromRawValue(input.modifiers())))
            }
            bindingValue = null
            return true
        }
        if (popup != null && input.key == InputConstants.KEY_ESCAPE) {
            popup = null
            return true
        }
        valueEditor?.let { editor ->
            when (input.key) {
                InputConstants.KEY_ESCAPE -> finishEditing(false)
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> finishEditing(true)
                InputConstants.KEY_BACKSPACE -> editor.backspace()
                InputConstants.KEY_DELETE -> editor.delete()
                InputConstants.KEY_LEFT -> editor.moveLeft()
                InputConstants.KEY_RIGHT -> editor.moveRight()
                InputConstants.KEY_HOME -> editor.moveHome()
                InputConstants.KEY_END -> editor.moveEnd()
                else -> return editorShortcut(editor, input)
            }
            syncTextInput()
            return true
        }
        if (searchFocused && filteredModules.isNotEmpty()) {
            when (input.key) {
                InputConstants.KEY_DOWN -> {
                    selectedResult = originalSearchSelection(selectedResult, filteredModules.size, 1)
                    keepSearchSelectionVisible()
                    return true
                }
                InputConstants.KEY_UP -> {
                    selectedResult = originalSearchSelection(selectedResult, filteredModules.size, -1)
                    keepSearchSelectionVisible()
                    return true
                }
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                    toggleModule(filteredModules[selectedResult])
                    return true
                }
                InputConstants.KEY_TAB -> {
                    locateModule(filteredModules[selectedResult])
                    return true
                }
            }
        }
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
                else -> return editorShortcut(search, input)
            }
            filterSearch()
            syncTextInput()
            return true
        }
        if (input.key == InputConstants.KEY_ESCAPE) {
            if (!isWorldMode) onClose()
            return true
        }
        return super.keyPressed(input)
    }

    private fun keepSearchSelectionVisible() {
        val top = selectedResult * 36f
        searchScroll = searchScroll.coerceIn(top - 204f, top)
    }

    private fun editorShortcut(editor: TextEditorState, input: KeyEvent): Boolean {
        if (!input.hasControlDown()) return false
        when (input.key) {
            InputConstants.KEY_A -> editor.moveEnd()
            InputConstants.KEY_V -> editor.insert(mc.keyboardHandler.clipboard.orEmpty())
            InputConstants.KEY_C -> mc.keyboardHandler.clipboard = editor.text
            else -> return false
        }
        filterSearch()
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (!event.isAllowedChatCharacter) return false
        if (!isWorldMode && valueEditor == null && !searchFocused) {
            searchFocused = true
            syncTextInput()
        }
        val editor = valueEditor ?: search.takeIf { searchFocused } ?: return false
        editor.insert(event.codepointAsString())
        if (editor === search) {
            selectedResult = 0
            filterSearch()
        }
        return true
    }

    override fun preeditUpdated(event: PreeditEvent?): Boolean {
        if (!isTextInputActive) return false
        preedit = event?.fullText.orEmpty()
        return true
    }

    private fun syncTextInput(rect: Rect? = null) {
        if (!isTextInputActive) {
            stopTextInput()
            return
        }
        val manager = mc.textInputManager()
        if (!textInputStarted) {
            manager.startTextInput(this)
            textInputStarted = true
        }
        val area = rect ?: Rect(mainPanel.left + 10f, mainPanel.top + 48f,
            mainPanel.left + mainPanel.width - 10f, mainPanel.top + 84f)
        manager.setTextInputArea((area.left * uiScale).roundToInt(), (area.top * uiScale).roundToInt(),
            (area.right * uiScale).roundToInt(), (area.bottom * uiScale).roundToInt())
    }

    private fun stopTextInput() {
        if (textInputStarted) {
            mc.textInputManager().stopTextInput(this)
            textInputStarted = false
        }
        preedit = ""
    }

    internal fun searchTextForTest() = search.text
    internal fun mainScrollForTest() = if (search.text.isBlank()) mainScroll else searchScroll
    internal fun worldCardsForTest(): List<String> = worldSession.visibleCards()
    internal fun togglePanelForTest(tag: String) {
        panels[tag]?.let(::togglePanel)
    }
    internal fun clientActionRectForTest(id: String): FloatArray? {
        val region = (if (isWorldMode) worldActionRegions else actionRegions).firstOrNull { it.id == id } ?: return null
        return floatArrayOf(region.rect.left, region.rect.top, region.rect.right, region.rect.bottom, uiScale)
    }
    internal fun settingRectForTest(moduleName: String, valueName: String): FloatArray? {
        val region = valueRegions.firstOrNull {
            it.owner?.name == moduleName && it.value.name == valueName
        } ?: return null
        return floatArrayOf(region.control.left, region.control.top, region.control.right, region.control.bottom, uiScale)
    }
    internal fun worldValueRectForTest(tag: String, valueName: String): FloatArray? {
        val region = worldValueRegions.firstOrNull { it.panel == tag && it.value.name == valueName } ?: return null
        return floatArrayOf(region.row.left, region.row.top, region.row.right, region.row.bottom)
    }
    internal fun resetForTest() {
        worldSession.aimOverride = null
        activeSlider = null
        bindingValue = null
        popup = null
    }
    internal fun visibleModulesForTest() = filteredModules.map { it.name }
    internal fun selectedModuleForTest() = expandedModule?.name
    internal fun expandedModulesForTest(): Set<String> = expandedModules.mapTo(linkedSetOf()) { it.name }
    internal fun settingNamesForTest(moduleName: String): List<String> =
        ModuleManager[moduleName]?.let(::settingsOf)?.map { it.name }.orEmpty()
    internal fun textInputRunningForTest() = textInputStarted
    internal fun uiScaleForTest() = uiScale
    internal fun panelStatesForTest() = panels.values.map { it.tag to it.expanded }
    internal fun panelDrawOrderForTest() = orderedPanels().map { it.tag }
    internal fun panelPositionForTest(tag: String) =
        if (tag == SEARCH_CARD) mainPanel.left to mainPanel.top else panels[tag]?.let { it.left to it.top }
    internal fun openSettingsForTest(name: String) {
        ModuleManager[name]?.let { module ->
            locateModule(module)
            expandedModules += module
            expandedModule = module
            ModuleClickGui.setModuleExpanded(module.name, true)
        }
    }

    private companion object {
        const val MODULE_ROW = 34f
    }
}
