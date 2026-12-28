/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.utils.combat

import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.minecraft.world.entity.Entity

internal class CustomTargets(parent: EventListener) : ToggleableValueGroup(parent, "CustomTargets", false) {
    private val targets by multiEnumChoice(
        "Entities",
        enumSetOf(Targets.PLAYERS, Targets.HOSTILE, Targets.ANGERABLE, Targets.WATER_CREATURE, Targets.INVISIBLE),
    )

    fun shouldShow(entity: Entity) = entity.shouldBeShown(if (enabled) targets else GlobalSettingsTarget.visual)
}
