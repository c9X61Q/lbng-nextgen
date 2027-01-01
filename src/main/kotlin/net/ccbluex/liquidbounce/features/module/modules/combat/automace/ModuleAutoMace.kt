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
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.combat.Targets
import net.ccbluex.liquidbounce.utils.combat.TargetPriority
import net.ccbluex.liquidbounce.utils.combat.TargetSelector
import net.ccbluex.liquidbounce.utils.combat.CustomTargets
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import com.google.gson.JsonObject
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged

import net.ccbluex.liquidbounce.config.types.mapReadOnly
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.entity.useItem
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket
import net.minecraft.tags.ItemTags
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

object ModuleAutoMace : ClientModule("AutoMace", ModuleCategories.COMBAT) {
    internal const val PEARL_STRIKE_WINDOW: Int = 6

    internal val targetSelector = tree(object : TargetSelector(TargetPriority.DISTANCE) {
        private val customTargets = tree(CustomTargets(ModuleAutoMace, combat = true))

        override fun enemyConfiguration(): Set<Targets> = customTargets.combatTargets
    })
    internal val range by float("Range", 3f, 1f..5f, "m").mapReadOnly(Float::toDouble)
    internal val targetRange by float("TargetRange", 50f, 3f..50f, "m").mapReadOnly(Float::toDouble)
    internal val autoMove by boolean("AutoMove", true)
    internal val rotations = tree(RotationsValueGroup(this))
    internal val autoSwap by boolean("AutoSwap", true)
    internal val chain by boolean("WindBurstChain", true)
    internal val clutch by boolean("WindChargeClutch", true)
    internal val inventory by boolean("Inventory", true)
    internal enum class Technology(override val tag: String) : Tagged {
        GEOMETRY("Geometry"), NEURAL("NeuralNetwork")
    }

    private val arbitration = tree(ValueGroup("Arbitration"))
    internal val pursuitOrder by arbitration.enumChoice("PursuitOrder", PursuitOrder.DEFAULT, PursuitOrder.choices)
    internal val heightFollowUp by arbitration.boolean("HeightFollowUp", true)

    private val projectiles = tree(ValueGroup("Projectiles"))
    @JvmField val pearlBoost = projectiles.boolean("PearlBoost", false)
    private val altitude = projectiles.tree(object : ToggleableValueGroup(this, "AirborneBoost", false) {})
    @JvmField val highAltitude = altitude.enabledValue
    internal val climbTriggerDistance by altitude.float("TriggerDistance", 8f, 1f..16f, "m").mapReadOnly(Float::toDouble)
    @JvmField val airPearlStrike = altitude.boolean("AirPearlStrike", false)
    internal val pearlApproach by projectiles.boolean("PearlApproach", false)
    internal val projectileTechnology by projectiles.enumChoice("Technology", Technology.NEURAL)

    private val elytra = tree(ValueGroup("Elytra"))
    @JvmField val elytraChase = elytra.boolean("ElytraChase", false)
    internal val elytraTechnology by elytra.enumChoice("Technology", Technology.NEURAL)

    private val weapons = tree(ValueGroup("Weapons"))
    @JvmField val shieldSmash = weapons.boolean("ShieldSmash", false)
    private val spear = weapons.tree(object : ToggleableValueGroup(this, "SpearChase", false) {})
    @JvmField val spearChase = spear.enabledValue
    internal val spearTechnology by spear.enumChoice("Technology", Technology.GEOMETRY)
    internal val lungeDelay by spear.int("FollowUpDelay", 250, 0..500, "ms")

    override fun prepareDeserialize(config: JsonObject) = migrateAutoMaceSettings(config)

    internal enum class Phase {
        READY,
        AIM,
        HOP,
        APPROACH,
        LAUNCH,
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
    internal var pearlRelayTarget: Vec3? = null
    internal var arrivalTick: Int = -1
    internal val CHEST_SLOT: Int = InventoryMenu.ARMOR_SLOT_START + 1
    internal var chestSource: Int = -1
    internal var savedChest: ItemStack = ItemStack.EMPTY
    internal var startedWithElytra = false
    internal var stowedElytra: ItemStack = ItemStack.EMPTY
    internal var glideUsed: Boolean = false
    internal var rebound: Boolean = false
    internal var burstHit: Boolean = false
    internal var airChargeThrown: Boolean = false
    internal var lastAirEye: Vec3? = null
    internal var flight: AutoMaceFlightPlan? = null
    internal var climbTarget: Vec3? = null
    internal var climbFireAt: Int = 0
    internal var pearlEye: Vec3? = null
    internal var pearlVelocity: Vec3? = null
    internal var observedPearl: ThrownEnderpearl? = null
    internal var pearlAt: Int = 0
    internal var followJump: AutoMaceFlightPlan.JumpShot? = null
    internal var launchY: Double = 0.0
    internal var windImpactY: Double = Double.POSITIVE_INFINITY
    internal var windLaunchTick: Int = -1
    internal var chargeSlot: Int = -1
    internal val stagedProjectiles = mutableListOf<AutoMaceStagedProjectile>()
    internal var nextStab: Int = 0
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
    internal var protectedFall: Boolean = false
    internal var isAimingProjectile = false
    internal var isAimingClutch = false
    internal var healthBeforeHit: Float = 0f

    @Suppress("unused")
    private val combatHandler = handler<RotationUpdateEvent> { tick() }
    @Suppress("unused")
    private val movementHandler = handler<MovementInputEvent> { event -> mc.player?.let { move(it, event) } }
    @Suppress("unused")
    private val worldHandler = handler<WorldChangeEvent> { reset(null) }
    @Suppress("unused")
    private val teleportHandler =
        handler<PacketEvent> { event ->
            if (
                event.origin == TransferOrigin.OUTGOING &&
                    !event.isCancelled &&
                    event.packet is ServerboundAcceptTeleportationPacket &&
                    (phase == Phase.STRIKE_PEARL || phase == Phase.TELEPORT && climbTarget != null) &&
                    arrivalTick < 0
            ) {
                val p = mc.player ?: return@handler
                val plan = flight ?: return@handler
                val origin = pearlEye ?: return@handler
                val velocity = pearlVelocity ?: return@handler
                val landing = origin.add(position(velocity, plan.tick - 1))
                if (p.position().distanceToSqr(landing) <= 9) arrivalTick = ticks
            }
        }

    val ownsHotbar: Boolean get() = running && heldSlot >= 0

    internal fun enter(next: Phase) {
        phase = next
        ticks = 0
    }

    internal fun inRange(
        p: LocalPlayer,
        entity: LivingEntity,
        radius: Double,
        airborne: Boolean,
    ): Boolean {
        if (!airborne) {
            return entity.getBoundingBox().distanceToSqr(p.getEyePosition()) <= radius * radius
        }
        return entity.getY() <= p.getY() + 2 &&
            entity.position().subtract(p.position()).horizontalDistance() <= radius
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
        if (InventoryManager.isInventoryOpen) {
            isAimingProjectile = true
            return false
        }
        if (slot in Inventory.SELECTION_SIZE..<Inventory.INVENTORY_SIZE) {
            isAimingProjectile = stageProjectile(p, slot)
            return false
        }
        val direction = rotation.normalize()
        isAimingProjectile = !aimProjectile(direction)
        if (isAimingProjectile) return false
        return useProjectile(p, slot, RotationManager.actualServerRotation)
    }

    internal fun useProjectile(p: LocalPlayer, slot: Int, rotation: Rotation): Boolean {
        if (InventoryManager.isInventoryOpen) return false
        val hand =
            (if (slot == Inventory.SLOT_OFFHAND) HotbarItemSlot.OFFHAND else HotbarItemSlot.SLOT_0)
                .useHand
        val use: () -> Boolean = {
            useItem(hand, rotation.yaw, rotation.pitch, SwingMode.DO_NOT_HIDE) is
                InteractionResult.Success
        }
        return if (slot == Inventory.SLOT_OFFHAND) use() else withItem(p, slot, use)
    }

    internal fun canJumpAgain(p: LocalPlayer): Boolean {
        return autoMove &&
            !p.isShiftKeyDown() &&
            p.getDeltaMovement().horizontalDistanceSqr() <= 0.0004 &&
            !DirectionalInput(mc.options).isMoving &&
            Math.abs(p.getJumpPower() - LivingEntity.BASE_JUMP_POWER) < 0.001
    }

    internal fun valid(e: LivingEntity?): Boolean {
        return e != null &&
            e.isAlive() &&
            !e.isRemoved() &&
            targetSelector.validate(e)
    }

    internal fun reset(p: LocalPlayer?) {
        restoreChest(p, reset = true)
        glideUsed = false
        isAimingProjectile = false
        isAimingClutch = false
        if (p != null && mc.gameMode != null) {
            restoreEquipment(p)
        }
        stagedProjectiles.clear()
        SilentHotbar.resetSlot(this)
        if (p != null) mc.gameMode?.ensureHasSentCarriedItem()
        borrowedWeapon = ItemStack.EMPTY
        axeHotbar = -1
        axeSource = -1
        maceHotbar = -1
        maceSource = -1
        jumpAt = -1
        borrowed = -1
        heldSlot = -1
        original = -1
        target = null
        flight = null
        pearlRelayTarget = null
        closeBoost = false
        arrivalTick = -1
        climbTarget = null
        climbFireAt = 0
        windLaunchTick = -1
        windImpactY = Double.POSITIVE_INFINITY
        followJump = null
        pearlEye = null
        observedPearl = null
        pearlVelocity = null
        chargeSlot = -1
        nextStab = 0
        chaseAtApex = false
        protectedFall = false
        airChargeThrown = false
        burstHit = false
        rebound = false
        lastAirEye = null
        enter(Phase.READY)
    }

    private fun restoreEquipment(p: LocalPlayer) {
        releaseHand(p)
        if (p.containerMenu !== p.inventoryMenu) return
        val inventory = p.inventory
        if (axeSource >= 0) {
            val axe = inventory.getItem(axeHotbar)
            if (axe.`is`(ItemTags.AXES) || axe.isEmpty) swap(p, axeSource, axeHotbar)
        }
        if (canRestoreMace(p)) swap(p, maceSource, maceHotbar)
        if (borrowed >= 0) {
            val current = inventory.getItem(heldSlot)
            val matching = if (borrowedWeapon.isEmpty) current.isEmpty else current.`is`(borrowedWeapon.item)
            if (matching) swap(p, borrowed, heldSlot)
        }
        for (staged in stagedProjectiles.asReversed()) {
            if (staged.canRestore(p)) swap(p, staged.source, staged.hotbar)
        }
        if (original >= 0 && inventory.selectedSlot == heldSlot) select(p, original)
    }

    override fun onDisabled() {
        reset(mc.player)
    }
}
