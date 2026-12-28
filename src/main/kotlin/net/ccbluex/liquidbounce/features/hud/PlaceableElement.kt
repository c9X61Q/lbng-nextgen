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

import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleKeystrokes
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMinimap

/**
 * Everything that draws itself somewhere on the screen and can be moved.
 *
 * The position editor needs three answers from each of them and nothing else: is it on, where is it, and put it there.
 * Keeping those three together is what makes the editor list extend itself when another on-screen module is written,
 * instead of the editor having to learn about every module by name.
 *
 * The rectangle is returned in GUI units, the same space the modules draw in, so the editor's thumbnail is a scale
 * model of the screen rather than a second layout that can disagree with it.
 */
internal enum class PlaceableElement(
    private val module: () -> ClientModule?,
    private val rectOf: (Float, Float) -> FloatArray?,
    private val moveTo: (Float, Float, Float, Float) -> Unit,
    private val resetOf: () -> Unit,
) {

    /** The map's small form. The expanded window is centred on purpose and is not a placed element. */
    Minimap(
        module = { if (ModuleMinimap.running) ModuleMinimap else null },
        rectOf = { guiWidth, guiHeight -> ModuleMinimap.smallMapRect(guiWidth, guiHeight) },
        moveTo = { left, top, guiWidth, guiHeight -> ModuleMinimap.moveMap(left, top, guiWidth, guiHeight) },
        resetOf = { ModuleMinimap.resetMapPosition() },
    ),

    BongoCat(
        module = { if (ModuleDeskPet.running) ModuleDeskPet else null },
        rectOf = { guiWidth, guiHeight ->
            val rect = ModuleDeskPet.screenRect(guiWidth, guiHeight)
            floatArrayOf(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3])
        },
        moveTo = { left, top, guiWidth, guiHeight -> ModuleDeskPet.movePet(left, top, guiWidth, guiHeight) },
        resetOf = { ModuleDeskPet.resetPosition() },
    ),

    Keystrokes(
        module = { if (ModuleKeystrokes.running) ModuleKeystrokes else null },
        rectOf = { guiWidth, guiHeight -> ModuleKeystrokes.keyClusterRect(guiWidth, guiHeight) },
        moveTo = { left, top, guiWidth, guiHeight ->
            ModuleKeystrokes.moveKeyCluster(left, top, guiWidth, guiHeight)
        },
        resetOf = { ModuleKeystrokes.resetKeyCluster() },
    ),
    ;

    /** The module behind this element, or `null` when it is off and therefore not drawn. */
    val enabledModule: ClientModule? get() = module()

    /** The element's box on a screen of [guiWidth]x[guiHeight], or `null` when it is off. */
    fun rect(guiWidth: Float, guiHeight: Float): FloatArray? =
        if (module() == null) null else rectOf(guiWidth, guiHeight)

    /** Puts the element's top-left corner at ([left], [top]). */
    fun move(left: Float, top: Float, guiWidth: Float, guiHeight: Float) {
        moveTo(left.coerceIn(0f, guiWidth), top.coerceIn(0f, guiHeight), guiWidth, guiHeight)
    }

    /** Sends the element back to the corner it started in. */
    fun reset() = resetOf()

    companion object {

        /** Every element that is currently on screen, in a stable order so the editor does not reshuffle per frame. */
        fun visible(): List<PlaceableElement> = entries.filter { it.enabledModule != null }
    }
}
