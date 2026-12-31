/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.utils.combat

import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTarget
import net.minecraft.world.entity.Entity

internal class CustomTargets(parent: EventListener, combat: Boolean = false) : ToggleableValueGroup(parent, "CustomTargets", false) {
    private val targets by multiEnumChoice(
        "Entities",
        if (combat) GlobalSettingsTarget.combat.clone()
        else enumSetOf(Targets.PLAYERS, Targets.HOSTILE, Targets.ANGERABLE, Targets.WATER_CREATURE, Targets.INVISIBLE),
    )

    fun shouldAttack(entity: Entity) = entity.shouldBeAttacked(if (enabled) targets else GlobalSettingsTarget.combat)

    fun shouldShow(entity: Entity) = entity.shouldBeShown(if (enabled) targets else GlobalSettingsTarget.visual)
}
