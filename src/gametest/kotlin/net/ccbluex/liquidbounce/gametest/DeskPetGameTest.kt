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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.action.screenshot
import net.ccbluex.liquidbounce.features.hud.live2d.DeskPetAnimator
import net.ccbluex.liquidbounce.features.hud.live2d.Live2DModel
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleKeystrokes
import net.minecraft.client.Minecraft
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The desk pet on a real level: the model loads from its bundled files, evaluates, and reaches the frame.
 *
 * The check is deliberately about pixels in the corner the pet occupies. A model that parsed but drew nothing looks
 * exactly like a model that never loaded, and the parser's own tests cannot tell the two apart - only the frame can.
 */
class DeskPetGameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 10")

    context.restoring(ModuleDeskPet, ModuleKeystrokes) {
        // The bundled mascot has to be readable before anything can be drawn from it.
        check(client { Live2DModel.load(ModuleDeskPet.PetModel.STANDARD.settings) != null }) {
            "The bundled BongoCat model did not load"
        }

        client { it.options.guiScale().set(2) }
        ticks(10)
        val before = ImageIO.read(context.takeScreenshot("desk-pet-off").toFile())

        // All three bundled mascots have to load; a folder that ships without its textures would otherwise only be
        // noticed by a player choosing it.
        for (pet in ModuleDeskPet.PetModel.entries) {
            check(client { Live2DModel.load(pet.settings) != null }) { "The ${pet.tag} mascot did not load" }
        }

        client { ModuleDeskPet.enabled = true }
        ticks(30)

        check(client { ModuleDeskPet.running }) { "The DeskPet module did not start" }
        val after = ImageIO.read(context.takeScreenshot("desk-pet").toFile())

        keep("desk-pet.png", after)

        // The pet owns the box the module places it in - the bottom-right corner of the GUI - so the check is that
        // box, not the whole quadrant: a stray effect elsewhere must not be able to stand in for the mascot.
        // The box the module actually drew in, read from the module rather than recomputed here: the pet's size is a
        // setting, and a test that guesses it stops looking at the pet the moment someone changes the default.
        val box = client {
            val window = it.window
            val scale = window.guiScale.toFloat()
            val rect = ModuleDeskPet.rectForTest() ?: error("The pet was not drawn")
            intArrayOf(
                (rect[0] * scale).toInt(), (rect[1] * scale).toInt(),
                (rect[2] * scale).toInt(), (rect[3] * scale).toInt(),
            )
        }
        val guiScale = client { it.window.guiScale.toFloat() }
        val changed = changedPixels(before, after, box)
        check(changed > 800) { "The desk pet did not reach the frame (only $changed pixels changed in its box)" }

        // The cat's head is the part the artwork's masks used to cut away.
        //
        // Every mascot declares the desk as the mask of the whole cat, and reading that as "keep inside the mask" cut
        // the head off along the desk edge - the pet still reached the frame, so the checks above passed while it sat
        // there without a head. Counting changed pixels cannot see that, either: the desk layer behind the cat repaints
        // the same area. What does tell the two apart is the level showing through where the fur belongs.
        val headBox = headBoxOf(
            client { ModuleDeskPet.rectForTest()!! },
            guiScale,
            client { ModuleDeskPet.modelForTest()!! },
        )
        val grass = grassFraction(after, headBox)
        check(grass < 0.30f) {
            "The desk pet has no head: ${"%.0f".format(grass * 100)}% of the fur around its eyes is still the " +
                "level behind it"
        }

        // A mascot wearing its own art is shaded: a cat drawn as one flat tone is a broken texture, not a pet.
        check(distinctColours(after, box) > 24) {
            "The desk pet drew a flat block instead of a shaded model"
        }

        // ---- the composition is the original's: a desk, a lit keycap and a cat ----
        val model = client { ModuleDeskPet.modelForTest() }
        check(model != null) { "The pet did not keep its model" }
        check(client { model!!.background != null }) { "The model's desk background did not load" }
        check(client { model!!.keyLayer(Live2DModel.Side.LEFT, "KeyW") != null }) {
            "The keyboard artwork has no layer for W"
        }
        check(client { model!!.motions.isNotEmpty() }) { "The model's motions did not load" }

        // ---- a held key lights its cap and presses that paw ----
        val beforeKey = ImageIO.read(context.takeScreenshot("desk-pet-before-key").toFile())
        // The whole path a real key press takes, and it must not throw: the pet samples input inside its render
        // handler, so one exception per key press kills every frame the pet would have drawn. A resource path that
        // Minecraft cannot represent - the artwork names its layers `KeyW.png`, and a path may not contain capitals -
        // is exactly the kind of thing that only shows up here.
        val press = client { runCatching { ModuleDeskPet.animatorForTest()!!.setKey("KeyW", true) } }
        check(press.isSuccess) {
            "Holding a key threw instead of pressing the paw: ${press.exceptionOrNull()}"
        }
        ticks(6)
        val withKey = ImageIO.read(context.takeScreenshot("desk-pet-key").toFile())
        check(changedPixels(beforeKey, withKey, box) > 60) {
            "Holding W changed nothing in the pet's box"
        }
        check(client { ModuleDeskPet.animatorForTest()!!.leftHandDown }) {
            "Holding W did not put the left paw down"
        }
        val release = client { runCatching { ModuleDeskPet.animatorForTest()!!.setKey("KeyW", false) } }
        check(release.isSuccess) { "Releasing a key threw: ${release.exceptionOrNull()}" }
        ticks(4)
        check(client { !ModuleDeskPet.animatorForTest()!!.leftHandDown }) {
            "Releasing W left the paw down"
        }

        // ---- an animation plays, moves the cat and then stops ----
        // The wave is short: it rises over four tenths of a second and is over before a second has passed, so the
        // frame is taken while it is up, not after it finished.
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(3)
        val beforeMotion = ImageIO.read(context.takeScreenshot("desk-pet-before-motion").toFile())
        client { ModuleDeskPet.animatorForTest()!!.playMotion("CAT_motion_1") }
        awaitClient("the raised paw", 40) {
            ModuleDeskPet.animatorForTest()!!.instance.parameter("Param3") > 15f
        }
        check(client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() == "CAT_motion_1" }) {
            "The motion was not picked up by the animator"
        }
        check(client { ModuleDeskPet.animatorForTest()!!.instance.parameter("Param3") > 1f }) {
            "The wave did not move the paw parameter"
        }
        val withMotion = ImageIO.read(context.takeScreenshot("desk-pet-motion").toFile())
        check(changedPixels(beforeMotion, withMotion, box) > 100) {
            "Playing a motion changed nothing in the pet's box"
        }

        // ---- the flash is a strike, not a lamp ----
        // The lightning clip declares `Loop: true` in its file, and the runtime used to honour that, so the flash
        // replayed forever and the model sat lit. Two separate bugs had to line up for it: the clip never finished,
        // and the pose saved each frame was the one the animation had just written. Both are fixed here.
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(6)
        val restingFlash = client { ModuleDeskPet.animatorForTest()!!.instance.parameter("Param") }
        client { ModuleDeskPet.animatorForTest()!!.playMotion("CAT_motion_0") }
        awaitClient("the lightning flash", 40) {
            ModuleDeskPet.animatorForTest()!!.instance.parameter("Param") > 0.5f
        }
        check(client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() == "CAT_motion_0" }) {
            "The flash never played"
        }
        // Two and a half seconds later a 1.6s clip is long over; a looping one would still be running.
        awaitClient("the flash to end", 120) {
            ModuleDeskPet.animatorForTest()!!.motionNameForTest() == null
        }
        ticks(40)
        val afterFlash = client { ModuleDeskPet.animatorForTest()!!.instance.parameter("Param") }
        check(abs(afterFlash - restingFlash) < 0.05f) {
            "The lightning flash stayed lit after its clip ended ($restingFlash -> $afterFlash)"
        }

        // ---- an expression stays on until it is cleared, and clearing it does not stop the animation ----
        // The reference runtime keeps expressions on their own manager: starting one leaves it applied, and only
        // `set_expression(-1)` stops it. The mascot's two joke faces fade in over the time their file declares
        // (0.8 s and 0.5 s) and then hold, so a frame taken two and a half seconds later still shows the face.
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(3)
        val faceKey = client { ModuleDeskPet.modelForTest()!!.expressions.keys.first { "expression1" in it } }
        val faceParameter = "Param4"
        val plainFace = client { ModuleDeskPet.animatorForTest()!!.instance.parameter(faceParameter) }
        client { ModuleDeskPet.animatorForTest()!!.playExpression(faceKey) }
        ticks(50)
        val heldFace = client { ModuleDeskPet.animatorForTest()!!.instance.parameter(faceParameter) }
        check(heldFace != plainFace) {
            "The expression is not applied two and a half seconds in (was $plainFace, is $heldFace)"
        }
        ticks(20)
        check(client { ModuleDeskPet.animatorForTest()!!.instance.parameter(faceParameter) } == heldFace) {
            "The expression faded out on its own instead of being held"
        }

        // A wave started after the face must survive the face being cleared: the two run on separate managers.
        client { ModuleDeskPet.animatorForTest()!!.playMotion("CAT_motion_1") }
        ticks(3)
        val wavingWithFace = client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() }
        check(wavingWithFace == "CAT_motion_1") { "The wave did not start while a face was on" }
        client { ModuleDeskPet.animatorForTest()!!.clearExpression() }
        ticks(3)
        check(client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() } == wavingWithFace) {
            "Clearing the expression stopped the animation ($wavingWithFace -> " +
                "${client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() }})"
        }
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(3)

        // ---- an unimportant clip may not interrupt an important one ----
        // Cubism reserves a place in its motion queue before it starts a clip and gives up when something more
        // important is still playing. The pet uses the same two levels as the reference runtime: 1 for a clip it chose
        // itself, 2 for one the player asked for.
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(3)
        check(client { ModuleDeskPet.animatorForTest()!!.canReserve(DeskPetAnimator.PRIORITY_IDLE) }) {
            "An idle clip was refused while the pet stood still"
        }
        client { ModuleDeskPet.animatorForTest()!!.playMotion("CAT_motion_1", DeskPetAnimator.PRIORITY_USER) }
        ticks(3)
        check(client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() == "CAT_motion_1" }) {
            "The user clip did not start"
        }
        check(client { !ModuleDeskPet.animatorForTest()!!.canReserve(DeskPetAnimator.PRIORITY_IDLE) }) {
            "An idle clip would have interrupted the clip the player asked for"
        }
        check(client { ModuleDeskPet.animatorForTest()!!.canReserve(DeskPetAnimator.PRIORITY_USER) }) {
            "An equal-priority clip was refused, so a second press could never take over"
        }
        check(client { !ModuleDeskPet.animatorForTest()!!.playMotion("CAT_motion_0", DeskPetAnimator.PRIORITY_IDLE) }) {
            "The refusal was reported as a success"
        }
        check(client { ModuleDeskPet.animatorForTest()!!.motionNameForTest() == "CAT_motion_1" }) {
            "The refused clip replaced the one playing anyway"
        }
        // Once the clip has run its course the pet is free again.
        awaitClient("the clip to end", 160) {
            ModuleDeskPet.animatorForTest()!!.motionNameForTest() == null
        }
        check(client { ModuleDeskPet.animatorForTest()!!.canReserve(DeskPetAnimator.PRIORITY_IDLE) }) {
            "The pet stayed locked after its clip finished"
        }
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(3)

        // ---- releasing a held pose puts back only what that pose touched ----
        // The hold clip poses one paw and a hand parameter; it says nothing about the head. A release that restored
        // the whole rig would write back a pose that already had the look applied to it, and the look would then be
        // added a second time on top - the head would jump to twice the angle the player is causing.
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        repeat(30) {
            client {
                ModuleDeskPet.animatorForTest()!!
                    .update(-0.3f, 0f, 1f / 30f, animate = false, blinkEnabled = false)
            }
        }
        val aimedHead = client { ModuleDeskPet.animatorForTest()!!.instance.parameter("ParamAngleX") }
        check(aimedHead < -1f) { "The look did not settle before the hold ($aimedHead)" }

        val holdKey = client { ModuleDeskPet.modelForTest()!!.lockMotions.first() }
        client { ModuleDeskPet.animatorForTest()!!.playMotion(holdKey) }
        repeat(20) {
            client {
                ModuleDeskPet.animatorForTest()!!
                    .update(-0.3f, 0f, 1f / 30f, animate = false, blinkEnabled = false)
            }
        }
        check(client { ModuleDeskPet.animatorForTest()!!.isHolding }) { "The hold did not engage" }
        client { ModuleDeskPet.animatorForTest()!!.playMotion(holdKey) }
        repeat(20) {
            client {
                ModuleDeskPet.animatorForTest()!!
                    .update(-0.3f, 0f, 1f / 30f, animate = false, blinkEnabled = false)
            }
        }
        check(client { !ModuleDeskPet.animatorForTest()!!.isHolding }) { "The second press did not release the hold" }
        val afterHold = client { ModuleDeskPet.animatorForTest()!!.instance.parameter("ParamAngleX") }
        check(abs(afterHold - aimedHead) < abs(aimedHead) * 0.5f) {
            "Releasing the hold moved the head ($aimedHead -> $afterHold): " +
                "the release restored more than the clip posed"
        }
        client { ModuleDeskPet.animatorForTest()!!.resetForTest() }
        ticks(3)

        // ---- the look turns the head the way the camera does, and leaves the mouse arm alone ----
        // The two signs are the ones a player would call a bug: looking down has to drop the head, and turning right
        // has to turn it right. The arm parameters are the reference runtime's own exception - it leaves them alone
        // unless a pointer is projected onto the desktop - so driving them here would pose a paw nothing asked for.
        //
        // The look is a velocity model, so a single large step only starts it moving; the head is checked after enough
        // frames for the chase to arrive.
        fun settleLook(down: Float, across: Float) {
            repeat(45) {
                client {
                    ModuleDeskPet.animatorForTest()!!
                        .update(across, down, 1f / 30f, animate = false, blinkEnabled = false)
                }
            }
        }

        settleLook(down = -1f, across = 0f)
        val settledDown = client { ModuleDeskPet.animatorForTest()!!.instance.parameter("ParamAngleY") }
        check(settledDown < -1f) { "Looking down did not drop the head (ParamAngleY = $settledDown)" }

        settleLook(down = 0f, across = -1f)
        val settledRight = client { ModuleDeskPet.animatorForTest()!!.instance.parameter("ParamAngleX") }
        check(settledRight < -1f) { "Looking right did not turn the head right (ParamAngleX = $settledRight)" }

        check(client {
            val pet = ModuleDeskPet.animatorForTest()!!
            abs(pet.instance.parameter("ParamMouseX")) < 0.001f &&
                abs(pet.instance.parameter("ParamMouseY")) < 0.001f
        }) { "The look posed the mouse arm through ParamMouseX/ParamMouseY" }
    }
})

private fun keep(name: String, shot: BufferedImage) {
    val out = File("build/reports/$name")
    out.parentFile.mkdirs()
    ImageIO.write(shot, "png", out)
}

/** Changed pixels inside [box], as `left, top, right, bottom`. */
/**
 * The box the cat's head occupies, in screen pixels.
 *
 * The head is located from the model's own canvas - the fur around the eyes - and projected the same way the render
 * state projects the model, so the box follows the pet wherever it is placed and whatever GUI scale is in use. A
 * hardcoded screen rectangle would only be right at one resolution.
 */
private fun headBoxOf(rect: FloatArray, guiScale: Float, pet: Live2DModel): IntArray {
    val model = pet.model
    val left = rect[0] * guiScale
    val top = rect[1] * guiScale
    val width = (rect[2] - rect[0]) * guiScale
    val height = (rect[3] - rect[1]) * guiScale
    val unit = minOf(width / model.canvasWidth, height / model.canvasHeight) * model.pixelsPerUnit
    val centreX = left + width / 2f -
        (model.canvasWidth / 2f - model.originX) / model.pixelsPerUnit * unit
    val centreY = top + height / 2f +
        (model.originY - model.canvasHeight / 2f) / model.pixelsPerUnit * unit
    fun screenX(canvasX: Float) = (centreX + unit * canvasX).toInt()
    fun screenY(canvasY: Float) = (centreY - unit * canvasY).toInt()
    return intArrayOf(screenX(HEAD_MIN_X), screenY(HEAD_MAX_Y), screenX(HEAD_MAX_X), screenY(HEAD_MIN_Y))
}

/** The fur around the eyes, in the model's canvas units; the eyes themselves sit between `HEAD_MIN_Y` and the top. */
private const val HEAD_MIN_X = -0.30f
private const val HEAD_MAX_X = 0.30f
private const val HEAD_MIN_Y = 0.02f
private const val HEAD_MAX_Y = 0.26f

/**
 * How much of [box] is the level's own green.
 *
 * A cat that lost its head leaves the grass visible where the head belongs, so the share of green in the top of the
 * pet's box separates the two states: with the head it is about a quarter, without it about a half. Counting changed
 * pixels cannot make that distinction - the desk layer behind the cat repaints that area either way.
 */
private fun grassFraction(image: BufferedImage, box: IntArray): Float {
    var green = 0
    var total = 0
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(image.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(image.width)) {
            val rgb = image.getRGB(x, y)
            val red = rgb shr 16 and 0xFF
            val grn = rgb shr 8 and 0xFF
            val blue = rgb and 0xFF
            if (grn > red + 18 && grn > blue + 18) green++
            total++
        }
    }
    return if (total == 0) 1f else green.toFloat() / total
}

private fun changedPixels(first: BufferedImage, second: BufferedImage, box: IntArray): Int {
    var count = 0
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(first.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(first.width)) {
            val a = first.getRGB(x, y)
            val b = second.getRGB(x, y)
            if (abs((a and 0xFF) - (b and 0xFF)) > 20 ||
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 20 ||
                abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) > 20
            ) {
                count++
            }
        }
    }
    return count
}

/** How many distinct colours appear inside [box], as `left, top, right, bottom`. */
private fun distinctColours(image: BufferedImage, box: IntArray): Int {
    val colours = HashSet<Int>()
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(image.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(image.width)) {
            colours.add(image.getRGB(x, y) and 0xFFFFFF)
        }
    }
    return colours.size
}
