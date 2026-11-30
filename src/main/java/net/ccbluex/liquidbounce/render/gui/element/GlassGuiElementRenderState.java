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

package net.ccbluex.liquidbounce.render.gui.element;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.ccbluex.liquidbounce.render.ClientRenderPipelines;
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/**
 * A liquid glass surface: one rounded quad that the fragment shader fills with the blurred scene plus the material's
 * tint and edge optics. Per-element parameters ride the vertex attributes exactly like
 * {@link RoundedRectGuiElementRenderState}.
 */
public record GlassGuiElementRenderState(
    float x0,
    float y0,
    float x1,
    float y1,
    float radius,
    int tint,
    float density,
    float body,
    Matrix3x2f pose,
    @Nullable ScreenRectangle scissorArea,
    @Nullable ScreenRectangle bounds
) implements PoseReusableGuiElementRenderState {

    private static final int MAX_ENCODED_VALUE = 32767;

    @Override
    public void buildVertices(VertexConsumer vertices) {
        float width = x1 - x0;
        float height = y1 - y0;
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }

        int encodedWidth = encode(width);
        int encodedHeight = encode(height);
        int encodedRadius = encode(Math.min(radius, Math.min(width, height) * 0.5F));
        int encodedBody = Math.round(Math.max(0.0F, Math.min(1.0F, body)) * 100.0F);

        vertices.addVertexWith2DPose(pose, x0, y0)
            .setUv(0.0F, 0.0F)
            .setColor(tint)
            .setUv1(encodedWidth, encodedHeight)
            .setUv2(encodedRadius, encodedBody)
            .setLineWidth(density);
        vertices.addVertexWith2DPose(pose, x0, y1)
            .setUv(0.0F, 1.0F)
            .setColor(tint)
            .setUv1(encodedWidth, encodedHeight)
            .setUv2(encodedRadius, encodedBody)
            .setLineWidth(density);
        vertices.addVertexWith2DPose(pose, x1, y1)
            .setUv(1.0F, 1.0F)
            .setColor(tint)
            .setUv1(encodedWidth, encodedHeight)
            .setUv2(encodedRadius, encodedBody)
            .setLineWidth(density);
        vertices.addVertexWith2DPose(pose, x1, y0)
            .setUv(1.0F, 0.0F)
            .setColor(tint)
            .setUv1(encodedWidth, encodedHeight)
            .setUv2(encodedRadius, encodedBody)
            .setLineWidth(density);
    }

    @Override
    public RenderPipeline pipeline() {
        return ClientRenderPipelines.LiquidGlass;
    }

    @Override
    public TextureSetup textureSetup() {
        if (!GlassBackdrop.isReady()) {
            return TextureSetup.noTexture();
        }
        return GlassBackdrop.guiTextureSetup();
    }

    private static int encode(float value) {
        return Math.round(Math.clamp(value, 0.0F, MAX_ENCODED_VALUE));
    }
}
