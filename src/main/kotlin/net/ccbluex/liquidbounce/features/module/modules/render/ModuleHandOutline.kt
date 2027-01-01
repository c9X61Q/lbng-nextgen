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

package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.engine.ItemChamsEffectRenderer
import net.ccbluex.liquidbounce.render.engine.type.Color4b

object ModuleHandOutline : ClientModule("HandOutline", ModuleCategories.RENDER) {
    internal val primaryColor by color("Color", Color4b(208, 156, 255))
    internal val secondaryColor by color("SecondColor", Color4b(130, 236, 255))
    internal val width by float("Width", 2f, 1f..8f, "px")
    internal val outlineOnly by boolean("OutlineOnly", false)
    internal val glow by float("Glow", 0.65f, 0f..1f)
    internal val glowRadius by float("GlowRadius", 10f, 1f..20f, "px")
    internal val fill by float("Fill", 0.12f, 0f..1f)
    internal val speed by float("Speed", 1f, 0f..5f)

    override fun onDisabled() {
        ItemChamsEffectRenderer.releaseOutline()
    }
}
