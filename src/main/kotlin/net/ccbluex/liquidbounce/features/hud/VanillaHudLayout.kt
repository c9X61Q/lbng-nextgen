/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.hud

import net.minecraft.world.entity.HumanoidArm
import net.ccbluex.liquidbounce.features.misc.SelfDestruct.isDestructed
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor

object VanillaHudLayout {
    enum class Element(val label: String, val chinese: String) {
        CROSSHAIR("Crosshair", "准星"),
        HOTBAR("Hotbar", "快捷栏"),
        STATUS("Health, armor, food", "血量、护甲、饥饿"),
        EXPERIENCE("XP / locator", "经验条 / 定位栏"),
        SCOREBOARD("Scoreboard", "计分板"),
        EFFECTS("Status effects", "状态效果"),
        BOSS_BAR("Boss bars", "Boss 血条"),
        ACTION_BAR("Action bar", "动作栏消息"),
        TITLES("Titles", "屏幕标题"),
        ITEM_NAME("Held item name", "手持物品名称"),
        ;

        internal val layout = HudElementLayout(name)

        internal fun original(w: Float, h: Float): HudBounds {
            val center = (w / 2f).toInt()
            return when (this) {
                CROSSHAIR -> HudBounds(center - 7f, (h / 2f).toInt() - 7f, 15f, 15f)
                HOTBAR -> {
                    val player = mc.player
                    val offhand = player?.offhandItem?.isEmpty == false
                    val leftExtra = if (offhand && player?.mainArm == HumanoidArm.RIGHT) 29f else 0f
                    HudBounds(center - 91f - leftExtra, h - 23f, if (offhand) 211f else 182f, 23f)
                }
                STATUS -> HudBounds(center - 91f, h - 59f, 182f, 29f)
                EXPERIENCE -> HudBounds(center - 91f, h - 36f, 182f, 12f)
                SCOREBOARD -> HudBounds(w - 125f, h / 2f - 43f, 124f, 65f)
                EFFECTS -> {
                    val counts = mc.player?.activeEffects.orEmpty().filter { it.showIcon() }
                        .partition { it.effect.value().isBeneficial }
                    val columns = maxOf(counts.first.size, counts.second.size, 1)
                    HudBounds(w - columns * 25f, 1f, columns * 25f, if (counts.second.isEmpty()) 24f else 50f)
                }
                BOSS_BAR -> HudBounds(center - 91f, 3f, 182f, 16f)
                ACTION_BAR -> HudBounds(center - 72f, h - 72f, 144f, 16f)
                TITLES -> HudBounds(center - 100f, h / 2f - 39f, 200f, 68f)
                ITEM_NAME -> HudBounds(center - 54f, h - 64f, 108f, 18f)
            }
        }

        internal fun bounds(width: Float, height: Float, original: HudBounds = original(width, height)): HudBounds {
            val zoom = layout.scale
            val scaledWidth = original.width * zoom
            val scaledHeight = original.height * zoom
            val scaled = if (zoom == 1f) original else HudBounds(
                (original.left + (original.width - scaledWidth) / 2f).coerceIn(0f, (width - scaledWidth).coerceAtLeast(0f)),
                (original.top + (original.height - scaledHeight) / 2f).coerceIn(0f, (height - scaledHeight).coerceAtLeast(0f)),
                scaledWidth, scaledHeight,
            )
            return layout.position(scaled, width, height)
        }
    }

    @JvmStatic
    fun render(element: Element, graphics: GuiGraphicsExtractor, draw: Runnable) {
        val layout = element.layout
        if (isDestructed || layout.isDefault && layout.visible) {
            draw.run()
            return
        }
        if (!layout.visible) return
        val width = graphics.guiWidth().toFloat()
        val height = graphics.guiHeight().toFloat()
        val original = element.original(width, height)
        val bounds = element.bounds(width, height, original)
        graphics.pose().withPush {
            translate(bounds.left, bounds.top)
            scale(layout.scale)
            translate(-original.left, -original.top)
            draw.run()
        }
    }
}
