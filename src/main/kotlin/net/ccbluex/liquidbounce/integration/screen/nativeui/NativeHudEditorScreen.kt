/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.integration.screen.nativeui

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.hud.ClientHudElement
import net.ccbluex.liquidbounce.features.hud.HudBounds
import net.ccbluex.liquidbounce.features.hud.HudElementLayout
import net.ccbluex.liquidbounce.features.hud.VanillaHudLayout
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

internal fun hudEditorLabel() = hudLabel("HUD Editor", "HUD 编辑器")

private fun hudLabel(english: String, chinese: String) =
    if (UILanguage.current == UILanguageChoice.CHINESE) chinese else english

internal class NativeHudEditorScreen(private val returnToWorld: Boolean) :
    Screen(Component.literal(hudEditorLabel())) {

    private val renderer = NativeGuiRenderer()
    private val client = ClientHudElement.entries.map { element ->
        Entry(hudLabel(element.label, element.chinese), element.layout, element::bounds,
            { ModuleHud.isDisplayed(element) }, { ModuleHud.setDisplayed(element, it) })
    }
    private val vanilla = VanillaHudLayout.Element.entries.map { element ->
        Entry(hudLabel(element.label, element.chinese), element.layout, { w, h -> element.bounds(w, h) },
            { element.layout.visible }, { element.layout.visible = it })
    }
    private var vanillaTab = false
    private val entries get() = if (vanillaTab) vanilla else client
    private var selected = client.first()
    private var drag: Drag? = null
    private var changed = false
    private var previewOnly = false

    private val zoom get() = minOf(width / DESIGN_WIDTH, height / DESIGN_HEIGHT) * 0.96f
    private val originX get() = (width - DESIGN_WIDTH * zoom) / 2f
    private val originY get() = (height - DESIGN_HEIGHT * zoom) / 2f
    private val preview get(): HudBounds {
        val scale = previewScale
        val w = width * scale
        val h = height * scale
        return HudBounds(20f + (530f - w) / 2f, 76f + (320f - h) / 2f, w, h)
    }
    private val previewScale get() = minOf(530f / width.coerceAtLeast(1), 320f / height.coerceAtLeast(1))

    override fun isPauseScreen() = false

    override fun isInGameUi() = true

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    override fun onClose() {
        if (previewOnly) {
            previewOnly = false
            return
        }
        mc.gui.setScreen(if (returnToWorld) NativeClickGuiScreen() else SimpleClickGuiScreen())
    }

    override fun removed() {
        if (changed) ConfigSystem.store(ModuleManager.modulesConfig)
        super.removed()
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val canvas = GuiCardCanvas(graphics, renderer)
        graphics.pose().withPush {
            translate(originX, originY)
            scale(zoom)
            if (previewOnly) {
                button(canvas, BACK, hudLabel("Edit", "编辑"))
                return@withPush
            }
            box(canvas, HudBounds(0f, 0f, DESIGN_WIDTH, DESIGN_HEIGHT), PANEL, EDGE)
            canvas.text(hudEditorLabel(), 20f, 17f, TEXT, 1.5f)
            button(canvas, CLIENT_TAB, "LiquidBounce", !vanillaTab)
            button(canvas, VANILLA_TAB, hudLabel("Vanilla", "原版"), vanillaTab)
            button(canvas, BACK, hudLabel("Done", "完成"))
            button(canvas, LIVE_PREVIEW, hudLabel("Preview in game", "游戏内预览"))
            drawPreview(canvas)
            drawControls(canvas)
        }
    }

    private fun drawPreview(canvas: CardCanvas) {
        val preview = preview
        box(canvas, preview, SCREEN, EDGE)
        canvas.clip(preview.left, preview.top, preview.right, preview.bottom) {
            entries.sortedBy { it == selected }.forEach { entry ->
                val b = previewBounds(entry)
                val active = entry == selected
                val color = if (active) ACCENT else if (entry.visible()) EDGE_ACTIVE else EDGE
                box(canvas, b, color.fade(if (active) 0.36f else 0.18f), color)
                if (b.width > 36f && b.height > 13f) {
                    canvas.text(entry.label, b.left + 4f, b.top + 3f, TEXT, 0.8f, b.width - 8f)
                }
            }
        }
        canvas.text(hudLabel("Drag a widget to move it. Select it in the list if widgets overlap.",
            "拖动预览框调整位置。元素重叠时，可先在右侧列表选择。"), 20f, 412f, MUTED, 0.9f, 528f)
    }

    private fun drawControls(canvas: CardCanvas) {
        entries.forEachIndexed { index, entry ->
            val row = rowBounds(index)
            box(canvas, row, if (entry == selected) ACCENT.fade(0.20f) else CONTROL,
                if (entry == selected) ACCENT else EDGE)
            canvas.text(entry.label, row.left + 7f, row.top + 5f, if (entry.visible()) TEXT else MUTED,
                0.92f, row.width - 31f)
            val marker = if (entry.visible()) ACCENT else MUTED
            canvas.roundedRect(row.right - 14f, row.top + 7f, row.right - 8f, row.top + 13f, 3f, marker)
        }
        button(canvas, TOGGLE, if (selected.visible()) hudLabel("Hide", "隐藏") else hudLabel("Show", "显示"))
        button(canvas, RESET, hudLabel("Reset position & scale", "重置位置和缩放"))
        button(canvas, SHRINK, "−")
        val percentage = (selected.layout.scale * 100f).roundToInt()
        canvas.text(hudLabel("Scale $percentage%", "缩放 $percentage%"), 600f, 398f, TEXT, 0.98f, 115f)
        button(canvas, GROW, "+")
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return true
        val x = (click.x.toFloat() - originX) / zoom
        val y = (click.y.toFloat() - originY) / zoom
        if (previewOnly) {
            if (BACK.contains(x, y)) previewOnly = false
            return true
        }
        when {
            BACK.contains(x, y) -> onClose()
            LIVE_PREVIEW.contains(x, y) -> previewOnly = true
            CLIENT_TAB.contains(x, y) -> switchTab(false)
            VANILLA_TAB.contains(x, y) -> switchTab(true)
            RESET.contains(x, y) -> edit { selected.layout.resetGeometry() }
            TOGGLE.contains(x, y) -> edit { selected.setVisible(!selected.visible()) }
            SHRINK.contains(x, y) -> edit { selected.layout.scale -= 0.1f }
            GROW.contains(x, y) -> edit { selected.layout.scale += 0.1f }
            else -> {
                val row = entries.indices.firstOrNull { rowBounds(it).contains(x, y) }
                if (row != null) {
                    selected = entries[row]
                } else if (preview.contains(x, y)) {
                    val hit = selected.takeIf { previewBounds(it).contains(x, y) }
                        ?: entries.filter { previewBounds(it).contains(x, y) }
                            .minByOrNull { previewBounds(it).let { b -> b.width * b.height } }
                    if (hit != null) {
                        selected = hit
                        drag = Drag(click.x, click.y, hit.bounds(width.toFloat(), height.toFloat()))
                    }
                }
            }
        }
        return true
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        val start = drag ?: return true
        val scale = zoom * previewScale
        edit {
            selected.layout.move(start.bounds, start.bounds.left + ((click.x - start.x) / scale).toFloat(),
                start.bounds.top + ((click.y - start.y) / scale).toFloat(), width.toFloat(), height.toFloat())
        }
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        drag = null
        return true
    }

    private fun edit(action: () -> Unit) {
        action()
        changed = true
    }

    private fun switchTab(vanilla: Boolean) {
        if (vanillaTab == vanilla) return
        vanillaTab = vanilla
        selected = entries.first()
        drag = null
    }

    private fun previewBounds(entry: Entry): HudBounds {
        val b = entry.bounds(width.toFloat(), height.toFloat())
        val p = preview
        val scale = previewScale
        return HudBounds(p.left + b.left * scale, p.top + b.top * scale,
            (b.width * scale).coerceAtLeast(8f), (b.height * scale).coerceAtLeast(8f))
    }

    private fun rowBounds(index: Int) = HudBounds(569f, 77f + index * 25f, 205f, 22f)

    private fun box(canvas: CardCanvas, b: HudBounds, fill: Color4b, outline: Color4b) {
        canvas.roundedRect(b.left, b.top, b.right, b.bottom, 4f, fill, outline = outline, outlineWidth = 1f)
    }

    private fun button(canvas: CardCanvas, b: HudBounds, label: String, active: Boolean = false) {
        box(canvas, b, if (active) ACCENT.fade(0.2f) else CONTROL, if (active) ACCENT else EDGE)
        canvas.text(label, b.left + 7f, b.top + 7f, if (active) ACCENT else TEXT, 0.95f, b.width - 11f)
    }

    private fun HudBounds.contains(x: Float, y: Float) = x in left..right && y in top..bottom

    private data class Entry(
        val label: String,
        val layout: HudElementLayout,
        val bounds: (Float, Float) -> HudBounds,
        val visible: () -> Boolean,
        val setVisible: (Boolean) -> Unit,
    )

    private data class Drag(val x: Double, val y: Double, val bounds: HudBounds)

    private companion object {
        const val DESIGN_WIDTH = 794f
        const val DESIGN_HEIGHT = 441f
        val PANEL = Color4b(0xFF25211E.toInt())
        val SCREEN = Color4b(0xFF181715.toInt())
        val CONTROL = Color4b(0xFF302925.toInt())
        val EDGE = Color4b(0xFF4D433A.toInt())
        val EDGE_ACTIVE = Color4b(0xFF8B735C.toInt())
        val ACCENT = Color4b(0xFFEFC282.toInt())
        val TEXT = Color4b(0xFFF5E9DA.toInt())
        val MUTED = Color4b(0xFFBCA995.toInt())
        val CLIENT_TAB = HudBounds(20f, 43f, 108f, 25f)
        val VANILLA_TAB = HudBounds(134f, 43f, 76f, 25f)
        val BACK = HudBounds(713f, 18f, 61f, 25f)
        val LIVE_PREVIEW = HudBounds(575f, 18f, 131f, 25f)
        val TOGGLE = HudBounds(569f, 335f, 62f, 25f)
        val RESET = HudBounds(638f, 335f, 136f, 25f)
        val SHRINK = HudBounds(569f, 391f, 25f, 25f)
        val GROW = HudBounds(749f, 391f, 25f, 25f)
    }
}
