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
package net.ccbluex.liquidbounce.features.hud.live2d

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.AddressMode
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.resources.Identifier
import java.util.concurrent.ConcurrentHashMap

/**
 * One rectangle of the shared artwork atlas, in texture coordinates, plus where it belongs on the model's canvas.
 *
 * The canvas fields are in canvas pixels, the same space the artwork was authored in: the desk occupies the whole
 * canvas, a lit keycap only the few pixels of that one cap. Storing both halves is what lets a cropped layer be placed
 * back exactly where the artist drew it.
 */
internal data class Live2DLayer(
    val u0: Float,
    val v0: Float,
    val u1: Float,
    val v1: Float,
    val canvasX: Float,
    val canvasY: Float,
    val canvasWidth: Float,
    val canvasHeight: Float,
)

/**
 * A BongoCat model ready to draw, with everything the desktop pet is made of.
 *
 * The mascot is not one image: the desk, the keyboard and the gamepad come from a background bitmap, the pressed keys
 * are full-canvas layers the original draws over it, and the cat itself is the moc3 model on top. Keeping the three in
 * one object is what makes the pet look like the original instead of like a floating cat cut out of it.
 *
 * The model pages and the artwork are packed into a single texture. Minecraft batches GUI elements by texture and
 * pipeline, so the artwork and the cat in separate textures could be reordered against each other no matter what order
 * they were submitted in - which is how the keyboard ended up behind the cat and how the paws got cut off. One texture
 * and one element make the submission order the paint order.
 */
internal class Live2DModel private constructor(
    /** Folder the model's settings file lives in, used to reach its own background and key layers. */
    private val directory: Identifier,
    val model: Moc3Model,
    /** Where each model page starts in the atlas, in v - one entry per page. */
    val pageVBase: FloatArray,
    /** How tall one model page is, in v. */
    val pageVScale: Float,
    /** How wide one model page is, in u. */
    val pageUScale: Float,
    val texture: TextureSetup,
    /** The desk and its furniture, drawn under everything else; `null` when the model ships without one. */
    val background: Live2DLayer?,
    private val keyLayers: Map<String, Live2DLayer>,
    /** Parameters the model wants blinked, from the settings file's EyeBlink group. */
    val eyeBlinkIds: List<String>,
    /** The motions the settings file offers, by their key in the file. */
    val motions: Map<String, Live2DMotion>,
    /**
     * The motions the pet may play on its own, by key.
     *
     * The reference runtime only ever starts a motion unprompted from the group named `Idle`; every other group is
     * bound to a shortcut and waits to be asked. A model whose groups carry their own names - the bundled mascots use
     * `CAT_motion` - therefore idles silently rather than waving at the player every few seconds.
     */
    val idleMotions: List<String>,
    /**
     * The motions that hold their pose instead of fading back, by key.
     *
     * A group whose name ends in `_lock` is a toggle in the reference runtime: starting it poses the cat and keeps it
     * that way, starting it again releases the pose and restores what the parameters held beforehand.
     */
    val lockMotions: Set<String>,
    val expressions: Map<String, Live2DExpression>,
    /**
     * Per mesh: whether it is a decoration the artwork gates behind the mascot's gaze.
     *
     * The bundled mascots hang a pale cloud over the cat whose opacity is driven by `ParamAngleX`/`ParamAngleY` - the
     * head's own angle. It is an idle flourish for the desktop viewer, where the pointer drives the look; on a HUD the
     * mascot's gaze is meant to follow the camera, so the cloud sat over the picture permanently. The reference
     * composition draws the cat on its desk and nothing else, so these layers are left out.
     */
    val gazeDecoration: BooleanArray,
) {

    fun newInstance(): Moc3Instance = Moc3Instance(model)

    /**
     * The layer that highlights [name] while its key is held, or `null` when the model has no such key.
     *
     * Each layer is a whole canvas with one keycap lit, which is why they composite exactly onto the keyboard in the
     * background without any layout arithmetic.
     *
     * The artwork files every layer under its own keycap name - `KeyW.png`, `ShiftLeft.png` - but a resource path in
     * Minecraft may only contain `a-z0-9/._-`. The files are therefore stored lower-cased, and the name is lower-cased
     * again here. Getting this wrong is not a cosmetic glitch: constructing the identifier throws, and because the
     * pet samples input inside its render handler, a single key press took the whole frame down with it - which is
     * exactly why the pet looked dead while the keyboard was being used.
     */
    fun keyLayer(side: Side, name: String): Live2DLayer? =
        keyLayers["${side.folder}/${name.lowercase()}"]

    /** Whether the model has a layer for [name] on [side]. */
    fun hasKeyLayer(side: Side, name: String): Boolean = keyLayer(side, name) != null

    enum class Side(val folder: String) {
        LEFT("left-keys"),
        RIGHT("right-keys"),
    }

    companion object {

        private val logger = clientLogger("Live2D")

        /** Uploaded models by resource path; each model's textures cost a few megabytes, so they load once. */
        private val cache = ConcurrentHashMap<Identifier, Live2DModel>()

        /** The bundled mascots, by the name the module's setting uses. */
        val BUNDLED = listOf("standard", "keyboard", "gamepad")

        fun bundled(name: String): Identifier = Identifier.fromNamespaceAndPath(
            "liquidbounce",
            "live2d/bongocat/${name.lowercase()}/cat.model3.json",
        )

        /**
         * Loads a model, or returns `null` when its files are missing or malformed.
         *
         * A failure is logged with the reason and the mascot simply does not draw. Falling back to a picture of the
         * model would hide a broken asset or a format the parser cannot read, which is exactly what has to stay
         * visible while this runtime is young.
         */
        fun load(settings: Identifier): Live2DModel? {
            cache[settings]?.let { return it }
            val loaded = runCatching { read(settings) }
                .onFailure { logger.error("Could not load the Live2D model $settings", it) }
                .getOrNull() ?: return null
            return cache.putIfAbsent(settings, loaded) ?: loaded
        }

        private fun read(settings: Identifier): Live2DModel {
            val manager = mc.resourceManager
            val settingsJson = manager.getResource(settings).orElseThrow {
                IllegalStateException("missing $settings")
            }.open().use { stream ->
                JsonParser.parseReader(stream.bufferedReader()).asJsonObject
            }
            val directory = settings.path.substringBeforeLast('/', "")
            fun sibling(path: String): Identifier =
                Identifier.fromNamespaceAndPath(settings.namespace, "$directory/$path")

            val references = settingsJson.getAsJsonObject("FileReferences")
            val mocLocation = sibling(references.get("Moc").asString)
            val mocBytes = manager.getResource(mocLocation).orElseThrow {
                IllegalStateException("missing $mocLocation")
            }.open().use { it.readBytes() }
            val model = Moc3Model.parse(mocBytes)

            val textures = references.getAsJsonArray("Textures").map { it.asString }
            require(textures.isNotEmpty()) { "$settings lists no textures" }

            val pages = textures.map { path ->
                manager.getResource(sibling(path)).orElseThrow {
                    IllegalStateException("missing texture $path")
                }.open().use(NativeImage::read)
            }
            val gazeDecoration = computeGazeDecoration(model)
            // `cover.png` is the reference's static preview of the whole scene. It already contains the cat, so it is
            // not part of the composition this runtime draws - it would paste a second cat under the animated one.
            val artwork = manager.listResources("$directory/resources") {
                it.namespace == settings.namespace && it.path.endsWith(".png") &&
                    it.path != "$directory/resources/cover.png"
            }.toSortedMap().mapValues { (_, resource) -> resource.open().use(NativeImage::read) }

            val packed = pack(settings, pages, artwork)
            val atlas = packed.atlas
            try {
                val motions = readMotions(settingsJson, references, ::sibling)
                val idleMotions = idleMotionsOf(settingsJson, motions)
                val lockMotions = lockMotionsOf(settingsJson, motions)
                val expressions = readExpressions(settingsJson, references, ::sibling)
                val eyeBlink = readEyeBlink(settingsJson)

                return Live2DModel(
                    Identifier.fromNamespaceAndPath(settings.namespace, directory),
                    model, packed.pageVBase, packed.pageVScale, packed.pageUScale,
                    packed.texture, packed.layers.remove("background"), packed.layers, eyeBlink, motions,
                    idleMotions, lockMotions, expressions,
                    gazeDecoration,
                )
            } finally {
                pages.forEach(NativeImage::close)
                artwork.values.forEach(NativeImage::close)
                atlas.close()
            }
        }

        /** The shared atlas of the model pages plus every cropped artwork layer, and where each layer landed in it. */
        private class Packed(
            val atlas: NativeImage,
            val texture: TextureSetup,
            /** Where each model page starts in v. */
            val pageVBase: FloatArray,
            /** How tall one model page is, in v. */
            val pageVScale: Float,
            /** How wide one model page is, in u. */
            val pageUScale: Float,
            val layers: HashMap<String, Live2DLayer>,
        )

        /** One cropped artwork layer, and the part of the canvas it was cut from. */
        private class Crop(val image: NativeImage, val bounds: IntArray?) {
            val width: Int get() = bounds?.let { it[2] - it[0] } ?: 0
            val height: Int get() = bounds?.let { it[3] - it[1] } ?: 0
        }

        /**
         * Packs the model pages and the artwork into one image.
         *
         * The model pages go first, one below the next, because the meshes address them by page index. The artwork is
         * cropped to its visible pixels and shelf-packed underneath: the bundled keyboards ship sixty full-canvas
         * layers each holding one lit keycap, and stacking them whole needs more texture than a GPU will allocate. A
         * crop costs a few hundred bytes a layer plus the canvas position the layer was cut from, which is all the
         * placement needs.
         */
        private fun pack(
            settings: Identifier,
            pages: List<NativeImage>,
            artwork: Map<Identifier, NativeImage>,
        ): Packed {
            val pageWidth = pages.maxOf { it.width }
            val pageHeight = pages.maxOf { it.height }
            val pageStride = pageHeight + 2 * SLOT_PADDING
            val modelHeight = pageStride * pages.size
            val crops = artwork.mapValues { (_, image) -> Crop(image, image.alphaBounds()) }

            val shelfWidth = maxOf(
                pageWidth,
                crops.values.maxOfOrNull { it.width }?.let { it + 2 * SLOT_PADDING } ?: 0,
                MIN_SHELF_WIDTH,
            )
            val slots = ArrayList<IntArray>(crops.size)
            val totalHeight = packShelves(crops.values, shelfWidth, modelHeight, slots)

            val atlas = NativeImage(NativeImage.Format.RGBA, shelfWidth, totalHeight, true)
            val pageVBase = FloatArray(pages.size)
            pages.forEachIndexed { page, source ->
                val atY = page * pageStride + SLOT_PADDING
                source.copyRect(atlas, 0, 0, 0, atY, source.width, source.height, false, false)
                pageVBase[page] = atY.toFloat() / totalHeight
            }
            val pageVScale = pageHeight.toFloat() / totalHeight
            val pageUScale = pageWidth.toFloat() / shelfWidth

            val layers = HashMap<String, Live2DLayer>(crops.size)
            var index = 0
            for ((location, crop) in crops) {
                val key = location.path.substringAfter("/resources/").removeSuffix(".png")
                val bounds = crop.bounds
                if (bounds == null) {
                    // A layer that is empty everywhere still has to exist: a keycap the artwork knows about clears
                    // instead of leaving a stale highlight behind.
                    layers[key] = Live2DLayer(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                    continue
                }
                val slot = slots[index++]
                crop.image.copyRect(
                    atlas, bounds[0], bounds[1], slot[0], slot[1], crop.width, crop.height, false, false,
                )
                layers[key] = Live2DLayer(
                    slot[0].toFloat() / shelfWidth, slot[1].toFloat() / totalHeight,
                    (slot[0] + crop.width).toFloat() / shelfWidth, (slot[1] + crop.height).toFloat() / totalHeight,
                    bounds[0].toFloat(), bounds[1].toFloat(), crop.width.toFloat(), crop.height.toFloat(),
                )
            }

            return Packed(
                atlas, upload(settings.withPath { "$it-atlas" }, atlas),
                pageVBase, pageVScale, pageUScale, layers,
            )
        }

        /**
         * Places the cropped layers on shelf rows and returns the height the atlas needs.
         *
         * A layer keeps [SLOT_PADDING] empty pixels on every side, which is what the mip levels average against, so
         * that neighbouring layers fade apart instead of bleeding into each other.
         */
        private fun packShelves(crops: Collection<Crop>, width: Int, top: Int, slots: MutableList<IntArray>): Int {
            var shelfTop = top
            var shelfHeight = 0
            var cursor = 0
            for (crop in crops) {
                if (crop.width <= 0) {
                    slots += intArrayOf(0, 0)
                    continue
                }
                val slotWidth = crop.width + 2 * SLOT_PADDING
                if (cursor + slotWidth > width) {
                    shelfTop += shelfHeight
                    shelfHeight = 0
                    cursor = 0
                }
                slots += intArrayOf(cursor + SLOT_PADDING, shelfTop + SLOT_PADDING)
                cursor += slotWidth
                shelfHeight = maxOf(shelfHeight, crop.height + 2 * SLOT_PADDING)
            }
            return shelfTop + shelfHeight
        }

        /**
         * Transparent pixels kept around every packed layer.
         *
         * The atlas is mipmapped, and a mip level averages neighbours: two layers packed edge to edge would bleed into
         * each other at every level above zero, which shows up as a faint ghost of a keycap on the desk. One pixel of
         * empty space on each side is enough for the averaging to fade into nothing.
         */
        private const val SLOT_PADDING = 2

        /**
         * How wide the shelf-packed area is, at least.
         *
         * The model pages are already 1024 wide, so the artwork sits under a shelf of that width: narrow enough that
         * every GPU will allocate the atlas, wide enough that a handful of keycaps share a shelf row.
         */
        private const val MIN_SHELF_WIDTH = 1024

        /** The smallest sub-rectangle of [this] holding a non-transparent pixel, or `null` when there is none. */
        private fun NativeImage.alphaBounds(): IntArray? {
            // One bulk read of the pixels instead of a call per pixel: the bundled keyboard ships sixty layers, and a
            // per-pixel accessor over all of them takes long enough to be felt on the frame the pet first appears.
            val pixels = getPixelsABGR()
            var x0 = width
            var y0 = height
            var x1 = -1
            var y1 = -1
            for (y in 0 until height) {
                val rowStart = y * width
                for (x in 0 until width) {
                    if (pixels[rowStart + x] ushr 24 == 0) continue
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    y1 = y
                }
            }
            if (x1 < 0) return null
            return intArrayOf(x0, y0, x1 + 1, y1 + 1)
        }

        /**
         * Which meshes are gated behind the mascot's gaze.
         *
         * A mesh's opacity comes from a keyform band, and the band names the parameters that drive it. When that set
         * includes a head-angle parameter the mesh is a gaze decoration: a pale cloud that the desktop viewer floats
         * past the cat as it looks around.
         *
         * It is left out because the pack's own composite - `resources/cover.png`, the picture the original shows when
         * it cannot run Cubism - draws the cat on its desk and no cloud, so the artwork's own reference render is the
         * mascot alone. Setting this to `false` brings the cloud back, which is what the reference runtime does when
         * Cubism is driving the model; it is a one-line change because the flag is already computed per mesh.
         *
         * The earlier reason for leaving it out - that it sat over the picture permanently - no longer applies now
         * that the look reaches the head angle the cloud is bound to.
         */
        private fun computeGazeDecoration(model: Moc3Model): BooleanArray =
            BooleanArray(model.meshCount) { mesh ->
                val band = model.meshBand[mesh]
                if (band !in model.bands.indices) {
                    false
                } else {
                    model.bands[band].bindings.any { binding ->
                        val owner = model.bindingOwner.getOrElse(binding) { -1 }
                        val name = model.parameterIds.getOrNull(owner).orEmpty()
                        name == "ParamAngleX" || name == "ParamAngleY"
                    }
                }
            }

        /** The `FileReferences.Motions` listing, read into one motion per file. */
        private fun readMotions(
            settings: JsonObject,
            references: JsonObject,
            sibling: (String) -> Identifier,
        ): Map<String, Live2DMotion> {
            val groups = references.getAsJsonObject("Motions") ?: return emptyMap()
            val result = LinkedHashMap<String, Live2DMotion>()
            val manager = mc.resourceManager
            for ((group, entries) in groups.entrySet()) {
                val array = runCatching { entries.asJsonArray }.getOrNull() ?: continue
                array.forEachIndexed { index, element ->
                    val file = runCatching { element.asJsonObject.get("File").asString }.getOrNull()
                        ?: return@forEachIndexed
                    val key = "${group}_$index"
                    val sound = runCatching { element.asJsonObject.get("Sound")?.asString }.getOrNull()
                    runCatching {
                        manager.getResource(sibling(file)).orElseThrow {
                            IllegalStateException("missing motion $file")
                        }.open().use { stream ->
                            Live2DMotion.parse(
                                key, JsonParser.parseReader(stream.bufferedReader()).asJsonObject, sound,
                            )
                        }
                    }.onFailure { logger.warn("Could not read motion $file of ${settings.get("Moc")}", it) }
                        .getOrNull()?.let { result[key] = it }
                }
            }
            return result
        }

        private fun readExpressions(
            settings: JsonObject,
            references: JsonObject,
            sibling: (String) -> Identifier,
        ): Map<String, Live2DExpression> {
            val array = runCatching { references.getAsJsonArray("Expressions") }.getOrNull() ?: return emptyMap()
            val manager = mc.resourceManager
            val result = LinkedHashMap<String, Live2DExpression>()
            array.forEach { element ->
                val entry = runCatching { element.asJsonObject }.getOrNull() ?: return@forEach
                val name = entry.get("Name")?.asString ?: return@forEach
                val file = entry.get("File")?.asString ?: return@forEach
                runCatching {
                    manager.getResource(sibling(file)).orElseThrow {
                        IllegalStateException("missing expression $file")
                    }.open().use { stream ->
                        Live2DExpression.parse(name, JsonParser.parseReader(stream.bufferedReader()).asJsonObject)
                    }
                }.onFailure { logger.warn("Could not read expression $file of ${settings.get("Moc")}", it) }
                    .getOrNull()?.let { result[name] = it }
            }
            return result
        }

        /** The settings file's `Groups` entry named EyeBlink lists the parameters the eyes are driven through. */
        private fun readEyeBlink(settings: JsonObject): List<String> {
            val groups = runCatching { settings.getAsJsonArray("Groups") }.getOrNull() ?: return emptyList()
            for (element in groups) {
                val group = runCatching { element.asJsonObject }.getOrNull() ?: continue
                if (group.get("Name")?.asString != "EyeBlink") continue
                val ids = runCatching { group.getAsJsonArray("Ids") }.getOrNull() ?: continue
                return ids.mapNotNull { runCatching { it.asString }.getOrNull() }
            }
            return emptyList()
        }

        /**
         * How many texture levels the atlas is uploaded with: exactly one.
         *
         * The artwork's margins are fully transparent black - 210,447 such texels in a single keycap layer - and
         * Minecraft's mean mip average is an unweighted arithmetic mean, so a lower level mixes that black into every
         * opaque edge texel. Drawn over the game that is a dark fringe around every keycap and around the cat, and a
         * HUD pet is sampled below its authored size almost always, so it is a fringe the player would see constantly.
         * The desktop original binds the same artwork with `GL_LINEAR` and no mip chain for this reason.
         */
        internal const val TEXTURE_LEVELS = 1

        private fun upload(id: Identifier, image: NativeImage): TextureSetup {
            val levels = arrayOf(image)
            val device = RenderSystem.getDevice()
            val texture = device.createTexture(
                { "LiquidBounce Live2D ${id.path}" },
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM,
                image.width,
                image.height,
                1,
                TEXTURE_LEVELS,
            )
            val encoder = device.createCommandEncoder()
            levels.forEachIndexed { level, mip -> encoder.writeToTexture(texture, mip, level, 0, 0, 0) }
            val view = device.createTextureView(texture)
            val sampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, false,
            )
            return TextureSetup.singleTexture(view, sampler)
        }
    }
}

/**
 * The keys of the motions the pet may start unprompted, which is the reference runtime's `Idle` group.
 *
 * The listing is read from the settings rather than from the motion keys, because a group name may itself contain an
 * underscore - `CAT_motion_lock` is one - and splitting the key would confuse the two.
 */
private fun idleMotionsOf(settings: JsonObject, motions: Map<String, Live2DMotion>): List<String> {
    val groups = settings.getAsJsonObject("FileReferences")?.getAsJsonObject("Motions") ?: return emptyList()
    val entries = groups.getAsJsonArray(IDLE_GROUP) ?: return emptyList()
    return (0 until entries.size()).map { "${IDLE_GROUP}_$it" }.filter { it in motions }
}

/** The keys of the motions whose group is a hold, which the reference runtime toggles. */
private fun lockMotionsOf(settings: JsonObject, motions: Map<String, Live2DMotion>): Set<String> {
    val groups = settings.getAsJsonObject("FileReferences")?.getAsJsonObject("Motions") ?: return emptySet()
    val result = LinkedHashSet<String>()
    for ((group, entries) in groups.entrySet()) {
        if (!group.endsWith(LOCK_SUFFIX)) continue
        val count = runCatching { entries.asJsonArray.size() }.getOrElse { 0 }
        for (index in 0 until count) {
            val key = "${group}_$index"
            if (key in motions) result += key
        }
    }
    return result
}

private const val IDLE_GROUP = "Idle"
private const val LOCK_SUFFIX = "_lock"
