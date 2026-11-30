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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2

import net.ccbluex.fastutil.enumSetAllOf
import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.FloatValueProvider
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.combat.Targets
import net.ccbluex.liquidbounce.utils.render.placement.PlacementRenderer
import net.minecraft.core.BlockPos

/**
 * Crystal Aura 2
 *
 * Places and detonates end crystals around three rules:
 *
 * 1. **The camera never moves.** Every turn it takes is silent: the server receives the aim and the player's own view
 *    stays where they left it. The turn is held until the server has arrived before anything is placed or hit, so an
 *    action never leaves along an angle the server has not been told about yet.
 * 2. **Input goes through the game's own paths.** Placement uses the same block-use path a right click takes, and
 *    detonation the same attack path a left click takes, so client and server agree about what happened.
 * 3. **The defaults are the product.** A fresh install already works: the main page has six settings, and the numbers
 *    that decide damage and safety live under [Advanced], where the three presets adjust them together.
 *
 * The work itself lives in [CrystalAura2Planner], one step per tick. This object owns the configuration, the lifecycle
 * and the single piece of state the planner reads back - what the module is doing right now.
 */
@Suppress("TooManyFunctions")
object ModuleCrystalAura2 : ClientModule(
    "CrystalAura2",
    ModuleCategories.COMBAT,
    aliases = listOf("AutoCrystal2", "CA2"),
    disableOnQuit = true,
) {

    /**
     * What the module is doing right now, for the optional status line.
     *
     * The spec asks that what is shown is real rather than a prediction: [Rotating] means an aim has been sent and the
     * module is waiting for the server to arrive, [Acting] means the action is being issued on this tick, and [Waiting]
     * means a delay has not elapsed yet. Nothing here is inferred from what the module hopes will happen.
     */
    internal enum class Stage {
        Idle,
        NoTarget,
        OutOfRange,
        NoCrystal,
        NoBase,
        LowDamage,
        Searching,
        Rotating,
        Acting,
        Waiting,
    }

    /** The presets the spec asks for: real differences in behaviour, not just a label. */
    internal enum class Preset(override val tag: String) : Tagged {

        /** The default: acts on its own, keeps self-damage low, turns silently. */
        Balanced("Balanced"),

        /** For fights the player would rather not lose: only clear wins, almost no self-damage, slower. */
        Conservative("Conservative"),

        /** Rushes the damage: accepts more self-damage and acts as fast as the delays allow. */
        Aggressive("Aggressive"),

        /** A number was changed by hand, so the preset label no longer describes the settings. */
        Custom("Custom"),
    }

    internal enum class Rotation(override val tag: String) : Tagged {
        Silent("Silent"),
        None("None"),
    }

    // ---- main page ----

    private val preset = enumChoice("Preset", Preset.Balanced).onChanged { applyPreset(it as Preset) }
    private var applyingPreset = false

    /** How far a crystal is placed or hit from the eye. */
    internal val range = float("Range", 4.5f, 1f..6f, "blocks")

    /**
     * Who to fight. The tracker is the project's own: it owns the target range, the field of view, the hurt-time
     * filter and the priority order, so the module does not reimplement enemy selection and does not add a second
     * "Range" that means something slightly different.
     */
    internal val targetTracker = tree(
        CrystalAura2TargetTracker(FloatValueProvider("Range", 8f, 3f..16f)),
    )

    internal val placeEnabled = boolean("Place", true)
    internal val breakEnabled = boolean("Break", true)

    /**
     * How the module turns.
     *
     * `Silent` is the default and what this module is built around: the server is given the aim and the camera does not
     * move. `None` acts without turning at all, which is only useful when the player is already looking at the spot.
     */
    private val rotationMode = enumChoice("Rotation", Rotation.Silent)

    /** Whether the crystal slot is chosen silently, so the hotbar does not visibly jump. */
    internal val autoSwitch = boolean("AutoSwitch", true)

    private val renderer = tree(
        PlacementRenderer(
            "TargetRendering",
            true,
            this,
            keep = false,
            clump = false,
            defaultColor = Color4b.WHITE.with(a = 90),
        ),
    )
    private var renderedTarget: BlockPos? = null

    // ---- advanced page ----

    internal object Advanced : ValueGroup("Advanced") {
        /**
         * Absolute ceiling for the damage one explosion may deal to the player.
         *
         * This is the *anti-suicide* ceiling, not the "worth it" test: a close-range crystal normally costs more than
         * 2 HP even with armour, so a 2 HP default rejects every legal base and the module idles forever in real
         * fights. [minEfficiency] decides whether a hit is worth its cost; this number only refuses hits that are too
         * expensive outright.
         */
        val maxSelfDamage = float("MaxSelfDamage", 12f, 0f..20f, "HP").onChanged { advancedEdited() }

        /** How much damage a crystal has to deal to the target to be worth placing or hitting. */
        val minEnemyDamage = float("MinEnemyDamage", 5f, 0f..20f, "HP").onChanged { advancedEdited() }

        /**
         * Share of the explosion's total damage that must land on the enemy, in percent.
         *
         * An absolute self-damage ceiling alone cannot tell a good trade from a bad one: hurting the enemy for 5 HP
         * while taking 10 HP is a loss even when both numbers are inside their limits. 50 means the enemy must take at
         * least as much as the player, which is the usual "efficient" crystal trade.
         */
        val minEfficiency = int("MinEfficiency", 50, 0..100, "%").onChanged { advancedEdited() }

        /** Never take an action that would leave the player below this much health. */
        val minHealth = float("MinHealth", 4f, 0f..20f, "HP").onChanged { advancedEdited() }

        /** Millisecond floor between two placements. */
        val placeDelay = int("PlaceDelay", 50, 0..1000, "ms").onChanged { advancedEdited() }

        /** Millisecond floor between two detonations. */
        val breakDelay = int("BreakDelay", 50, 0..1000, "ms").onChanged { advancedEdited() }

        val basePlace = boolean("BasePlace", true).onChanged { advancedEdited() }
        val basePlaceRange = float("BasePlaceRange", 3.5f, 1f..4.5f, "blocks")
            .onChanged { advancedEdited() }
        val basePlaceDelay = int("BasePlaceDelay", 100, 0..1000, "ms").onChanged { advancedEdited() }

        /** Whether the status line is drawn. Turning it off changes nothing but the line. */
        val showStage = boolean("ShowStage", false)

        /** Sets the numbers a preset stands for. */
        fun apply(preset: Preset) {
            when (preset) {
                Preset.Conservative -> {
                    maxSelfDamage.set(6f)
                    minEnemyDamage.set(8f)
                    minHealth.set(8f)
                    minEfficiency.set(70)
                    placeDelay.set(150)
                    breakDelay.set(150)
                    basePlaceDelay.set(200)
                }

                Preset.Aggressive -> {
                    maxSelfDamage.set(19f)
                    minEnemyDamage.set(3f)
                    minHealth.set(2f)
                    minEfficiency.set(35)
                    placeDelay.set(0)
                    breakDelay.set(0)
                    basePlaceDelay.set(50)
                }

                else -> {
                    maxSelfDamage.set(12f)
                    minEnemyDamage.set(5f)
                    minHealth.set(4f)
                    minEfficiency.set(50)
                    placeDelay.set(50)
                    breakDelay.set(50)
                    basePlaceDelay.set(100)
                }
            }
        }
    }

    init {
        treeAll(Advanced)
    }

    // ---- state ----

    private val placeClock = Chronometer()
    private val breakClock = Chronometer()
    private val basePlaceClock = Chronometer()

    private var stage = Stage.Idle


    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> { reset() }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!inGame) {
            reset()
            return@handler
        }
        stage = CrystalAura2Planner.tick()
    }

    // ---- lifecycle ----

    override fun onEnabled() {
        reset()
        applyPreset(preset.get())
    }

    override fun onDisabled() = reset()

    /**
     * Drops every piece of per-fight state.
     *
     * Called on disable, on a world change and when the player leaves. Nothing from the old fight may be acted on
     * afterwards - the crystals are gone with the world, and the slot that was chosen for them may not even hold one.
     */
    internal fun reset() {
        stage = Stage.Idle
        placeClock.reset()
        breakClock.reset()
        basePlaceClock.reset()
        clearTarget()
    }

    private fun applyPreset(value: Preset) {
        if (value == Preset.Custom) return
        applyingPreset = true
        try {
            Advanced.apply(value)
        } finally {
            applyingPreset = false
        }
    }

    private fun advancedEdited() {
        if (!applyingPreset && !ConfigSystem.isDeserializing) preset.set(Preset.Custom)
    }

    internal fun showTarget(pos: BlockPos) {
        if (renderedTarget == pos) return
        renderedTarget?.let(renderer::removeBlock)
        renderedTarget = pos
        renderer.addBlock(pos)
    }

    internal fun clearTarget() {
        renderedTarget?.let(renderer::removeBlock)
        renderedTarget = null
    }

    internal fun renderedTargetForTest(): BlockPos? = renderedTarget

    // ---- read by the planner ----

    internal fun silentRotation() = rotationMode.get() == Rotation.Silent
    internal fun placeReady() = placeClock.hasAtLeastElapsed(Advanced.placeDelay.get().toLong())
    internal fun breakReady() = breakClock.hasAtLeastElapsed(Advanced.breakDelay.get().toLong())
    internal fun basePlaceReady() = basePlaceClock.hasAtLeastElapsed(Advanced.basePlaceDelay.get().toLong())
    internal fun markPlaced() = placeClock.reset()
    internal fun markBroke() = breakClock.reset()
    internal fun markBasePlaced() = basePlaceClock.reset()

    override val tag: String?
        get() = if (Advanced.showStage.get()) stage.name else super.tag

    /** Test hook: the stage the module reports right now. */
    internal fun currentStageForTest(): Stage = stage

    /** Test hook: selects a preset the way the settings page would. */
    internal fun setPresetForTest(value: Preset) {
        preset.set(value)
    }

    internal fun currentPresetForTest(): Preset = preset.get()

}
