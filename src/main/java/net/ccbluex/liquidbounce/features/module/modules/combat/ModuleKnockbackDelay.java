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
import net.ccbluex.liquidbounce.utils.combat.CombatExtensionsKt;
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention;
import net.ccbluex.liquidbounce.utils.network.LocalPlayerFallDamageTracker;
import net.ccbluex.liquidbounce.utils.network.PacketExtensionsKt;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Delays incoming knockback and the packets that follow it until the chosen deadline.
 * <p>
 * The packet hold is intentionally tied to a player near the crosshair, matching Vape's
 * KnockbackDelay window. During that window the client keeps operating while the server's
 * entity updates, including the opponent's movement and knockback, stay frozen until they
 * are released in their original order.
 */
public final class ModuleKnockbackDelay extends ClientModule {
    public static final ModuleKnockbackDelay INSTANCE = new ModuleKnockbackDelay();

    private static final double MIN_KNOCKBACK_SQR = 1.0E-6;
    private static final double TARGET_RANGE = 5.0;
    private static final double TARGET_RANGE_SQR = TARGET_RANGE * TARGET_RANGE;
    private static final double TARGET_HALF_FOV = 45.0;
    private static final double ATTACKER_RANGE = 8.0;
    private static final long ATTACKER_MEMORY_NANOS = TimeUnit.MILLISECONDS.toNanos(500);
    private static final int GROUNDED_DELAY_TICKS = 3;

    private final RangedValue<Integer> chance = integer("Chance", 40, 0, 100, "%");
    private final RangedValue<IntRange> airDelay = intRange("AirDelay", new IntRange(50, 100),
        new IntRange(0, 5000), "ms");
    private final RangedValue<IntRange> groundDelay = intRange("GroundDelay", new IntRange(200, 250),
        new IntRange(0, 5000), "ms");
    private final Value<Boolean> waterCheck = bool("WaterCheck", false);

    private volatile @Nullable CombatState combat;
    private volatile @Nullable FrozenTarget frozenTarget;
    private volatile @Nullable Player recentAttacker;
    private volatile long recentAttackerAt;
    private volatile boolean holding;
    private long deadline;
    private int groundedTicks;

    private ModuleKnockbackDelay() {
        super("KnockbackDelay", ModuleCategories.COMBAT);
        on(GameTickEvent.class, event -> updateCombatState());
        // Run before Velocity can cancel the incoming knockback packet. KnockbackDelay
        // still freezes the opponent when Velocity handles our own motion.
        on(PacketEvent.class, EventPriorityConvention.FIRST_PRIORITY, this::onPacket);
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

        if (player.onGround()) {
            groundedTicks = Math.min(groundedTicks + 1, GROUNDED_DELAY_TICKS);
        } else {
            groundedTicks = 0;
        }

        combat = new CombatState(player, findTarget(player));
    }

    /**
     * Vape checks a valid player within five blocks and 45 degrees of the horizontal
     * view direction. Choosing the closest one to the crosshair also avoids switching
     * between targets every tick when several players are in front of the client.
     */
    private static @Nullable Player findTarget(LocalPlayer player) {
        Player best = null;
        double bestAngle = Double.MAX_VALUE;

        for (Player candidate : player.level().getEntitiesOfClass(
            Player.class,
            player.getBoundingBox().inflate(TARGET_RANGE),
            entity -> entity != player
                && entity.isAlive()
                && !entity.isSpectator()
                && CombatExtensionsKt.shouldBeAttacked(entity)
                && entity.distanceToSqr(player) < TARGET_RANGE_SQR
        )) {
            double angle = horizontalAngle(player, candidate);
            if (angle >= TARGET_HALF_FOV) {
                continue;
            }
            if (angle < bestAngle) {
                best = candidate;
                bestAngle = angle;
            }
        }

        return best;
    }

    private static double horizontalAngle(LocalPlayer player, Player target) {
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double targetYaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double difference = (player.getYRot() - targetYaw) % 360.0;
        if (difference > 180.0) {
            difference -= 360.0;
        } else if (difference < -180.0) {
            difference += 360.0;
        }
        return Math.abs(difference);
    }

    private synchronized void onPacket(PacketEvent event) {
        if (event.getOrigin() != TransferOrigin.INCOMING || !event.getOriginal()) {
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet instanceof ClientboundDamageEventPacket damage) {
            rememberAttacker(damage);
            return;
        }
        if (isAutoFlushPacket(packet)) {
            if (holding) {
                holding = false;
                frozenTarget = null;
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
        if (!isPlayerEligible(player)
            || getMc().getConnection() == null
            || state == null
            || state.player() != player
            || !canDelayInCurrentEnvironment(player)) {
            return;
        }
        Player target = selectTarget(player, state);
        if (target == null) {
            return;
        }

        int hitChance = chance.get();
        if (hitChance <= 0 || (hitChance < 100 && ThreadLocalRandom.current().nextInt(100) >= hitChance)) {
            return;
        }

        IntRange range = groundedTicks >= GROUNDED_DELAY_TICKS ? groundDelay.get() : airDelay.get();
        int minDelay = Math.max(0, range.getFirst());
        int maxDelay = Math.max(minDelay, range.getLast());
        int delay = minDelay == maxDelay ? minDelay : ThreadLocalRandom.current().nextInt(minDelay, maxDelay + 1);
        if (delay <= 0) {
            return;
        }

        holding = true;
        deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay);
        beginFrozenTarget(target);
        releaseQueuedBacktrackPackets();
    }

    private void rememberAttacker(ClientboundDamageEventPacket damage) {
        LocalPlayer player = getMc().player;
        if (player == null || damage.entityId() != player.getId()) {
            return;
        }
        Player attacker = player.level().getEntity(damage.sourceCauseId()) instanceof Player cause
            && cause != player && cause.isAlive() ? cause
            : player.level().getEntity(damage.sourceDirectId()) instanceof Player direct
                && direct != player && direct.isAlive() ? direct : null;
        if (attacker != null) {
            recentAttacker = attacker;
            recentAttackerAt = System.nanoTime();
        }
    }

    private @Nullable Player selectTarget(LocalPlayer player, CombatState state) {
        Player target = state.target();
        if (target != null && !target.isRemoved() && target.level() == player.level()) {
            return target;
        }
        Player attacker = recentAttacker;
        long elapsed = System.nanoTime() - recentAttackerAt;
        if (attacker != null
            && !attacker.isRemoved()
            && attacker.isAlive()
            && attacker.level() == player.level()
            && elapsed >= 0
            && elapsed <= ATTACKER_MEMORY_NANOS
            && attacker.distanceToSqr(player) <= ATTACKER_RANGE * ATTACKER_RANGE) {
            return attacker;
        }
        return null;
    }

    private synchronized void onBlinkPacket(BlinkPacketEvent event) {
        if (event.getOrigin() != TransferOrigin.INCOMING) {
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet == null) {
            if (holding) {
                // The module's TickPacketProcess handler decides when its own queue is due.
                event.setAction(BlinkManager.Action.PASS);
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
            frozenTarget = null;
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

        pinFrozenTarget();

        synchronized (this) {
            if (!holding) {
                return;
            }
            if (!immediately && System.nanoTime() - deadline < 0) {
                return;
            }

            holding = false;
            frozenTarget = null;
            // Keep the state monitor until the queue has drained so an incoming packet
            // cannot overtake packets that are still waiting for their deadline.
            BlinkManager.INSTANCE.flush(snapshot ->
                snapshot.origin() == TransferOrigin.INCOMING && snapshot.queueOwner() == this
            );
        }
    }

    private void beginFrozenTarget(Player target) {
        if (!getMc().isSameThread()) {
            getMc().execute(() -> beginFrozenTarget(target));
            return;
        }

        LocalPlayer player = getMc().player;
        if (!holding || frozenTarget != null || player == null
            || target.isRemoved() || target.level() != player.level()) {
            return;
        }

        float partialTicks = getMc().getDeltaTracker().getGameTimeDeltaPartialTick(true);
        FrozenTarget snapshot = new FrozenTarget(
            target,
            target.getPosition(partialTicks),
            target.getYRot(),
            target.getXRot()
        );
        synchronized (this) {
            if (!holding) {
                return;
            }
            frozenTarget = snapshot;
        }
        pin(snapshot);
    }

    private void pinFrozenTarget() {
        if (!holding) {
            return;
        }
        FrozenTarget snapshot = frozenTarget;
        LocalPlayer player = getMc().player;
        if (snapshot == null || player == null
            || snapshot.entity().isRemoved() || snapshot.entity().level() != player.level()) {
            return;
        }
        pin(snapshot);
    }

    private static void pin(FrozenTarget snapshot) {
        snapshot.entity().snapTo(snapshot.position(), snapshot.yRot(), snapshot.xRot());
        snapshot.entity().setDeltaMovement(Vec3.ZERO);
    }

    private boolean canDelayInCurrentEnvironment(LocalPlayer player) {
        return !waterCheck.get() || (!player.isInWater() && !player.isInLava());
    }

    private boolean isCombatKnockback(Packet<?> packet) {
        if (!(packet instanceof ClientboundSetEntityMotionPacket motion)
            || !PacketExtensionsKt.isLocalPlayerVelocity(motion, false)) {
            return false;
        }
        if (LocalPlayerFallDamageTracker.INSTANCE.isCurrentFallDamage()
            || PacketExtensionsKt.isMovementYFallDamage(motion)) {
            return false;
        }
        Vec3 movement = motion.movement();
        return movement.lengthSqr() >= MIN_KNOCKBACK_SQR;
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
            && !player.isSpectator();
    }

    private synchronized void resetState() {
        holding = false;
        frozenTarget = null;
        recentAttacker = null;
        recentAttackerAt = 0;
        deadline = 0;
        groundedTicks = 0;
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

    private record CombatState(LocalPlayer player, @Nullable Player target) { }

    private record FrozenTarget(Player entity, Vec3 position, float yRot, float xRot) { }
}
