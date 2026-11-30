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
package net.ccbluex.liquidbounce.features.module.modules.player

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.HudMinimap
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMinimap
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.block.canStandOn
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.trajectory.PearlShotSolver
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items

/**
 * Pearl teleport, aimed on the minimap.
 *
 * Enable this and [ModuleMinimap], then hold M to enlarge the map and free the cursor. The block under the cursor is
 * outlined: blue when a pearl can land on its top face, red when it cannot. Left-click a blue spot to throw.
 *
 * The target is a world column, not the screen pixel itself: the minimap maps the cursor back to a block, and the pearl
 * solver flies the shot against the real terrain. The camera never changes, and the world is not raycast through the
 * cursor any more. An unreachable spot does not throw.
 */
object ModulePearlTeleport : ClientModule(
    "PearlTeleport",
    ModuleCategories.PLAYER,
    aliases = listOf("PearlAim", "PearlGoto"),
) {

    /** Ticks the pearl's slot stays chosen after the throw. */
    private val slotLock by int("SlotLock", 5, 1..20, "ticks")

    private val reachableColor = color("Reachable", Color4b(64, 160, 255, 220))
    private val blockedColor = color("Blocked", Color4b(232, 72, 72, 220))

    /** The column under the cursor, the currently solved preview, and the clicked target awaiting release. */
    private var selection: BlockPos? = null
    private var preview: PearlShotSolver.Shot? = null
    private var pending: BlockPos? = null

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!inGame) return@handler

        // The window itself frees and recaptures the cursor, so this only has to follow it.
        if (ModuleMinimap.isExpanded) {
            selectUnderCursor()
        } else {
            selection = null
            preview = null
        }

        val target = pending ?: return@handler
        if (!target.canStandOn()) {
            pending = null
            return@handler
        }

        // Re-solve from the current position: walking after the click must not fire along an angle solved from the old
        // position. The server also throws along its own rotation, so the silent turn has to arrive first.
        val shot = PearlShotSolver.solve(player, PearlShotSolver.Landing(target)) ?: run {
            pending = null
            return@handler
        }
        RotationManager.setRotationTarget(
            RotationTarget(shot.rotation, processors = emptyList(), movementCorrection = MovementCorrection.SILENT),
            Priority.IMPORTANT_FOR_PLAYER_LIFE,
            this,
        )
        if (RotationManager.serverRotation.directionAngleTo(shot.rotation) > AIM_TOLERANCE) return@handler

        val slot = Slots.OffhandWithHotbar.findClosestSlot(Items.ENDER_PEARL) ?: run {
            pending = null
            return@handler
        }
        useHotbarSlotOrOffhand(slot, slotLock, shot.rotation.yaw, shot.rotation.pitch)
        pending = null
    }

    @Suppress("unused")
    private val clickHandler = handler<MouseButtonEvent> { event ->
        if (!event.isPressed || !event.isLeftClick || !ModuleMinimap.isExpanded) return@handler
        val shot = preview ?: return@handler
        pending = selection
        // The click only chooses the target; the tick handler waits for the silent turn before throwing.
    }

    /** Computes the current hover target and its preview; no throw happens here. */
    private fun selectUnderCursor() {
        selection = ModuleMinimap.blockAtCursor()
        preview = selection?.takeIf { it.canStandOn() }?.let {
            PearlShotSolver.solve(player, PearlShotSolver.Landing(it))
        }
        HudMinimap.selection = selection
        HudMinimap.selectionColour = if (preview == null) blockedColor.get() else reachableColor.get()
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        reset()
    }

    override fun onDisabled() {
        reset()
    }

    private fun reset() {
        selection = null
        preview = null
        pending = null
        HudMinimap.selection = null
    }

    /** Test hook: whether a pearl can reach the top of the block at ([x], [y], [z]). */
    internal fun reachesForTest(x: Int, y: Int, z: Int): Boolean = rotationForTest(x, y, z) != null

    /** Test hook: the rotation of a reaching shot, or `null`. */
    internal fun rotationForTest(x: Int, y: Int, z: Int): Rotation? =
        PearlShotSolver.solve(player, PearlShotSolver.Landing(BlockPos(x, y, z)))?.rotation

    /** Test hook: the clicked target awaiting release. */
    internal fun pendingForTest(): BlockPos? = pending

    /** Test hook: runs the same left-click path as the event handler. */
    internal fun clickForTest() {
        pending = preview?.let { selection }
    }

    private const val AIM_TOLERANCE = 1.0f
}
