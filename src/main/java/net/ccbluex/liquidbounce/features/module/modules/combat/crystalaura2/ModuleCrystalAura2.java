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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import com.mojang.blaze3d.platform.InputConstants;
import kotlin.ranges.ClosedFloatingPointRange;
import kotlin.ranges.IntRange;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.config.types.group.ValueGroup;
import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue;
import net.ccbluex.liquidbounce.config.types.list.Tagged;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.render.engine.type.Color4b;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.client.Chronometer;
import net.ccbluex.liquidbounce.utils.client.FloatValueProvider;
import net.ccbluex.liquidbounce.utils.input.InputBind;
import net.ccbluex.liquidbounce.utils.render.placement.PlacementRenderer;
import net.minecraft.core.BlockPos;

import java.util.List;

public final class ModuleCrystalAura2 extends ClientModule {
    public static final ModuleCrystalAura2 INSTANCE = new ModuleCrystalAura2();

    public enum Stage {
        Idle,
        NoTarget,
        OutOfRange,
        NoCrystal,
        NoBase,
        LowDamage,
        Searching,
        Rotating,
        Acting,
        Waiting,
        NoAnchor,
        NoGlowstone,
        NoPearl,
        NoGuardBlock,
        NoSword,
        TimedOut,
    }

    public enum Rotation implements Tagged {
        Silent("Silent"),
        None("None");

        private final String tag;

        Rotation(String tag) {
            this.tag = tag;
        }

        @Override
        public String getTag() {
            return tag;
        }
    }

    public enum ComboMode implements Tagged {
        None("None"),
        SwordCrystal("Sword-Crystal"),
        AnchorPearlCrystal("Anchor-Pearl-Crystal");

        private final String tag;

        ComboMode(String tag) {
            this.tag = tag;
        }

        @Override
        public String getTag() {
            return tag;
        }
    }

    public static final class ComboGroup extends ValueGroup {
        public final ChoiceListValue<ComboMode> mode = enumChoice("Mode", ComboMode.None);
        public final RangedValue<Integer> maxDuration = integer("MaxDuration", 500, 100, 5000, "ms");
        public final RangedValue<Integer> actionDelay = integer("ActionDelay", 0, 0, 250, "ms");
        public final RangedValue<IntRange> actionJitter = intRange(
            "ActionJitter", new IntRange(30, 70), new IntRange(0, 250), "ms"
        );
        public final RangedValue<Integer> swordCrystalDelay = integer("SwordCrystalDelay", 0, 0, 500, "ms");
        public final RangedValue<Integer> anchorSettleDelay = integer("AnchorSettleDelay", 0, 0, 1000, "ms");
        public final RangedValue<Integer> retryDelay = integer("RetryDelay", 200, 0, 2000, "ms");

        private ComboGroup() {
            super("Combo");
        }
    }

    public static final class AdvancedGroup extends ValueGroup {
        public final RangedValue<Float> maxSelfDamage = floating("MaxSelfDamage", 14f, 0f, 20f, "HP");
        public final RangedValue<Integer> minEfficiency = integer("MinEfficiency", 20, 0, 100, "%");
        public final RangedValue<Float> minHealth = floating("MinHealth", 4f, 0f, 20f, "HP");
        public final RangedValue<Integer> placeDelay = integer("PlaceDelay", 0, 0, 1000, "ms");
        public final RangedValue<Integer> breakDelay = integer("BreakDelay", 0, 0, 1000, "ms");
        public final Value<Boolean> basePlace = bool("BasePlace", true);
        public final RangedValue<Float> basePlaceRange = floating("BasePlaceRange", 3.5f, 1f, 4.5f, "blocks");
        public final RangedValue<Integer> basePlaceDelay = integer("BasePlaceDelay", 100, 0, 1000, "ms");
        public final Value<Boolean> showStage = bool("ShowStage", false);

        private AdvancedGroup() {
            super("Advanced");
        }
    }

    public final ComboGroup Combo = new ComboGroup();
    public final AdvancedGroup Advanced = new AdvancedGroup();
    public final RangedValue<Float> range = floating("Range", 4.5f, 1f, 6f, "blocks");
    public final CrystalAura2TargetTracker targetTracker = tree(new CrystalAura2TargetTracker(
        new FloatValueProvider("Range", 8f, floatRange(3f, 16f), "")
    ));
    public final Value<Boolean> placeEnabled = bool("Place", true);
    public final Value<Boolean> breakEnabled = bool("Break", true);
    public final Value<Boolean> autoSwitch = bool("AutoSwitch", true);

    private final ChoiceListValue<Rotation> rotationMode = enumChoice("Rotation", Rotation.Silent);
    private final PlacementRenderer renderer = tree(new PlacementRenderer(
        "TargetRendering", true, this, false, false, Color4b.WHITE.with(255, 255, 255, 90)
    ));
    private final Chronometer placeClock = new Chronometer();
    private final Chronometer breakClock = new Chronometer();
    private final Chronometer basePlaceClock = new Chronometer();

    private BlockPos renderedTarget;
    private Stage stage = Stage.Idle;
    private static final CrystalAura2PositionUpdate interactionPositionUpdate = new CrystalAura2PositionUpdate();

    private ModuleCrystalAura2() {
        super(
            "CrystalAura2", ModuleCategories.COMBAT, InputConstants.UNKNOWN.getValue(),
            InputBind.BindAction.TOGGLE, false, false, false, false,
            List.of("AutoCrystal2", "CA2"), false
        );
        treeAll(Advanced, Combo);
        on(WorldChangeEvent.class, event -> reset());
        on(GameTickEvent.class, event -> {
            if (!getInGame()) {
                reset();
                return;
            }
            stage = CrystalAura2Planner.tick();
        });
    }

    private static ClosedFloatingPointRange<Float> floatRange(float start, float end) {
        return new ClosedFloatingPointRange<>() {
            @Override
            public Float getStart() {
                return start;
            }

            @Override
            public Float getEndInclusive() {
                return end;
            }

            @Override
            public boolean contains(Float value) {
                return value >= start && value <= end;
            }

            @Override
            public boolean lessThanOrEquals(Float left, Float right) {
                return left <= right;
            }

            @Override
            public boolean isEmpty() {
                return start > end;
            }
        };
    }

    @Override
    public void onEnabled() {
        reset();
    }

    @Override
    public void onDisabled() {
        reset();
    }

    public void reset() {
        stage = Stage.Idle;
        interactionPositionUpdate.reset();
        CrystalAura2Combos.reset();
        CrystalAura2ActionController.reset();
        placeClock.reset();
        breakClock.reset();
        basePlaceClock.reset();
        clearTarget();
        targetTracker.reset();
    }

    public void showTarget(BlockPos pos) {
        if (pos.equals(renderedTarget)) {
            return;
        }
        clearTarget();
        renderedTarget = pos.immutable();
        renderer.addBlock(renderedTarget, true, BlockExtensionsKt.getOutlineBox(renderedTarget), 0);
    }

    public void clearTarget() {
        if (renderedTarget != null) {
            renderer.removeBlock(renderedTarget, 0);
            renderedTarget = null;
        }
    }

    public static BlockPos renderedTargetForTest() {
        return INSTANCE.renderedTarget;
    }

    public static boolean silentRotation() {
        return INSTANCE.rotationMode.get() == Rotation.Silent;
    }

    public ComboMode comboMode() {
        return Combo.mode.get();
    }

    public boolean placeReady() {
        return placeClock.hasAtLeastElapsed(Advanced.placeDelay.get().longValue());
    }

    public boolean breakReady() {
        return breakClock.hasAtLeastElapsed(Advanced.breakDelay.get().longValue());
    }

    public boolean basePlaceReady() {
        return basePlaceClock.hasAtLeastElapsed(Advanced.basePlaceDelay.get().longValue());
    }

    public void markPlaced() {
        interactionPositionUpdate.request();
        placeClock.reset();
        CrystalAura2Combos.onCrystalPlaced();
    }

    public void markBroke() {
        interactionPositionUpdate.request();
        breakClock.reset();
        CrystalAura2Combos.onCrystalBroke();
    }

    public void markBasePlaced() {
        interactionPositionUpdate.request();
        basePlaceClock.reset();
        CrystalAura2Combos.onCrystalPlaced();
    }

    public static boolean consumeInteractionPositionUpdate(boolean rotationChanged) {
        return interactionPositionUpdate.consume(rotationChanged);
    }

    public static void requestInteractionPositionUpdate() {
        interactionPositionUpdate.request();
    }

    public static Stage currentStageForTest() {
        return INSTANCE.stage;
    }

    @Override
    public String getTag() {
        return Advanced.showStage.get() ? stage.name() : super.getTag();
    }

    public static RangedValue<Float> getRange() {
        return INSTANCE.range;
    }

    public static CrystalAura2TargetTracker getTargetTracker() {
        return INSTANCE.targetTracker;
    }

    public static Value<Boolean> getPlaceEnabled() {
        return INSTANCE.placeEnabled;
    }

    public static Value<Boolean> getBreakEnabled() {
        return INSTANCE.breakEnabled;
    }

    public static Value<Boolean> getAutoSwitch() {
        return INSTANCE.autoSwitch;
    }

    public static AdvancedGroup getAdvanced() {
        return INSTANCE.Advanced;
    }

    public static ComboGroup getCombo() {
        return INSTANCE.Combo;
    }

}
