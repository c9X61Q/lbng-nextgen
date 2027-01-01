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

@file:Suppress("NOTHING_TO_INLINE", "TooManyFunctions")
package net.ccbluex.liquidbounce.render

import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.BindGroupLayout
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.CompareOp
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.pipeline.UniformType
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import net.ccbluex.fastutil.fastIterator
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.utils.client.gpuDevice
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.kotlin.optional
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import net.minecraft.util.Util

object ClientRenderPipelines {

    private val renderPipelines = Object2ObjectOpenHashMap<Identifier, RenderPipeline>()

    internal inline fun newPipeline(
        name: String,
        builderAction: RenderPipeline.Builder.() -> Unit,
    ): RenderPipeline {
        val id = LiquidBounce.identifier("pipeline/$name")
        return RenderPipeline.Builder()
            .withLocation(id)
            .apply(builderAction)
            .build().also { r ->
                RenderPipelines.register(r)
                renderPipelines.put(id, r)?.let { error("Duplicated render pipeline: $id") }
            }
    }

    /**
     * Built on the vanilla snippet so that resource packs replacing `core/position_tex_color`
     * get the same uniforms (e.g. `Globals`) as in vanilla's GUI pipelines.
     */
    private inline fun RenderPipeline.Builder.bgraPosTexColorQuads() {
        withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
        withFragmentShader(ClientShaders.Fragment.BgraPosTex)
    }

    object BROWSER {
        private fun glass(name: String, bgra: Boolean) = newPipeline(name) {
            withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
            withFragmentShader(ClientShaders.Fragment.BrowserGlass)
            withBindGroupLayout { withSampler("Sampler1") }
            if (bgra) withShaderDefine("BROWSER_BGRA")
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        }

        val Glass = glass("browser/glass", false)
        val BgraGlass = glass("browser/bgra_glass", true)

        val Texture = newPipeline("browser/texture") {
            withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        }

        val BgraTexture = newPipeline("browser/bgra_texture") {
            bgraPosTexColorQuads()
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        }
    }

    inline fun RenderPipeline.Builder.withBindGroupLayout(block: BindGroupLayout.Builder.() -> Unit) =
        this.withBindGroupLayout(BindGroupLayout.builder().apply(block).build())

    inline fun BindGroupLayout.Builder.withSampler(name: String) =
        this.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER)

    inline fun BindGroupLayout.Builder.withUniformBuffer(define: ClientUniformDefine) = define.appendTo(this)

    inline fun RenderPipeline.Builder.withUniformBuffer(define: ClientUniformDefine) =
        withBindGroupLayout(define.bindGroupLayout)

    private inline fun RenderPipeline.Builder.forWorldRender(noDepthTest: Boolean = true) {
        withCull(false)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        if (noDepthTest) withDepthStencilState(optional())
    }

    inline fun RenderPipeline.Builder.screenQuadSnippet() = apply {
        withVertexShader("core/screenquad")
        withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
    }

    private fun RenderPipeline.Builder.posColorSnippet(mode: PrimitiveTopology) {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        withPrimitiveTopology(mode)
    }

    private inline fun RenderPipeline.Builder.relativePosSnippet(mode: PrimitiveTopology) {
        withVertexShader(ClientShaders.Vertex.PosRelativeToCamera)
        withFragmentShader(ClientShaders.Fragment.PosRelativeToCamera)
        withVertexBinding(0, DefaultVertexFormat.POSITION)
        withPrimitiveTopology(mode)
    }

    private inline fun RenderPipeline.Builder.relativePosColorSnippet(mode: PrimitiveTopology) {
        withVertexShader(ClientShaders.Vertex.PosColorRelativeToCamera)
        withFragmentShader("core/position_color")
        withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        withPrimitiveTopology(mode)
    }

    /**
     * Chromium on Windows blends text through Skia's mask gamma, sRGB with contrast 1 (`skia/BUILD.gn`).
     * On Linux Skia skips it for grayscale text, and macOS text comes out of CoreText's own smoothing.
     */
    private fun RenderPipeline.Builder.fontMaskSnippet() {
        withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
        withFragmentShader(ClientShaders.Fragment.FontMask)
        if (Util.getPlatform() == Util.OS.WINDOWS) {
            withShaderDefine("TEXT_CONTRAST", 1f)
        }
    }

    /**
     * Full-screen blit of the frosted scene behind the flat interface, drawn straight into the main target before
     * any GUI element - no vertex buffer, no ordering dependency.
     */
    @JvmField
    val GlassSceneBlit = newPipeline("glass_scene_blit") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GlassScene)
        withBindGroupLayout {
            withSampler("texture0")
        }
        withCull(false)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    /**
     * One frosted-glass surface: a rounded quad whose fragment shader samples the shared, already blurred scene at
     * its own screen position and adds the material's tint, specular pool and edge optics.
     *
     * Registered before every other pipeline on purpose. The world batcher and the GUI renderer both draw in pipeline
     * sort order, and glass has to sit *under* the card's overlays and glyphs, so its sort key must be the smallest.
     */
    @JvmField
    val LiquidGlass = newPipeline("liquid_glass") {
        withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.GuiRoundedRect)
        withFragmentShader(ClientShaders.Fragment.LiquidGlass)
        withVertexBinding(0, ClientVertexFormats.GUI_ROUNDED_RECT)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
    }

    @JvmField
    val FrostedGlassWorld = newPipeline("frosted_glass_world") {
        withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.GuiRoundedRect)
        withFragmentShader(ClientShaders.Fragment.LiquidGlass)
        withShaderDefine("WORLD_FROSTED_GLASS")
        withVertexBinding(0, ClientVertexFormats.GUI_ROUNDED_RECT)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withCull(false)
        // Depth is reversed-Z in this engine (GREATER_THAN_OR_EQUAL = the nearer fragment wins), and the pane is
        // tested against the scene without writing depth: writing would make the card's coplanar layers fight each
        // other pixel by pixel, while the test alone still lets blocks hide the whole card.
        withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
    }

    object Live2D {
        private fun RenderPipeline.Builder.mesh() {
            withVertexShader(ClientShaders.Vertex.Live2DMesh)
            withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            withCull(false)
            withDepthStencilState(optional())
        }

        @JvmField
        val Mesh = newPipeline("live2d/mesh") {
            mesh()
            withFragmentShader(ClientShaders.Fragment.Live2DMesh)
            withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        }

        @JvmField
        val Masked = newPipeline("live2d/masked") {
            mesh()
            withFragmentShader(ClientShaders.Fragment.Live2DMasked)
            withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        }

        @JvmField
        val MaskedInverted = newPipeline("live2d/masked_inverted") {
            mesh()
            withFragmentShader(ClientShaders.Fragment.Live2DMasked)
            withShaderDefine("INVERT_MASK")
            withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        }

        private fun mask(channel: Int) = newPipeline("live2d/mask_$channel") {
            mesh()
            withFragmentShader(ClientShaders.Fragment.Live2DMask)
            withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            withColorTargetState(
                ColorTargetState(
                    optional(BlendFunction.MAX),
                    GpuFormat.RGBA8_UNORM,
                    ColorTargetState.WRITE_RED shl channel,
                )
            )
        }

        @JvmField
        val Masks = arrayOf(mask(0), mask(1), mask(2), mask(3))
    }

    object GUI {
        private fun RenderPipeline.Builder.guiPosColorSnippet(mode: PrimitiveTopology) {
            withSnippet(RenderPipelines.GUI_SNIPPET)
            withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            withPrimitiveTopology(mode)
        }

        private val CircleLut = newPipeline("gui/circle_lut") {
            withSnippet(RenderPipelines.GUI_SNIPPET)
            withVertexShader(ClientShaders.Vertex.GuiCircleLut)
            withFragmentShader(ClientShaders.Fragment.GuiCircleLut)
            withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            withVertexBinding(0, ClientVertexFormats.GUI_CIRCLE_LUT)
            withPrimitiveTopology(PrimitiveTopology.QUADS)
        }

        private val RoundedRect = newPipeline("gui/rounded_rect") {
            withSnippet(RenderPipelines.GUI_SNIPPET)
            withVertexShader(ClientShaders.Vertex.GuiRoundedRect)
            withFragmentShader(ClientShaders.Fragment.GuiRoundedRect)
            withVertexBinding(0, ClientVertexFormats.GUI_ROUNDED_RECT)
            withPrimitiveTopology(PrimitiveTopology.QUADS)
        }

        /**
         * Anti-aliased indicator arrow. [ClientVertexFormats.GUI_ROUNDED_RECT]'s slots carry its own parameters: UV0
         * the local position, UV1 the size, LineWidth the tail notch.
         */
        @JvmField
        val Arrow = newPipeline("gui/arrow") {
            withSnippet(RenderPipelines.GUI_SNIPPET)
            withVertexShader(ClientShaders.Vertex.GuiArrow)
            withFragmentShader(ClientShaders.Fragment.GuiArrow)
            withVertexBinding(0, ClientVertexFormats.GUI_ROUNDED_RECT)
            withPrimitiveTopology(PrimitiveTopology.QUADS)
        }

        private val Lines = newPipeline("gui/lines") {
            guiPosColorSnippet(PrimitiveTopology.DEBUG_LINES)
        }

        private val Triangles = newPipeline("gui/triangles") {
            guiPosColorSnippet(PrimitiveTopology.TRIANGLES)
        }

        private val LinesNoCull = newPipeline("gui/lines_no_cull") {
            guiPosColorSnippet(PrimitiveTopology.DEBUG_LINES)
            withCull(false)
        }

        private val TrianglesNoCull = newPipeline("gui/triangles_no_cull") {
            guiPosColorSnippet(PrimitiveTopology.TRIANGLES)
            withCull(false)
        }

        @JvmField
        val SmoothTexture = newPipeline("gui/smooth_texture") {
            withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
            withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
            withDepthStencilState(optional())
        }

        @JvmField
        val TexQuadNoCull = newPipeline("gui/tex_quad_no_cull") {
            withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
            withCull(false)
        }

        @JvmField
        val FontMask = newPipeline("gui/font_mask") {
            fontMaskSnippet()
        }

        @JvmStatic
        fun lines(cull: Boolean) = if (cull) Lines else LinesNoCull

        @JvmStatic
        fun triangles(cull: Boolean) = if (cull) Triangles else TrianglesNoCull

        @JvmStatic
        fun circleLut() = CircleLut

        @JvmStatic
        fun roundedRect() = RoundedRect
    }

    /**
     * @see RenderPipelines.LINES_TRANSLUCENT
     */
    @JvmField
    val LinesWithWidth = newPipeline("lines_with_width") {
        withSnippet(RenderPipelines.LINES_SNIPPET)
        forWorldRender()
    }

    private val Lines = newPipeline("lines") {
        posColorSnippet(PrimitiveTopology.DEBUG_LINES)
        forWorldRender()
    }

    private val LinesDepthTested = newPipeline("lines_depth_tested") {
        posColorSnippet(PrimitiveTopology.DEBUG_LINES)
        forWorldRender(noDepthTest = false)
    }

    @JvmStatic
    fun lines(noDepthTest: Boolean) = if (noDepthTest) Lines else LinesDepthTested

    private val LinesRelativeToCamera = newPipeline("lines_relative_to_camera") {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        relativePosColorSnippet(PrimitiveTopology.DEBUG_LINES)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    private val LinesRelativeToCameraNoColor = newPipeline("lines_relative_to_camera_no_color") {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        relativePosSnippet(PrimitiveTopology.DEBUG_LINES)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    @JvmStatic
    fun relativeLines(useColor: Boolean) = if (useColor) LinesRelativeToCamera else LinesRelativeToCameraNoColor

    @JvmField
    val LineStrip = newPipeline("line_strip") {
        posColorSnippet(PrimitiveTopology.DEBUG_LINE_STRIP)
        forWorldRender()
    }

    private val Triangles = newPipeline("triangles") {
        posColorSnippet(PrimitiveTopology.TRIANGLES)
        forWorldRender()
    }

    private val TrianglesDepthTested = newPipeline("triangles_depth_tested") {
        posColorSnippet(PrimitiveTopology.TRIANGLES)
        forWorldRender(noDepthTest = false)
    }

    @JvmStatic
    fun triangles(noDepthTest: Boolean) = if (noDepthTest) Triangles else TrianglesDepthTested

    private val TriangleStrip = newPipeline("triangle_strip") {
        posColorSnippet(PrimitiveTopology.TRIANGLE_STRIP)
        forWorldRender(noDepthTest = false)
    }

    private val TriangleStripNoDepthTest = newPipeline("triangle_strip_no_depth_test") {
        posColorSnippet(PrimitiveTopology.TRIANGLE_STRIP)
        forWorldRender(noDepthTest = true)
    }

    @JvmStatic
    fun triangleStrip(noDepthTest: Boolean) = if (noDepthTest) TriangleStripNoDepthTest else TriangleStrip

    private val Quads = newPipeline("quads") {
        posColorSnippet(PrimitiveTopology.QUADS)
        forWorldRender()
    }

    private val QuadsDepthTested = newPipeline("quads_depth_tested") {
        posColorSnippet(PrimitiveTopology.QUADS)
        forWorldRender(noDepthTest = false)
    }

    @JvmStatic
    fun quads(noDepthTest: Boolean) = if (noDepthTest) Quads else QuadsDepthTested

    val HitAfterimage = newPipeline("hit_afterimage") {
        posColorSnippet(PrimitiveTopology.QUADS)
        forWorldRender(noDepthTest = false)
        withCull(true)
    }

    private val QuadsRelativeToCamera = newPipeline("quads_relative_to_camera") {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        relativePosColorSnippet(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    private val QuadsRelativeToCameraNoColor = newPipeline("quads_relative_to_camera_no_color") {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        relativePosSnippet(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    @JvmStatic
    fun relativeQuads(useColor: Boolean) = if (useColor) QuadsRelativeToCamera else QuadsRelativeToCameraNoColor

    /**
     * @see net.ccbluex.liquidbounce.features.module.modules.render.ModuleStorageESP
     * @see net.ccbluex.liquidbounce.features.module.modules.render.ModuleBlockESP
     */
    private val OutlineQuads = newPipeline("outline_quads") {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.PosColorRelativeToCamera)
        withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    private val OutlineQuadsNoColor = newPipeline("outline_quads_no_color") {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.PosRelativeToCamera)
        withFragmentShader(ClientShaders.Fragment.PosRelativeToCamera)
        withVertexBinding(0, DefaultVertexFormat.POSITION)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.MESH_BASE_BLOCK_POS)
        withUniformBuffer(ClientUniformDefine.DISTANCE_FADE)
        forWorldRender()
    }

    @JvmStatic
    fun outlineQuads(useColor: Boolean) = if (useColor) OutlineQuads else OutlineQuadsNoColor

    private val TexQuads = newPipeline("tex_quads") {
        withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender()
    }

    private val TexQuadsDepthTested = newPipeline("tex_quads_depth_tested") {
        withSnippet(RenderPipelines.GUI_TEXTURED_SNIPPET)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender(noDepthTest = false)
        withDepthStencilState(DepthStencilState.DEFAULT)
    }

    @JvmStatic
    fun texQuads(noDepthTest: Boolean) = if (noDepthTest) TexQuads else TexQuadsDepthTested

    @JvmField
    val FontMaskQuads = newPipeline("font_mask_quads") {
        fontMaskSnippet()
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender()
    }

    @JvmField
    val FontMaskQuadsDepthTested = newPipeline("font_mask_quads_depth_tested") {
        fontMaskSnippet()
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        forWorldRender(noDepthTest = false)
        // Test against blocks, but never let coplanar glyph layers occlude each other.
        withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
    }

    @JvmField
    val WorldTextGlow = newPipeline("world_text_glow") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.WorldTextGlow)
        withBindGroupLayout { withSampler("texture0") }
        withCull(false)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    private fun RenderPipeline.Builder.roundedRectSnippet() {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.Circle)
        withFragmentShader(ClientShaders.Fragment.RoundedRect)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
        withUniformBuffer(ClientUniformDefine.ROUNDED_RECT)
    }

    private fun RenderPipeline.Builder.gradientCircleSnippet() {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.GradientCircle)
        withFragmentShader(ClientShaders.Fragment.GradientCircle)
        withVertexBinding(0, ClientVertexFormats.GRADIENT_CIRCLE)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
    }

    private val RoundedRect = newPipeline("rounded_rect") {
        roundedRectSnippet()
        forWorldRender(noDepthTest = false)
    }

    private val RoundedRectNoDepthTest = newPipeline("rounded_rect_no_depth_test") {
        roundedRectSnippet()
        forWorldRender(noDepthTest = true)
    }

    fun roundedRect(noDepthTest: Boolean) = if (noDepthTest) RoundedRectNoDepthTest else RoundedRect

    private val GradientCircle = newPipeline("gradient_circle") {
        gradientCircleSnippet()
        forWorldRender(noDepthTest = false)
    }

    private val GradientCircleNoDepthTest = newPipeline("gradient_circle_no_depth_test") {
        gradientCircleSnippet()
        forWorldRender(noDepthTest = true)
    }

    fun gradientCircle(noDepthTest: Boolean) =
        if (noDepthTest) GradientCircleNoDepthTest else GradientCircle

    private fun RenderPipeline.Builder.heartSdfSnippet() {
        withSnippet(RenderPipelines.DEBUG_FILLED_SNIPPET)
        withVertexShader(ClientShaders.Vertex.Circle)
        withFragmentShader(ClientShaders.Fragment.HeartSDF)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        withPrimitiveTopology(PrimitiveTopology.QUADS)
    }

    private val Heart = newPipeline("heart") {
        heartSdfSnippet()
        forWorldRender(noDepthTest = false)
    }

    private val HeartNoDepthTest = newPipeline("heart_no_depth_test") {
        heartSdfSnippet()
        forWorldRender(noDepthTest = true)
    }

    fun heart(noDepthTest: Boolean) = if (noDepthTest) HeartNoDepthTest else Heart

    // Special

    @JvmField
    val ChamsImage = newPipeline("chams/image_blit") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.Chams)
        withBindGroupLayout {
            withSampler("entityColor")
            withSampler("entityDepth")
            withSampler("sceneDepth")
            withSampler("image")
        }
        withUniformBuffer(ClientUniformDefine.CHAMS)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    @JvmField
    val ItemChams = newPipeline("item_chams") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.Glow)
        withBindGroupLayout {
            withSampler("texture0")
            withSampler("image")
            withUniformBuffer(ClientUniformDefine.HAND_ITEM_LIGHTMAP)
        }
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    /**
     * Additive effect layer (flow, trail, glow, chromatic, scanlines) drawn over the held item.
     */
    @JvmField
    val ItemChamsEffects = newPipeline("item_chams/effects") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ItemChamsEffects)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withSampler("trail")
            withUniformBuffer(ClientUniformDefine.ITEM_CHAMS_EFFECTS)
        }
        withColorTargetState(ColorTargetState(BlendFunction.ADDITIVE))
        withDepthStencilState(optional())
    }

    /**
     * Recovers the held item from the capture with an animated hue/brightness shift.
     */
    @JvmField
    val ItemChamsRecolor = newPipeline("item_chams/recolor") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ItemChamsRecolor)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withUniformBuffer(ClientUniformDefine.ITEM_CHAMS_EFFECTS)
        }
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    /**
     * Accumulates the captured held item into the trail history buffer with decay.
     */
    @JvmField
    val ItemChamsTrail = newPipeline("item_chams/trail") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.ItemChamsTrail)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withSampler("history")
            withUniformBuffer(ClientUniformDefine.ITEM_CHAMS_EFFECTS)
        }
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    val HandOutline = newPipeline("hand_outline") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.HandOutline)
        withBindGroupLayout {
            withSampler("capture")
            withSampler("depthTex")
            withUniformBuffer(ClientUniformDefine.HAND_OUTLINE)
        }
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    @JvmField
    val ChamsBlit: RenderPipeline = newPipeline("chams/blit") {
        withSnippet(RenderPipelines.GLOBALS_SNIPPET)
        screenQuadSnippet()
        withFragmentShader("core/blit_screen")
        withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    @JvmField
    val GuiBlurH = newPipeline("blur_h") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GuiBlurH)
        withBindGroupLayout {
            withSampler("texture0")
            withUniformBuffer(ClientUniformDefine.GUI_BLUR_KERNEL)
        }
        withCull(false)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    @JvmField
    val GuiBlurV = newPipeline("blur_v") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GuiBlurV)
        withBindGroupLayout {
            withSampler("texture0")
            withSampler("overlay")
            withUniformBuffer(ClientUniformDefine.GUI_BLUR)
            withUniformBuffer(ClientUniformDefine.GUI_BLUR_KERNEL)
        }
        withCull(false)
        withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
        withDepthStencilState(optional())
    }

    /**
     * Vertical half of the shared backdrop blur. Unlike [GuiBlurV] it composites no overlay and keeps the result
     * opaque, because the blurred scene is sampled later by [LiquidGlass] instead of being drawn over the screen.
     */
    @JvmField
    val GlassBlurH = newPipeline("glass_blur_h") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GlassBlurH)
        withBindGroupLayout {
            withSampler("texture0")
        }
        withCull(false)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    @JvmField
    val GlassBlurV = newPipeline("glass_blur_v") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.GlassBlurV)
        withBindGroupLayout {
            withSampler("texture0")
        }
        withCull(false)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    /**
     * @see RenderPipelines.ENTITY_OUTLINE_BLIT
     */
    @JvmField
    val GuiBlurBlit = newPipeline("blur_blit") {
        withSnippet(RenderPipelines.GLOBALS_SNIPPET)
        screenQuadSnippet()
        withFragmentShader("core/blit_screen")
        withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
        withColorTargetState(
            ColorTargetState(
                optional(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA),
                GpuFormat.RGBA8_UNORM,
                ColorTargetState.WRITE_COLOR,
            )
        )
        withDepthStencilState(optional())
    }

    @JvmField
    val Blend = newPipeline("blend") {
        withVertexShader(ClientShaders.Vertex.PlainPosTex)
        withFragmentShader(ClientShaders.Fragment.Blend)
        withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
        withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        withBindGroupLayout {
            withSampler("texture0")
        }
        withUniformBuffer(ClientUniformDefine.BLEND)
        withColorTargetState(ColorTargetState.DEFAULT)
    }

    /**
     * Copies the finished scene into another target without altering it.
     *
     * Every in-place effect needs a source it can read while writing the visible frame; the glass backdrop and the
     * camera filter both use this. It is a plain blit with no blend, so the copy is exactly what it replaced.
     */
    @JvmField
    val SceneCopy = newPipeline("post/scene_copy") {
        withSnippet(RenderPipelines.GLOBALS_SNIPPET)
        screenQuadSnippet()
        withFragmentShader("core/blit_screen")
        withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    /**
     * Full-screen camera filter.
     *
     * Drawn over the finished level, before the HUD, so the world gets the tint while the interface stays neutral.
     * The scene is read from the main target through the pass, and the pass writes back into the same attachment,
     * which is why the source is captured into a copy first (see `CameraFilter`).
     */
    @JvmField
    val CameraFilter = newPipeline("camera_filter") {
        screenQuadSnippet()
        withFragmentShader(ClientShaders.Fragment.CameraFilter)
        withBindGroupLayout {
            withSampler("texture0")
        }
        withUniformBuffer(ClientUniformDefine.CAMERA_FILTER)
        withColorTargetState(ColorTargetState.DEFAULT)
        withDepthStencilState(optional())
    }

    /**
     * Precompile
     */
    fun precompile() {
        GUI
        BROWSER

        renderPipelines.fastIterator().forEach { (_, pipeline) ->
            gpuDevice.compilePipeline(pipeline, ClientShaders, Util.backgroundExecutor())
        }
        logger.info("Registered ${renderPipelines.size} Render Pipelines.")
    }

}
