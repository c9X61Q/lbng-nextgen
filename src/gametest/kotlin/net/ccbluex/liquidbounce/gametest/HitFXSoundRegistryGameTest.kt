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
import net.ccbluex.liquidbounce.LiquidBounce.CLIENT_NAME
import net.ccbluex.liquidbounce.features.module.modules.render.hitfx.HitFXRegistry
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext

/**
 * The HitFX sounds are registered into the client's sound registry, where a server can name them with `/playsound`
 * to tell a modified client from a vanilla one. They must be resolvable after the client loaded and removable by
 * [HitFXRegistry.unregisterSounds].
 */
class HitFXSoundRegistryGameTest : ClientGameTest({ context ->
    // The ids this registry injected, not everything in the client's namespace: the mod also ships ordinary resource
    // pack sounds (the desk pet's animation sound), which no unregister call is supposed to remove.
    val hitfxIds = context.fromClient { HitFXRegistry.entries.flatMap { it.sounds }.map { it.location }.toSet() }
    check(hitfxIds.isNotEmpty()) { "HitFX names no sounds at all" }

    val registered = context.clientSounds().filter { it in hitfxIds }
    check(registered.isNotEmpty()) { "HitFX sounds are missing from the client sound registry: $hitfxIds" }

    context.onClient { HitFXRegistry.unregisterSounds() }

    val remaining = context.clientSounds().filter { it in hitfxIds }
    check(remaining.isEmpty()) { "HitFX sounds survived unregisterSounds: $remaining" }
})

private fun ClientGameTestContext.clientSounds() = fromClient { mc ->
    mc.soundManager.registry.keys.filter { it.namespace == CLIENT_NAME.lowercase() }
}
