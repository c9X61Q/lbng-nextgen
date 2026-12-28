/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.module.modules.render

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.DisconnectEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.MouseCursorEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.live2d.BongoCatGamepad
import net.ccbluex.liquidbounce.features.hud.live2d.BongoCatBehavior
import net.ccbluex.liquidbounce.features.hud.live2d.BongoCatModelMode
import net.ccbluex.liquidbounce.features.hud.live2d.BongoCatPointer
import net.ccbluex.liquidbounce.features.hud.live2d.BongoCatShortcuts
import net.ccbluex.liquidbounce.features.hud.live2d.DeskPetAnimator
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModel
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModelRenderState
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativePositionEditorScreen
import net.ccbluex.liquidbounce.render.clipToViewport
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.utils.client.clientIdentifier
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvent
import net.minecraft.util.Util
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.ceil
import kotlin.math.pow

/** Minecraft input and lifecycle for BongoCat, including configs saved as DeskPet. */
@Suppress("TooManyFunctions")
object ModuleDeskPet : ClientModule("BongoCat", ModuleCategories.RENDER, aliases = listOf("DeskPet", "Pet")) {
    internal val modelDirectory = ConfigSystem.rootFolder.toPath().resolve("deskpet/models")
    private val choices = findModels()
    private val model = enumChoice("Model", PetModel.STANDARD, choices)
    private val sizeValue = float("Size", 128f, 32f..480f, "px")
    internal val opacityValue = float("Opacity", 1f, 0f..1f)
    private val offsetX = float("OffsetX", 0f, -4096f..4096f).notAnOption()
    private val offsetY = float("OffsetY", 0f, -4096f..4096f).notAnOption()
    private val react by boolean("React", true)
    internal val keyboardValue = boolean("Keyboard", true)
    internal val mouseValue = boolean("Mouse", true)
    internal val lookSensitivityValue = float("LookSensitivity", 1f, 0f..2f)
    private val look by boolean("Look", true)
    private val centerMouse by boolean("CenterMouseOnPet", true)
    private val hideOnHover by boolean("HideOnHover", false)
    private val hideDelay by float("HideDelay", 0f, 0f..60f, "s")
    private val autoRelease by float("AutoRelease", 3f, 0.05f..30f, "s")
    private val blink by boolean("Blink", true)
    private val sound by boolean("Sound", true)
    private val scene by boolean("Scene", true)
    private val mirror by boolean("Mirror", false)
    private val mirrorLook by boolean("MirrorLook", false)
    private val animate by boolean("Animate", true)
    private val motionKey by bind("PlayMotion")
    private val expressionKey by bind("PlayExpression")
    private val expression by enumChoice("Expression", PetExpression.None)
    private val fps by int("FPS", 60, 1..240)
    private val shortcuts = tree(ValueGroup("BehaviorShortcuts"))
    private val modelShortcuts by shortcuts.boolean("ModelShortcuts", true)
    private val behaviorBindings = listOf("Lightning", "Wave", "HoldLightning", "HoldWave", "Neutral", "ThugLife", "Ascend",
        "Behavior8", "Behavior9", "Behavior10")
        .mapIndexed { index, label ->
            val keyCode = if (index == 9) InputConstants.KEY_0 else InputConstants.KEY_1 + index
            val key = InputConstants.Type.KEYBOARD.getOrCreate(keyCode)
            shortcuts.bind(label, InputBind(key, InputBind.BindAction.TOGGLE, setOf(InputBind.Modifier.ALT)))
        }

    private data class Scene(val choice: PetModel, val asset: Live2DModel, val pet: DeskPetAnimator) {
        val shortcuts = BongoCatShortcuts(choice.externalSettings)
        val behaviors = asset.motions.keys.map { BongoCatBehavior(it, true) } +
            asset.expressions.keys.map { BongoCatBehavior(it, false) }
    }

    private var current: Scene? = null
    private var failed: PetModel? = null
    private data class HeldKey(val name: String, val pressedAt: Long)
    private val keys = LinkedHashMap<Int, HeldKey>()
    private val applied = LinkedHashSet<String>()
    private val gamepad = BongoCatGamepad()
    private val cursor = BongoCatPointer()
    private val web = BongoCatOverlay()
    private var leftClick = false
    private var rightClick = false
    private var motionPressed = false
    private var expressionPressed = false
    private var lastStep = 0L
    private var revision = 0
    private var frame: ByteArray? = null
    private var lastRect: FloatArray? = null
    private var gaze: Pair<Float, Float>? = null
    private var hoveredSince: Long? = null
    private var hoverHidden = false
    private val motionSound = SoundEvent.createVariableRangeEvent(clientIdentifier("live2d_motion1"))

    private val showHud get() = running && inGame && !mc.gui.hud.isHidden

    override fun onEnabled() = refreshModels()
    override fun onDisabled() = reset()

    private val disconnect = handler<DisconnectEvent> { reset() }
    private val tick = handler<GameTickEvent> {
        if (!mc.isWindowActive) clearInput()
        hoverHidden = showHud && shouldHideOnHover(System.nanoTime())
        web.update(showHud && !hoverHidden)
    }

    private val keyboard = handler<KeyboardKeyEvent> { event ->
        if (!mc.isWindowActive) return@handler
        if (event.isPressed) {
            bongoKeyCap(event.key.name)?.let { keys[event.scanCode] = HeldKey(it, System.nanoTime()) }
        }
        if (event.isReleased) keys.remove(event.scanCode)
        current?.pet?.let(::syncKeyboard)
        val motion = motionKey.getNewState(event, motionPressed)
        val face = expressionKey.getNewState(event, expressionPressed)
        if (motion && !motionPressed) load()?.let { it.behaviors.firstOrNull()?.play(it.pet) }
        if (face && !expressionPressed) {
            load()?.pet?.let { pet -> expression.key?.let(pet::playExpression) ?: pet.clearExpression() }
        }
        motionPressed = motion
        expressionPressed = face
        if (!event.isPressed || !showHud) return@handler
        val state = load() ?: return@handler
        val matching = if (modelShortcuts) {
            bongoKeyCap(event.key.name)?.let { state.shortcuts.keyboard(it, event.mods) }.orEmpty()
        } else emptyList()
        if (matching.isEmpty()) {
            val shortcut = behaviorBindings.indexOfFirst { it.get().matchesKeyPress(event) }
            state.behaviors.getOrNull(shortcut)?.play(state.pet)
        } else {
            matching.forEach { it.play(state.pet) }
        }
    }

    private val mouse = handler<MouseButtonEvent> { event ->
        if (event.isLeftButton) leftClick = event.isPressed
        if (event.isRightButton) rightClick = event.isPressed
        val shortcut = behaviorBindings.indexOfFirst { it.get().matchesMousePress(event) }
        if (shortcut >= 0) load()?.let { it.behaviors.getOrNull(shortcut)?.play(it.pet) }
    }

    private val pointerMotion = handler<MouseCursorEvent> { event ->
        if (mc.isWindowActive && mc.mouseHandler.isMouseGrabbed) {
            cursor.move(event.relativeX, event.relativeY, mc.window.screenWidth, mc.window.screenHeight)
        } else {
            cursor.reset()
        }
    }

    private val overlay = handler<OverlayRenderEvent> { event ->
        if (!showHud) return@handler
        val state = load() ?: return@handler
        advance(state)
        val rect = screenRect()
        lastRect = floatArrayOf(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3])
        if (!hoverHidden && !web.drawsPet(state.asset.web.id)) drawNative(event.context, state, rect)
    }

    private fun load(): Scene? {
        val choice = model.get()
        current?.takeIf { it.choice == choice }?.let { return it }
        if (choice == failed) return null
        val asset = if (choice.externalSettings == null) Live2DModel.load(choice.settings)
            else Live2DModel.load(choice.externalSettings)
        if (asset == null) {
            failed = choice
            current = null
            return null
        }
        val pet = DeskPetAnimator(asset) { clip ->
            if (sound && clip.sound != null) mc.soundManager.play(SimpleSoundInstance.forUI(motionSound, 1f))
        }
        gamepad.close()
        applied.clear()
        lastStep = 0L
        frame = null
        return Scene(choice, asset, pet).also { current = it }
    }

    private fun advance(state: Scene) {
        val now = System.nanoTime()
        val elapsed = now - lastStep
        if (lastStep != 0L && elapsed < 1_000_000_000L / fps) return
        val delta = if (lastStep == 0L) 0f else (elapsed / 1e9f).coerceIn(0f, 0.25f)
        lastStep = now
        val pet = state.pet
        val input = react && mc.isWindowActive
        keys.values.removeIf { key ->
            val timeout = when {
                key.name == "CapsLock" -> 100_000_000L
                Util.getPlatform() == Util.OS.WINDOWS -> (autoRelease * 1e9f).toLong()
                else -> Long.MAX_VALUE
            }
            now - key.pressedAt >= timeout
        }
        syncKeyboard(pet)
        pet.setMouse(input && mouseValue.get() && leftClick, input && mouseValue.get() && rightClick)
        if (state.choice.mode == BongoCatModelMode.GAMEPAD && input) {
            gamepad.update(pet, now) { button ->
                if (modelShortcuts) state.shortcuts.gamepad(button).forEach { it.play(pet) }
            }
        } else {
            gamepad.reset(pet)
        }
        val (x, y) = pointer(delta)
        val steps = ceil(delta * 30f).toInt().coerceIn(1, 8)
        repeat(steps) { pet.update(if (mirrorLook) -x else x, y, delta / steps, animate, blink) }
        revision++
        frame = null
    }

    private fun syncKeyboard(pet: DeskPetAnimator) {
        val wanted = if (react && mc.isWindowActive && keyboardValue.get()) {
            keys.values.mapTo(LinkedHashSet()) { it.name }
        } else emptySet()
        for (key in applied) if (key !in wanted) pet.setKey(key, false)
        for (key in wanted) if (key !in applied) pet.setKey(key, true)
        applied.clear()
        applied.addAll(wanted)
    }

    private fun shouldHideOnHover(now: Long): Boolean {
        val mouse = mc.mouseHandler
        val screen = mc.gui.screen()
        val editor = screen is NativePositionEditorScreen ||
            (screen as? CustomStandaloneMinecraftScreen)?.hudEditorSelected == true
        if (!hideOnHover || editor || mouse.isMouseGrabbed || !mc.isWindowActive) {
            hoveredSince = null
            return false
        }
        val (left, top, width, height) = screenRect()
        val x = mouse.xpos() * mc.window.guiScaledWidth / mc.window.screenWidth
        val y = mouse.ypos() * mc.window.guiScaledHeight / mc.window.screenHeight
        if (x < left || x >= left + width || y < top || y >= top + height) {
            hoveredSince = null
            return false
        }
        val since = hoveredSince ?: now.also { hoveredSince = it }
        return now - since >= (hideDelay * 1e9f).toLong()
    }

    private fun pointer(delta: Float): Pair<Float, Float> {
        if (!look || !mc.isWindowActive) {
            cursor.reset()
            gaze = null
            return 0f to 0f
        }
        val target = pointerTarget()
        val old = gaze ?: target
        val step = 1f - 0.75f.pow(delta * 60f)
        return (old.first + (target.first - old.first) * step to old.second + (target.second - old.second) * step)
            .also { gaze = it }
    }

    private fun pointerTarget(): Pair<Float, Float> {
        val sensitivity = lookSensitivityValue.get()
        val mouse = mc.mouseHandler
        if (mouse.isMouseGrabbed) return cursor.capturedLook(sensitivity)
        cursor.reset()
        val xRatio = mouse.xpos().toFloat() / mc.window.screenWidth
        val yRatio = mouse.ypos().toFloat() / mc.window.screenHeight
        val (left, top, width, height) = screenRect()
        val centreX = if (centerMouse) (left + width / 2) / mc.window.guiScaledWidth else 0.5f
        val centreY = if (centerMouse) (top + height / 2) / mc.window.guiScaledHeight else 0.5f
        return BongoCatPointer.look(xRatio, yRatio, centreX, centreY, sensitivity)
    }

    internal fun webAsset(): Live2DModel? = if (showHud) load()?.asset else null

    internal fun webFrame(after: Int?): ByteArray? {
        val asset = webAsset() ?: return null
        val state = checkNotNull(current)
        advance(state)
        if (after == revision) return null
        return frame ?: asset.web.frame(revision, state.pet, opacityValue.get(), mirror, scene).also { frame = it }
    }

    internal fun hudReady(model: Int?) { web.renderedModel = model }
    internal fun webHudForTest() = current?.asset?.web?.id?.let(web::drawsPet) == true

    private fun clearInput() {
        keys.clear()
        leftClick = false
        rightClick = false
        motionPressed = false
        expressionPressed = false
        cursor.reset()
        gaze = null
    }

    private fun reset() {
        web.close()
        gamepad.close()
        clearInput()
        applied.clear()
        current = null
        failed = null
        lastStep = 0L
        lastRect = null
        frame = null
        hoveredSince = null
        hoverHidden = false
    }

    internal val petSize get() = sizeValue.get()

    internal fun screenRect(
        guiWidth: Float = mc.window.guiScaledWidth.toFloat(), guiHeight: Float = mc.window.guiScaledHeight.toFloat(),
    ): FloatArray {
        val aspect = current?.asset?.model?.let { it.canvasWidth / it.canvasHeight } ?: PET_ASPECT
        val width = minOf(petSize, guiWidth, guiHeight * aspect)
        val height = width / aspect
        val (left, top) = clampDeskPetOrigin(guiWidth, guiHeight, width, height,
            guiWidth - width - MARGIN_RIGHT - offsetX.get(), guiHeight - height - MARGIN_BOTTOM - offsetY.get())
        return floatArrayOf(left, top, width, height)
    }

    internal fun movePet(left: Float, top: Float, guiWidth: Float, guiHeight: Float) {
        val rect = screenRect(guiWidth, guiHeight)
        val (x, y) = clampDeskPetOrigin(guiWidth, guiHeight, rect[2], rect[3], left, top)
        offsetX.set((guiWidth - rect[2] - MARGIN_RIGHT - x).coerceIn(-4096f, 4096f))
        offsetY.set((guiHeight - rect[3] - MARGIN_BOTTOM - y).coerceIn(-4096f, 4096f))
    }

    internal fun resetPosition() {
        offsetX.set(0f)
        offsetY.set(0f)
    }

    internal fun refreshModels() {
        choices.clear()
        choices.addAll(findModels())
        model.refreshChoices()
        failed = null
    }

    internal fun selectImportedModel(directory: Path): String? {
        val candidates = findModels().filter { it.externalSettings?.startsWith(directory) == true }
        val selected = candidates.firstOrNull { Live2DModel.load(checkNotNull(it.externalSettings)) != null }
            ?: return null
        refreshModels()
        model.set(selected)
        return selected.tag
    }

    private fun findModels() = LinkedHashSet(PetModel.entries).apply {
        if (!Files.isDirectory(modelDirectory)) runCatching { Files.createDirectories(modelDirectory) }
        if (Files.isDirectory(modelDirectory)) Files.list(modelDirectory).use { folders ->
            val names = HashSet<String>()
            folders.filter { Files.isDirectory(it) && !it.fileName.toString().startsWith('.') }.sorted().forEach { folder ->
                customModel(folder, folder.fileName.toString())?.let { if (names.add(it.tag.lowercase())) add(it) }
                for (mode in BongoCatModelMode.entries) {
                    val child = folder.resolve(mode.folder)
                    if (BongoCatModelMode.read(child) == mode) {
                        customModel(child, "${folder.fileName} · ${mode.folder}")?.let {
                            if (names.add(it.tag.lowercase())) add(it)
                        }
                    }
                }
            }
        }
    }

    private fun customModel(folder: Path, name: String): PetModel? {
        val settings = Files.list(folder).use { files ->
            files.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".model3.json", ignoreCase = true) }
                .min(compareBy<Path> { it.fileName.toString() != "cat.model3.json" }.thenBy { it })
                .orElse(null)
        } ?: return null
        val mode = BongoCatModelMode.read(folder) ?: BongoCatModelMode.STANDARD
        return PetModel("Custom: $name", folder.fileName.toString(), settings, mode)
    }

    private fun drawNative(graphics: GuiGraphicsExtractor, state: Scene, rect: FloatArray) {
        val (left, top, width, height) = rect
        val bounds = graphics.getBounds(left, top, left + width, top + height)
            .clipToViewport(graphics.guiWidth(), graphics.guiHeight()) ?: return
        val asset = state.asset
        val layers = if (scene) Live2DModel.Side.entries.mapNotNull { side ->
            state.pet.activeKey(side)?.let { key -> asset.keyLayer(side, key) }
        } else emptyList()
        graphics.guiRenderState.addGuiElement(Live2DModelRenderState(
            state.pet.instance, left, top, width, height, asset.pageVBase, asset.pageVScale, asset.pageUScale,
            opacityValue.get(), mirror, scene, asset.texture, asset.background.takeIf { scene }, layers,
            graphics.copyPosePooled(), bounds, bounds,
        ))
    }

    internal fun availableModelsForTest() = model.choices.toList()
    internal fun currentModelForTest() = model.get()
    internal fun selectModelForTest(choice: PetModel) { model.set(choice) }
    internal fun rectForTest() = lastRect?.copyOf()
    internal fun animatorForTest() = current?.pet
    internal fun modelForTest() = current?.asset

    internal data class PetModel(
        override val tag: String,
        val folder: String,
        val externalSettings: Path? = null,
        val mode: BongoCatModelMode = BongoCatModelMode.STANDARD,
    ) : Tagged {
        val settings get() = Live2DModel.bundled(folder)

        companion object {
            val STANDARD = PetModel("Standard", "standard")
            val KEYBOARD = PetModel("Keyboard", "keyboard", mode = BongoCatModelMode.KEYBOARD)
            val GAMEPAD = PetModel("Gamepad", "gamepad", mode = BongoCatModelMode.GAMEPAD)
            val entries = listOf(STANDARD, KEYBOARD, GAMEPAD)
        }
    }

    enum class PetExpression(override val tag: String, val key: String?) : Tagged {
        None("None", null), ThugLife("ThugLife", "live2d_expression1.exp3.json"),
        Ascend("Ascend", "live2d_expression2.exp3.json"),
    }

    internal const val PET_ASPECT = 612f / 354f
    private const val MARGIN_RIGHT = 12f
    private const val MARGIN_BOTTOM = 24f
}

internal fun clampDeskPetOrigin(
    guiWidth: Float, guiHeight: Float, width: Float, height: Float, left: Float, top: Float,
) = left.coerceIn(0f, (guiWidth - width).coerceAtLeast(0f)) to top.coerceIn(0f, (guiHeight - height).coerceAtLeast(0f))
