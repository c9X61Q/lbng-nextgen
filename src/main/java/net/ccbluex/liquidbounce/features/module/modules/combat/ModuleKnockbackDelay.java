/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.module.modules.combat;

import kotlin.ranges.IntRange;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.PacketEvent;
import net.ccbluex.liquidbounce.event.events.TickPacketProcessEvent;
import net.ccbluex.liquidbounce.event.events.TransferOrigin;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.features.module.modules.combat.velocity.ModuleVelocity;
import net.ccbluex.liquidbounce.utils.combat.CombatExtensionsKt;
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/** Delays applying a combat impulse while retaining its original strength and direction. */
public final class ModuleKnockbackDelay extends ClientModule {
    public static final ModuleKnockbackDelay INSTANCE = new ModuleKnockbackDelay();

    private static final int GROUND_TICKS = 3;
    private static final int MAX_PENDING = 32;
    private static final long COOLDOWN = TimeUnit.MILLISECONDS.toNanos(475);
    private static final double TARGET_RANGE = 5.0;
    private static final double MIN_VIEW_DOT = Math.sqrt(0.5);

    private final RangedValue<Integer> chance = integer("Chance", 40, 0, 100, "%");
    private final RangedValue<IntRange> airDelay = intRange("AirDelay", new IntRange(50, 100),
        new IntRange(0, 500), "ms");
    private final RangedValue<IntRange> groundDelay = intRange("GroundDelay", new IntRange(200, 250),
        new IntRange(0, 500), "ms");
    private final Value<Boolean> waterCheck = bool("WaterCheck", false);

    private final ArrayDeque<ClientboundSetEntityMotionPacket> pending = new ArrayDeque<>();
    private @Nullable ClientPacketListener connection;
    private @Nullable LocalPlayer recipient;
    private long deadline;
    private long lastHold;
    private volatile @Nullable CombatState combat;
    private int groundedTicks;

    private ModuleKnockbackDelay() {
        super("KnockbackDelay", ModuleCategories.COMBAT);
        on(GameTickEvent.class, event -> updateCombatState());
        on(TickPacketProcessEvent.class, event -> release(false));
        on(PacketEvent.class, EventPriorityConvention.FINAL_DECISION, this::receive);
        on(WorldChangeEvent.class, event -> reset());
    }

    @Override
    public synchronized String getTag() {
        if (!pending.isEmpty()) {
            return "Holding";
        }
        IntRange range = groundDelay.get();
        return range.getFirst() == range.getLast() ? range.getFirst() + " ms"
            : range.getFirst() + "–" + range.getLast() + " ms";
    }

    private void updateCombatState() {
        LocalPlayer player = getMc().player;
        if (player == null || player.isDeadOrDying() || player.isSpectator() || ModuleVelocity.INSTANCE.getRunning()) {
            groundedTicks = 0;
            combat = null;
            release(true);
            return;
        }
        groundedTicks = player.onGround() ? Math.min(groundedTicks + 1, GROUND_TICKS) : 0;
        var eye = player.getEyePosition();
        var look = player.getViewVector(1.0F);
        boolean target = !player.level().getEntitiesOfClass(LivingEntity.class,
            player.getBoundingBox().inflate(TARGET_RANGE), entity -> {
                if (entity == player || !entity.isAlive() || !CombatExtensionsKt.shouldBeAttacked(entity)
                    || !player.hasLineOfSight(entity)) {
                    return false;
                }
                var offset = entity.getBoundingBox().getCenter().subtract(eye);
                return offset.lengthSqr() <= TARGET_RANGE * TARGET_RANGE && look.dot(offset.normalize()) >= MIN_VIEW_DOT;
            }).isEmpty();
        combat = new CombatState(player, target && !(waterCheck.get() && player.isInWater()),
            groundedTicks >= GROUND_TICKS);
    }

    private synchronized void receive(PacketEvent event) {
        if (event.getOrigin() != TransferOrigin.INCOMING || !event.getOriginal() || event.isCancelled()) {
            return;
        }
        var packet = event.getPacket();
        if (packet instanceof ClientboundRespawnPacket || packet instanceof ClientboundPlayerPositionPacket) {
            clearPending();
            combat = null;
            return;
        }
        CombatState state = combat;
        ClientPacketListener listener = getMc().getConnection();
        if (state == null || listener == null || state.player() != getMc().player
            || !(packet instanceof ClientboundSetEntityMotionPacket motion) || motion.id() != state.player().getId()
            || ModuleVelocity.INSTANCE.getRunning()) {
            return;
        }
        if (recipient != null && (recipient != state.player() || connection != listener)) {
            clearPending();
        }
        if (pending.isEmpty()) {
            long now = System.nanoTime();
            if (!state.canDelay() || (lastHold != 0 && now - lastHold < COOLDOWN)
                || ThreadLocalRandom.current().nextInt(100) >= chance.get()) {
                return;
            }
            IntRange range = state.grounded() ? groundDelay.get() : airDelay.get();
            int delay = ThreadLocalRandom.current().nextInt(range.getFirst(), range.getLast() + 1);
            if (delay == 0) {
                return;
            }
            deadline = now + TimeUnit.MILLISECONDS.toNanos(delay);
            lastHold = now;
            recipient = state.player();
            connection = listener;
        }
        if (pending.size() >= MAX_PENDING) {
            // These are absolute velocity assignments applied on the same tick.
            // A newer assignment supersedes the oldest one if the queue fills.
            pending.removeFirst();
        }
        pending.addLast(motion);
        event.cancelEvent();
    }

    private void release(boolean immediately) {
        if (!getMc().isSameThread()) {
            getMc().execute(() -> release(immediately));
            return;
        }
        synchronized (this) {
            if (pending.isEmpty() || (!immediately && System.nanoTime() - deadline < 0)) {
                return;
            }
            var batch = List.copyOf(pending);
            var player = recipient;
            var owner = connection;
            clearPending();
            apply(batch, player, owner);
        }
    }

    private void apply(List<ClientboundSetEntityMotionPacket> batch, @Nullable LocalPlayer player,
                       @Nullable ClientPacketListener owner) {
        if (player != null && player == getMc().player && !player.isDeadOrDying()
            && owner != null && owner == getMc().getConnection() && owner.getConnection().isConnected()) {
            batch.forEach(packet -> packet.handle(owner));
        }
    }

    private void clearPending() {
        pending.clear();
        recipient = null;
        connection = null;
    }

    private synchronized void reset() {
        clearPending();
        lastHold = 0;
        groundedTicks = 0;
        combat = null;
    }

    @Override
    public void onDisabled() {
        combat = null;
        release(true);
    }

    private record CombatState(LocalPlayer player, boolean canDelay, boolean grounded) { }
}
