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
package net.ccbluex.liquidbounce.render.engine

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.bindGlobalsUniform
import net.ccbluex.liquidbounce.render.createRenderPass
import net.ccbluex.liquidbounce.render.setPipeline
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.texture.AbstractTexture

/**
 * The blurred scene every Liquid Glass surface samples.
 *
 * One capture and two blur passes per frame, shared by all surfaces: the main colour attachment is downsampled into a
 * quarter-size target, blurred horizontally and vertically, and then left alone. A glass panel only reads the result
 * at its own screen position, so eight world cards cost the same background work as one flat panel.
 *
 * Callers invoke [prepare] exactly once per frame - the flat screen before it paints, the world session at the start
 * of the world pass - and everything drawn later in that frame reuses the texture.
 */
object GlassBackdrop {

    /** Scene is reduced by this factor before blurring; the reduction itself is most of the frost. */
    private const val DOWNSAMPLE = 4

    private val blurredTarget = LazyRenderTargetHolder("LiquidBounce Glass Backdrop", useDepth = false)
    private val intermediateTarget = LazyRenderTargetHolder("LiquidBounce Glass Backdrop Temp", useDepth = false)

    private val linearSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
    private val nearestSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)

    private var captured = false

    /**
     * Frame counter advanced once per GUI draw. GUI render state is extracted *before* the level is rendered, so the
     * only correct capture point for the flat interface is the start of the GUI draw itself; the world session
     * captures during the world pass. Both land in the same frame number, which is what keeps the work at one capture
     * per frame instead of two.
     */
    private var frame = 0
    private var capturedFrame = -1
    private var browserRequested = false

    /** The browser and the scene use different render targets. Bind the scene as a second sampler.
     * On first use or resize, draw one normal frame while the GUI hook creates the new target. */
    internal fun browserTextures(page: TextureSetup): TextureSetup? {
        browserRequested = true
        val target = blurredTarget.get() ?: return null
        if (target.width != (mc.window.width / DOWNSAMPLE).coerceAtLeast(1) ||
            target.height != (mc.window.height / DOWNSAMPLE).coerceAtLeast(1)
        ) return null
        return TextureSetup.doubleTexture(
            page.texure0() ?: return null, page.sampler0() ?: return null,
            target.colorTextureView ?: return null, linearSampler,
        )
    }

    @JvmStatic
    fun browserNeedsCapture() = browserRequested

    /**
     * The blurred scene as an [AbstractTexture], for the world batcher, whose draw keys bind textures by that type.
     * The wrapper never owns or closes the view; the target does.
     */
    private val worldTexture = object : AbstractTexture() {
        fun update(view: GpuTextureView, sampler: GpuSampler) {
            this.textureView = view
            this.sampler = sampler
        }
    }

    @JvmStatic
    val isReady: Boolean
        get() = captured

    /** Texture for a world-space glass draw; only valid after [prepare]. */
    @JvmStatic
    fun worldTexture(): AbstractTexture = worldTexture

    /** Texture setup for a GUI glass element; only valid after [prepare]. */
    @JvmStatic
    fun guiTextureSetup(): TextureSetup =
        TextureSetup.singleTexture(blurredTarget.get()!!.colorTextureView!!, linearSampler)

    /**
     * Captures and blurs the scene for this frame. Cheap enough to run unconditionally while a glass interface is
     * open, and never called from an audio, network or worker thread.
     */
    /**
     * Entry point for the GUI renderer hook: capture for this frame if the world pass has not already, frost the
     * scene behind the flat interface, then advance the frame counter.
     */
    @JvmStatic
    fun onGuiDraw(frostBackground: Boolean) {
        browserRequested = false
        prepare()
        if (frostBackground && captured) {
            mc.gameRenderer.mainRenderTarget().createRenderPass({ "Glass scene backdrop" }).use { pass ->
                pass.setPipeline(ClientRenderPipelines.GlassSceneBlit)
                pass.setUniform("texture0", blurredTarget.get()!!.colorTextureView, linearSampler)
                pass.draw(3, 1, 0, 0)
            }
        }
        frame++
    }

    @JvmStatic
    fun prepare() {
        if (capturedFrame == frame) return
        val mainTexture = mc.gameRenderer.mainRenderTarget().colorTextureView ?: return
        val width = (mc.window.width / DOWNSAMPLE).coerceAtLeast(1)
        val height = (mc.window.height / DOWNSAMPLE).coerceAtLeast(1)

        val blurred = blurredTarget.initAndGet(width, height)
        val intermediate = intermediateTarget.initAndGet(width, height)

        // Downsample with linear filtering: this alone removes the high-frequency block texture that made the old
        // panels unreadable, and the two Gaussian passes below turn it into a smooth frost.
        blurred.createRenderPass({ "Glass backdrop downsample" }).use { pass ->
            pass.setPipeline(ClientRenderPipelines.ChamsBlit)
            pass.bindGlobalsUniform()
            pass.setUniform("InSampler", mainTexture, linearSampler)
            pass.draw(3, 1, 0, 0)
        }

        intermediate.createRenderPass({ "Glass backdrop H" }).use { pass ->
            pass.setPipeline(ClientRenderPipelines.GlassBlurH)
            pass.setUniform("texture0", blurred.colorTextureView, nearestSampler)
            pass.draw(3, 1, 0, 0)
        }

        blurred.createRenderPass({ "Glass backdrop V" }).use { pass ->
            pass.setPipeline(ClientRenderPipelines.GlassBlurV)
            pass.setUniform("texture0", intermediate.colorTextureView, nearestSampler)
            pass.draw(3, 1, 0, 0)
        }

        worldTexture.update(blurred.colorTextureView!!, linearSampler)
        captured = true
        capturedFrame = frame
    }

}
