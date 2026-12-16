/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.module.modules.combat;

import kotlin.ranges.IntRange;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.events.BlinkPacketEvent;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.PacketEvent;
import net.ccbluex.liquidbounce.event.events.TickPacketProcessEvent;
import net.ccbluex.liquidbounce.event.events.TransferOrigin;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.blink.BlinkManager;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.features.module.modules.combat.backtrack.ModuleBacktrack;
import net.ccbluex.liquidbounce.features.module.modules.combat.velocity.ModuleVelocity;
import net.ccbluex.liquidbounce.utils.combat.CombatExtensionsKt;
import net.ccbluex.liquidbounce.utils.network.LocalPlayerFallDamageTracker;
import net.ccbluex.liquidbounce.utils.network.PacketExtensionsKt;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Delays incoming combat knockback along with its transaction window so the player
 * keeps momentum and reach during the delay without triggering velocity desync checks.
 */
public final class ModuleKnockbackDelay extends ClientModule {
    public static final ModuleKnockbackDelay INSTANCE = new ModuleKnockbackDelay();

    private static final double MIN_KNOCKBACK_SQR = 1.0E-6;
    private static final double COMBAT_RANGE = 6.0;

    private final RangedValue<Integer> chance = integer("Chance", 100, 0, 100, "%");
    private final RangedValue<IntRange> airDelay = intRange("AirDelay", new IntRange(120, 180),
        new IntRange(0, 5000), "ms");
    private final RangedValue<IntRange> groundDelay = intRange("GroundDelay", new IntRange(200, 250),
        new IntRange(0, 5000), "ms");
    private final RangedValue<Integer> cooldown = integer("Cooldown", 0, 0, 2000, "ms");
    private final Value<Boolean> considerExplosion = bool("ConsiderExplosion", true);
    private final Value<Boolean> waterCheck = bool("WaterCheck", false);
    private final Value<Boolean> onlyInCombat = bool("OnlyInCombat", false);

    private volatile @Nullable CombatState combat;
    private volatile boolean holding;
    private long deadline;
    private long lastRelease;

    private ModuleKnockbackDelay() {
        super("KnockbackDelay", ModuleCategories.COMBAT);
        on(GameTickEvent.class, event -> updateCombatState());
        on(PacketEvent.class, this::onPacket);
        on(BlinkPacketEvent.class, this::onBlinkPacket);
        on(TickPacketProcessEvent.class, event -> flushIfReady(false));
        on(WorldChangeEvent.class, event -> {
            if (event.getWorld() == null) {
                resetState();
            } else {
                flushIfReady(true);
            }
        });
    }

    public boolean ownsIncomingBlinkQueue() {
        return holding;
    }

    @Override
    public synchronized String getTag() {
        if (holding) {
            return "Holding";
        }
        IntRange range = groundDelay.get();
        return range.getFirst() == range.getLast() ? range.getFirst() + " ms"
            : range.getFirst() + "–" + range.getLast() + " ms";
    }

    private void updateCombatState() {
        LocalPlayer player = getMc().player;
        if (!isPlayerEligible(player)) {
            combat = null;
            flushIfReady(true);
            return;
        }
        boolean waterBlocked = waterCheck.get() && (player.isInWater() || player.isInLava());
        boolean combatOk = !onlyInCombat.get() || hasNearbyCombatTarget(player);
        combat = new CombatState(player, !waterBlocked && combatOk, player.onGround());
        if (!combat.canDelay() && holding) {
            flushIfReady(true);
        }
    }

    private static boolean hasNearbyCombatTarget(LocalPlayer player) {
        return !player.level().getEntitiesOfClass(
            LivingEntity.class,
            player.getBoundingBox().inflate(COMBAT_RANGE),
            entity -> entity != player
                && entity.isAlive()
                && CombatExtensionsKt.shouldBeAttacked(entity)
                && entity.distanceToSqr(player) <= COMBAT_RANGE * COMBAT_RANGE
        ).isEmpty();
    }

    private synchronized void onPacket(PacketEvent event) {
        if (event.getOrigin() != TransferOrigin.INCOMING || !event.getOriginal() || event.isCancelled()) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (isAutoFlushPacket(packet)) {
            if (holding) {
                holding = false;
                lastRelease = System.nanoTime();
            }
            if (packet instanceof ClientboundRespawnPacket || packet instanceof ClientboundPlayerPositionPacket) {
                combat = null;
            }
            return;
        }
        if (holding || !isCombatKnockback(packet)) {
            return;
        }

        LocalPlayer player = getMc().player;
        CombatState state = combat;
        if (!isPlayerEligible(player) || getMc().getConnection() == null) {
            return;
        }
        boolean canDelay = state != null && state.player() == player ? state.canDelay() : isDelayAllowedNow(player);
        boolean grounded = state != null && state.player() == player ? state.grounded() : player.onGround();
        if (!canDelay) {
            return;
        }

        long now = System.nanoTime();
        long cooldownNanos = TimeUnit.MILLISECONDS.toNanos(cooldown.get());
        if (cooldownNanos > 0 && lastRelease != 0 && now - lastRelease < cooldownNanos) {
            return;
        }
        int hitChance = chance.get();
        if (hitChance <= 0 || (hitChance < 100 && ThreadLocalRandom.current().nextInt(100) >= hitChance)) {
            return;
        }

        IntRange range = grounded ? groundDelay.get() : airDelay.get();
        int minDelay = Math.max(0, range.getFirst());
        int maxDelay = Math.max(minDelay, range.getLast());
        int delay = minDelay == maxDelay ? minDelay : ThreadLocalRandom.current().nextInt(minDelay, maxDelay + 1);
        if (delay <= 0) {
            return;
        }

        holding = true;
        deadline = now + TimeUnit.MILLISECONDS.toNanos(delay);
        releaseQueuedBacktrackPackets();
    }

    private synchronized void onBlinkPacket(BlinkPacketEvent event) {
        if (event.getOrigin() != TransferOrigin.INCOMING) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (packet == null) {
            if (holding) {
                if (shouldFlushNow()) {
                    holding = false;
                    lastRelease = System.nanoTime();
                } else {
                    event.setAction(BlinkManager.Action.PASS);
                }
            }
            return;
        }

        if (!holding) {
            return;
        }
        if (packet instanceof ClientboundKeepAlivePacket) {
            event.setAction(BlinkManager.Action.PASS);
            return;
        }
        if (isAutoFlushPacket(packet)) {
            holding = false;
            lastRelease = System.nanoTime();
            return;
        }
        event.setAction(BlinkManager.Action.QUEUE);
        event.setQueueOwner(this);
    }

    /**
     * Backtrack packets queued before this hold belong to the previous combat window.
     * Release them now so they are not delayed together with the new knockback impulse.
     */
    private void releaseQueuedBacktrackPackets() {
        if (!getMc().isSameThread()) {
            getMc().execute(() -> BlinkManager.INSTANCE.flushIncomingQueuedBy(ModuleBacktrack.INSTANCE));
            return;
        }
        BlinkManager.INSTANCE.flushIncomingQueuedBy(ModuleBacktrack.INSTANCE);
    }

    private void flushIfReady(boolean immediately) {
        if (!getMc().isSameThread()) {
            getMc().execute(() -> flushIfReady(immediately));
            return;
        }
        boolean shouldFlush;
        synchronized (this) {
            if (!holding) {
                return;
            }
            shouldFlush = immediately || shouldFlushNow();
            if (shouldFlush) {
                holding = false;
                lastRelease = System.nanoTime();
            }
        }
        if (shouldFlush) {
            BlinkManager.INSTANCE.flush(snapshot ->
                snapshot.origin() == TransferOrigin.INCOMING
                    && (snapshot.queueOwner() == this
                    || snapshot.queueOwner() == ModuleBacktrack.INSTANCE)
            );
        }
    }

    private boolean shouldFlushNow() {
        if (System.nanoTime() - deadline >= 0) {
            return true;
        }
        LocalPlayer player = getMc().player;
        if (!isPlayerEligible(player)) {
            return true;
        }
        CombatState state = combat;
        return state != null && state.player() == player && !state.canDelay();
    }

    private boolean isDelayAllowedNow(LocalPlayer player) {
        boolean waterBlocked = waterCheck.get() && (player.isInWater() || player.isInLava());
        boolean combatOk = !onlyInCombat.get() || hasNearbyCombatTarget(player);
        return !waterBlocked && combatOk;
    }

    private boolean isCombatKnockback(Packet<?> packet) {
        if (!PacketExtensionsKt.isLocalPlayerVelocity(packet, considerExplosion.get())) {
            return false;
        }
        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            if (LocalPlayerFallDamageTracker.INSTANCE.isCurrentFallDamage()
                || PacketExtensionsKt.isMovementYFallDamage(motion)) {
                return false;
            }
            Vec3 movement = motion.movement();
            return movement.lengthSqr() >= MIN_KNOCKBACK_SQR;
        }
        if (packet instanceof ClientboundExplodePacket explode) {
            Vec3 knockback = explode.playerKnockback().orElse(null);
            return knockback != null && knockback.lengthSqr() >= MIN_KNOCKBACK_SQR;
        }
        return false;
    }

    private static boolean isAutoFlushPacket(Packet<?> packet) {
        return packet instanceof ClientboundPlayerPositionPacket
            || packet instanceof ClientboundRespawnPacket
            || packet instanceof ClientboundLoginPacket
            || packet instanceof ClientboundDisconnectPacket
            || (packet instanceof ClientboundSetHealthPacket health && health.getHealth() <= 0);
    }

    private static boolean isPlayerEligible(@Nullable LocalPlayer player) {
        return player != null
            && !player.isDeadOrDying()
            && !player.isSpectator()
            && !ModuleVelocity.INSTANCE.getRunning();
    }

    private synchronized void resetState() {
        holding = false;
        deadline = 0;
        lastRelease = 0;
        combat = null;
    }

    @Override
    public void onEnabled() {
        updateCombatState();
    }

    @Override
    public void onDisabled() {
        combat = null;
        flushIfReady(true);
    }

    private record CombatState(LocalPlayer player, boolean canDelay, boolean grounded) { }
}
