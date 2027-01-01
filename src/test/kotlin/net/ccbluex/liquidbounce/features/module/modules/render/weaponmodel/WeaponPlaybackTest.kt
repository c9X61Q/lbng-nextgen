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

package net.ccbluex.liquidbounce.features.module.modules.render.weaponmodel

import org.joml.Matrix4f
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeaponPlaybackTest {
    @Test
    fun `equipping and inspecting return to idle and the next swing advances the combo`() {
        val hands = BlockDeltaTracks.read(handFile(), null, sheathed = false)
        val playback = WeaponPlayback(hands)
        playback.update(1000, 0f, inspect = false, changedItem = true, speed = 1f)
        assertEquals("equip", playback.clip)
        playback.update(1700, 0f, inspect = false, changedItem = false, speed = 1f)
        assertEquals("idle", playback.clip)
        playback.update(1800, 0f, inspect = true, changedItem = false, speed = 1f)
        assertEquals("inspect", playback.clip)
        playback.update(1900, 0.1f, inspect = false, changedItem = false, speed = 1f)
        assertEquals("attack1", playback.clip)
        playback.update(1950, 0.3f, inspect = false, changedItem = false, speed = 1f)
        assertEquals("attack1", playback.clip)
        playback.update(2050, 0.1f, inspect = false, changedItem = false, speed = 1f)
        assertEquals("attack2", playback.clip)
        playback.hide()
        playback.update(2051, 0f, inspect = false, changedItem = false, speed = 1f)
        assertEquals("equip", playback.clip)
    }

    @Test
    fun `hand and bone tracks interpolate between recorded frames`() {
        val tracks = BlockDeltaTracks.read(handFile(), boneFile(), sheathed = false)
        val hands = Array(5) { Matrix4f() }
        tracks.sampleHands("inspect", 0.25f, false, hands)
        assertEquals(0.5f, hands[0].m30(), 1e-6f)
        assertEquals(4.5f, hands[4].m30(), 1e-6f)
        val output = arrayOf(Matrix4f())
        assertTrue(tracks.boneClips.getValue("inspect").sampleBones(0.25f, false, output))
        assertEquals(0.5f, output[0].m30(), 1e-6f)
    }

    private fun handFile() = writeBinary {
        val actions = listOf("idle", "equip", "inspect", "attack1", "attack2")
        writeInt(0x52424832)
        writeInt(actions.size)
        for (action in actions) {
            writeUTF(action)
            writeFloat(2f)
            writeInt(2)
            for (frame in 0..1) for (bone in 0..4) {
                val transform = Matrix4f().translation((frame + bone).toFloat(), 0f, 0f)
                transform.get(FloatArray(16)).forEach(::writeFloat)
            }
        }
    }

    private fun boneFile() = writeBinary {
        writeInt(0x52424131)
        writeInt(1)
        writeInt(1)
        writeUTF("inspect")
        writeFloat(2f)
        writeInt(2)
        for (frame in 0..1) {
            floatArrayOf(frame.toFloat(), 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f).forEach(::writeFloat)
        }
    }

    private fun writeBinary(writer: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use(writer)
        return bytes.toByteArray()
    }
}
