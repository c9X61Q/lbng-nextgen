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
package net.ccbluex.liquidbounce.injection.mixins.minecraft.client.sounds;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.ccbluex.liquidbounce.features.music.VanillaMusicSuppression;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SoundEngine.class)
public abstract class MixinSoundEngine {

    /**
     * Vanilla background music is played through {@link SoundSource#MUSIC}. Returning zero here silences the active
     * track and makes newly scheduled tracks start silently, without changing the player's saved volume or muting
     * records and sound effects.
     */
    @ModifyReturnValue(method = "calculateVolume(FLnet/minecraft/sounds/SoundSource;)F", at = @At("RETURN"))
    private float silenceVanillaMusic(float original, float volume, SoundSource source) {
        return source == SoundSource.MUSIC && VanillaMusicSuppression.isSuppressed() ? 0.0F : original;
    }
}
