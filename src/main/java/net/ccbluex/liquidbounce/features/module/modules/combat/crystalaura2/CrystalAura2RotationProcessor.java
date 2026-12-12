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

import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.features.processors.RotationProcessor;
import net.minecraft.util.Mth;

/**
 * Steps the silent rotation towards the goal at a bounded speed per tick.
 *
 * <p>Instant snapping keeps sending the same yaw/pitch while an action is pending, which both
 * looks unnatural and trips rotation checks that expect the look direction to change between
 * packets. A bounded step also gives the server rotation time to settle before the controller
 * validates the interaction ray.
 */
public final class CrystalAura2RotationProcessor implements RotationProcessor {
    private static final float MIN_STEP = 0.01f;
    private final float maxYawStep;
    private final float maxPitchStep;

    public CrystalAura2RotationProcessor(float maxYawStep, float maxPitchStep) {
        this.maxYawStep = maxYawStep;
        this.maxPitchStep = maxPitchStep;
    }

    @Override
    public Rotation process(RotationTarget rotationTarget, Rotation currentRotation, Rotation targetRotation) {
        float yawDelta = Mth.wrapDegrees(targetRotation.yaw() - currentRotation.yaw());
        float pitchDelta = targetRotation.pitch() - currentRotation.pitch();
        float yawStep = Mth.clamp(yawDelta * 0.9f, -maxYawStep, maxYawStep);
        float pitchStep = Mth.clamp(pitchDelta * 0.8f, -maxPitchStep, maxPitchStep);
        if (yawDelta != 0.0f && yawStep == 0.0f) {
            yawStep = Math.copySign(MIN_STEP, yawDelta);
        }
        if (pitchDelta != 0.0f && pitchStep == 0.0f) {
            pitchStep = Math.copySign(MIN_STEP, pitchDelta);
        }
        float yaw = currentRotation.yaw() + yawStep;
        float pitch = currentRotation.pitch() + pitchStep;
        return new Rotation(yaw, Mth.clamp(pitch, -90.0f, 90.0f));
    }
}
