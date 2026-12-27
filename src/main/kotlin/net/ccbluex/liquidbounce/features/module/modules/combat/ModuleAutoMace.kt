/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat

import kotlin.jvm.optionals.getOrNull
import net.ccbluex.liquidbounce.config.types.mapReadOnly
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked
import net.ccbluex.liquidbounce.utils.entity.useItem
import net.ccbluex.liquidbounce.utils.item.attackSpeed
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.getNearestPoint
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.tags.ItemTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

object ModuleAutoMace : ClientModule("AutoMace", ModuleCategories.COMBAT) {
    internal const val PEARL_STRIKE_WINDOW: Int = 6

    private val range by float("Range", 3f, 1f..5f, "m").mapReadOnly(Float::toDouble)
    internal val targetRange by float("TargetRange", 50f, 3f..50f, "m").mapReadOnly(Float::toDouble)
    private val autoMove by boolean("AutoMove", true)
    private val silent by boolean("SilentRotation", true)
    internal val autoSwap by boolean("AutoSwap", true)
    @JvmField val shieldSmash = boolean("ShieldSmash", false)
    internal val chain by boolean("WindBurstChain", true)
    private val clutch by boolean("WindChargeClutch", true)
    internal val inventory by boolean("Inventory", true)
    @JvmField val playersOnly = boolean("PlayersOnly", true)
    @JvmField val spearChase = boolean("SpearChase", false)
    @JvmField val elytraChase = boolean("ElytraChase", false)
    @JvmField val airPearlStrike = boolean("AirPearlStrike", false)
    @JvmField val pearlBoost = boolean("PearlBoost", false)
    @JvmField val highAltitude = boolean("HighAltitude", false)

    internal enum class Phase {
        READY,
        AIM,
        HOP,
        APPROACH,
        LAUNCH,
        BOOST,
        WIND_FOLLOW,
        TELEPORT,
        AIR_PEARL,
        STRIKE_PEARL,
        TRACK,
        GLIDE,
        SHIELD_SMASH,
        HIT,
        LAND,
        RECOVER,
    }

    internal var closeBoost: Boolean = false
    internal var arrivalTick: Int = -1
    internal var pearlTargetSample: AutoMacePearlTargetSample? = null
    internal val CHEST_SLOT: Int = InventoryMenu.ARMOR_SLOT_START + 1
    internal var chestSource: Int = -1
    internal var savedChest: ItemStack = ItemStack.EMPTY
    private var glideUsed: Boolean = false
    private var rebound: Boolean = false
    private var burstHit: Boolean = false
    internal var airChargeThrown: Boolean = false
    internal var lastAirEye: Vec3? = null
    internal var flight: MaceFlightPlan? = null
    internal var directPearl: Boolean = false
    internal var highFlight: Boolean = false
    internal var pearlEye: Vec3? = null
    internal var pearlVelocity: Vec3? = null
    internal var observedPearl: ThrownEnderpearl? = null
    internal var pearlAt: Int = 0
    internal var boostThrowAt: Int = -1
    internal var followJump: MaceFlightPlan.JumpShot? = null
    internal var launchY: Double = 0.0
    internal var windImpactY: Double = Double.POSITIVE_INFINITY
    private var windLaunchTick: Int = -1
    private var boostPending: Boolean = false
    internal var chargeSlot: Int = -1
    private var nextStab: Int = 0
    internal var chaseAtApex: Boolean = false
    internal var phase: Phase = Phase.READY
    internal var target: LivingEntity? = null
    internal var ticks: Int = 0
    internal var original: Int = -1
    internal var heldSlot: Int = -1
    internal var borrowedWeapon: ItemStack = ItemStack.EMPTY
    internal var borrowed: Int = -1
    internal var maceSource: Int = -1
    internal var maceHotbar: Int = -1
    internal var axeSource: Int = -1
    internal var axeHotbar: Int = -1
    internal var peakY: Double = 0.0
    internal var jumpAt: Int = -1
    private var protectedFall: Boolean = false
    private var healthBeforeHit: Float = 0f

    private val rotationHandler = handler<RotationUpdateEvent> { tick() }
    private val movementHandler = handler<MovementInputEvent> { move(it) }
    private val worldHandler = handler<WorldChangeEvent> { reset(null) }
    private val teleportHandler =
        handler<PacketEvent> { event ->
            // Vanilla acknowledges the teleport after applying its position and relative flags.
            if (
                event.origin == TransferOrigin.OUTGOING &&
                    !event.isCancelled &&
                    event.packet is ServerboundAcceptTeleportationPacket &&
                    phase == Phase.STRIKE_PEARL &&
                    arrivalTick < 0
            ) {
                val p = mc.player ?: return@handler
                val plan = flight ?: return@handler
                val origin = pearlEye ?: return@handler
                val velocity = pearlVelocity ?: return@handler
                val landing = origin.add(MaceFlightPlan.position(velocity, plan.tick - 1))
                if (p.position().distanceToSqr(landing) <= 9) arrivalTick = ticks
            }
        }

    fun ownsHotbar(): Boolean {
        return running && heldSlot >= 0
    }

    internal fun enter(next: Phase) {
        phase = next
        ticks = 0
    }

    internal fun tick() {
        val p = mc.player
        if (
            p == null ||
                mc.gameMode == null ||
                !p.isAlive() ||
                p.isSpectator() ||
                p.isPassenger() ||
                p.getAbilities().flying ||
                p.isFallFlying() && phase != Phase.GLIDE ||
                p.isInWater() ||
                p.isInLava() ||
                p.containerMenu !== p.inventoryMenu ||
                mc.gui.screen() != null ||
                p.isUsingItem() ||
                heldSlot >= 0 &&
                    p.getInventory().getSelectedSlot() !=
                        (if (chargeSlot >= 0) chargeSlot else heldSlot) ||
                chargeSlot >= 0 &&
                    phase != Phase.SHIELD_SMASH &&
                    !p.getMainHandItem().isEmpty() &&
                    !fastItem(p.getMainHandItem())
        ) {
            reset(p)
            return
        }
        ticks++
        if (phase == Phase.STRIKE_PEARL) {
            finishPearlStrike(p)
            return
        }
        if (phase == Phase.GLIDE) {
            if (continueGlide(p)) return
            restoreChest(p)
            enter(Phase.TRACK)
        }
        if (phase == Phase.SHIELD_SMASH) {
            // The axe already swung. Only the original target gets one follow-up, even if it
            // lowered the shield.
            if (
                shieldSmash.get() &&
                    valid(target) &&
                    p.getMainHandItem().`is`(Items.MACE) &&
                    canStrike(p, p.entityInteractionRange())
            ) {
                if (attackMace(p, chargeSlot)) return
            }
            releaseHand(p)
            enter(Phase.RECOVER)
            if (p.onGround()) reset(p) else protect(p)
            return
        }
        if (phase == Phase.READY && !findStartTarget(p)) return
        if (phase == Phase.AIM) {
            prepareLaunch(p)
            return
        }
        if (phase == Phase.HOP) {
            tickHop(p)
            return
        }
        if (phase == Phase.APPROACH) {
            waitForApproach(p)
            return
        }
        // The charge explodes after the jump starts. Record the foot position at
        // the impulse, before the first boosted step, not the eventual apex.
        if (
            windLaunchTick >= 0 &&
                p.tickCount - windLaunchTick <= 6 &&
                p.getDeltaMovement().y > 0.45 &&
                p.getY() < launchY + 3
        ) {
            windImpactY = p.getY()
            windLaunchTick = -1
        }
        if (phase == Phase.LAUNCH) {
            if (p.onGround()) {
                if (ticks > 6) reset(p)
                return
            }
            peakY = p.getY()
            chaseAtApex = true
            enter(if (boostPending) Phase.BOOST else Phase.TRACK)
        }
        if (phase == Phase.BOOST || phase == Phase.WIND_FOLLOW || phase == Phase.TELEPORT) {
            if (updateFlight(p)) return
        }
        if (phase == Phase.AIR_PEARL && updateAirPearl(p)) return
        // A correction may report ground for a tick before the rebound arrives.
        val pendingBurst: Boolean =
            burstHit && (phase == Phase.HIT || phase == Phase.LAND) && ticks <= 4
        if (p.onGround() && pendingBurst && p.getDeltaMovement().y <= 0.1) return
        if ((p.onGround() && !pendingBurst) || ticks > 100) {
            reset(p)
            return
        }
        if (phase == Phase.HIT || phase == Phase.LAND) {
            if (p.getDeltaMovement().y > 0.1) {
                windImpactY = Double.POSITIVE_INFINITY
                peakY = p.getY()
                chaseAtApex = true
                rebound = burstHit && chain
                glideUsed = false
                if (rebound) selectNextTarget(p)
                enter(if (rebound && target != null) Phase.TRACK else Phase.RECOVER)
            } else if (phase == Phase.HIT && ticks >= 3) {
                // A successful plain smash cancels the fall. Do not spend the next launch
                // charge on a clutch just because the local fall distance is still large.
                enter(
                    if (
                        checkNotNull(target).getHealth() +
                            checkNotNull(target).getAbsorptionAmount() < healthBeforeHit
                    )
                        Phase.LAND
                    else Phase.RECOVER
                )
            }
        }
        peakY = Math.max(peakY, p.getY())
        if (
            rebound &&
                !protectedFall &&
                chain &&
                (phase == Phase.TRACK || phase == Phase.RECOVER) &&
                (!valid(target) ||
                    !inRange(p, checkNotNull(target), targetRange, true) ||
                    !p.hasLineOfSight(checkNotNull(target)))
        ) {
            selectNextTarget(p)
            if (target != null && phase == Phase.RECOVER) enter(Phase.TRACK)
        }
        if (phase == Phase.TRACK && trackTarget(p)) return
        if (phase == Phase.RECOVER) {
            protect(p)
        }
    }

    private fun findStartTarget(p: LocalPlayer): Boolean {
        if (airPearlStrike.get() && availablePearl(p) >= 0 && mace(p) >= 0) {
            val radius: Double = targetRange
            val above =
                p.level()
                    .getEntitiesOfClass(
                        LivingEntity::class.java,
                        p.getBoundingBox().inflate(radius),
                        { e -> valid(e) && elevated(p, e) && p.hasLineOfSight(e) },
                    )
                    .minByOrNull(p::distanceToSqr)
            if (above != null && throwAtTarget(p, above)) return false
        }
        val chase: Boolean = spear(p) >= 0 || wings(p) >= 0
        val pair: Boolean = pearl(p) >= 0
        if (p.onGround()) {
            if (
                charge(p) < 0 ||
                    !p.level().noCollision(p, p.getBoundingBox().expandTowards(0.0, 4.0, 0.0))
            )
                return false
        } else if (!chase) return false
        val r: Double = if (chase || pair) Math.max(targetRange, range) else range
        target =
            p.level()
                .getEntitiesOfClass(
                    LivingEntity::class.java,
                    p.getBoundingBox().inflate(r, Math.max(32.0, r), r),
                    { e -> valid(e) && inRange(p, e, r, !p.onGround()) && p.hasLineOfSight(e) },
                )
                .minByOrNull(p::distanceToSqr)
        if (target == null) return false
        if (!p.onGround()) {
            val weapon: Int = weapon(p)
            if (weapon < 0 || mace(p) < 0) return false
            equip(p, weapon)
            peakY = p.getY() + p.fallDistance
            enter(Phase.TRACK)
        } else {
            enter(Phase.AIM)
        }
        return true
    }

    private fun prepareLaunch(p: LocalPlayer) {
        val weapon: Int = weapon(p)
        val charge: Int = charge(p)
        var pearl: Int = pearl(p)
        val glider: Boolean = wings(p) >= 0
        val extended: Boolean = spear(p) >= 0 || pearl >= 0 || glider
        if (
            !p.onGround() ||
                ticks > 6 ||
                !valid(target) ||
                !p.hasLineOfSight(checkNotNull(target)) ||
                !inRange(
                    p,
                    checkNotNull(target),
                    if (extended) Math.max(range, targetRange) else range,
                    false,
                ) ||
                charge < 0 ||
                weapon < 0 ||
                mace(p) < 0
        ) {
            reset(p)
            return
        }
        launchY = p.getY()
        val gap: Double =
            checkNotNull(target).position().subtract(p.position()).horizontalDistance()
        // If forward movement alone will close the gap during ascent,
        // save the pearl, its cooldown and the teleport damage.
        val closing: Boolean =
            autoMove &&
                gap < 7 &&
                checkNotNull(target)
                    .position()
                    .subtract(p.position())
                    .subtract(movement(p).scale(14.0))
                    .horizontalDistance() <= p.entityInteractionRange()
        highFlight = pearl >= 0 && highAltitude.get()
        closeBoost =
            !highFlight &&
                pearl >= 0 &&
                inRange(p, checkNotNull(target), p.entityInteractionRange(), false)
        if (
            !highFlight &&
                !closeBoost &&
                (glider ||
                    inRange(p, checkNotNull(target), range, false) ||
                    closing ||
                    spear(p) >= 0 && gap <= 8)
        ) {
            pearl = -1
        }
        var canBoost: Boolean =
            pearl >= 0 &&
                chargeCount(p) >= 2 &&
                p.level().noCollision(p, p.getBoundingBox().expandTowards(0.0, 30.0, 0.0))
        if (
            pearl >= 0 &&
                (!highFlight ||
                    !canBoost &&
                        p.level().noCollision(p, p.getBoundingBox().expandTowards(0.0, 16.0, 0.0)))
        ) {
            if (startPearl(p, pearl)) {
                equip(p, weapon)
                return
            } else if (closeBoost) {
                closeBoost = false
                canBoost = false
            } else if (!highFlight && gap > 40 && canJumpAgain(p)) {
                // A late release during a normal jump extends a low arc
                // beyond the standing throw's range without a wind launch.
                jumpAt = p.tickCount + 1
                enter(Phase.HOP)
                return
            }
        }
        boostPending = canBoost
        if (
            !closing &&
                !boostPending &&
                !glider &&
                spear(p) < 0 &&
                !inRange(p, checkNotNull(target), range, false)
        ) {
            reset(p)
            return
        }
        // Build forward momentum before the vertical launch. An upward glide alone turns slowly.
        if (
            glider &&
                !boostPending &&
                autoMove &&
                gap > 6 &&
                ticks < 3 &&
                movement(p).horizontalDistance() < 0.15
        ) {
            return
        }
        val down: Rotation = Rotation(p.getYRot(), 90.0f).normalize()
        aim(p, down)
        if (RotationManager.serverRotation.directionAngleTo(down) > 2f) return
        if (!useProjectile(p, charge, down)) {
            reset(p)
            return
        }
        equip(p, weapon)
        // Jump while the charge travels from eye height to the floor.
        windLaunchTick = p.tickCount
        jumpAt = p.tickCount + 1
        enter(Phase.LAUNCH)
        return
    }

    private fun tickHop(p: LocalPlayer) {
        val pearl: Int = pearl(p)
        val weapon: Int = weapon(p)
        if (
            !valid(target) ||
                !p.hasLineOfSight(checkNotNull(target)) ||
                pearl < 0 ||
                weapon < 0 ||
                charge(p) < 0 ||
                mace(p) < 0 ||
                ticks > 7 ||
                !canJumpAgain(p)
        ) {
            reset(p)
        } else if (!p.onGround() && movement(p).y <= 0.17 && movement(p).y > 0) {
            if (startPearl(p, pearl)) equip(p, weapon) else reset(p)
        }
        return
    }

    private fun waitForApproach(p: LocalPlayer) {
        // Let the server finish the teleport before using a ground charge.
        // READY rechecks target, floor, inventory and available headroom.
        if (
            (p.onGround() &&
                MaceFlightPlan.arrived(
                    p.getEyePosition(),
                    checkNotNull(pearlEye),
                    checkNotNull(flight).destination,
                )) || ticks > checkNotNull(flight).tick + 20
        ) {
            reset(p)
        }
        return
    }

    private fun trackTarget(p: LocalPlayer): Boolean {
        if (
            !valid(target) ||
                checkNotNull(target).position().subtract(p.position()).horizontalDistance() >
                    targetRange
        ) {
            releaseHand(p)
            enter(Phase.RECOVER)
        } else {
            val reach: Double = p.entityInteractionRange()
            if (
                airPearlStrike.get() &&
                    elevated(p, checkNotNull(target)) &&
                    throwAtTarget(p, checkNotNull(target))
            )
                return true
            if (startGlide(p, reach)) return true
            aimForStrike(p, reach)
            // A rebound can leave the previous descent in the client's fallDistance.
            val fall: Double = Math.min(p.fallDistance, peakY - p.getY())
            if (chaseAtApex && p.getDeltaMovement().y <= 0.12) chaseAtApex = false
            val canHit: Boolean = p.getDeltaMovement().y < 0 && fall > 1.5 && canStrike(p, reach)
            if (!canHit) {
                if (rebound && chain && tryAirPearl(p, reach)) return true
                if (!canStillSmash(p, reach)) protect(p)
                if (protectedFall || tryLunge(p, reach)) return true
            }
            val slot: Int = if (autoSwap) prepareMace(p, fall) else heldSlot
            val axe: Int =
                if (
                    shieldSmash.get() &&
                        checkNotNull(target).isBlocking() &&
                        checkNotNull(target).getUseItem().`is`(Items.SHIELD) &&
                        slot >= 0 &&
                        p.getInventory().getItem(slot).`is`(Items.MACE)
                )
                    prepareAxe(p, slot)
                else -1
            if (axe >= 0) {
                if (canHit) {
                    breakShield(p, axe, slot)
                    return true
                }
                if (chargeSlot < 0) {
                    chargeSlot = fastHotbar(p, true)
                    if (chargeSlot >= 0) select(p, chargeSlot)
                }
            } else {
                prepareSmashHand(p, reach, p.getAttackStrengthScale(0.5f))
                if (canHit && attackMace(p, slot)) return true
            }
            if (
                p.getDeltaMovement().y < 0 &&
                    p.getY() < checkNotNull(target).getY() + 1.5 &&
                    !p.hasLineOfSight(checkNotNull(target))
            ) {
                enter(Phase.RECOVER)
            }
        }
        return false
    }

    internal fun aimForStrike(p: LocalPlayer, reach: Double) {
        // RotationUpdateEvent runs before movement. Aim from the next eye position on descent.
        var eye: Vec3 = p.getEyePosition()
        if (p.getDeltaMovement().y < 0) eye = eye.add(p.getDeltaMovement())
        aimForStrike(p, reach, eye)
    }

    internal fun aimForStrike(p: LocalPlayer, reach: Double, eye: Vec3) {
        aimForStrike(p, reach, eye, checkNotNull(target).getBoundingBox())
    }

    internal fun aimForStrike(p: LocalPlayer, reach: Double, eye: Vec3, box: AABB) {
        var point: Vec3 = box.getCenter()
        if (eye.distanceToSqr(point) > reach * reach) {
            // Aim inside the near face when the centre is still out of reach.
            val near: Vec3 = box.getNearestPoint(eye)
            val clearance: Double = reach - eye.distanceTo(near)
            point = near.lerp(point, Math.clamp(clearance / near.distanceTo(point), 0.05, 1.0))
        }
        aim(p, Rotation.lookingAt(point, eye))
    }

    internal fun canStrike(p: LocalPlayer, reach: Double): Boolean {
        return canStrike(p, reach, checkNotNull(target).getBoundingBox())
    }

    internal fun canStrike(p: LocalPlayer, reach: Double, box: AABB): Boolean {
        // A requested rotation hasn't taken effect yet. Validate the current ray for each swing.
        val eye: Vec3 = p.getEyePosition()
        if (box.contains(eye)) return true
        if (box.distanceToSqr(eye) > reach * reach) return false
        val look: Rotation = RotationManager.actualServerRotation
        val end: Vec3 = eye.add(Vec3.directionFromRotation(look.pitch, look.yaw).scale(reach))
        val hit = box.clip(eye, end).getOrNull()
        return hit != null &&
            p.level()
                .clip(ClipContext(eye, hit, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
                .getType() == HitResult.Type.MISS
    }

    private fun breakShield(p: LocalPlayer, axe: Int, initialMace: Int) {
        var mace = initialMace
        // Go directly from axe to mace. Never reselect the charging item between the attacks.
        select(p, axe)
        chargeSlot = -1
        if (!attackEntity(checkNotNull(target), SwingMode.DO_NOT_HIDE)) {
            select(p, heldSlot)
            enter(Phase.RECOVER)
            return
        }
        if (mace >= 9) {
            // prepareMace found no spare slot. Borrow a non-primary slot until normal restoration.
            maceSource = mace
            maceHotbar = (heldSlot + 1) % 9
            if (maceHotbar == axeHotbar) maceHotbar = (maceHotbar + 1) % 9
            swap(p, maceSource, maceHotbar)
            mace = maceHotbar
        }
        chargeSlot = mace
        select(p, mace)
        enter(Phase.SHIELD_SMASH)
    }

    internal fun attackMace(p: LocalPlayer, slot: Int): Boolean {
        if (slot < 0 || !p.getInventory().getItem(slot).`is`(Items.MACE)) return false
        healthBeforeHit =
            checkNotNull(target).getHealth() + checkNotNull(target).getAbsorptionAmount()
        val burst: Boolean =
            p.getInventory().getItem(slot).getEnchantment(Enchantments.WIND_BURST) > 0
        val swing: () -> Boolean = { attackEntity(checkNotNull(target), SwingMode.DO_NOT_HIDE) }
        val attacked: Boolean =
            if (phase == Phase.SHIELD_SMASH) swing() else withItem(p, slot, swing)
        if (!attacked) return false
        releaseHand(p)
        burstHit = burst
        enter(Phase.HIT)
        return true
    }

    private fun selectNextTarget(p: LocalPlayer) {
        releaseHand(p)
        val radius: Double = targetRange
        val hasPearl: Boolean = pearl(p) >= 0 && charge(p) >= 0
        val pursuit: Double =
            if (hasPearl || wings(p) >= 0) radius
            else Math.min(radius, if (spear(p) >= 0) 18.0 else 8.0)
        val previous = target
        target =
            p.level()
                .getEntitiesOfClass(
                    LivingEntity::class.java,
                    p.getBoundingBox().inflate(pursuit, 50.0, pursuit),
                    { e ->
                        e !== previous &&
                            valid(e) &&
                            inRange(p, e, pursuit, true) &&
                            p.hasLineOfSight(e)
                    },
                )
                .minByOrNull(p::distanceToSqr)
        if (
            target == null &&
                previous != null &&
                valid(previous) &&
                inRange(p, previous, radius, true) &&
                p.hasLineOfSight(previous)
        ) {
            target = previous
        }
    }

    private fun canStillSmash(p: LocalPlayer, reach: Double): Boolean {
        if (!p.hasLineOfSight(checkNotNull(target))) return false
        var eye: Vec3 = p.getEyePosition()
        var velocity: Vec3 = p.getDeltaMovement()
        for (t in 1..5) {
            eye = eye.add(velocity)
            if (eye.y <= checkNotNull(target).getY() + p.getEyeHeight()) break
            if (checkNotNull(target).getBoundingBox().distanceToSqr(eye) < reach * reach)
                return true
            velocity = MaceFlightPlan.nextMotion(velocity, false)
        }
        return false
    }

    internal fun inRange(
        p: LocalPlayer,
        entity: LivingEntity,
        radius: Double,
        airborne: Boolean,
    ): Boolean {
        if (!airborne)
            return entity.getBoundingBox().distanceToSqr(p.getEyePosition()) <= radius * radius
        return entity.getY() <= p.getY() + 2 &&
            entity.position().subtract(p.position()).horizontalDistance() <= radius
    }

    internal fun prepareSmashHand(p: LocalPlayer, reach: Double, swordCharge: Float) {
        if (!autoSwap || !p.getInventory().getItem(heldSlot).`is`(ItemTags.SWORDS)) {
            releaseHand(p)
            return
        }
        // Earliest tick at which the descending eye can reach the top of the hitbox.
        var height: Double = p.getEyeY() - checkNotNull(target).getBoundingBox().maxY - reach
        var vy: Double = p.getDeltaMovement().y
        var remaining: Int = 0
        while ((height > 0 || vy > 0) && remaining < 60) {
            height += vy
            vy = (vy - 0.08) * 0.98
            remaining++
        }
        val swordDelay: Double = 20 / p.getInventory().getItem(heldSlot).attackSpeed
        val emptyDelay: Double = 20 / ItemStack.EMPTY.attackSpeed
        if (
            !MaceFlightPlan.preferEmpty(
                remaining,
                swordDelay,
                emptyDelay,
                swordCharge.toDouble(),
                chargeSlot >= 0,
            )
        ) {
            releaseHand(p)
        } else if (chargeSlot < 0) {
            chargeSlot = fastHotbar(p)
            if (chargeSlot >= 0) select(p, chargeSlot)
        }
    }

    internal fun movement(p: LocalPlayer): Vec3 {
        val delta: Vec3 = p.position().subtract(p.oldPosition())
        return if (p.onGround()) Vec3(delta.x, 0.0, delta.z) else delta
    }

    internal fun clear(p: LocalPlayer, from: Vec3, to: Vec3): Boolean {
        return p.level()
            .clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p))
            .getType() == HitResult.Type.MISS
    }

    internal fun projectile(p: LocalPlayer, slot: Int, rotation: Rotation): Boolean {
        val direction: Rotation = rotation.normalize()
        aim(p, direction)
        return useProjectile(p, slot, direction)
    }

    private fun useProjectile(p: LocalPlayer, slot: Int, rotation: Rotation): Boolean {
        val hand: InteractionHand =
            if (slot == 40) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
        val use: () -> Boolean = {
            useItem(hand, rotation.yaw, rotation.pitch, SwingMode.DO_NOT_HIDE) is
                InteractionResult.Success
        }
        return if (slot == 40) use() else withItem(p, slot, use)
    }

    internal fun canJumpAgain(p: LocalPlayer): Boolean {
        return autoMove &&
            !p.isShiftKeyDown() &&
            p.getDeltaMovement().horizontalDistanceSqr() <= 0.0004 &&
            !DirectionalInput(mc.options).isMoving &&
            Math.abs(p.getJumpPower() - 0.42) < 0.001
    }

    private fun steerGlide(p: LocalPlayer) {
        val yaw: Float = Rotation.lookingAt(checkNotNull(target).position(), p.position()).yaw
        aim(p, Rotation(yaw, -45f))
    }

    private fun startGlide(p: LocalPlayer, reach: Double): Boolean {
        if (
            !elytraChase.get() ||
                glideUsed ||
                protectedFall ||
                p.onGround() ||
                p.getDeltaMovement().y > 0 ||
                p.getY() - checkNotNull(target).getY() < 2.5 ||
                !p.hasLineOfSight(checkNotNull(target))
        )
            return false
        val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
        if (
            offset.horizontalDistance() <= reach ||
                offset.subtract(p.getDeltaMovement().scale(5.0)).horizontalDistance() <= reach
        )
            return false
        val source: Int = wings(p)
        if (source < 0) return false
        glideUsed = true
        releaseHand(p)
        val wearing: Boolean = usableWings(p.getItemBySlot(EquipmentSlot.CHEST))
        chestSource = source
        savedChest =
            (if (wearing) p.getInventory().getItem(source)
                else p.getItemBySlot(EquipmentSlot.CHEST))
                .copy()
        if (!wearing) swapChest(p, source)
        if (!usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) || !p.tryToStartFallFlying()) {
            restoreChest(p)
            return false
        }
        p.connection.send(
            ServerboundPlayerCommandPacket(
                p,
                ServerboundPlayerCommandPacket.Action.START_FALL_FLYING,
            )
        )
        enter(Phase.GLIDE)
        steerGlide(p)
        return true
    }

    private fun continueGlide(p: LocalPlayer): Boolean {
        if (
            !elytraChase.get() ||
                !valid(target) ||
                !p.isFallFlying() ||
                p.onGround() ||
                p.horizontalCollision ||
                !usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) ||
                !p.hasLineOfSight(checkNotNull(target)) ||
                ticks >= 100
        )
            return false
        peakY = Math.max(peakY, p.getY())
        val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
        val gap: Double = offset.horizontalDistance()
        // Leave room for the post-glide fall and carry the remaining momentum into the strike.
        if (
            gap > targetRange ||
                gap <= p.entityInteractionRange() ||
                offset.subtract(p.getDeltaMovement().scale(5.0)).horizontalDistance() <=
                    p.entityInteractionRange() ||
                offset.y > -3 && p.getDeltaMovement().y <= 0
        )
            return false
        steerGlide(p)
        return true
    }

    private fun tryLunge(p: LocalPlayer, reach: Double): Boolean {
        val slot: Int = spear(p)
        val delta: Vec3 = checkNotNull(target).position().subtract(p.position())
        val distance: Double = delta.horizontalDistance()
        if (
            slot < 0 ||
                distance <= reach ||
                DirectionalInput(mc.options).isMoving ||
                !p.hasLineOfSight(checkNotNull(target))
        ) {
            return false
        }
        // Integrate air friction until the estimated attack window. Reduce thrust by pitching down
        // instead of overshooting and spending a second jab to reverse direction.
        var height: Double = Math.max(0.0, -delta.y - 2)
        var vy: Double = p.getDeltaMovement().y
        var time: Int = 0
        while (height > 0 && time < 24) {
            height += vy
            vy = (vy - 0.08) * 0.98
            time++
        }
        val travel: Double = (1 - Math.pow(0.91, (Math.max(4, time)).toDouble())) / 0.09
        val need: Vec3 = delta.scale(1 / travel).subtract(p.getDeltaMovement())
        if (need.x * delta.x + need.z * delta.z <= 0.08 * distance) {
            return false
        }
        val level: Int = p.getInventory().getItem(slot).getEnchantment(Enchantments.LUNGE)
        val pitch: Float =
            (Math.toDegrees(Math.acos(Math.min(1.0, need.horizontalDistance() / (0.458 * level)))))
                .toFloat()
        val rotation: Rotation = Rotation(Rotation.fromRotationVec(need).yaw, pitch)
        if (chaseAtApex && p.getDeltaMovement().y > 0.65) return false
        if (chargeSlot < 0) {
            chargeSlot = fastHotbar(p)
            if (chargeSlot < 0) return false
            select(p, chargeSlot)
            aim(p, rotation)
            return true
        }
        aim(p, rotation)
        if (
            chaseAtApex ||
                p.tickCount < nextStab ||
                p.getAttackStrengthScale(0.5f) < 0.99f ||
                RotationManager.serverRotation.directionAngleTo(rotation) > 8
        )
            return true
        val item: ItemStack = p.getInventory().getItem(slot)
        val piercing = item.get(DataComponents.PIERCING_WEAPON)
        val animation = item.getAttackAnimation()
        if (piercing == null) return false
        withItem(
            p,
            slot,
            {
                checkNotNull(mc.gameMode).piercingAttack(animation, piercing)
                true
            },
        )
        nextStab = p.tickCount + 5
        return true
    }

    internal fun protect(p: LocalPlayer) {
        if (protectedFall || !clutch || p.getDeltaMovement().y >= 0 || p.fallDistance < 2) return
        val slot: Int = charge(p)
        if (slot < 0) return
        val velocity: Vec3 = p.getDeltaMovement()
        val feet: Vec3 = p.position()
        val descent: Double = -velocity.y
        val landing: Vec3 = feet.add(velocity.x * 4, -descent * 6 - 1, velocity.z * 4)
        val hit =
            p.level()
                .clip(
                    ClipContext(
                        feet,
                        landing,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        p,
                    )
                )
        if (hit.getType() != HitResult.Type.BLOCK) return
        if (
            !MaceFlightPlan.needsClutch(
                peakY,
                windImpactY,
                hit.getLocation().y,
                p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
                p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER),
            )
        )
            return
        val down: Rotation = Rotation(p.getYRot(), 90.0f).normalize()
        aim(p, down)
        if (
            MaceFlightPlan.clutchWindow(
                feet.y - hit.getLocation().y,
                p.getEyeHeight().toDouble(),
                movement(p).y,
                velocity.y,
            ) && useProjectile(p, slot, down)
        ) {
            protectedFall = true
            enter(Phase.RECOVER)
        }
    }

    internal fun move(event: MovementInputEvent) {
        val p = mc.player
        if (p == null) return
        if (jumpAt >= 0 && p.tickCount >= jumpAt) {
            if (p.onGround()) event.jump = true
            jumpAt = -1
        }
        if (!autoMove || event.directionalInput.isMoving || !valid(target) || event.sneak) return
        val pearlFollow: Boolean =
            phase == Phase.STRIKE_PEARL &&
                arrivalTick >= 0 &&
                ticks - arrivalTick <= PEARL_STRIKE_WINDOW &&
                inRange(p, checkNotNull(target), p.entityInteractionRange() + 1.5, false)
        if (
            phase != Phase.TRACK &&
                !pearlFollow &&
                !((phase == Phase.AIM || phase == Phase.LAUNCH) &&
                    !boostPending &&
                    wings(p) >= 0 &&
                    checkNotNull(target).position().subtract(p.position()).horizontalDistance() > 6)
        )
            return
        // Avoid adding lateral drift to the two throws. Manual input always wins.
        if (
            rebound &&
                chain &&
                p.getDeltaMovement().y > 0 &&
                wantsAirPearl(
                    p,
                    checkNotNull(target).position().subtract(p.position()).horizontalDistance(),
                )
        )
            return
        // Brake before passing over the checkNotNull(target). The rotation manager corrects
        // camera-relative input.
        val offset: Vec3 =
            checkNotNull(target)
                .position()
                .add(checkNotNull(target).getDeltaMovement().scale(2.0))
                .subtract(p.position())
                .subtract(p.getDeltaMovement().scale(5.0))
        if (offset.horizontalDistance() < 0.45) return
        val yaw: Double = Math.toRadians(p.getYRot().toDouble())
        val forward: Double =
            (offset.z * Math.cos(yaw) - offset.x * Math.sin(yaw)) / offset.horizontalDistance()
        val left: Double =
            (offset.x * Math.cos(yaw) + offset.z * Math.sin(yaw)) / offset.horizontalDistance()
        event.directionalInput =
            DirectionalInput(forward > 0.38, forward < -0.38, left > 0.38, left < -0.38)
    }

    internal fun valid(e: LivingEntity?): Boolean {
        return e != null &&
            e.isAlive() &&
            !e.isRemoved() &&
            (!playersOnly.get() || e is Player) &&
            e.shouldBeAttacked()
    }

    private fun aim(p: LocalPlayer, rotation: Rotation) {
        if (!silent) {
            p.setYRot(rotation.yaw)
            p.setXRot(rotation.pitch)
        }
        RotationManager.setRotationTarget(
            RotationTarget(rotation),
            Priority.IMPORTANT_FOR_USAGE_3,
            this,
        )
    }

    internal fun reset(p: LocalPlayer?) {
        restoreChest(p)
        glideUsed = false
        if (p != null && mc.gameMode != null) releaseHand(p)
        if (p != null && mc.gameMode != null && p.containerMenu === p.inventoryMenu) {
            if (
                axeSource >= 0 &&
                    (p.getInventory().getItem(axeHotbar).`is`(ItemTags.AXES) ||
                        p.getInventory().getItem(axeHotbar).isEmpty())
            ) {
                swap(p, axeSource, axeHotbar)
            }
            restoreMace(p)
            if (
                borrowed >= 0 &&
                    (if (borrowedWeapon.isEmpty()) p.getInventory().getItem(heldSlot).isEmpty()
                    else p.getInventory().getItem(heldSlot).`is`(borrowedWeapon.getItem()))
            ) {
                swap(p, borrowed, heldSlot)
            }
            if (original >= 0 && p.getInventory().getSelectedSlot() == heldSlot) select(p, original)
        }
        borrowedWeapon = ItemStack.EMPTY
        axeHotbar = -1
        axeSource = axeHotbar
        maceHotbar = -1
        maceSource = maceHotbar
        jumpAt = maceSource
        borrowed = jumpAt
        heldSlot = borrowed
        original = heldSlot
        target = null
        flight = null
        directPearl = false
        closeBoost = false
        arrivalTick = -1
        pearlTargetSample = null
        highFlight = false
        boostThrowAt = -1
        windLaunchTick = -1
        windImpactY = Double.POSITIVE_INFINITY
        followJump = null
        pearlEye = null
        observedPearl = null
        pearlVelocity = null
        chargeSlot = -1
        nextStab = 0
        boostPending = false
        chaseAtApex = boostPending
        protectedFall = false
        airChargeThrown = false
        burstHit = airChargeThrown
        rebound = burstHit
        lastAirEye = null
        enter(Phase.READY)
    }

    override fun onDisabled() {
        reset(mc.player)
    }
}
