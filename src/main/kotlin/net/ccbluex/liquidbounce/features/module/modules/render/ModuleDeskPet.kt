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
package net.ccbluex.liquidbounce.features.module.modules.render

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.live2d.DeskPetAnimator
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DMotion
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModel
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModelRenderState
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.clipToViewport
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.utils.client.clientIdentifier
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.KeyMapping
import net.minecraft.client.Options
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvent
import java.nio.file.Files
import java.nio.file.Path

/**
 * Desk Pet
 *
 * The BongoCat desktop pet, rebuilt natively: the same three models - a cat at a desk with a mouse, a cat at a
 * keyboard, a cat with a gamepad - drawn from the same art, animated from the player's own input.
 *
 * The composition is the original's. A background bitmap holds the desk and its furniture, the key layers light up
 * the caps being held, and the Cubism model is drawn over them: the moc3 supplies the cat, and its own table and effect
 * meshes belong to that same composition. That is why the pet reads as one picture rather than a cat pasted onto an
 * empty box.
 *
 * What the pet reacts to is also the original's: a key on the left of the keyboard presses the left paw, a key on the
 * right the right paw, the mouse buttons move the paw that holds the mouse, and the head follows the camera through a
 * velocity model. The mascots' own motions - a lightning flash and a wave - are authored animations rather than
 * reactions, so like the original they are bound to keys instead of firing on their own.
 */
// A module with its own model loading, input sampling and two render entry points (the HUD and the pet window).
// The pieces are listed as functions because each one is a distinct step of one frame, not because they are unrelated.
@Suppress("TooManyFunctions")
object ModuleDeskPet : ClientModule("DeskPet", ModuleCategories.RENDER, aliases = listOf("BongoCat", "Pet")) {

    private val MODEL_DIRECTORY = ConfigSystem.rootFolder.toPath().resolve("deskpet").resolve("models")
    private val modelChoices = discoverModels()
    private val modelValue = enumChoice("Model", PetModel.STANDARD, modelChoices)

    /** Size of the pet's box in GUI units; the artwork keeps its own aspect inside it. */
    private val sizeValue = float("Size", 128f, 32f..480f, "px")
    internal val opacityValue = float("Opacity", 1f, 0f..1f)

    /**
     * Position measured from the bottom-right corner of the screen, so the pet stays put as the window resizes.
     *
     * The two offsets are not rows in the settings list: a number cannot tell a player where a picture will land. The
     * pet is placed by dragging it in the window's screen thumbnail instead, which writes these same values.
     */
    private val offsetXValue = float("OffsetX", 0f, -OFFSET_LIMIT..OFFSET_LIMIT).notAnOption()
    private val offsetYValue = float("OffsetY", 0f, -OFFSET_LIMIT..OFFSET_LIMIT).notAnOption()

    /** Whether the player's keys and mouse move the pet at all. */
    private val reactValue = boolean("React", true)
    internal val keyboardValue = boolean("Keyboard", true)
    internal val mouseValue = boolean("Mouse", true)

    /** Whether the head follows where the player is looking. */
    private val lookValue = boolean("Look", true)
    internal val lookSensitivityValue = float("LookSensitivity", 1f, 0f..2f)

    /** Whether the pet blinks. The eyes are otherwise open, which is what the original does between blinks. */
    private val blinkValue = boolean("Blink", true)

    /** Plays the original's own motion sound - the flash's thunderclap - when that animation starts. */
    private val soundValue = boolean("Sound", true)

    /** Draws the whole desktop scene - the desk, the window behind it - or only the cat. */
    private val sceneValue = boolean("Scene", true)

    /** Flips the pet left to right, the way the original's mirror switch does. */
    private val mirrorValue = boolean("Mirror", false)

    /**
     * Flips the look left to right, the original's separate mouse-mirror switch.
     *
     * It is not implied by [mirrorValue]: a mirrored pet drawn on a desk is still allowed to look the way the camera
     * turns, and the reference runtime keeps the picture and the pointer input on their own switches.
     */
    private val mirrorLookValue = boolean("MirrorLook", false)

    /** Plays the mascots' own motions - waves and lightning - every so often, unprompted. */
    private val animateValue = boolean("Animate", false)

    /** Triggers a motion on demand, like the original's behaviour shortcut. */
    private val motionKey by bind("PlayMotion")

    /** Triggers one of the joke faces; index into the model's expression list. */
    private val expressionValue = enumChoice("Expression", PetExpression.None)

    private val expressionKey by bind("PlayExpression")

    /** Evaluation rate. The model is cheap, but a mascot does not need the full frame rate. */
    private val fpsValue = int("FPS", 30, 5..120)

    private var loaded: Live2DModel? = null
    private var loadedName: PetModel? = null
    private var failedName: PetModel? = null
    private var animator: DeskPetAnimator? = null
    private var lastFrame = 0L

    /** Keys that were down last frame, so a press only starts once and a release is seen. */
    private val heldKeys = HashMap<String, Boolean>()

    private var motionState = false
    private var expressionState = false

    internal val modelDirectory: Path
        get() = MODEL_DIRECTORY

    internal fun refreshModels() {
        modelChoices.clear()
        modelChoices += discoverModels()
        modelValue.refreshChoices()
        failedName = null
    }

    internal fun availableModelsForTest(): List<PetModel> = modelValue.choices.toList()
    internal fun currentModelForTest(): PetModel = modelValue.get()

    internal fun selectModelForTest(model: PetModel) {
        modelValue.set(model)
    }

    private fun discoverModels(): LinkedHashSet<PetModel> {
        val models = linkedSetOf(PetModel.STANDARD, PetModel.KEYBOARD, PetModel.GAMEPAD)
        if (!Files.isDirectory(MODEL_DIRECTORY)) {
            runCatching { Files.createDirectories(MODEL_DIRECTORY) }
            return models
        }
        Files.list(MODEL_DIRECTORY).use { paths ->
            paths.filter(Files::isDirectory).forEach { directory ->
                val settings = Files.list(directory).use { files ->
                    files.filter {
                        Files.isRegularFile(it) && it.fileName.toString().endsWith(".model3.json")
                    }.sorted().toList()
                }
                val selected = settings.firstOrNull { it.fileName.toString() == "cat.model3.json" }
                    ?: settings.firstOrNull()
                if (selected != null) models += PetModel.external(selected)
            }
        }
        return models
    }

    override fun onEnabled() {
        refreshModels()
        reset()
    }

    override fun onDisabled() {
        reset()
    }

    private fun reset() {
        loaded = null
        loadedName = null
        failedName = null
        animator = null
        heldKeys.clear()
        lastFrame = 0L
    }

    /** Plays a motion whenever the bind is pressed, the way the original's behaviour shortcut does. */
    @Suppress("unused")
    private val motionHandler = handler<KeyboardKeyEvent> {
        val pressed = motionKey.getNewState(it, motionState)
        if (pressed != motionState) {
            motionState = pressed
            if (pressed) {
                val pet = animator ?: return@handler
                pet.playMotion(randomMotionKey() ?: return@handler)
            }
        }
    }

    @Suppress("unused")
    private val expressionHandler = handler<KeyboardKeyEvent> {
        val pressed = expressionKey.getNewState(it, expressionState)
        if (pressed != expressionState) {
            expressionState = pressed
            if (pressed) {
                val pet = animator ?: return@handler
                val expression = expressionValue.get()
                val key = expression.expressionKey ?: return@handler
                if (expression == PetExpression.None) pet.clearExpression() else pet.playExpression(key)
            }
        }
    }

    /** The box the pet was last drawn in, in GUI units: `left, top, right, bottom`. */
    private var lastRect: FloatArray? = null

    /** Test hook: the box the pet was last drawn in, in GUI units. */
    internal fun rectForTest(): FloatArray? = lastRect?.copyOf()

    /** The pet's current size, in GUI units. */
    internal val petSize: Float
        get() = sizeValue.get()

    /**
     * The pet's box on a screen of [guiWidth]x[guiHeight] GUI units, as `left, top, width, height`.
     *
     * One function answers where the pet is, so the HUD and the window's placement thumbnail cannot disagree: the
     * thumbnail maps this rectangle, and dragging in it writes the offsets this rectangle is built from.
     *
     * The box has the artwork's own proportions. The mascots are authored on a 612x354 canvas, and a square box would
     * either letterbox that canvas - an empty band above the desk - or stretch it, which flattens the cat.
     */
    internal fun screenRect(
        guiWidth: Float = mc.window.guiScaledWidth.toFloat(),
        guiHeight: Float = mc.window.guiScaledHeight.toFloat(),
    ): FloatArray {
        val width = petSize
        val height = width / PET_ASPECT
        val (left, top) = clampDeskPetOrigin(
            guiWidth, guiHeight, width, height,
            guiWidth - width - MARGIN_RIGHT - offsetXValue.get(),
            guiHeight - height - MARGIN_BOTTOM - offsetYValue.get(),
        )
        return floatArrayOf(left, top, width, height)
    }

    /**
     * Puts the pet's top-left corner at [left]/[top] of a screen of [guiWidth]x[guiHeight] GUI units.
     *
     * The corner is kept inside the screen, so a drag past the edge parks the pet against it instead of pushing it out
     * of sight; the offsets are then derived as the distance to the bottom-right corner, which is what they store.
     */
    internal fun movePet(left: Float, top: Float, guiWidth: Float, guiHeight: Float) {
        val width = petSize
        val height = width / PET_ASPECT
        val x = left.coerceIn(0f, (guiWidth - width).coerceAtLeast(0f))
        val y = top.coerceIn(0f, (guiHeight - height).coerceAtLeast(0f))
        offsetXValue.set((guiWidth - width - MARGIN_RIGHT - x).coerceIn(-OFFSET_LIMIT, OFFSET_LIMIT))
        offsetYValue.set((guiHeight - height - MARGIN_BOTTOM - y).coerceIn(-OFFSET_LIMIT, OFFSET_LIMIT))
    }

    /** Puts the pet back in its default corner - the bottom right, above the hotbar. */
    internal fun resetPosition() {
        offsetXValue.set(0f)
        offsetYValue.set(0f)
    }

    /** Test hook: the animator of the loaded pet, so a test can drive and inspect it directly. */
    internal fun animatorForTest(): DeskPetAnimator? = animator

    /** Test hook: the loaded model. */
    internal fun modelForTest(): Live2DModel? = loaded

    /**
     * What the pet window's readout shows: the paws' keys, the clip playing and the model in use.
     *
     * It is drawn from the live animator, not from settings, so it answers the question a player tuning `React` or
     * `Look` actually has - "is the pet seeing my input at all?".
     */
    internal fun readout(): List<Pair<String, String>> {
        val pet = animator
        return listOf(
            "Left paw" to (pet?.activeKey(Live2DModel.Side.LEFT) ?: "-"),
            "Right paw" to (pet?.activeKey(Live2DModel.Side.RIGHT) ?: "-"),
            "Motion" to (pet?.currentMotionName ?: "-"),
            "Model" to "${modelValue.get().tag} · ${sizeValue.get().toInt()}px",
        )
    }

    /** Test hook: the pet's current size setting, in GUI units. */
    internal fun sizeForTest(): Float = petSize

    /** Test hook: writes the pet's size, so a window test can prove the row reaches the module. */
    internal fun setSizeForTest(size: Float) {
        sizeValue.set(size)
    }

    private fun randomMotionKey(): String? {
        // The reference runtime binds its behaviour shortcuts to a specific clip, not to a random one: the first entry
        // of the model's first motion group, in file order. `motions` is read in that order, so its first key is it.
        return loaded?.motions?.keys?.firstOrNull { it !in (loaded?.lockMotions ?: emptySet()) }
    }

    private val sound: SoundEvent = SoundEvent.createVariableRangeEvent(clientIdentifier("live2d_motion1"))

    /** Plays a motion's own sound, the way the original plays its model files' `Sound` reference. */
    private fun playMotionSound(motion: Live2DMotion) {
        if (!soundValue.get() || motion.sound == null) return
        mc.soundManager.play(SimpleSoundInstance.forUI(sound, 1f))
    }

    private fun newAnimator(petModel: Live2DModel): DeskPetAnimator =
        DeskPetAnimator(petModel, ::playMotionSound)

    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (!running || !inGame || mc.gui.hud.isHidden) return@handler
        val petModel = loadModel(modelValue.get()) ?: return@handler
        val pet = animator ?: newAnimator(petModel).also { animator = it }
        advance(pet)

        val rect = screenRect()
        val left = rect[0]
        val top = rect[1]
        val width = rect[2]
        val height = rect[3]
        lastRect = floatArrayOf(left, top, left + width, top + height)
        drawPet(event.context, petModel, pet, left, top, width, height, sceneValue.get())
    }

    /**
     * Advances the pet one step, at most once per configured frame interval.
     *
     * Both the HUD and the settings window's preview call this, and they share one clock: whichever draws first in a
     * frame advances the pet and the other simply re-draws the same pose. Without that, opening the window would play
     * the pet's animations at double speed.
     */
    private fun advance(pet: DeskPetAnimator) {
        val now = System.currentTimeMillis()
        val delta = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceIn(0f, 0.25f)
        val frameInterval = 1000L / fpsValue.get().coerceAtLeast(1)
        val elapsed = if (lastFrame == 0L) Long.MAX_VALUE else now - lastFrame
        if (elapsed < frameInterval) return
        lastFrame = now
        if (reactValue.get()) sampleInput(pet) else releaseAll(pet)
        val look = if (lookValue.get()) cameraLook() else (0f to 0f)
        val aimed = if (mirrorLookValue.get()) -look.first to look.second else look
        pet.update(aimed.first, aimed.second, delta, animateValue.get(), blinkValue.get())
    }

    /**
     * Draws the pet - the desk, the lit keycaps and the model - into [context] inside the rectangle given.
     *
     * The HUD and the settings window use this same call, so the picture being tuned in the window is the picture the
     * player will see in the game, not a second renderer that might drift from it.
     */
    private fun drawPet(
        context: GuiGraphicsExtractor,
        petModel: Live2DModel,
        pet: DeskPetAnimator,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        scene: Boolean,
    ) {
        // The rectangle is used as given: the render state fits the model's canvas inside it with the aspect kept, so
        // the HUD can pass a square box and the pet window a box cut to the artwork's own proportions, and both come
        // out uncropped.
        // The model's art reaches past its canvas - the soft shadow meshes live out there - and Cubism clips those to
        // the canvas. Without the same clip they are drawn as long stray slivers across the screen.
        val bounds = context.getBounds(left, top, left + width, top + height)
            .clipToViewport(context.guiWidth(), context.guiHeight()) ?: return

        // One element, one texture, one pipeline. Minecraft groups GUI elements by pipeline and texture before drawing
        // them, so the desk in its own texture and the cat in another could be reordered against each other however
        // they were submitted - the keyboard disappeared behind the cat and the near paw was cut off by an element
        // boundary that fell between the arm and the hand. The model pages and the artwork therefore share one atlas,
        // and this element emits the whole composition in paint order: desk, cat, then the two optional key highlights.
        val keys = if (!scene) {
            emptyList()
        } else {
            buildList {
                pet.activeKey(Live2DModel.Side.LEFT)?.let { name ->
                    petModel.keyLayer(Live2DModel.Side.LEFT, name)?.let(::add)
                }
                pet.activeKey(Live2DModel.Side.RIGHT)?.let { name ->
                    petModel.keyLayer(Live2DModel.Side.RIGHT, name)?.let(::add)
                }
            }
        }

        context.guiRenderState.addGuiElement(
            Live2DModelRenderState(
                pet.instance, left, top, width, height,
                petModel.pageVBase, petModel.pageVScale, petModel.pageUScale, opacityValue.get(),
                mirrorValue.get(), scene,
                petModel.texture,
                if (scene) petModel.background else null, keys,
                context.copyPosePooled(), bounds, bounds,
            ),
        )
    }

    /**
     * Draws the pet into a window, for the settings screen's preview.
     *
     * It is the same renderer as the HUD, fed by the same animator, so a setting changed in the window is visible in
     * the preview immediately - that is the whole point of showing the pet at all.
     */
    internal fun drawPreview(graphics: GuiGraphicsExtractor, left: Float, top: Float, width: Float, height: Float) {
        val petModel = loadModel(modelValue.get()) ?: return
        val pet = animator ?: newAnimator(petModel).also { animator = it }
        // The preview is a window into the same pet, so it advances on the same clock. When the module is enabled the
        // HUD advances it too; [advance] hands the step to whichever draws first in a frame.
        advance(pet)
        // The window may be any shape; the pet keeps the artwork's proportions and is centred in it.
        val drawWidth = minOf(width, height * PET_ASPECT)
        val drawHeight = drawWidth / PET_ASPECT
        drawPet(
            graphics, petModel, pet,
            left + (width - drawWidth) / 2f, top + (height - drawHeight) / 2f,
            drawWidth, drawHeight, sceneValue.get(),
        )
    }

    /**
     * Feeds the player's keys and mouse buttons into the pet.
     *
     * The keycap name comes from the key the player actually bound, so a rebound key lights the cap it was bound to
     * rather than a fixed one; a key the artwork has no layer for is simply not shown, which is how the original
     * degrades on a keyboard it has no art for.
     */
    private fun sampleInput(pet: DeskPetAnimator) {
        val options = mc.options
        if (keyboardValue.get()) {
            val mappings = buildList {
                addAll(HANDLED_MAPPINGS.map { options.keyMappingsByName(it) })
                addAll(options.keyHotbarSlots.toList())
                add(options.keyInventory)
                add(options.keyDrop)
                add(options.keySwapOffhand)
                add(options.keyPickItem)
                add(options.keyChat)
                add(options.keyCommand)
                add(options.keyPlayerList)
                add(options.keyTogglePerspective)
                add(options.keySmoothCamera)
                add(options.keySaveHotbarActivator)
                add(options.keyLoadHotbarActivator)
                add(options.keyAdvancements)
            }
            val seen = HashSet<String>()
            for (mapping in mappings) {
                if (mapping != null) feedKey(pet, mapping, seen)
            }
        } else {
            releaseKeys(pet)
        }

        pet.setMouse(
            mouseValue.get() && options.keyAttack.isDown,
            mouseValue.get() && options.keyUse.isDown,
        )
    }

    /**
     * Feeds one key mapping to the pet, unless its cap is already accounted for or its state did not change.
     *
     * Several mappings can be bound to the same key; the first one seen owns that cap for the frame.
     */
    private fun feedKey(pet: DeskPetAnimator, mapping: KeyMapping, seen: MutableSet<String>) {
        val name = keyCapName(mapping.key) ?: return
        if (!seen.add(name)) return
        val down = mapping.isDown
        if (heldKeys[name] == down) return
        heldKeys[name] = down
        pet.setKey(name, down)
    }

    private fun releaseKeys(pet: DeskPetAnimator) {
        for (name in heldKeys.keys) pet.setKey(name, false)
        heldKeys.clear()
    }

    private fun releaseAll(pet: DeskPetAnimator) {
        releaseKeys(pet)
        pet.setMouse(false, false)
    }

    /**
     * The look, in `-1..1` on each axis, from the camera.
     *
     * The desktop pet follows the pointer; a pet that hangs over the game has no pointer to follow, so it follows the
     * camera instead - turning right turns its head right. The range is the camera's own: half a turn to each side and
     * straight up or down.
     *
     * The vertical axis is negated because the two conventions disagree: a camera pitch grows as the player looks
     * *down*, while the artwork's head angle grows as the head looks *up*, so copying the pitch straight across made
     * the pet look at the sky whenever the player looked at the ground.
     */
    private fun cameraLook(): Pair<Float, Float> {
        val player = mc.player ?: return 0f to 0f
        return deskPetLook(player.yRot, player.xRot, lookSensitivityValue.get())
    }

    private fun loadModel(name: PetModel): Live2DModel? {
        val current = loaded
        if (current != null && loadedName == name) return current
        if (failedName == name) return null
        val model = name.externalSettings?.let(Live2DModel::load) ?: Live2DModel.load(name.settings)
        if (model == null) {
            failedName = name
            return null
        }
        loaded = model
        loadedName = name
        failedName = null
        animator = newAnimator(model)
        heldKeys.clear()
        return model
    }

    private fun Options.keyMappingsByName(name: String): KeyMapping? =
        keyMappings.firstOrNull { it.name == name }

    /**
     * The artwork's name for a bound key, or `null` when it has none.
     *
     * The names are the ones the layers are filed under (`KeyW`, `Space`, `ShiftLeft`, `UpArrow`). The game's own key
     * names are used rather than raw scan codes, so a keyboard layout the game understands maps the same way. Which
     * hand a key belongs to follows from the artwork too: the arrows are the right hand, everything else the left.
     */
    private fun keyCapName(key: InputConstants.Key): String? {
        val name = key.name.removePrefix("key.keyboard.")
        if (name == key.name || name == "unknown") return null
        return when {
            name.length == 1 && name[0] in 'a'..'z' -> "Key" + name[0].uppercaseChar()
            name.length == 1 && name[0] in '0'..'9' -> "Num" + name
            name.startsWith("keypad.") -> null
            else -> when (name) {
                "space" -> "Space"
                "left.shift" -> "ShiftLeft"
                "right.shift" -> "ShiftRight"
                "left.control" -> "ControlLeft"
                "right.control" -> "ControlRight"
                "left.alt" -> "Alt"
                "right.alt" -> "AltGr"
                "left.super" -> "Meta"
                "enter" -> "Return"
                "tab" -> "Tab"
                "escape" -> "Escape"
                "backspace" -> "Backspace"
                "caps.lock" -> "CapsLock"
                "delete" -> "Delete"
                "grave.accent" -> "BackQuote"
                "slash" -> "Slash"
                "up" -> "UpArrow"
                "down" -> "DownArrow"
                "left" -> "LeftArrow"
                "right" -> "RightArrow"
                // The keyboard artwork files every function key under one cap.
                in FUNCTION_KEYS -> "Fn"
                else -> null
            }
        }
    }

    private val FUNCTION_KEYS = setOf(
        "f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10", "f11", "f12",
    )

    data class PetModel private constructor(
        override val tag: String,
        val folder: String,
        val externalSettings: Path? = null,
    ) : Tagged {
        val settings get() = Live2DModel.bundled(folder)

        companion object {
            val STANDARD = PetModel("Standard", "standard")
            val KEYBOARD = PetModel("Keyboard", "keyboard")
            val GAMEPAD = PetModel("Gamepad", "gamepad")
            val entries = listOf(STANDARD, KEYBOARD, GAMEPAD)

            fun external(settings: Path): PetModel {
                val path = settings.toAbsolutePath().normalize()
                val name = path.parent?.fileName?.toString() ?: path.fileName.toString()
                return PetModel("Custom: $name", name, path)
            }
        }
    }

    /** The joke faces the bundled models ship, by file; `None` leaves the pet neutral. */
    enum class PetExpression(override val tag: String, val expressionKey: String?) : Tagged {
        None("None", null),
        ThugLife("ThugLife", "live2d_expression1.exp3.json"),
        Ascend("Ascend", "live2d_expression2.exp3.json"),
    }

    /** Vanilla mappings whose keys are part of the pet's input; a few are added directly above. */
    private val HANDLED_MAPPINGS = listOf(
        "key.jump", "key.shift", "key.sprint",
        "key.forward", "key.back", "key.left", "key.right",
    )

    /** Room the pet keeps from the bottom-right corner of the screen when its offsets are zero. */
    private const val MARGIN_RIGHT = 12f

    /**
     * The mascots' canvas proportions, `612 / 354`.
     *
     * Every bundled model is authored on that canvas, and the background artwork fills it, so the pet's box has to
     * have the same shape or the desk and the cat come out stretched.
     */
    internal const val PET_ASPECT = 612f / 354f

    /** The hotbar sits under the pet, so it clears the bottom edge by a little more than the right one. */
    private const val MARGIN_BOTTOM = 24f

    /**
     * How far the pet may be pushed from that corner.
     *
     * It has to cover a whole screen at GUI scale 1 - a 4K window is about 3840 units wide - or the window's thumbnail
     * could only place the pet in the corner region it was allowed to reach.
     */
    private const val OFFSET_LIMIT = 4096f
}

/** Keeps an old saved offset inside the current window after either the window or the pet changes size. */
internal fun clampDeskPetOrigin(
    guiWidth: Float,
    guiHeight: Float,
    width: Float,
    height: Float,
    left: Float,
    top: Float,
): Pair<Float, Float> = left.coerceIn(0f, (guiWidth - width).coerceAtLeast(0f)) to
    top.coerceIn(0f, (guiHeight - height).coerceAtLeast(0f))

/**
 * The camera's rotation as the pet's look input, `-1..1` on each axis.
 *
 * Kept out of the module so the two sign conventions can be checked without a client: a camera yaw grows as the player
 * turns *left*, and a camera pitch grows as the player looks *down*, while the artwork's head angle grows as the head
 * turns left and as it looks *up*. The horizontal axes therefore agree and the vertical one has to be flipped.
 */
internal fun deskPetLook(yRot: Float, xRot: Float, sensitivity: Float = 1f): Pair<Float, Float> {
    if (sensitivity == 0f) return 0f to 0f
    return (yRot / 180f * sensitivity).coerceIn(-1f, 1f) to
        (-xRot / 90f * sensitivity).coerceIn(-1f, 1f)
}
