/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.hud

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.AddressMode
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.texture.MipmapGenerator
import net.minecraft.client.renderer.texture.MipmapStrategy
import net.minecraft.resources.Identifier

/**
 * The LiquidBounce wordmark, uploaded once and reused for every frame.
 *
 * The game's own texture manager would do this too, but a UI mark is drawn far smaller than its source and needs
 * mipmaps to stay smooth when it is; generating them here keeps the logo crisp at every GUI scale and keeps the
 * upload out of the first frame that happens to paint the HUD. The texture is created on the render thread and never
 * rebuilt.
 */
internal object HudLogo {

    private val logger = clientLogger("HudLogo")

    /** Where the bundled artwork lives; it is the inked variant, so it reads on a light pane. */
    private val location: Identifier = Identifier.fromNamespaceAndPath("liquidbounce", "textures/hud/lb-logo.png")

    /** Source resolution of the artwork, used to map the whole texture onto the drawn rectangle. */
    const val WIDTH = 863
    const val HEIGHT = 324

    private var setup: TextureSetup? = null
    private var failed = false

    /** The texture binding for a GUI quad, or `null` when the artwork could not be loaded. */
    @JvmStatic
    fun setup(): TextureSetup? {
        setup?.let { return it }
        if (failed) return null
        return runCatching { upload() }
            .onFailure {
                failed = true
                logger.error("Failed to upload the HUD wordmark", it)
            }
            .getOrNull()
            ?.also { setup = it }
    }

    private fun upload(): TextureSetup {
        val resource = mc.resourceManager.getResource(location).orElseThrow {
            IllegalStateException("Missing resource $location")
        }
        val image = resource.open().use(NativeImage::read)
        val levels = MipmapGenerator.generateMipLevels(
            location.withPath { it.removeSuffix(".png") },
            arrayOf(image),
            mipLevels(image.width, image.height),
            MipmapStrategy.MEAN,
            0f,
            image.computeTransparency(),
        )

        try {
            val device = RenderSystem.getDevice()
            val texture = device.createTexture(
                { "LiquidBounce HUD wordmark" },
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM,
                image.width,
                image.height,
                1,
                levels.size,
            )
            val view = device.createTextureView(texture)
            val encoder = device.createCommandEncoder()
            levels.forEachIndexed { level, mip -> encoder.writeToTexture(texture, mip, level, 0, 0, 0) }

            val sampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, true,
            )
            return TextureSetup.singleTexture(view, sampler)
        } finally {
            levels.forEach(NativeImage::close)
        }
    }

    private fun mipLevels(width: Int, height: Int): Int =
        (31 - Integer.numberOfLeadingZeros(minOf(width, height))).coerceIn(0, MAX_MIP_LEVEL)

    private const val MAX_MIP_LEVEL = 6

}
