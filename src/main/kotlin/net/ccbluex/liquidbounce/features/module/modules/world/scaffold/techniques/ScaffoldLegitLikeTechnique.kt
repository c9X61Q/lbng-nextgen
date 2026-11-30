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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.techniques

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerSafeWalkEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.processors.RotationProcessor
import net.ccbluex.liquidbounce.utils.block.outlineShape
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget
import net.ccbluex.liquidbounce.utils.entity.getMovementDirectionOfInput
import net.ccbluex.liquidbounce.utils.entity.isCloseToEdge
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.math.geometry.Line
import net.ccbluex.liquidbounce.utils.math.toBlockPos
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.SupportType
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Legit-Like technique
 *
 * Never places blocks automatically - the player places blocks manually with the use key.
 *
 * Behaviour:
 * - Bridging towards the edge (keys moving the player against the view, e.g. holding S): edge keeping is active and
 *   the player is forced to sneak as soon as they come within the configured distance of the edge, so they can never
 *   step over it.
 * - Third person: edge keeping is always active and the head silently rotates towards the placement edge. There the
 *   camera direction is the movement direction and the body is locked opposite it, so "camera and keys agreeing"
 *   staying guarded is the whole point. The player's own view direction - and therefore their movement - is not
 *   touched; the visible head turn is for observers and for placing blocks.
 * - While jumping during a forward bridge, the silent rotation briefly dips towards the edge to help building
 *   staircases. The player still places every block manually.
 * - Every silent rotation is rate-limited (simulated mouse DPI cap) so turn speed never exceeds what a real mouse
 *   movement could produce.
 */
object ScaffoldLegitLikeTechnique : ScaffoldTechnique("LegitLike") {

    /**
     * Distance to the edge at which forced sneaking starts.
     */
    private val edgeKeepDistance by float("EdgeKeepDistance", 0.5f, 0.05f..1.0f)

    /**
     * Angle between movement direction and view yaw above which the player is considered
     * bridging towards the edge (walking backwards).
     */
    private val towardsEdgeAngle by float("TowardsEdgeAngle", 110f, 90f..180f)

    private val dpiLimit = DpiLimitRotationProcessor()

    /**
     * Simulated mouse turn rate limit. Any silent rotation is subject to these caps per tick,
     * just like a real mouse turn limited by the player's DPI.
     */
    private class DpiLimitRotationProcessor : RotationProcessor {

        val horizontalDpi by float("HorizontalDpi", 30f, 5f..180f)
        val verticalDpi by float("VerticalDpi", 20f, 5f..120f)

        override fun process(
            rotationTarget: RotationTarget,
            currentRotation: Rotation,
            targetRotation: Rotation
        ): Rotation {
            val delta = currentRotation.rotationDeltaTo(targetRotation)
            val yaw = delta.deltaYaw.coerceIn(-horizontalDpi, horizontalDpi)
            val pitch = delta.deltaPitch.coerceIn(-verticalDpi, verticalDpi)
            return currentRotation.add(x = pitch, y = yaw)
        }

    }

    /**
     * While jumping during a forward bridge, briefly tilt the silent rotation towards the edge
     * to help the player place staircase blocks.
     */
    private object JumpAssist : ToggleableValueGroup(ScaffoldLegitLikeTechnique, "JumpAssist", true) {
        val ticks by int("Ticks", 4, 1..20, "ticks")
    }

    private enum class BridgeDirection {
        NONE,
        TOWARDS_EDGE,
        AWAY_FROM_EDGE,
    }

    private var currentDirection = BridgeDirection.NONE
    private var edgeKeepLatched = false
    private var jumpAssistTicks = 0
    private var placementUseKeyWasDown = false
    private var edgeAimPoint: Vec3? = null
    private var lastMovementYaw = 0f
    private var lastDiagonalMovement = false

    /**
     * Ticks remaining in which the player is allowed to stand up after placing a block. During
     * this window edge-keep sneaking is suspended, so the cycle becomes: sneak to the edge ->
     * place -> stand up -> re-measure -> sneak again.
     */
    private var standUpTicks = 0

    init {
        tree(JumpAssist)
    }

    /**
     * How long the player stands up after placing a block before sneaking is re-applied.
     */
    private val standUpTime by int("StandUpTicks", 4, 0..20, "ticks")

    /**
     * How many ticks a resolved edge aim point survives while the support block changes.
     *
     * Crossing from one support block to the next leaves one or two ticks without an edge target. Dropping the aim
     * there makes the silent rotation disappear for that tick, and the head snaps back to the camera - which looks
     * exactly like the player was looking where the keys point.
     */
    private val edgeAimHoldTicks by int("EdgeAimHoldTicks", 3, 0..10, "ticks")

    private var edgeAimHold = 0

    private val isThirdPerson: Boolean
        get() = !mc.options.cameraType.isFirstPerson

    /**
     * Whether edge keeping may engage, per the requested behaviour:
     *
     * - Third person always keeps the edge. There the camera direction *is* the movement direction - the body is
     *   locked opposite it - so "camera and movement pointing the same way" is the ordinary case and must stay
     *   guarded, not disengage.
     * - First person keeps the edge when the keys move the player against the view (holding S to bridge).
     */
    private val edgeKeepActive: Boolean
        get() = isThirdPerson || currentDirection == BridgeDirection.TOWARDS_EDGE

    override fun enable() {
        currentDirection = BridgeDirection.NONE
        edgeKeepLatched = false
        jumpAssistTicks = 0
        standUpTicks = 0
        placementUseKeyWasDown = false
        edgeAimPoint = null
        edgeAimHold = 0
        lastMovementYaw = player.yRot
        lastDiagonalMovement = false
        super.enable()
    }

    override fun disable() {
        currentDirection = BridgeDirection.NONE
        edgeKeepLatched = false
        jumpAssistTicks = 0
        standUpTicks = 0
        placementUseKeyWasDown = false
        edgeAimPoint = null
        edgeAimHold = 0
        super.disable()
    }

    @Suppress("unused")
    private val safeWalkHandler = handler<PlayerSafeWalkEvent>(
        priority = EventPriorityConvention.FINAL_DECISION
    ) { event ->
        event.isSafeWalk = false
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent>(
        priority = EventPriorityConvention.SAFETY_FEATURE
    ) { event ->
        currentDirection = determineBridgeDirection(event.directionalInput)
        if (currentDirection == BridgeDirection.AWAY_FROM_EDGE) {
            edgeKeepLatched = false
        }

        // After placing a block the player stands up for a few ticks, then sneaking is
        // re-applied by re-measuring the edge distance: place -> stand -> re-measure -> sneak.
        val standUp = standUpTicks > 0

        if (standUp) {
            event.sneak = false
        } else if (currentDirection == BridgeDirection.NONE && edgeKeepLatched && player.onGround()) {
            event.sneak = true
        } else if (edgeKeepActive && player.onGround() && !event.sneak &&
            player.isCloseToEdge(event.directionalInput, edgeKeepDistance.toDouble())
        ) {
            event.sneak = true
            edgeKeepLatched = true
        }
    }

    /**
     * Detects a manual block placement (use key press) and starts the stand-up window.
     */
    @Suppress("unused")
    private val placementTickHandler = tickHandler {
        val wasUsing = placementUseKeyWasDown
        val isUsing = mc.options.keyUse.isDown

        if (isUsing && !wasUsing && edgeKeepActive) {
            standUpTicks = standUpTime
        }

        placementUseKeyWasDown = isUsing

        if (standUpTicks > 0) {
            standUpTicks--
        }

        if (isThirdPerson && JumpAssist.enabled && mc.options.keyJump.isDown &&
            currentDirection == BridgeDirection.AWAY_FROM_EDGE
        ) {
            jumpAssistTicks = JumpAssist.ticks
        } else if (jumpAssistTicks > 0) {
            jumpAssistTicks--
        }
    }

    private fun determineBridgeDirection(input: DirectionalInput): BridgeDirection {
        val forward = (if (input.forwards) 1 else 0) - (if (input.backwards) 1 else 0)
        val sideways = (if (input.right) 1 else 0) - (if (input.left) 1 else 0)

        if (forward == 0 && sideways == 0) {
            return BridgeDirection.NONE
        }

        // Movement input is relative to the view direction by definition: 0 degrees is forwards,
        // 180 degrees is backwards (walking towards the edge while bridging).
        val angle = Math.toDegrees(atan2(sideways.toDouble(), forward.toDouble()))
        val diff = abs(angle).toFloat()

        return when {
            diff >= towardsEdgeAngle -> BridgeDirection.TOWARDS_EDGE
            diff <= 180f - towardsEdgeAngle -> BridgeDirection.AWAY_FROM_EDGE
            else -> BridgeDirection.NONE
        }
    }

    override fun findPlacementTarget(
        predictedPos: Vec3,
        predictedPose: Pose,
        optimalLine: Line?,
        bestStack: ItemStack
    ): BlockPlacementTarget? {
        val point = if (isThirdPerson) findEdgeAimPoint() else null

        // The edge target briefly disappears while the support block changes under the player. Keep the last one for
        // a few ticks so the head never snaps back to the camera mid-bridge, and only then give up on it.
        if (point != null) {
            edgeAimPoint = point
            edgeAimHold = edgeAimHoldTicks
        } else if (edgeAimHold > 0) {
            edgeAimHold--
        } else {
            edgeAimPoint = null
        }

        // The edge is used only for aiming. Returning null keeps every placement manual.
        return null
    }

    private fun findEdgeAimPoint(): Vec3? {
        // Read the raw keys instead of the transformed movement input: the camera yaw alone
        // describes the travel direction, and the silent rotation must never feed back into it.
        val keys = DirectionalInput(mc.options)
        if (keys.isMoving) {
            lastMovementYaw = getMovementDirectionOfInput(player.yRot, keys)
            lastDiagonalMovement = (keys.forwards || keys.backwards) && (keys.left || keys.right)
        }

        val movementDirection = Vec3.directionFromRotation(0f, lastMovementYaw)
        val placementDirection = movementDirection.reverse()
        val support = findSupportBlock(placementDirection) ?: return null
        return edgePoint(support, placementDirection)
    }

    /**
     * The block the bridge is built from.
     *
     * A sneaking player hangs over the edge, so the block under their feet is often air - and on a diagonal bridge
     * they hang over a corner, where the only block they touch is a neighbour in *both* axes. Looking only straight
     * down, and then only at one shifted position, misses exactly that case: the diagonal aim never resolved and the
     * silent rotation stayed off. The candidates are the player's own column and the three neighbours on the side the
     * bridge is being built from, and the nearest standing one wins - picking by direction alone would stick to the
     * block already left behind and let the corner drift out of range on the next step.
     */
    private fun findSupportBlock(direction: Vec3): BlockPos? {
        val feet = player.blockPosition().below()
        val xSign = if (direction.x >= 0.0) 1 else -1
        val zSign = if (direction.z >= 0.0) 1 else -1
        val position = player.position()

        return sequenceOf(
            feet,
            feet.offset(xSign, 0, 0),
            feet.offset(0, 0, zSign),
            feet.offset(xSign, 0, zSign),
        )
            .filter(::isSupport)
            .minByOrNull { candidate ->
                Vec3.atCenterOf(candidate).with(Direction.Axis.Y, position.y).distanceToSqr(position)
            }
    }

    private fun isSupport(pos: BlockPos): Boolean =
        world.getBlockState(pos).isFaceSturdy(world, pos, Direction.UP, SupportType.CENTER)

    private fun edgePoint(support: BlockPos, direction: Vec3): Vec3? {
        val point = ScaffoldEdgeTarget.pick(
            world = world,
            support = support,
            direction = direction,
            playerPosition = player.position(),
            diagonal = lastDiagonalMovement,
            jumping = jumpAssistTicks > 0,
        ) ?: return null

        // A sanity bound, not a range check: the support is a block the player is standing on, so its corner is
        // always within reach. The tighter bound used before rejected the diagonal corner - the one block the player
        // hangs over is a full block away in each axis - and the aim silently stopped resolving there.
        return point.takeIf { it.distanceToSqr(player.position().with(Direction.Axis.Y, it.y)) <= 6.25 }
    }

    /**
     * Silent rotation used for the third person head turn (cosmetic) and as the aim direction
     * for manual placement in third person. The player's own view stays untouched.
     *
     * The rotation is stepped from the current rotation towards the aim direction with a per-tick
     * cap (simulated mouse DPI limit), so the turn speed never exceeds a real mouse movement.
     */
    override fun getRotations(target: BlockPlacementTarget?): Rotation? {
        if (!isThirdPerson) {
            return null
        }

        val currentRotation = RotationManager.currentRotation ?: player.rotation
        val aimPoint = edgeAimPoint ?: return null
        val desiredRotation = Rotation.lookingAt(aimPoint, player.eyePosition)
        val delta = currentRotation.rotationDeltaTo(desiredRotation)
        val yaw = delta.deltaYaw.coerceIn(-dpiLimit.horizontalDpi, dpiLimit.horizontalDpi)
        val pitch = delta.deltaPitch.coerceIn(-dpiLimit.verticalDpi, dpiLimit.verticalDpi)

        return currentRotation.add(x = pitch, y = yaw).normalize()
    }

    /**
     * Manual placement: whatever the (possibly silently rotated) crosshair hits is placeable.
     * In first person this is the player's own aim, in third person the silent rotation.
     */
    override fun getCrosshairTarget(target: BlockPlacementTarget?, rotation: Rotation): BlockHitResult? {
        val hit = traceFromPlayer(rotation)

        return if (hit.type == HitResult.Type.BLOCK) hit else null
    }

}
