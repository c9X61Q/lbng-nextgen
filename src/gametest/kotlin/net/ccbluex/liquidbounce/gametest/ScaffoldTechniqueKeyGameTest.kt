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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.ClientGameTest
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold

/**
 * Pins the exact key path and value name of Scaffold's technique, because both the `.value set` command and the
 * ClickGUI's choice cycling rely on them.
 */
class ScaffoldTechniqueKeyGameTest : ClientGameTest({ context ->
    val keys = context.fromClient {
        listOf(
            "liquidbounce.module.scaffold.technique",
            "module.scaffold.technique",
        ).associateWith { ConfigSystem.findValueByKey(it)?.name }
    }

    check(keys["liquidbounce.module.scaffold.technique"] == "Technique") {
        "The technique key path is wrong: $keys"
    }

    // The technique is a shared setting, and the bridging tests that run after this one use whatever it is left at.
    // Keeping the original means this test proves the value accepts a name without handing the next test a bridge
    // that walks the wrong way.
    val original = context.fromClient { ModuleScaffold.technique.activeMode.name }
    try {
        // The value must accept the technique name exactly as the GUI shows it.
        val tag = context.fromClient {
            val value = ModuleScaffold.settings["Technique"] ?: error("Technique is not a setting of Scaffold")
            value.setByString("LegitLike")
            // A mode group keeps its options in `modes`, not in `inner`: the selected one is `activeMode`, and `get()`
            // returns the (empty) child list. Reading `get()` here is what made it look like the setting had not
            // taken.
            ModuleScaffold.technique.activeMode.name
        }
        check(tag.contains("LegitLike")) { "Setting the technique by name did not take: $tag" }
    } finally {
        context.fromClient { ModuleScaffold.technique.setByString(original) }
    }
})
