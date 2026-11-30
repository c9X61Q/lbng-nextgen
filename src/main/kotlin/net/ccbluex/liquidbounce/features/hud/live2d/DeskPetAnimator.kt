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

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Drives one mascot the way the desktop original does.
 *
 * Three inputs write into the model each frame, in the reference runtime's order: the animation (a motion, when one is
 * playing), the eyes (the blink, unless a motion owns them), and finally the look, which *adds* to whatever is there
 * so a head turn composes with the pose instead of replacing it.
 *
 * The input mapping is the original's: a key on the left of the keyboard puts the left paw down and a key on the right
 * does the same for the right paw, the mouse buttons move the paw that holds the mouse, and the pointer turns the head
 * through a velocity model rather than snapping straight to it.
 */
// One pet's whole runtime: input mapping, the look chase, motions, expressions and the blink. These are one
// state machine over one model instance, so they share the object rather than passing a dozen fields between parts.
@Suppress("TooManyFunctions")
internal class DeskPetAnimator(
    private val model: Live2DModel,
    private val onMotionStarted: (Live2DMotion) -> Unit = {},
) {

    val instance: Moc3Instance = model.newInstance()

    init {
        // The mascot's lightning is an effect, not a backdrop.
        //
        // The artwork ships one layer of bolts whose opacity is bound to `Param2` rather than to `Param` - that is
        // the artist's own wiring, and it reads backwards at rest: opacity `1` at `Param2 = 0`, `0.00005` at `1`. A
        // pet sitting at the model's default therefore wears a permanent lightning field, which is what showed up as
        // "why is there lightning".
        //
        // The flash clip drives the same parameter `0 -> 0.2 -> 1` while it plays, so the picture only makes sense as
        // one sequence: hidden at rest, the bolt appears as the clip starts, and it fades out as the clip ends. The
        // resting pose therefore holds `Param2` at `1`. All three bundled mascots bind it the same way, and
        // `DeskPetLightningTest` pins that down for each of them.
        instance.setParameter(FLASH_SWEEP_PARAMETER, 1f)
        instance.saveParameters()
    }

    // ---- key state ----
    private val leftKeys = HandKeys()
    private val rightKeys = HandKeys()

    /** The key each hand is showing, which is the most recent one still held. */
    private val leftKey: String? get() = leftKeys.current
    private val rightKey: String? get() = rightKeys.current

    // ---- mouse ----
    /** Whether each mouse button is down. Read by [update], which writes it into the model every frame. */
    private var mouseLeftDown = false
    private var mouseRightDown = false

    /** Whether each hand rests on a key, which is what the paws react to. */
    var leftHandDown = false
        private set
    var rightHandDown = false
        private set

    // ---- look ----
    private var lookX = 0f
    private var lookY = 0f
    private var velocityX = 0f
    private var velocityY = 0f
    private var lookInitialized = false

    // ---- blink ----
    private val blink = EyeBlink(model.eyeBlinkIds, instance)

    // ---- motion ----
    private var motion: Live2DMotion? = null
    private var motionTime = 0f
    private var expression: Live2DExpression? = null
    private var expressionTime = 0f

    /** Seconds the pet should wait before playing another animation on its own. */
    private var idleDelay = 0f

    /** Play this animation as soon as possible; set by the module and by the idle scheduler. */
    private var pendingMotion: String? = null

    /** Priority of the clip in [pendingMotion], and of the one playing, in the reference runtime's scale. */
    private var pendingPriority = PRIORITY_USER
    private var motionPriority = PRIORITY_NONE

    /**
     * The hold motion currently posing the pet, if any.
     *
     * A `*_lock` group in the reference runtime is a toggle rather than a clip: its pose stays until the same shortcut
     * is pressed again. The values the parameters held when it started are kept so the release can put them back.
     */
    private var lockedMotion: Live2DMotion? = null
    private var lockedIndices: IntArray = IntArray(0)
    private var lockedValues: FloatArray = FloatArray(0)

    /** Whether a hold motion is posing the pet, which is what the reference runtime's wave shortcut toggles. */
    val isHolding: Boolean get() = lockedMotion != null

    /** Test hook: drops any animation and returns the pet to its resting pose. */
    internal fun resetForTest() {
        // A held pose owns the parameters, so it is released rather than dropped: dropping it would leave the save
        // point holding the pose it had posed, and the pet would not come back from it.
        releaseHold()
        motion = null
        motionTime = 0f
        motionPriority = PRIORITY_NONE
        expression = null
        expressionTime = 0f
        pendingMotion = null
    }

    /** Test hook: the motion currently playing, if any. */
    internal fun motionNameForTest(): String? = motion?.name

    /** The clip currently playing, by its key in the settings file; `null` when the pet is at rest. */
    val currentMotionName: String? get() = motion?.name

    /** [side]'s currently lit key layer, for the renderer to draw. */
    fun activeKey(side: Live2DModel.Side): String? = when (side) {
        Live2DModel.Side.LEFT -> leftKey
        Live2DModel.Side.RIGHT -> rightKey
    }

    /**
     * Records that [name] (a keycap name such as `KeyW`) was pressed or released.
     *
     * A press lights the key on its hand and puts that paw down. A release drops only that key: when another key on
     * the same hand is still held, the paw goes back to it instead of coming up. Holding `W`, tapping `A` and letting
     * `A` go therefore leaves the paw on `W`, which is what a hand resting on a keyboard does.
     */
    fun setKey(name: String, pressed: Boolean) {
        val side = sideOf(name) ?: return
        val keys = when (side) {
            Live2DModel.Side.LEFT -> leftKeys
            Live2DModel.Side.RIGHT -> rightKeys
        }
        if (pressed) keys.press(name) else keys.release(name)
    }

    /** Which hand a keycap belongs to, or `null` when the model has no layer for it. */
    private fun sideOf(name: String): Live2DModel.Side? = when {
        model.hasKeyLayer(Live2DModel.Side.RIGHT, name) -> Live2DModel.Side.RIGHT
        model.hasKeyLayer(Live2DModel.Side.LEFT, name) -> Live2DModel.Side.LEFT
        else -> null
    }

    /**
     * Records the mouse buttons.
     *
     * The buttons are only remembered here; [update] writes them into the model. Writing them here would be undone by
     * the next [update], which restores the resting pose before posing the frame - the mascot's mouse would never show
     * a pressed button.
     */
    fun setMouse(left: Boolean, right: Boolean) {
        mouseLeftDown = left
        mouseRightDown = right
    }

    /**
     * Starts the animation filed under [key].
     *
     * A hold group is a toggle, as in the reference runtime: the first call poses the pet and keeps it posed, the next
     * one releases it and restores whatever the parameters held beforehand. Every other group plays once.
     */
    fun playMotion(key: String, priority: Int = PRIORITY_USER): Boolean {
        val clip = model.motions[key] ?: return false
        if (key in model.lockMotions) {
            if (lockedMotion === clip) releaseHold() else beginHold(clip)
            return true
        }
        // Cubism refuses a start when the queue still holds a clip of a higher priority, which is what keeps a click
        // on a shortcut from interrupting a longer animation that was asked for a moment before. An equal priority may
        // replace, so pressing the same shortcut twice does not lock the pet out.
        if (!canReserve(priority)) return false
        pendingMotion = key
        pendingPriority = priority
        return true
    }

    /** The clip playing, by its key, and how important it is; used to decide whether a new one may start. */
    val currentMotionPriority: Int get() = motionPriority

    /**
     * Whether a clip of [priority] may start now - Cubism's `ReserveMotion`.
     *
     * A request only loses to something strictly more important that is still playing; anything else, including an
     * otherwise idle pet, accepts it.
     */
    fun canReserve(priority: Int): Boolean {
        if (motion == null) return true
        return motionPriority <= priority
    }

    /** Releases a hold motion and puts the parameters it posed back where they were before it started. */
    fun releaseHold() {
        val clip = lockedMotion ?: return
        if (motion === clip) {
            motion = null
            motionTime = 0f
            motionPriority = PRIORITY_NONE
        }
        lockedMotion = null
        // Written into the resting pose, not into the frame: the frame at this moment also holds the head turn and the
        // blink, and saving all of it would make the animator add them again on the next frame.
        for (slot in lockedIndices.indices) {
            instance.setSavedParameter(lockedIndices[slot], lockedValues[slot])
        }
        lockedIndices = IntArray(0)
        lockedValues = FloatArray(0)
    }

    private fun beginHold(clip: Live2DMotion) {
        // Snapshot before the first frame of the clip so the release has something to return to. A hold that replaces
        // another hold keeps the older snapshot, which is what makes two toggles cancel out to the pose the pet had
        // before either of them.
        //
        // Only the parameters the clip drives are recorded, which is what the reference runtime does: its lock table
        // is built from the clip's own curves, and releasing puts those back. Recording the whole rig instead would
        // make the release overwrite the head turn and the paws, which the player still owns.
        if (lockedMotion == null) {
            val driven = clip.drivenParameters()
                .map { instance.model.parameterIndex(it) }
                .filter { it >= 0 }
            lockedIndices = driven.toIntArray()
            lockedValues = FloatArray(driven.size) { instance.parameter(driven[it]) }
        }
        lockedMotion = clip
        motion = clip
        motionTime = 0f
        motionPriority = PRIORITY_USER
        clip.apply(instance, 0f)
        onMotionStarted(clip)
    }

    fun playExpression(name: String) {
        expression = model.expressions[name]
        expressionTime = 0f
    }

    /**
     * Drops the expression, leaving the animation and any held pose alone.
     *
     * The reference runtime runs expressions on a manager of their own, so clearing one only stops that manager - a
     * wave that is playing keeps playing, and a pose the player toggled on stays where it is.
     */
    fun clearExpression() {
        expression = null
        expressionTime = 0f
    }

    /**
     * Advances and evaluates one frame.
     *
     * @param lookX/lookY the pointer, normalised to `-1..1`; the head turns towards it.
     * @param delta seconds since the last frame, clamped by the caller.
     */
    fun update(lookX: Float, lookY: Float, delta: Float, animate: Boolean, blinkEnabled: Boolean) {
        instance.loadParameters()
        leftHandDown = leftKey != null
        rightHandDown = rightKey != null
        instance.setParameter("CatParamLeftHandDown", if (leftHandDown) 1f else 0f)
        instance.setParameter("CatParamRightHandDown", if (rightHandDown) 1f else 0f)
        // The mouse buttons the artwork draws on its mouse. They belong here rather than in `setMouse`: this method
        // starts by restoring the resting pose, so a value written before it would be wiped out and the mascot's
        // mouse would never show a pressed button. Each cap is its own two-keyform band, bound to its own parameter.
        instance.setParameter("ParamMouseLeftDown", if (mouseLeftDown) 1f else 0f)
        instance.setParameter("ParamMouseRightDown", if (mouseRightDown) 1f else 0f)
        // The hand that holds the mouse slides across the desk with the pointer. The artwork binds that slide to
        // `ParamMouseX` and `ParamMouseY` on the `righthand` mesh, as a 3x3 grid of keyforms: without them the paw is
        // nailed to one spot while the rest of the cat turns.
        instance.setParameter("ParamMouseX", mouseSlide("ParamMouseX", lookX))
        instance.setParameter("ParamMouseY", mouseSlide("ParamMouseY", lookY, invert = true))
        // The resting pose is captured here, before the motion writes into the model. Saving after the motion would
        // record the animation's own values as the pose to come back to, which is how a one-shot clip like the
        // lightning flash stayed lit for good: its last key was saved as the neutral pose and re-applied every frame.
        instance.saveParameters()

        updateMotion(delta, animate)
        // Expression before blink, which is the order Cubism's update scheduler runs them in: the expression is
        // applied to the posed model, and the blink then has the last word on the eyes.
        updateExpression(delta)
        if (blinkEnabled) {
            blink.update(delta, motion != null)
        } else {
            blink.openEyes()
        }
        updateLook(lookX, lookY, delta)
        instance.evaluate()
    }

    // ---------------------------------------------------------------- look

    /**
     * Where the hand holding the mouse sits on the desk, from [input] in `-1..1`.
     *
     * `-1` is one end of the mouse mat and `+1` the other, mapped onto the parameter's own range - the artwork binds
     * the paw's slide to these parameters, so they have to be given values in their own units rather than a ratio.
     *
     * `invert` is for the vertical axis: `ParamMouseY` grows as the paw moves *down* the mat, while the look input
     * grows as the player looks *up*.
     */
    private fun mouseSlide(id: String, input: Float, invert: Boolean = false): Float {
        val max = parameterMax(id)
        val min = parameterMin(id)
        if (max == 0f && min == 0f) return 0f
        val aimed = if (invert) -input else input
        val position = (aimed.coerceIn(-1f, 1f) + 1f) * 0.5f
        return min + position * (max - min)
    }

    private fun parameterMax(id: String): Float = instance.parameterMax(id)

    private fun parameterMin(id: String): Float = instance.parameterMin(id)

    /**
     * The original's viewer look: a pointer in `-1..1` chased by a velocity with a maximum speed and acceleration,
     * then added to the head, eye and body parameters scaled by each parameter's own range.
     *
     * The velocity is what makes the pet feel alive rather than mirrored: it leans into a turn and settles after it,
     * where a direct copy would twitch with every pixel of mouse movement.
     */
    private fun updateLook(targetX: Float, targetY: Float, delta: Float) {
        val target = (targetX.coerceIn(-1f, 1f)) to (targetY.coerceIn(-1f, 1f))
        if (!lookInitialized) {
            lookInitialized = true
            applyLookParameters()
            return
        }

        val frameRate = 30f
        val maximumSpeed = 7.2727275f / frameRate
        val accelerationTime = 0.15f
        val deltaWeight = delta * frameRate
        val maximumAcceleration = deltaWeight * maximumSpeed / (accelerationTime * frameRate)

        val dx = target.first - lookX
        val dy = target.second - lookY
        if (abs(dx) <= EPSILON && abs(dy) <= EPSILON) {
            // Settled: no further motion, and the parameters keep the value they reached.
            applyLookParameters()
            return
        }

        val distance = sqrt(dx * dx + dy * dy)
        val desiredX = maximumSpeed * dx / distance
        val desiredY = maximumSpeed * dy / distance
        var accelerationX = desiredX - velocityX
        var accelerationY = desiredY - velocityY
        val acceleration = sqrt(accelerationX * accelerationX + accelerationY * accelerationY)
        if (acceleration > maximumAcceleration) {
            accelerationX *= maximumAcceleration / acceleration
            accelerationY *= maximumAcceleration / acceleration
        }
        velocityX += accelerationX
        velocityY += accelerationY

        // Stop on the target instead of overshooting it.
        val stoppingSpeed = 0.5f * (
            sqrt(maximumAcceleration * maximumAcceleration + 8f * maximumAcceleration * distance) -
                maximumAcceleration
            )
        val speed = sqrt(velocityX * velocityX + velocityY * velocityY)
        if (speed > stoppingSpeed && speed > 0f) {
            velocityX *= stoppingSpeed / speed
            velocityY *= stoppingSpeed / speed
        }
        lookX += velocityX
        lookY += velocityY

        applyLookParameters()
    }

    /**
     * Writes the look into the model.
     *
     * Like Cubism's late updater, the look is added after motion and blinking. Each parameter is scaled by the bound of
     * the side it currently sits on, so an authored pose and the player's camera contribute to the same final pose
     * without either one's range being assumed.
     *
     * The mouse parameters are not part of the look: `ParamMouseX` and `ParamMouseY` are set outright in [update],
     * because in this artwork they are the paw's slide across the desk and the right button's highlight rather than a
     * second pointer to chase.
     */
    private fun applyLookParameters() {
        addLook("ParamAngleX", lookX)
        addLook("ParamAngleY", lookY)
        addLook("ParamEyeBallX", lookX)
        addLook("ParamEyeBallY", lookY)
        addLook("ParamBodyAngleX", lookX)
    }

    /**
     * Adds [input] (`-1..1`) times the parameter's own bound to [id], weighted by the reference runtime's gain.
     *
     * A parameter already pushed positive is scaled by its maximum and one pushed negative by its minimum, which is
     * what keeps a head turn symmetric on a rig whose range is not.
     */
    private fun addLook(id: String, input: Float) {
        if (input == 0f) return
        val bound = if (instance.parameter(id) >= 0f) instance.parameterMax(id) else instance.parameterMin(id)
        if (bound == 0f) return
        instance.addParameter(id, input * abs(bound) * LOOK_GAIN)
    }

    // -------------------------------------------------------------- motion

    /**
     * Plays an animation and, when nothing is playing and [animate] allows it, starts one on its own after a pause.
     *
     * The desktop original binds the lightning and the wave to shortcuts and never plays them unprompted, so this
     * scheduler is off until the module asks for it.
     */
    private fun updateMotion(delta: Float, animate: Boolean) {
        val current = motion
        if (current != null) {
            motionTime += delta
            // A hold clip keeps its last key instead of fading back, so it is pinned to its end rather than allowed to
            // finish and hand the pose back to the saved defaults.
            val holding = current === lockedMotion
            current.apply(instance, if (holding) min(motionTime, current.duration) else motionTime)
            if (!holding && current.isFinished(motionTime)) {
                motion = null
                motionPriority = PRIORITY_NONE
            }
        } else {
            val queued = pendingMotion
            if (queued != null) {
                pendingMotion = null
                model.motions[queued]?.let {
                    motion = it
                    motionTime = 0f
                    motionPriority = pendingPriority
                    it.apply(instance, 0f)
                    onMotionStarted(it)
                }
            } else if (animate) {
                idleDelay -= delta
                if (idleDelay <= 0f) {
                    startRandomMotion()
                    idleDelay = IDLE_INTERVAL_MIN + Random.nextFloat() * (IDLE_INTERVAL_MAX - IDLE_INTERVAL_MIN)
                }
            }
        }

    }

    /**
     * Applies the active expression over the posed model, fading it in over the fade time the file declares.
     *
     * An expression is not a one-shot: the reference runtime starts it on its expression manager and leaves it there
     * until the player picks another face or clears it, so the joke face stays on instead of blinking out after a
     * couple of seconds. Because [update] restores the saved pose at the top of every frame, applying it again each
     * frame lands on the same result instead of stacking up.
     */
    private fun updateExpression(delta: Float) {
        val active = expression ?: return
        expressionTime += delta
        val weight = if (active.fadeIn <= 0f) 1f else (expressionTime / active.fadeIn).coerceIn(0f, 1f)
        active.apply(instance, weight)
    }

    /**
     * Starts one of the animations the pet is allowed to choose on its own.
     *
     * The reference runtime only draws these from the model's `Idle` group; the bundled mascots have no such group, so
     * this is a no-op for them and the pet sits quietly instead of waving every few seconds.
     */
    private fun startRandomMotion() {
        val keys = model.idleMotions
        if (keys.isEmpty()) return
        val key = keys[Random.nextInt(keys.size)]
        model.motions[key]?.let {
            motion = it
            motionTime = 0f
            motionPriority = PRIORITY_IDLE
            onMotionStarted(it)
        }
    }

    companion object {
        const val EPSILON = 0.001f

        /** Nothing is playing. */
        const val PRIORITY_NONE = 0

        /** A clip the pet chose for itself; the reference runtime's idle priority. */
        const val PRIORITY_IDLE = 1

        /** A clip the player asked for through a shortcut or a behaviour; the reference runtime's user priority. */
        const val PRIORITY_USER = 2

        /**
         * The reference runtime's pointer gain.
         *
         * It lifts the head a little past the range the artist authored, which is what makes the pet read as looking
         * *at* the player instead of politely facing them.
         */
        const val LOOK_GAIN = 1.2f

        /**
         * The parameter the artwork binds the lightning layer's opacity to: `1` hides it, `0` draws it.
         *
         * See the note in the [init] block - the clip sweeps this from 0 to 1, so 1 is the "no flash" pose.
         */
        const val FLASH_SWEEP_PARAMETER = "Param2"
        const val IDLE_INTERVAL_MIN = 6f
        const val IDLE_INTERVAL_MAX = 14f
    }

    /**
     * The reference runtime's eye blink, timing included.
     *
     * The eyes are open between blinks; a blink closes over a tenth of a second, holds for a moment and opens again
     * over a fifteenth, and the next blink comes at a random point in a four-second window.
     */
    private class EyeBlink(
        private val ids: List<String>,
        private val instance: Moc3Instance,
    ) {

        private enum class State { First, Interval, Closing, Closed, Opening }

        private var state = State.First
        private var nextBlinkTime = 0f
        private var stateStart = 0f
        private var clock = 0f

        /** Holds the eyes open, for when the player has turned blinking off. */
        fun openEyes() {
            if (ids.isEmpty()) return
            apply(1f)
            state = State.Interval
            nextBlinkTime = clock + BLINK_INTERVAL
        }

        fun update(delta: Float, motionOwnsEyes: Boolean) {
            if (ids.isEmpty() || motionOwnsEyes) return
            clock += delta
            apply(step(clock))
        }

        /**
         * Advances the blink cycle at [now] and returns how open the eyes are, `1` being wide open.
         *
         * Returning the state instead of applying it inside the `when` keeps the cycle a single expression: each
         * phase computes its openness, and the phase transitions happen on the way through.
         */
        private fun step(now: Float): Float = when (state) {
            State.First -> {
                if (now >= nextBlinkTime) begin(State.Closing, now)
                1f
            }
            State.Interval -> {
                if (now >= nextBlinkTime) begin(State.Closing, now)
                1f
            }
            State.Closing -> {
                val t = (now - stateStart) / CLOSING
                if (t >= 1f) {
                    begin(State.Closed, now)
                    0f
                } else {
                    1f - t
                }
            }
            State.Closed -> {
                if ((now - stateStart) / CLOSED >= 1f) begin(State.Opening, now)
                0f
            }
            State.Opening -> {
                val t = (now - stateStart) / OPENING
                if (t >= 1f) {
                    state = State.Interval
                    // Cubism's own eye blink sets the next blink a whole interval after the eyes open again, with no
                    // jitter: the reference runtime inherits that, so the mascot blinks on a steady four-second beat.
                    nextBlinkTime = now + BLINK_INTERVAL
                    1f
                } else {
                    t
                }
            }
        }

        private fun begin(next: State, now: Float) {
            state = next
            stateStart = now
        }

        private fun apply(openness: Float) {
            for (id in ids) instance.setParameter(id, min(1f, max(0f, openness)))
        }

        private companion object {
            const val BLINK_INTERVAL = 4f
            const val CLOSING = 0.1f
            const val CLOSED = 0.05f
            const val OPENING = 0.15f
        }
    }
}

/**
 * The keys one hand is holding, in the order they went down.
 *
 * The artwork shows one key per hand, so the hand has to pick: it shows the most recent key still held. Keeping the
 * whole order - not just the current key - is what lets the hand fall back to an earlier key when a later tap ends:
 * hold `W`, tap `A`, release `A`, and the paw stays on `W` instead of coming up while `W` is still down.
 */
internal class HandKeys {

    private val keys = ArrayList<String>(4)

    /** The key the hand is on, or `null` when it holds nothing. */
    val current: String? get() = keys.lastOrNull()

    /** Whether the hand is holding anything at all. */
    val empty: Boolean get() = keys.isEmpty()

    fun press(name: String) {
        // Repeated presses of a held key (auto-repeat, two mappings on one cap) must not stack up.
        keys -= name
        keys += name
    }

    fun release(name: String) {
        keys -= name
    }
}
