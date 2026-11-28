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
package net.ccbluex.liquidbounce.render

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.api.core.AsyncLazy
import net.ccbluex.liquidbounce.features.addon.AddonApi
import net.ccbluex.liquidbounce.render.engine.font.FontGlyphPageManager
import net.ccbluex.liquidbounce.render.engine.font.FontRenderer
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.io.createFont
import net.minecraft.util.Util
import net.minecraft.util.Util.OS.LINUX
import net.minecraft.util.Util.OS.OSX
import net.minecraft.util.Util.OS.WINDOWS
import okio.Buffer
import java.awt.Font
import java.io.File
import java.io.InputStream

@AddonApi
@Suppress("TooManyFunctions")
object FontManager {

    private val lyricsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val logger = clientLogger("FontManager")

    /**
     * The native interface - and the vanilla text it replaces - uses the bundled JetBrains Mono, so its metrics are
     * the same on every launcher and every GUI scale. One typeface for the whole client is the point: a glass interface
     * next to a pixel font reads as two applications stitched together. System fonts are an emergency fallback only.
     */
    private val COMMON_FONT by AsyncLazy {
        runCatching {
            bundledFont("/resources/liquidbounce/fonts/JetBrainsMono-Medium.ttf")
        }.onFailure { throwable ->
            logger.error("Failed to load the bundled JetBrains Mono font.", throwable)
        }.getOrNull() ?: when (Util.getPlatform()) {
            WINDOWS -> systemFont("Segoe UI")
            OSX -> systemFont("Helvetica")
            LINUX -> systemFont("DejaVu Sans")
            else -> systemFont("Arial")
        }
    }

    /**
     * Bundled CJK face. Latin glyphs always resolve through [COMMON_FONT] first, so English keeps JetBrains Mono while
     * Chinese is drawn by Noto Sans SC.
     *
     * It used to be Microsoft YaHei, whose licence does not allow redistributing the file with the client and whose
     * weight was too heavy next to the mono Latin face. It is Medium rather than Regular for a reason that only shows
     * on screen: [COMMON_FONT] is JetBrains Mono *Medium*, and a Regular Han face next to it is a quarter lighter at
     * the same size - measured at 19px, a Han glyph fills 0.34 of its box where the Latin Medium fills 0.47. At the
     * size the interface draws body text that difference is the whole difference between type that reads and type that
     * looks washed out, because a Han stroke then lands under one screen pixel and the lighter face has nothing left to
     * give. Medium is weight 500, the same as the Latin face.
     *
     * The OFL allows shipping it, so one bundled copy serves every install.
     */
    private val CJK_FONT by AsyncLazy {
        runCatching {
            bundledFont("/resources/liquidbounce/fonts/NotoSansSC-Medium.ttf")
        }.recoverCatching {
            // A jar built from a source tree without the bundled face still gets Han coverage from the platform.
            systemFont(resolveSystemCjkFamily())
        }.onFailure { throwable ->
            logger.error("Failed to load the bundled CJK fonts.", throwable)
        }.getOrNull()
    }

    /**
     * The light face the world lyrics draw with: a thin weight reads as a hologram instead of a signboard.
     *
     * A light system face is used when the platform has one; the bundled CJK face stands in elsewhere, so the hologram
     * never falls back to a face without CJK glyphs.
     */
    val LYRICS_FONT: FontFace
        get() = customLyricsFace ?: lyricsFont ?: COMMON_FONT

    /**
     * A font file the player uploaded for the holographic lyrics.
     *
     * Uploading is a choice about the *lyrics* only: the rest of the interface keeps its own face, because a font the
     * player picked for a hologram is not necessarily one that reads well in a menu. Loading happens off the render
     * thread; until it lands the bundled lyric face stays in use.
     */
    @Volatile
    private var customLyricsFace: FontFace? = null

    internal fun setLyricsFontFile(file: File?) {
        if (file == null) {
            customLyricsFace = null
            lyricsRenderer = null
            return
        }
        lyricsScope.launch {
            queueFontFromFile(file)
            val face = fontFaces.values.firstOrNull { it.source == FontFace.Source.LocalFile(file) }
            if (face == null) {
                logger.warn("Uploaded lyric font ${file.name} could not be loaded")
                return@launch
            }
            customLyricsFace = face
            lyricsRenderer = null
            lyricsGlyphManager?.close()
            lyricsGlyphManager = null
            logger.info("World lyrics font: ${face.name} (uploaded)")
        }
    }

    @Volatile
    private var lyricsFont: FontFace? = null

    private var lyricsGlyphManager: FontGlyphPageManager? = null
    private var lyricsRenderer: FontRenderer? = null

    private suspend fun resolveLyricsFont(): FontFace? {
        val candidates = when (Util.getPlatform()) {
            WINDOWS -> listOf("Microsoft YaHei UI Light", "PingFang SC Light")
            OSX -> listOf("PingFang SC Light", "PingFang SC", "Hiragino Sans GB W3")
            LINUX -> listOf("Noto Sans CJK SC Light", "Source Han Sans SC Light", "Noto Sans CJK SC")
            else -> listOf("Noto Sans CJK SC Light", "Noto Sans CJK SC")
        }
        val face = candidates.firstNotNullOfOrNull { name ->
            runCatching { systemFontOrNull(name, DEFAULT_FONT_SIZE * LYRICS_FONT_SCALE) }
                .onFailure { logger.warn("Failed to load lyrics font $name", it) }
                .getOrNull()
        }
        // The bundled face is a better hologram than a face without CJK glyphs: no system light weight is needed for
        // the lyrics to render, and the client looks the same on every machine.
        if (face == null) {
            logger.info("No light CJK face found, the world lyrics use the bundled CJK face")
        } else {
            logger.info("World lyrics font: ${face.name}")
        }
        return face ?: CJK_FONT
    }

    /**
     * All font faces that are known to the font manager.
     */
    internal val fontFaces = Object2ObjectOpenHashMap<String, FontFace>(8).apply {
        put(COMMON_FONT.name, COMMON_FONT)
    }

    private suspend fun addFontFace(fontFace: FontFace) = withContext(Dispatchers.Main) {
        if (fontFaces.put(fontFace.name, fontFace) != null) {
            logger.warn("FontFace ${fontFace.name} already exists, previous one has been replaced")
        }
    }

    /**
     * The active font renderer that all text rendering will be based on, in the font the theme names.
     */
    @JvmStatic
    val FONT_RENDERER
        get() = glyphManager.primaryFace.renderer

    /**
     * The renderer the world lyrics draw with, in the light face when the platform has one.
     */
    @JvmStatic
    val LYRICS_RENDERER: FontRenderer
        get() {
            val font = LYRICS_FONT
            val manager = lyricsGlyphManager?.takeIf { it.primaryFace === font } ?: FontGlyphPageManager(
                registeredFonts = setOf(font),
                primaryFace = font,
                warmCommonHan = false,
            ).also {
                lyricsGlyphManager?.close()
                lyricsGlyphManager = it
            }
            return lyricsRenderer?.takeIf { it.font === font && it.glyphManager === manager }
                ?: FontRenderer(font, manager, font.size).also { lyricsRenderer = it }
        }

    /**
     * The font every native surface draws with.
     *
     * Themes used to be able to swap it; there are no themes any more, so the bundled UI font is the answer. It is a
     * bundled file rather than a system font, which is what keeps the interface identical on every machine.
     */
    private val themeFontFace: FontFace
        get() = COMMON_FONT

    /**
     * Since our font renderer does not support dynamic font size changes,
     * we will use 43 as the default font size.
     */
    const val DEFAULT_FONT_SIZE: Float = 43f

    /** World text needs more source pixels than UI text because the camera can move close to it. */
    const val LYRICS_FONT_SCALE: Float = 4f

    private var _glyphManager: FontGlyphPageManager? = null

    /** False until the client's start has created the glyph manager, and for good when that failed. */
    internal val isLoaded get() = _glyphManager != null

    /**
     * The glyph manager that is responsible for managing the glyph pages.
     */
    val glyphManager: FontGlyphPageManager
        get() = requireNotNull(_glyphManager) { "Glyph manager was not initialized yet!" }

    /**
     * Returns the font by the given name.
     */
    fun fontFace(name: String) = fontFaces[name]

    /**
     * Loads the light face the world lyrics use. Must run before [createGlyphManager], because the glyph manager is
     * built from the faces it can fall back to.
     */
    internal suspend fun prepareLyricsFont() {
        if (lyricsFont == null) {
            lyricsFont = resolveLyricsFont() ?: COMMON_FONT.scaled(DEFAULT_FONT_SIZE * LYRICS_FONT_SCALE)
        }
    }

    internal fun createGlyphManager() {
        _glyphManager?.close()
        val faces = fontFaces.values.toMutableSet()
        _glyphManager = FontGlyphPageManager(
            registeredFonts = ObjectOpenHashSet(faces),
            primaryFace = themeFontFace,
            fallbackFonts = listOfNotNull(COMMON_FONT, CJK_FONT),
        )
    }

    /**
     * Rebuilds the glyph pages when the active theme draws with another font.
     */
    internal fun updateThemeFont() {
        val glyphManager = _glyphManager ?: return
        if (glyphManager.primaryFace !== themeFontFace) {
            createGlyphManager()
        }
    }

    internal fun closeGlyphManager() {
        _glyphManager?.close()
        _glyphManager = null
        lyricsGlyphManager?.close()
        lyricsGlyphManager = null
        lyricsRenderer = null
    }

    internal suspend fun queueFontFromFile(file: File) {
        try {
            if (!file.exists()) {
                logger.warn("Font file ${file.absolutePath} does not exist.")
                return
            }

            if (!file.extension.equals("ttf", ignoreCase = true)) {
                logger.warn("Font file ${file.absolutePath} is not a TrueType font.")
                return
            }

            val source = FontFace.Source.LocalFile(file)
            if (loadedOrNull(source) != null) {
                logger.warn("Font file ${file.absolutePath} is already loaded.")
                return
            }

            val font = file.createFont().deriveFont(DEFAULT_FONT_SIZE)

            // Name will consist of the font name and family. This makes it possible
            // to select the different styles of the font.
            val fontFace = FontFace(font.name, DEFAULT_FONT_SIZE, source)
            fontFace.fillDerivedStyles(font)
            addFontFace(fontFace)
        } catch (e: Exception) {
            logger.warn("Failed to load font from file ${file.absolutePath}", e)
        }
    }

    /**
     * Read and close the [stream] as font
     */
    suspend fun queueFontFromStream(stream: InputStream): Boolean {
        val buffer = Buffer()
        stream.use(buffer::readFrom)
        return queueFontFromBuffer(buffer)
    }

    suspend fun queueFontFromBuffer(buffer: Buffer): Boolean {
        val source = FontFace.Source.InMemory(buffer.sha256())
        if (loadedOrNull(source) != null) {
            logger.info("Skipping a font that is already loaded.")
            return false
        }

        val font = buffer.inputStream().createFont().deriveFont(DEFAULT_FONT_SIZE)
        val fontFace = FontFace(font.name, DEFAULT_FONT_SIZE, source)
        fontFace.fillDerivedStyles(font)
        addFontFace(fontFace)
        return true
    }

    private suspend fun bundledFont(resourcePath: String): FontFace {
        val buffer = requireNotNull(FontManager::class.java.getResourceAsStream(resourcePath)) {
            "Missing bundled font $resourcePath"
        }.use { input ->
            Buffer().also { buffer -> buffer.readFrom(input) }
        }
        val source = FontFace.Source.InMemory(buffer.sha256())
        val font = buffer.inputStream().createFont().deriveFont(DEFAULT_FONT_SIZE)

        return FontFace(font.name, DEFAULT_FONT_SIZE, source).apply {
            fillDerivedStyles(font)
        }
    }

    private suspend fun systemFont(name: String, size: Float = DEFAULT_FONT_SIZE): FontFace {
        val source = FontFace.Source.System(name)
        // Skip loaded check to prevent class init error
        val fontFace = FontFace(name, size, source)

        for (style in 0..3) {
            val font = Font(name, style, size.toInt())
            fontFace.fillStyle(font, style)
        }

        return fontFace
    }

    /**
     * Like [systemFont], but `null` when the platform has no such family.
     *
     * AWT silently substitutes the default dialog font for an unknown name, so the resolved family is compared
     * before the face is accepted; otherwise every candidate would "load" and the first one would always win.
     */
    private suspend fun systemFontOrNull(name: String, size: Float = DEFAULT_FONT_SIZE): FontFace? {
        val probe = Font(name, Font.PLAIN, size.toInt())
        if (!probe.family.equals(name, ignoreCase = true) && !probe.fontName.equals(name, ignoreCase = true)) {
            return null
        }
        return systemFont(name, size)
    }

    private fun loadedOrNull(source: FontFace.Source): FontFace? =
        fontFaces.values.firstOrNull { it.source == source }

    /**
     * The CJK family the platform installs, as the last resort when the bundled face is missing.
     *
     * AWT substitutes its default dialog font for a name it does not know, and that font is often Latin-only - so a
     * candidate only counts when it can actually draw a Han character.
     */
    private fun resolveSystemCjkFamily(): String {
        val candidates = when (Util.getPlatform()) {
            WINDOWS -> listOf("Microsoft YaHei UI", "Microsoft YaHei", "SimHei")
            OSX -> listOf("PingFang SC", "Hiragino Sans GB", "Heiti SC")
            LINUX -> listOf("Noto Sans CJK SC", "Source Han Sans SC", "WenQuanYi Zen Hei")
            else -> listOf("Noto Sans CJK SC", "Noto Sans SC")
        }
        val probeCharacter = '\u4E16'.code
        return candidates.firstOrNull { name ->
            val probe = Font(name, Font.PLAIN, 12)
            probe.canDisplay(probeCharacter)
        } ?: Font.SANS_SERIF
    }

}
