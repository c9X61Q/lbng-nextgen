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
package net.ccbluex.liquidbounce.features.module.modules.combat;

import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.events.MovementInputEvent;
import net.ccbluex.liquidbounce.event.events.PacketEvent;
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent;
import net.ccbluex.liquidbounce.event.events.TransferOrigin;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.combat.CombatExtensionsKt;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.item.EnchantmentUtilsKt;
import net.ccbluex.liquidbounce.utils.item.ItemExtensionsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.math.BoxExtensionsKt;
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class ModuleAutoMace extends ClientModule {
    public static final ModuleAutoMace INSTANCE = new ModuleAutoMace();
    private static final int PEARL_STRIKE_WINDOW = 6;

    private record PearlTargetSample(LivingEntity entity, Vec3 position, int tick, boolean observedUpdate, Vec3 velocity) {}

    private final RangedValue<Float> range = floating("Range", 3f, 1f, 5f, "m");
    private final RangedValue<Float> targetRange = floating("TargetRange", 50f, 3f, 50f, "m");
    private final Value<Boolean> autoMove = bool("AutoMove", true);
    private final Value<Boolean> silent = bool("SilentRotation", true);
    private final Value<Boolean> autoSwap = bool("AutoSwap", true);
    public final Value<Boolean> shieldSmash = bool("ShieldSmash", false);
    private final Value<Boolean> chain = bool("WindBurstChain", true);
    private final Value<Boolean> clutch = bool("WindChargeClutch", true);
    private final Value<Boolean> inventory = bool("Inventory", true);
    public final Value<Boolean> playersOnly = bool("PlayersOnly", true);
    public final Value<Boolean> spearChase = bool("SpearChase", false);
    public final Value<Boolean> elytraChase = bool("ElytraChase", false);
    public final Value<Boolean> airPearlStrike = bool("AirPearlStrike", false);
    public final Value<Boolean> pearlBoost = bool("PearlBoost", false);
    public final Value<Boolean> highAltitude = bool("HighAltitude", false);

    private enum Phase { READY, AIM, HOP, APPROACH, LAUNCH, BOOST, WIND_FOLLOW, TELEPORT, AIR_PEARL, STRIKE_PEARL, TRACK, GLIDE, SHIELD_SMASH, HIT, LAND, RECOVER }
    private boolean closeBoost;
    private int arrivalTick = -1;
    private PearlTargetSample pearlTargetSample;
    private static final int CHEST_SLOT = InventoryMenu.ARMOR_SLOT_START + 1;
    private int chestSource = -1;
    private ItemStack savedChest = ItemStack.EMPTY;
    private boolean glideUsed;
    private boolean rebound;
    private boolean burstHit;
    private boolean airChargeThrown;
    private Vec3 lastAirEye;
    private MaceFlightPlan flight;
    private boolean directPearl;
    private boolean highFlight;
    private Vec3 pearlEye;
    private Vec3 pearlVelocity;
    private ThrownEnderpearl observedPearl;
    private int pearlAt;
    private int boostThrowAt = -1;
    private MaceFlightPlan.JumpShot followJump;
    private double launchY;
    private double windImpactY = Double.POSITIVE_INFINITY;
    private int windLaunchTick = -1;
    private boolean boostPending;
    private int chargeSlot = -1;
    private int nextStab;
    private boolean chaseAtApex;
    private Phase phase = Phase.READY;
    private LivingEntity target;
    private int ticks;
    private int original = -1;
    private int heldSlot = -1;
    private ItemStack borrowedWeapon = ItemStack.EMPTY;
    private int borrowed = -1;
    private int maceSource = -1;
    private int maceHotbar = -1;
    private int axeSource = -1;
    private int axeHotbar = -1;
    private double peakY;
    private int jumpAt = -1;
    private boolean protectedFall;
    private float healthBeforeHit;

    private ModuleAutoMace() {
        super("AutoMace", ModuleCategories.COMBAT);
        on(RotationUpdateEvent.class, e -> tick());
        on(MovementInputEvent.class, this::move);
        on(WorldChangeEvent.class, e -> reset(null));
        on(PacketEvent.class, event -> {
            // Vanilla sends the acknowledgement after applying the position and any relative flags.
            if (event.getOrigin() == TransferOrigin.OUTGOING && !event.isCancelled()
                && event.getPacket() instanceof ServerboundAcceptTeleportationPacket
                && phase == Phase.STRIKE_PEARL && arrivalTick < 0 && getMc().player != null) {
                Vec3 landing = pearlEye.add(MaceFlightPlan.position(pearlVelocity, flight.tick() - 1));
                if (getMc().player.position().distanceToSqr(landing) <= 9) arrivalTick = ticks;
            }
        });
    }

    public boolean ownsHotbar() {
        return getRunning() && heldSlot >= 0;
    }

    private void enter(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void tick() {
        LocalPlayer p = getMc().player;
        if (p == null || getMc().gameMode == null || !p.isAlive() || p.isSpectator() || p.isPassenger()
            || p.getAbilities().flying || p.isFallFlying() && phase != Phase.GLIDE || p.isInWater() || p.isInLava()
            || p.containerMenu != p.inventoryMenu || getMc().gui.screen() != null || p.isUsingItem()
            || heldSlot >= 0 && p.getInventory().getSelectedSlot() != (chargeSlot >= 0 ? chargeSlot : heldSlot)
            || chargeSlot >= 0 && phase != Phase.SHIELD_SMASH && !p.getMainHandItem().isEmpty() && !fastItem(p.getMainHandItem())) {
            reset(p);
            return;
        }
        ticks++;
        if (phase == Phase.STRIKE_PEARL) {
            finishPearlStrike(p);
            return;
        }
        if (phase == Phase.GLIDE) {
            if (continueGlide(p)) return;
            restoreChest(p);
            enter(Phase.TRACK);
        }
        if (phase == Phase.SHIELD_SMASH) {
            // The axe already swung. Only the original target gets one follow-up, even if it lowered the shield.
            if (shieldSmash.get() && valid(target) && p.getMainHandItem().is(Items.MACE)
                && canStrike(p, p.entityInteractionRange())) {
                if (attackMace(p, chargeSlot)) return;
            }
            releaseHand(p);
            enter(Phase.RECOVER);
            if (p.onGround()) reset(p);
            else protect(p);
            return;
        }
        if (phase == Phase.READY) {
            if (airPearlStrike.get() && availablePearl(p) >= 0 && mace(p) >= 0) {
                double radius = targetRange.get();
                LivingEntity above = p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(radius),
                    e -> valid(e) && elevated(p, e) && p.hasLineOfSight(e))
                    .stream().min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
                if (above != null && throwAtTarget(p, above)) return;
            }
            boolean chase = spear(p) >= 0 || wings(p) >= 0;
            boolean pair = pearl(p) >= 0;
            if (p.onGround()) {
                if (charge(p) < 0 || !p.level().noCollision(p, p.getBoundingBox().expandTowards(0, 4, 0))) return;
            } else if (!chase) return;
            double r = chase || pair ? Math.max(targetRange.get(), range.get()) : range.get();
            target = p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r, Math.max(32, r), r),
                e -> valid(e) && inRange(p, e, r, !p.onGround()) && p.hasLineOfSight(e))
                .stream().min(Comparator.comparingDouble(e -> p.distanceToSqr(e))).orElse(null);
            if (target == null) return;
            if (!p.onGround()) {
                int weapon = weapon(p);
                if (weapon < 0 || mace(p) < 0) return;
                equip(p, weapon);
                peakY = p.getY() + p.fallDistance;
                enter(Phase.TRACK);
            } else {
                enter(Phase.AIM);
            }
        }
        if (phase == Phase.AIM) {
            int weapon = weapon(p);
            int charge = charge(p);
            int pearl = pearl(p);
            boolean glider = wings(p) >= 0;
            boolean extended = spear(p) >= 0 || pearl >= 0 || glider;
            if (!p.onGround() || ticks > 6 || !valid(target) || !p.hasLineOfSight(target)
                || !inRange(p, target, extended ? Math.max(range.get(), targetRange.get()) : range.get(), false)
                || charge < 0 || weapon < 0 || mace(p) < 0) {
                reset(p);
                return;
            }
            launchY = p.getY();
            double gap = target.position().subtract(p.position()).horizontalDistance();
            // If forward movement alone will close the gap during ascent,
            // save the pearl, its cooldown and the teleport damage.
            boolean closing = autoMove.get() && gap < 7 && target.position().subtract(p.position())
                .subtract(movement(p).scale(14)).horizontalDistance() <= p.entityInteractionRange();
            highFlight = pearl >= 0 && highAltitude.get();
            closeBoost = !highFlight && pearl >= 0 && inRange(p, target, p.entityInteractionRange(), false);
            if (!highFlight && !closeBoost && (glider || inRange(p, target, range.get(), false) || closing || spear(p) >= 0 && gap <= 8)) {
                pearl = -1;
            }
            boolean canBoost = pearl >= 0 && chargeCount(p) >= 2
                && p.level().noCollision(p, p.getBoundingBox().expandTowards(0, 30, 0));
            if (pearl >= 0 && (!highFlight || !canBoost
                && p.level().noCollision(p, p.getBoundingBox().expandTowards(0, 16, 0)))) {
                if (startPearl(p, pearl)) {
                    equip(p, weapon);
                    return;
                } else if (closeBoost) {
                    closeBoost = false;
                    canBoost = false;
                } else if (!highFlight && gap > 40 && canJumpAgain(p)) {
                    // A late release during a normal jump extends a low arc
                    // beyond the standing throw's range without a wind launch.
                    jumpAt = p.tickCount + 1;
                    enter(Phase.HOP);
                    return;
                }
            }
            boostPending = canBoost;
            if (!closing && !boostPending && !glider && spear(p) < 0 && !inRange(p, target, range.get(), false)) {
                reset(p);
                return;
            }
            // Build forward momentum before the vertical launch. An upward glide alone turns slowly.
            if (glider && !boostPending && autoMove.get() && gap > 6 && ticks < 3 && movement(p).horizontalDistance() < .15) {
                return;
            }
            Rotation down = new Rotation(p.getYRot(), 90).normalize();
            aim(p, down);
            if (RotationManager.INSTANCE.getServerRotation().directionAngleTo(down) > 2f) return;
            if (!useProjectile(p, charge, down)) {
                reset(p);
                return;
            }
            equip(p, weapon);
            // Jump while the charge travels from eye height to the floor.
            windLaunchTick = p.tickCount;
            jumpAt = p.tickCount + 1;
            enter(Phase.LAUNCH);
            return;
        }
        if (phase == Phase.HOP) {
            int pearl = pearl(p);
            int weapon = weapon(p);
            if (!valid(target) || !p.hasLineOfSight(target) || pearl < 0 || weapon < 0
                || charge(p) < 0 || mace(p) < 0 || ticks > 7 || !canJumpAgain(p)) {
                reset(p);
            } else if (!p.onGround() && movement(p).y <= .17 && movement(p).y > 0) {
                if (startPearl(p, pearl)) equip(p, weapon);
                else reset(p);
            }
            return;
        }
        if (phase == Phase.APPROACH) {
            // Let the server finish the teleport before using a ground charge.
            // READY rechecks target, floor, inventory and available headroom.
            if ((p.onGround() && MaceFlightPlan.arrived(p.getEyePosition(), pearlEye, flight.destination()))
                || ticks > flight.tick() + 20) {
                reset(p);
            }
            return;
        }
        // The charge explodes after the jump starts. Record the foot position at
        // the impulse, before the first boosted step, not the eventual apex.
        if (windLaunchTick >= 0 && p.tickCount - windLaunchTick <= 6
            && p.getDeltaMovement().y > .45 && p.getY() < launchY + 3) {
            windImpactY = p.getY();
            windLaunchTick = -1;
        }
        if (phase == Phase.LAUNCH) {
            if (p.onGround()) {
                if (ticks > 6) reset(p);
                return;
            }
            peakY = p.getY();
            chaseAtApex = true;
            enter(boostPending ? Phase.BOOST : Phase.TRACK);
        }
        if (phase == Phase.BOOST || phase == Phase.WIND_FOLLOW || phase == Phase.TELEPORT) {
            if (updateFlight(p)) return;
        }
        if (phase == Phase.AIR_PEARL && updateAirPearl(p)) return;
        // A correction may report ground for a tick before the rebound arrives.
        boolean pendingBurst = burstHit && (phase == Phase.HIT || phase == Phase.LAND) && ticks <= 4;
        if (p.onGround() && pendingBurst && p.getDeltaMovement().y <= .1) return;
        if ((p.onGround() && !pendingBurst) || ticks > 100) {
            reset(p);
            return;
        }
        if (phase == Phase.HIT || phase == Phase.LAND) {
            if (p.getDeltaMovement().y > 0.1) {
                windImpactY = Double.POSITIVE_INFINITY;
                peakY = p.getY();
                chaseAtApex = true;
                rebound = burstHit && chain.get();
                glideUsed = false;
                if (rebound) selectNextTarget(p);
                enter(rebound && target != null ? Phase.TRACK : Phase.RECOVER);
            } else if (phase == Phase.HIT && ticks >= 3) {
                // A successful plain smash cancels the fall. Do not spend the next launch
                // charge on a clutch just because the local fall distance is still large.
                enter(target.getHealth() + target.getAbsorptionAmount() < healthBeforeHit
                    ? Phase.LAND : Phase.RECOVER);
            }
        }
        peakY = Math.max(peakY, p.getY());
        if (rebound && !protectedFall && chain.get() && (phase == Phase.TRACK || phase == Phase.RECOVER)
            && (!valid(target) || !inRange(p, target, targetRange.get(), true) || !p.hasLineOfSight(target))) {
            selectNextTarget(p);
            if (target != null && phase == Phase.RECOVER) enter(Phase.TRACK);
        }
        if (phase == Phase.TRACK) {
            if (!valid(target) || target.position().subtract(p.position()).horizontalDistance() > targetRange.get()) {
                releaseHand(p);
                enter(Phase.RECOVER);
            } else {
                double reach = p.entityInteractionRange();
                if (airPearlStrike.get() && elevated(p, target) && throwAtTarget(p, target)) return;
                if (startGlide(p, reach)) return;
                aimForStrike(p, reach);
                // A rebound can leave the previous descent in the client's fallDistance.
                double fall = Math.min(p.fallDistance, peakY - p.getY());
                if (chaseAtApex && p.getDeltaMovement().y <= .12) chaseAtApex = false;
                boolean canHit = p.getDeltaMovement().y < 0 && fall > 1.5 && canStrike(p, reach);
                if (!canHit) {
                    if (rebound && chain.get() && tryAirPearl(p, reach)) return;
                    if (!canStillSmash(p, reach)) protect(p);
                    if (protectedFall || tryLunge(p, reach)) return;
                }
                int slot = autoSwap.get() ? prepareMace(p, fall) : heldSlot;
                int axe = shieldSmash.get() && target.isBlocking() && target.getUseItem().is(Items.SHIELD)
                    && slot >= 0 && p.getInventory().getItem(slot).is(Items.MACE) ? prepareAxe(p, slot) : -1;
                if (axe >= 0) {
                    if (canHit) {
                        breakShield(p, axe, slot);
                        return;
                    }
                    if (chargeSlot < 0) {
                        chargeSlot = fastHotbar(p, true);
                        if (chargeSlot >= 0) select(p, chargeSlot);
                    }
                } else {
                    prepareSmashHand(p, reach, p.getAttackStrengthScale(.5f));
                    if (canHit && attackMace(p, slot)) return;
                }
                if (p.getDeltaMovement().y < 0 && p.getY() < target.getY() + 1.5 && !p.hasLineOfSight(target)) {
                    enter(Phase.RECOVER);
                }
            }
        }
        if (phase == Phase.RECOVER) {
            protect(p);
        }
    }

    private void aimForStrike(LocalPlayer p, double reach) {
        // RotationUpdateEvent runs before movement. Aim from the next eye position on descent.
        Vec3 eye = p.getEyePosition();
        if (p.getDeltaMovement().y < 0) eye = eye.add(p.getDeltaMovement());
        aimForStrike(p, reach, eye);
    }

    private void aimForStrike(LocalPlayer p, double reach, Vec3 eye) {
        aimForStrike(p, reach, eye, target.getBoundingBox());
    }

    private void aimForStrike(LocalPlayer p, double reach, Vec3 eye, AABB box) {
        Vec3 point = box.getCenter();
        if (eye.distanceToSqr(point) > reach * reach) {
            // Aim inside the near face when the centre is still out of reach.
            Vec3 near = BoxExtensionsKt.getNearestPoint(box, eye);
            double clearance = reach - eye.distanceTo(near);
            point = near.lerp(point, Math.clamp(clearance / near.distanceTo(point), .05, 1.0));
        }
        aim(p, Rotation.lookingAt(point, eye));
    }

    private boolean canStrike(LocalPlayer p, double reach) {
        return canStrike(p, reach, target.getBoundingBox());
    }

    private boolean canStrike(LocalPlayer p, double reach, AABB box) {
        // A requested rotation hasn't taken effect yet. Validate the current ray for each swing.
        Vec3 eye = p.getEyePosition();
        if (box.contains(eye)) return true;
        if (box.distanceToSqr(eye) > reach * reach) return false;
        Rotation look = RotationManager.INSTANCE.getActualServerRotation();
        Vec3 end = eye.add(Vec3.directionFromRotation(look.pitch(), look.yaw()).scale(reach));
        Vec3 hit = box.clip(eye, end).orElse(null);
        return hit != null && p.level().clip(new ClipContext(eye, hit, ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    private void breakShield(LocalPlayer p, int axe, int mace) {
        // Go directly from axe to mace. Never reselect the charging item between the attacks.
        select(p, axe);
        chargeSlot = -1;
        if (!CombatExtensionsKt.attackEntity(target, SwingMode.DO_NOT_HIDE)) {
            select(p, heldSlot);
            enter(Phase.RECOVER);
            return;
        }
        if (mace >= 9) {
            // prepareMace found no spare slot. Borrow a non-primary slot until normal restoration.
            maceSource = mace;
            maceHotbar = (heldSlot + 1) % 9;
            if (maceHotbar == axeHotbar) maceHotbar = (maceHotbar + 1) % 9;
            swap(p, maceSource, maceHotbar);
            mace = maceHotbar;
        }
        chargeSlot = mace;
        select(p, mace);
        enter(Phase.SHIELD_SMASH);
    }

    private boolean attackMace(LocalPlayer p, int slot) {
        if (slot < 0 || !p.getInventory().getItem(slot).is(Items.MACE)) return false;
        healthBeforeHit = target.getHealth() + target.getAbsorptionAmount();
        boolean burst = EnchantmentUtilsKt.getEnchantment(p.getInventory().getItem(slot), Enchantments.WIND_BURST) > 0;
        BooleanSupplier swing = () -> CombatExtensionsKt.attackEntity(target, SwingMode.DO_NOT_HIDE);
        boolean attacked = phase == Phase.SHIELD_SMASH ? swing.getAsBoolean() : withItem(p, slot, swing);
        if (!attacked) return false;
        releaseHand(p);
        burstHit = burst;
        enter(Phase.HIT);
        return true;
    }

    private void selectNextTarget(LocalPlayer p) {
        releaseHand(p);
        double radius = targetRange.get();
        boolean hasPearl = pearl(p) >= 0 && charge(p) >= 0;
        double pursuit = hasPearl || wings(p) >= 0 ? radius : Math.min(radius, spear(p) >= 0 ? 18 : 8);
        LivingEntity previous = target;
        target = p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(pursuit, 50, pursuit),
            e -> e != previous && valid(e) && inRange(p, e, pursuit, true) && p.hasLineOfSight(e))
            .stream().min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
        if (target == null && valid(previous) && inRange(p, previous, radius, true) && p.hasLineOfSight(previous)) {
            target = previous;
        }
    }

    private boolean canStillSmash(LocalPlayer p, double reach) {
        if (!p.hasLineOfSight(target)) return false;
        Vec3 eye = p.getEyePosition();
        Vec3 velocity = p.getDeltaMovement();
        for (int t = 1; t <= 5; t++) {
            eye = eye.add(velocity);
            if (eye.y <= target.getY() + p.getEyeHeight()) break;
            if (target.getBoundingBox().distanceToSqr(eye) < reach * reach) return true;
            velocity = MaceFlightPlan.nextMotion(velocity, false);
        }
        return false;
    }

    private boolean inRange(LocalPlayer p, LivingEntity entity, double radius, boolean airborne) {
        if (!airborne) return entity.getBoundingBox().distanceToSqr(p.getEyePosition()) <= radius * radius;
        return entity.getY() <= p.getY() + 2 && entity.position().subtract(p.position()).horizontalDistance() <= radius;
    }

    private int weapon(LocalPlayer p) {
        if (!autoSwap.get()) return mace(p);
        int sword = find(p, s -> s.is(ItemTags.SWORDS));
        if (sword >= 0) return sword;
        int fast = fastHotbar(p);
        if (fast >= 0) return fast;
        int item = find(p, ModuleAutoMace::fastItem);
        if (item >= 0) return item;
        int spare = find(p, ItemStack::isEmpty);
        return spare >= 0 ? spare : mace(p);
    }

    private static boolean fastItem(ItemStack item) {
        return (item.getItem() instanceof BlockItem || item.has(DataComponents.FOOD))
            && ItemExtensionsKt.getAttackSpeed(item) >= ItemExtensionsKt.getAttackSpeed(ItemStack.EMPTY);
    }

    private int fastHotbar(LocalPlayer p) {
        return fastHotbar(p, false);
    }

    private int fastHotbar(LocalPlayer p, boolean preferFood) {
        int block = -1;
        int food = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (stack.isEmpty()) return i;
            if ((preferFood ? food : block) >= 0 || !fastItem(stack)) continue;
            if (stack.has(DataComponents.FOOD) && food < 0) food = i;
            if (stack.getItem() instanceof BlockItem && block < 0) block = i;
        }
        if (preferFood && food >= 0) return food;
        return block >= 0 ? block : food;
    }

    private void prepareSmashHand(LocalPlayer p, double reach, float swordCharge) {
        if (!autoSwap.get() || !p.getInventory().getItem(heldSlot).is(ItemTags.SWORDS)) {
            releaseHand(p);
            return;
        }
        // Earliest tick at which the descending eye can reach the top of the hitbox.
        double height = p.getEyeY() - target.getBoundingBox().maxY - reach;
        double vy = p.getDeltaMovement().y;
        int remaining = 0;
        while ((height > 0 || vy > 0) && remaining < 60) {
            height += vy;
            vy = (vy - .08) * .98;
            remaining++;
        }
        double swordDelay = 20 / ItemExtensionsKt.getAttackSpeed(p.getInventory().getItem(heldSlot));
        double emptyDelay = 20 / ItemExtensionsKt.getAttackSpeed(ItemStack.EMPTY);
        if (!MaceFlightPlan.preferEmpty(remaining, swordDelay, emptyDelay, swordCharge, chargeSlot >= 0)) {
            releaseHand(p);
        } else if (chargeSlot < 0) {
            chargeSlot = fastHotbar(p);
            if (chargeSlot >= 0) select(p, chargeSlot);
        }
    }

    private void equip(LocalPlayer p, int weapon) {
        original = p.getInventory().getSelectedSlot();
        heldSlot = weapon < 9 ? weapon : original;
        if (weapon >= 9) {
            borrowed = weapon;
            borrowedWeapon = p.getInventory().getItem(weapon).copy();
            swap(p, borrowed, heldSlot);
        }
        // Starting mid-fall, selecting a fresh sword for even one tick would discard
        // an already charged hand. Decide before sending the first slot change.
        if (!p.onGround() && weapon != original && autoSwap.get()) {
            if (p.getInventory().getItem(original).isEmpty() || fastHotbar(p) == original) {
                chargeSlot = original;
            }
            prepareSmashHand(p, p.entityInteractionRange(), 0);
        }
        if (chargeSlot < 0) select(p, heldSlot);
    }

    private int chargeCount(LocalPlayer p) {
        int count = p.getOffhandItem().is(Items.WIND_CHARGE) ? p.getOffhandItem().getCount() : 0;
        for (int i = 0; i < (inventory.get() ? 36 : 9) && count < 2; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (stack.is(Items.WIND_CHARGE)) count += stack.getCount();
        }
        return count;
    }

    private int pearl(LocalPlayer p) {
        return pearlBoost.get() || highAltitude.get() ? availablePearl(p) : -1;
    }

    private int availablePearl(LocalPlayer p) {
        if (p.getHealth() + p.getAbsorptionAmount() <= 5
            || p.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance())) return -1;
        return p.getOffhandItem().is(Items.ENDER_PEARL) ? 40 : find(p, s -> s.is(Items.ENDER_PEARL));
    }

    private boolean elevated(LocalPlayer p, LivingEntity e) {
        return !e.onGround() && e.getY() > p.getY() && p.distanceToSqr(e) <= targetRange.get() * targetRange.get();
    }

    private boolean throwAtTarget(LocalPlayer p, LivingEntity enemy) {
        int slot = availablePearl(p);
        if (slot < 0 || !p.hasLineOfSight(enemy)) return false;
        Vec3 eye = p.getEyePosition();
        Vec3 inherited = movement(p);
        boolean remotePlayer = enemy instanceof Player;
        Vec3 reported = reportedPosition(enemy);
        boolean ballistic = !enemy.isNoGravity() && !enemy.isFallFlying() && !enemy.isInLiquid()
            && !enemy.isPassenger() && !(enemy instanceof Player player && player.getAbilities().flying);
        double gravity = ballistic ? enemy.getGravity() : 0;
        Vec3 velocity = remotePlayer ? samplePearlTarget(p, enemy, reported, gravity) : enemy.getDeltaMovement();
        if (velocity == null) return true; // Wait briefly for a usable interval before committing a pearl.
        var box = enemy.getBoundingBox().move(reported.subtract(enemy.position()).subtract(eye));
        var info = p.connection.getPlayerInfo(p.getUUID());
        // The server keeps moving the target while the snapshot is delivered and the throw is processed.
        int leadTicks = 2 + (info == null ? 0 : Math.clamp(Math.round(info.getLatency() / 50f), 0, 3));
        if (remotePlayer && velocity.lengthSqr() > 0) leadTicks += Math.clamp(p.tickCount - pearlTargetSample.tick(), 0, 2);
        var plan = MaceFlightPlan.directHit(new MaceFlightPlan.TargetStep(box, velocity), inherited, leadTicks,
            p.getEyeHeight(), p.entityInteractionRange(), step -> {
            Vec3 moved = Entity.collideBoundingBox(enemy, step.motion(), step.box().move(eye), p.level(), List.of());
            Vec3 motion = new Vec3(
                moved.x == step.motion().x ? moved.x : 0,
                moved.y == step.motion().y ? moved.y : 0,
                moved.z == step.motion().z ? moved.z : 0
            );
            if (ballistic) {
                Vec3 next = MaceFlightPlan.airMotion(motion, gravity);
                // Air strafe input can keep a player's horizontal speed steady.
                motion = remotePlayer ? new Vec3(motion.x, next.y, motion.z) : next;
            }
            return new MaceFlightPlan.TargetStep(step.box().move(moved), motion);
        });
        if (plan == null || !launchPearl(p, slot, plan, inherited, Phase.STRIKE_PEARL)) return false;
        target = enemy;
        arrivalTick = -1;
        releaseHand(p);
        int fast = autoSwap.get() ? fastHotbar(p) : -1;
        if (fast < 0 && autoSwap.get()) fast = find(p, ModuleAutoMace::fastItem);
        if (heldSlot < 0) equip(p, fast >= 0 ? fast : mace(p));
        else if (fast >= 0 && fast < 9) {
            chargeSlot = fast;
            select(p, fast);
        }
        return true;
    }

    private Vec3 reportedPosition(LivingEntity enemy) {
        var interpolation = enemy.getInterpolation().target();
        return enemy.isInterpolating() && interpolation != null ? interpolation.position() : enemy.position();
    }

    private Vec3 samplePearlTarget(LocalPlayer p, LivingEntity enemy, Vec3 reported, double gravity) {
        var previous = pearlTargetSample;
        int now = p.tickCount;
        if (previous == null || previous.entity() != enemy || now - previous.tick() > 6) {
            pearlTargetSample = new PearlTargetSample(enemy, reported, now, false, null);
            return null;
        }
        int age = now - previous.tick();
        if (reported.equals(previous.position())) {
            // Repeated render ticks are not new movement updates.
            if (age < 4) return previous.velocity();
            return Vec3.ZERO;
        }
        Vec3 change = reported.subtract(previous.position());
        Vec3 velocity = null;
        if (previous.observedUpdate() && age > 0 && change.lengthSqr() <= 9 * age * age) {
            velocity = MaceFlightPlan.velocityAfterSample(change, age, gravity);
        }
        pearlTargetSample = new PearlTargetSample(enemy, reported, now, true, velocity);
        return velocity;
    }

    private void finishPearlStrike(LocalPlayer p) {
        if (!airPearlStrike.get() || !valid(target)
            || (arrivalTick < 0 ? ticks > flight.tick() + 12 : ticks - arrivalTick > PEARL_STRIKE_WINDOW)) {
            reset(p);
            return;
        }
        if (arrivalTick < 0) return;
        // A direct pearl resets fall distance. Swing once after arrival without waiting for a smash.
        peakY = p.getY();
        windImpactY = Double.POSITIVE_INFINITY;
        double reach = p.entityInteractionRange();
        AABB box = target.getBoundingBox().move(reportedPosition(target).subtract(target.position()));
        aimForStrike(p, reach, p.getEyePosition(), box);
        if (canStrike(p, reach, box)) {
            int slot = autoSwap.get() ? prepareMace(p, 0) : heldSlot;
            if (!attackMace(p, slot)) reset(p);
        }
    }

    private Vec3 movement(LocalPlayer p) {
        Vec3 delta = p.position().subtract(p.oldPosition());
        return p.onGround() ? new Vec3(delta.x, 0, delta.z) : delta;
    }

    private boolean clear(LocalPlayer p, Vec3 from, Vec3 to) {
        return p.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
            ClipContext.Fluid.ANY, p)).getType() == HitResult.Type.MISS;
    }

    private int remainingAirTicks(LocalPlayer p) {
        Vec3 feet = p.position();
        var floor = p.level().clip(new ClipContext(feet, feet.add(0, -48, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double ground = floor.getType() == HitResult.Type.BLOCK ? floor.getLocation().y : target.getY();
        var landing = MaceFlightPlan.landing(Vec3.ZERO, p.getDeltaMovement(), feet.y - ground, 0);
        return landing == null ? 37 : landing.age();
    }

    private boolean wantsAirPearl(LocalPlayer p, double gap) {
        return gap > (spear(p) >= 0 ? 9 : 5) && pearl(p) >= 0 && charge(p) >= 0;
    }

    private boolean tryAirPearl(LocalPlayer p, double reach) {
        Vec3 offset = target.position().subtract(p.getEyePosition());
        double gap = offset.horizontalDistance();
        if (gap <= reach || p.getDeltaMovement().y > .95 || p.getDeltaMovement().y < -.35
            || !wantsAirPearl(p, gap) || !p.hasLineOfSight(target)) return false;
        int pearl = pearl(p);
        // Prefer a low vertical speed at charge release. Start earlier if
        // waiting for the apex would leave too few ticks to intercept.
        int remaining = remainingAirTicks(p);
        double vy = p.getDeltaMovement().y;
        if (vy > .06 && !highAltitude.get() && remaining - Math.ceil((vy - .06) / .08)
            >= Math.max(21, Math.ceil(gap / 1.3) + 4)) return false;
        Vec3 inherited = movement(p);
        Vec3 lead = target.position().subtract(target.oldPosition()).scale(8);
        if (lead.length() > 2) lead = lead.normalize().scale(2);
        var plan = MaceFlightPlan.airborne(offset.add(lead), inherited, p.getDeltaMovement(), remaining);
        if (plan == null) return false;
        releaseHand(p);
        return launchPearl(p, pearl, plan, inherited, Phase.AIR_PEARL);
    }

    private boolean updateAirPearl(LocalPlayer p) {
        Vec3 eye = p.getEyePosition();
        int elapsed = p.tickCount - pearlAt;
        if (eye.distanceToSqr(lastAirEye) > 16 && elapsed > 2) {
            peakY = p.getY();
            windImpactY = Double.POSITIVE_INFINITY;
            chaseAtApex = false;
            enter(Phase.TRACK);
            return true;
        }
        lastAirEye = eye;
        peakY = Math.max(peakY, p.getY());
        if (p.onGround() || !valid(target) || elapsed > flight.tick() + 5) {
            enter(Phase.RECOVER);
            return false;
        }
        if (!airChargeThrown) {
            observePearl(p, elapsed);
            if (elapsed >= 2) {
                int slot = charge(p);
                var shot = MaceFlightPlan.airShot(pearlVelocity, target.position().subtract(pearlEye), elapsed,
                    eye.subtract(pearlEye), movement(p), elapsed + remainingAirTicks(p));
                if (slot >= 0 && shot != null && clear(p, eye, pearlEye.add(MaceFlightPlan.position(pearlVelocity, shot.age())))) {
                    airChargeThrown = projectile(p, slot, Rotation.fromRotationVec(shot.direction()));
                }
            }
        }
        protect(p);
        return true;
    }

    private boolean startPearl(LocalPlayer p, int slot) {
        Vec3 eye = p.getEyePosition();
        Vec3 inherited = movement(p);
        Vec3 lead = target.position().subtract(target.oldPosition()).scale(8);
        if (lead.horizontalDistance() > 2) lead = lead.normalize().scale(2);
        Vec3 next = p.getDeltaMovement();
        if (p.onGround()) next = new Vec3(next.x, 0, next.z);
        Vec3 offset = target.position().add(lead).subtract(eye);
        boolean direct = !highFlight && phase != Phase.BOOST;
        boolean approach = direct && offset.horizontalDistance() >= 30;
        MaceFlightPlan plan;
        if (highFlight) {
            plan = canJumpAgain(p) ? MaceFlightPlan.forCatch(offset, inherited)
                : MaceFlightPlan.choose(offset, inherited, next, p.onGround());
        } else if (approach) {
            plan = MaceFlightPlan.approach(offset, inherited);
        } else {
            plan = switch (phase) {
                case HOP -> MaceFlightPlan.quick(offset, inherited, 8, new Vec3(0, launchY - p.getY(), 0), true);
                case BOOST -> MaceFlightPlan.choose(offset, inherited, next, false);
                default -> MaceFlightPlan.quick(offset, inherited, 3, Vec3.ZERO, canJumpAgain(p), closeBoost);
            };
        }
        if (plan == null) return false;
        directPearl = direct;
        return launchPearl(p, slot, plan, inherited, approach ? Phase.APPROACH : Phase.WIND_FOLLOW);
    }

    private boolean launchPearl(LocalPlayer p, int slot, MaceFlightPlan plan, Vec3 inherited, Phase next) {
        Vec3 eye = p.getEyePosition();
        // Trace the throw along the same sensitivity-adjusted direction used for aiming and item use.
        Rotation direction = Rotation.fromRotationVec(plan.pearl()).normalize();
        Vec3 initial = direction.directionVector().scale(1.5).add(inherited);
        boolean strike = next == Phase.STRIKE_PEARL;
        Vec3 destination = eye.add(plan.destination());
        Vec3 previous = eye.add(0, -.1, 0);
        for (int t = 1; t <= plan.tick(); t++) {
            Vec3 point = strike && t == plan.tick() ? destination : eye.add(MaceFlightPlan.position(initial, t));
            if (!clear(p, previous, point)) return false;
            if (t < plan.tick() || !strike) previous = point;
        }
        // A pearl that hits an entity teleports to the position before its last step.
        if (strike) {
            if (!p.level().noCollision(p, p.getBoundingBox().move(previous.subtract(p.position())))) return false;
        } else if (!clear(p, eye, destination)
            || !p.level().noCollision(p, p.getBoundingBox().move(destination.subtract(p.position())).inflate(.4))) return false;
        if (!projectile(p, slot, direction)) return false;
        pearlEye = eye;
        pearlVelocity = initial;
        pearlAt = p.tickCount;
        observedPearl = null;
        followJump = null;
        airChargeThrown = false;
        lastAirEye = eye;
        flight = plan;
        enter(next);
        return true;
    }

    private boolean projectile(LocalPlayer p, int slot, Rotation rotation) {
        Rotation direction = rotation.normalize();
        aim(p, direction);
        return useProjectile(p, slot, direction);
    }

    private boolean useProjectile(LocalPlayer p, int slot, Rotation rotation) {
        InteractionHand hand = slot == 40 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        BooleanSupplier use = () -> InteractionUtilsKt.useItem(hand, rotation.yaw(), rotation.pitch(),
            SwingMode.DO_NOT_HIDE) instanceof InteractionResult.Success;
        return slot == 40 ? use.getAsBoolean() : withItem(p, slot, use);
    }

    private boolean canJumpAgain(LocalPlayer p) {
        return autoMove.get() && !p.isShiftKeyDown()
            && p.getDeltaMovement().horizontalDistanceSqr() <= .0004
            && !new DirectionalInput(getMc().options).isMoving() && Math.abs(p.getJumpPower() - .42) < .001;
    }

    private MaceFlightPlan.JumpShot planHighCatch(LocalPlayer p, int elapsed) {
        if (!canJumpAgain(p) || observedPearl == null) return null;
        if (p.onGround()) return MaceFlightPlan.highCatch(pearlVelocity, elapsed, p.getEyePosition().subtract(pearlEye));
        Vec3 feet = p.position();
        var floor = p.level().clip(new ClipContext(feet, feet.add(0, -16, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, p));
        if (floor.getType() != HitResult.Type.BLOCK) return null;
        var landing = MaceFlightPlan.landing(p.getEyePosition().subtract(pearlEye),
            p.getDeltaMovement(), feet.y - floor.getLocation().y, elapsed);
        return landing == null ? null : MaceFlightPlan.highCatch(pearlVelocity, landing.age(), landing.eye());
    }

    private void observePearl(LocalPlayer p, int elapsed) {
        if (observedPearl != null || elapsed > 8) return;
        for (var e : getMc().level.entitiesForRendering()) {
            if (e instanceof ThrownEnderpearl pearl && pearl.getOwner() == p && pearl.tickCount <= 6
                && pearl.position().distanceToSqr(pearlEye) < 225) {
                observedPearl = pearl;
                // Undo drag and gravity already applied since the spawn packet.
                pearlVelocity = MaceFlightPlan.initialVelocity(pearl.getDeltaMovement(), pearl.tickCount);
                pearlEye = pearl.position().subtract(MaceFlightPlan.position(pearlVelocity, pearl.tickCount));
                break;
            }
        }
    }

    private boolean updateFlight(LocalPlayer p) {
        if (phase == Phase.BOOST) {
            peakY = Math.max(peakY, p.getY());
            if (!valid(target) || !inRange(p, target, targetRange.get(), true)) {
                enter(Phase.RECOVER);
                return false;
            }
            int pearl = pearl(p);
            if (pearl >= 0 && movement(p).y > 0) {
                if (highFlight && canJumpAgain(p)) {
                    if (p.getY() - launchY < 2 || movement(p).y > .84) return true;
                    boostThrowAt = p.tickCount;
                } else if (charge(p) < 0) return true;
                if (boostThrowAt < 0) {
                    Vec3 offset = target.position().subtract(p.position());
                    var boost = MaceFlightPlan.boost(offset, movement(p), p.getDeltaMovement(),
                        canJumpAgain(p) ? p.getY() - launchY : 0, 10);
                    boostThrowAt = p.tickCount + (boost == null ? 0 : boost.delay());
                }
                if (p.tickCount < boostThrowAt) return true;
                if (startPearl(p, pearl)) return true;
            }
            enter(Phase.TRACK);
            return false;
        }
        int elapsed = p.tickCount - pearlAt;
        if (phase == Phase.WIND_FOLLOW) {
            observePearl(p, elapsed);
            int slot = charge(p);
            if (slot >= 0 && (highFlight ? highAltitude.get() : pearlBoost.get()) && elapsed > 2) {
                Vec3 origin = p.getEyePosition().subtract(pearlEye);
                var shot = directPearl ? null : MaceFlightPlan.intercept(pearlVelocity, elapsed, origin, movement(p));
                if (highFlight && followJump == null && elapsed <= 12) {
                    var jump = planHighCatch(p, elapsed);
                    if (jump != null && (shot == null || jump.shot().error() < shot.error())) followJump = jump;
                }
                if (directPearl && valid(target) && p.onGround() && elapsed < flight.tick()
                    && (observedPearl != null || elapsed >= 5)) {
                    Vec3 offset = target.position().subtract(pearlEye);
                    if (!canJumpAgain(p)) {
                        followJump = MaceFlightPlan.quickShot(pearlVelocity, offset, elapsed, origin, movement(p), closeBoost);
                    } else if (followJump == null) {
                        followJump = MaceFlightPlan.quickShot(pearlVelocity, offset, elapsed, origin, null, closeBoost);
                    }
                }
                if (followJump != null) {
                    if (!valid(target) || followJump.jumpAt() >= 0 && !canJumpAgain(p)) {
                        followJump = null;
                    } else if (elapsed == followJump.fireAt()) {
                        int age = followJump.shot().age();
                        shot = highFlight ? MaceFlightPlan.verticalEntry(pearlVelocity, age, elapsed, origin, movement(p))
                            : MaceFlightPlan.entryAt(pearlVelocity, elapsed, origin, movement(p), age, age);
                        followJump = null;
                    } else if (elapsed < followJump.jumpAt()
                        || followJump.jumpAt() < 0 && elapsed < followJump.fireAt()) {
                        return true;
                    } else if (elapsed == followJump.jumpAt() && p.onGround()) {
                        jumpAt = p.tickCount + 1;
                        return true;
                    } else if (elapsed < followJump.fireAt() && p.getDeltaMovement().y > 0) {
                        return true;
                    } else {
                        followJump = null;
                    }
                }
                if (!directPearl && shot != null && Math.abs(shot.age() - flight.tick()) <= 2) {
                    Vec3 next = p.getDeltaMovement();
                    Vec3 futureOrigin = origin;
                    for (int later = 1; later <= 4; later++) {
                        if (p.onGround()) next = new Vec3(next.x, 0, next.z);
                        futureOrigin = futureOrigin.add(next);
                        var future = MaceFlightPlan.intercept(pearlVelocity, elapsed + later, futureOrigin, next);
                        if (future != null && future.error() < shot.error()) return true;
                        next = MaceFlightPlan.nextMotion(next, p.onGround());
                    }
                }
                if (shot != null && clear(p, p.getEyePosition(), pearlEye.add(MaceFlightPlan.position(pearlVelocity, shot.age())))) {
                    if (projectile(p, slot, Rotation.fromRotationVec(shot.direction()))) enter(Phase.TELEPORT);
                }
            }
        }
        // The first server position correction can still carry the old onGround flag.
        if (p.getY() > (directPearl ? launchY + 4 : pearlEye.y + 10) && elapsed > 4) {
            windImpactY = Double.POSITIVE_INFINITY;
            peakY = p.getY();
            chaseAtApex = false;
            enter(Phase.TRACK);
            return true;
        }
        // A missed intercept leaves a live pearl on its way back down. Do not start
        // another launch while that pearl can still move the player.
        if (elapsed > flight.tick() + 9 && (observedPearl != null && observedPearl.isRemoved()
            || elapsed > Math.max(flight.tick() + 20, MaceFlightPlan.apex(pearlVelocity.y) * 2 + 24))) {
            enter(Phase.RECOVER);
            return false;
        }
        return true;
    }

    private static boolean usableWings(ItemStack stack) {
        return stack.is(Items.ELYTRA) && LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST);
    }

    private int wings(LocalPlayer p) {
        if (!elytraChase.get() || !p.inventoryMenu.getCarried().isEmpty()
            || !p.inventoryMenu.getSlot(CHEST_SLOT).mayPickup(p)) return -1;
        if (usableWings(p.getItemBySlot(EquipmentSlot.CHEST))) {
            // Already wearing wings. Reserve a chestplate or an empty slot to take them off.
            int armor = find(p, s -> !s.isEmpty() && !s.is(Items.ELYTRA)
                && p.getEquipmentSlotForItem(s) == EquipmentSlot.CHEST);
            return armor >= 0 ? armor : find(p, ItemStack::isEmpty);
        }
        return find(p, ModuleAutoMace::usableWings);
    }

    private void swapChest(LocalPlayer p, int source) {
        if (source < 9) {
            swap(p, CHEST_SLOT, source);
            return;
        }
        // Main inventory and menu indices agree for slots 9..35.
        boolean empty = p.getInventory().getItem(source).isEmpty();
        if (!empty) pickup(p, source);
        pickup(p, CHEST_SLOT);
        if (!p.inventoryMenu.getCarried().isEmpty()) pickup(p, source);
    }

    private void pickup(LocalPlayer p, int slot) {
        getMc().gameMode.handleContainerInput(p.inventoryMenu.containerId, slot, 0, ContainerInput.PICKUP, p);
    }

    private void restoreChest(LocalPlayer p) {
        if (chestSource < 0) return;
        if (p != null && getMc().gameMode != null && p.containerMenu == p.inventoryMenu
            && p.inventoryMenu.getCarried().isEmpty() && p.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)
            && ItemStack.isSameItemSameComponents(savedChest, p.getInventory().getItem(chestSource))) {
            swapChest(p, chestSource);
            if (!p.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) && p.isFallFlying()) p.stopFallFlying();
        }
        chestSource = -1;
        savedChest = ItemStack.EMPTY;
    }

    private void steerGlide(LocalPlayer p) {
        float yaw = Rotation.lookingAt(target.position(), p.position()).yaw();
        aim(p, new Rotation(yaw, -45f));
    }

    private boolean startGlide(LocalPlayer p, double reach) {
        if (!elytraChase.get() || glideUsed || protectedFall || p.onGround() || p.getDeltaMovement().y > 0
            || p.getY() - target.getY() < 2.5 || !p.hasLineOfSight(target)) return false;
        Vec3 offset = target.position().subtract(p.position());
        if (offset.horizontalDistance() <= reach || offset.subtract(p.getDeltaMovement().scale(5)).horizontalDistance() <= reach)
            return false;
        int source = wings(p);
        if (source < 0) return false;
        glideUsed = true;
        releaseHand(p);
        boolean wearing = usableWings(p.getItemBySlot(EquipmentSlot.CHEST));
        chestSource = source;
        savedChest = (wearing ? p.getInventory().getItem(source) : p.getItemBySlot(EquipmentSlot.CHEST)).copy();
        if (!wearing) swapChest(p, source);
        if (!usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) || !p.tryToStartFallFlying()) {
            restoreChest(p);
            return false;
        }
        p.connection.send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        enter(Phase.GLIDE);
        steerGlide(p);
        return true;
    }

    private boolean continueGlide(LocalPlayer p) {
        if (!elytraChase.get() || !valid(target) || !p.isFallFlying() || p.onGround() || p.horizontalCollision
            || !usableWings(p.getItemBySlot(EquipmentSlot.CHEST)) || !p.hasLineOfSight(target) || ticks >= 100) return false;
        peakY = Math.max(peakY, p.getY());
        Vec3 offset = target.position().subtract(p.position());
        double gap = offset.horizontalDistance();
        // Leave room for the post-glide fall and carry the remaining momentum into the strike.
        if (gap > targetRange.get() || gap <= p.entityInteractionRange()
            || offset.subtract(p.getDeltaMovement().scale(5)).horizontalDistance() <= p.entityInteractionRange()
            || offset.y > -3 && p.getDeltaMovement().y <= 0) return false;
        steerGlide(p);
        return true;
    }

    private int spear(LocalPlayer p) {
        if (!spearChase.get() || p.getFoodData().getFoodLevel() <= 6) return -1;
        return find(p, s -> s.has(DataComponents.PIERCING_WEAPON)
            && EnchantmentUtilsKt.getEnchantment(s, Enchantments.LUNGE) > 0);
    }

    private void releaseHand(LocalPlayer p) {
        if (chargeSlot >= 0 && p.getInventory().getSelectedSlot() == chargeSlot) select(p, heldSlot);
        chargeSlot = -1;
    }

    private boolean tryLunge(LocalPlayer p, double reach) {
        int slot = spear(p);
        Vec3 delta = target.position().subtract(p.position());
        double distance = delta.horizontalDistance();
        if (slot < 0 || distance <= reach
            || new DirectionalInput(getMc().options).isMoving() || !p.hasLineOfSight(target)) {
            return false;
        }
        // Integrate air friction until the estimated attack window. Reduce thrust by pitching down
        // instead of overshooting and spending a second jab to reverse direction.
        double height = Math.max(0, -delta.y - 2);
        double vy = p.getDeltaMovement().y;
        int time = 0;
        while (height > 0 && time < 24) {
            height += vy;
            vy = (vy - .08) * .98;
            time++;
        }
        double travel = (1 - Math.pow(.91, Math.max(4, time))) / .09;
        Vec3 need = delta.scale(1 / travel).subtract(p.getDeltaMovement());
        if (need.x * delta.x + need.z * delta.z <= .08 * distance) {
            return false;
        }
        int level = EnchantmentUtilsKt.getEnchantment(p.getInventory().getItem(slot), Enchantments.LUNGE);
        float pitch = (float) Math.toDegrees(Math.acos(Math.min(1, need.horizontalDistance() / (.458 * level))));
        Rotation rotation = new Rotation(Rotation.fromRotationVec(need).yaw(), pitch);
        if (chaseAtApex && p.getDeltaMovement().y > .65) return false;
        if (chargeSlot < 0) {
            chargeSlot = fastHotbar(p);
            if (chargeSlot < 0) return false;
            select(p, chargeSlot);
            aim(p, rotation);
            return true;
        }
        aim(p, rotation);
        if (chaseAtApex || p.tickCount < nextStab || p.getAttackStrengthScale(.5f) < .99f
            || RotationManager.INSTANCE.getServerRotation().directionAngleTo(rotation) > 8) return true;
        ItemStack item = p.getInventory().getItem(slot);
        var piercing = item.get(DataComponents.PIERCING_WEAPON);
        var animation = item.getAttackAnimation();
        if (piercing == null) return false;
        withItem(p, slot, () -> {
            getMc().gameMode.piercingAttack(animation, piercing);
            return true;
        });
        nextStab = p.tickCount + 5;
        return true;
    }

    private void protect(LocalPlayer p) {
        if (protectedFall || !clutch.get() || p.getDeltaMovement().y >= 0 || p.fallDistance < 2) return;
        int slot = charge(p);
        if (slot < 0) return;
        Vec3 velocity = p.getDeltaMovement();
        Vec3 feet = p.position();
        double descent = -velocity.y;
        Vec3 landing = feet.add(velocity.x * 4, -descent * 6 - 1, velocity.z * 4);
        var hit = p.level().clip(new ClipContext(feet, landing, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        if (!MaceFlightPlan.needsClutch(peakY, windImpactY, hit.getLocation().y,
            p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
            p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER))) return;
        Rotation down = new Rotation(p.getYRot(), 90).normalize();
        aim(p, down);
        if (MaceFlightPlan.clutchWindow(feet.y - hit.getLocation().y, p.getEyeHeight(), movement(p).y, velocity.y)
            && useProjectile(p, slot, down)) {
            protectedFall = true;
            enter(Phase.RECOVER);
        }
    }

    private void move(MovementInputEvent event) {
        LocalPlayer p = getMc().player;
        if (p == null) return;
        if (jumpAt >= 0 && p.tickCount >= jumpAt) {
            if (p.onGround()) event.setJump(true);
            jumpAt = -1;
        }
        if (!autoMove.get() || event.getDirectionalInput().isMoving()
            || !valid(target) || event.getSneak()) return;
        boolean pearlFollow = phase == Phase.STRIKE_PEARL && arrivalTick >= 0
            && ticks - arrivalTick <= PEARL_STRIKE_WINDOW && inRange(p, target, p.entityInteractionRange() + 1.5, false);
        if (phase != Phase.TRACK && !pearlFollow && !((phase == Phase.AIM || phase == Phase.LAUNCH)
            && !boostPending && wings(p) >= 0 && target.position().subtract(p.position()).horizontalDistance() > 6)) return;
        // Avoid adding lateral drift to the two throws. Manual input always wins.
        if (rebound && chain.get() && p.getDeltaMovement().y > 0
            && wantsAirPearl(p, target.position().subtract(p.position()).horizontalDistance())) return;
        // Brake before passing over the target. The rotation manager corrects camera-relative input.
        Vec3 offset = target.position().add(target.getDeltaMovement().scale(2))
            .subtract(p.position()).subtract(p.getDeltaMovement().scale(5));
        if (offset.horizontalDistance() < 0.45) return;
        double yaw = Math.toRadians(p.getYRot());
        double forward = (offset.z * Math.cos(yaw) - offset.x * Math.sin(yaw)) / offset.horizontalDistance();
        double left = (offset.x * Math.cos(yaw) + offset.z * Math.sin(yaw)) / offset.horizontalDistance();
        event.setDirectionalInput(new DirectionalInput(forward > .38, forward < -.38, left > .38, left < -.38));
    }

    private boolean valid(LivingEntity e) {
        return e != null && e.isAlive() && !e.isRemoved() && (!playersOnly.get() || e instanceof Player)
            && CombatExtensionsKt.shouldBeAttacked(e);
    }

    private void aim(LocalPlayer p, Rotation rotation) {
        if (!silent.get()) {
            p.setYRot(rotation.yaw());
            p.setXRot(rotation.pitch());
        }
        RotationManager.INSTANCE.setRotationTarget(new RotationTarget(rotation), Priority.IMPORTANT_FOR_USAGE_3, this);
    }

    private int find(LocalPlayer p, Predicate<ItemStack> matches) {
        int selected = p.getInventory().getSelectedSlot();
        if (matches.test(p.getInventory().getItem(selected))) return selected;
        for (int i = 0; i < (inventory.get() ? 36 : 9); i++) {
            if (matches.test(p.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    private int charge(LocalPlayer p) {
        if (p.getCooldowns().isOnCooldown(Items.WIND_CHARGE.getDefaultInstance())) return -1;
        return p.getOffhandItem().is(Items.WIND_CHARGE) ? 40 : find(p, s -> s.is(Items.WIND_CHARGE));
    }

    private int mace(LocalPlayer p) {
        return mace(p, 0);
    }

    private int mace(LocalPlayer p, double fall) {
        int best = -1;
        int score = -1;
        for (int i = 0; i < (inventory.get() ? 36 : 9); i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (!stack.is(Items.MACE)) continue;
            int rating = EnchantmentUtilsKt.getEnchantment(stack, fall >= 5 ? Enchantments.DENSITY : Enchantments.BREACH);
            if (chain.get()) rating += 10 * EnchantmentUtilsKt.getEnchantment(stack, Enchantments.WIND_BURST);
            if (rating > score) {
                best = i;
                score = rating;
            }
        }
        return best;
    }

    // Borrow an axe ahead of impact. Swapping it back on the attack tick can race durability updates.
    private int prepareAxe(LocalPlayer p, int mace) {
        int axe = find(p, stack -> stack.is(ItemTags.AXES));
        if (axe < 9) return axe;
        if (axeSource >= 0) return -1;
        int fast = fastHotbar(p, true);
        int spare = -1;
        for (int i = 8; i >= 0; i--) {
            if (i == heldSlot || i == chargeSlot || i == mace || i == maceHotbar || i == fast) continue;
            spare = i;
            if (p.getInventory().getItem(i).isEmpty()) break;
        }
        if (spare < 0) return -1;
        swap(p, axe, spare);
        axeSource = axe;
        axeHotbar = spare;
        return spare;
    }

    // Keep inventory clicks out of the sword -> mace -> sword attack itself.
    private int prepareMace(LocalPlayer p, double fall) {
        int slot = mace(p, fall);
        if (slot < 9) return slot;
        if (maceSource >= 0) restoreMace(p);
        int spare = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (i == heldSlot || i == chargeSlot || i == axeHotbar || item.is(Items.MACE) || item.is(Items.WIND_CHARGE)) continue;
            spare = i;
            if (item.isEmpty()) break;
        }
        if (spare < 0) return slot;
        swap(p, slot, spare);
        maceSource = slot;
        maceHotbar = spare;
        return spare;
    }

    private void restoreMace(LocalPlayer p) {
        if (maceSource >= 0 && (p.getInventory().getItem(maceHotbar).is(Items.MACE)
            || p.getInventory().getItem(maceHotbar).isEmpty())) {
            swap(p, maceSource, maceHotbar);
        }
        maceSource = maceHotbar = -1;
    }

    private boolean withItem(LocalPlayer p, int slot, BooleanSupplier action) {
        int previous = p.getInventory().getSelectedSlot();
        if (slot >= 9) swap(p, slot, previous);
        else select(p, slot);
        try {
            return action.getAsBoolean();
        } finally {
            if (slot >= 9) swap(p, slot, previous);
            else select(p, previous);
        }
    }

    private void select(LocalPlayer p, int slot) {
        p.getInventory().setSelectedSlot(slot);
        getMc().gameMode.ensureHasSentCarriedItem();
    }

    private void swap(LocalPlayer p, int slot, int hotbar) {
        getMc().gameMode.handleContainerInput(p.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, p);
    }

    private void reset(LocalPlayer p) {
        restoreChest(p);
        glideUsed = false;
        if (p != null && getMc().gameMode != null) releaseHand(p);
        if (p != null && getMc().gameMode != null && p.containerMenu == p.inventoryMenu) {
            if (axeSource >= 0 && (p.getInventory().getItem(axeHotbar).is(ItemTags.AXES)
                || p.getInventory().getItem(axeHotbar).isEmpty())) {
                swap(p, axeSource, axeHotbar);
            }
            restoreMace(p);
            if (borrowed >= 0 && (borrowedWeapon.isEmpty() ? p.getInventory().getItem(heldSlot).isEmpty()
                : p.getInventory().getItem(heldSlot).is(borrowedWeapon.getItem()))) {
                swap(p, borrowed, heldSlot);
            }
            if (original >= 0 && p.getInventory().getSelectedSlot() == heldSlot) select(p, original);
        }
        borrowedWeapon = ItemStack.EMPTY;
        axeSource = axeHotbar = -1;
        original = heldSlot = borrowed = jumpAt = maceSource = maceHotbar = -1;
        target = null;
        flight = null;
        directPearl = false;
        closeBoost = false;
        arrivalTick = -1;
        pearlTargetSample = null;
        highFlight = false;
        boostThrowAt = -1;
        windLaunchTick = -1;
        windImpactY = Double.POSITIVE_INFINITY;
        followJump = null;
        pearlEye = null;
        observedPearl = null;
        pearlVelocity = null;
        chargeSlot = -1;
        nextStab = 0;
        chaseAtApex = boostPending = false;
        protectedFall = false;
        rebound = burstHit = airChargeThrown = false;
        lastAirEye = null;
        enter(Phase.READY);
    }

    @Override
    public void onDisabled() {
        reset(getMc().player);
    }
}
