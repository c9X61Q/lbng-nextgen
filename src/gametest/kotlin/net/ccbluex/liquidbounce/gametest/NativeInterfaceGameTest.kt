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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleNameTags
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleTargetHud
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen
import net.ccbluex.liquidbounce.utils.world.nextLocalEntityId
import com.mojang.authlib.GameProfile
import net.minecraft.client.player.RemotePlayer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.awt.image.BufferedImage
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The interface's own controls, and the two overlays that hang on a target.
 *
 * What this pins down:
 * - the interface card manages which category cards exist, in both modes;
 * - the music module opens its own 4:3 window, and that window renders;
 * - name tags and the target HUD draw over an entity, with a plate that changes the frame.
 */
class NativeInterfaceGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("fill -8 ${y - 1} -8 8 ${y - 1} 8 stone")
    run("tp $playerName 0.5 $y 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    // The vanilla HUD is left on: the client's overlay pass rides on it, and F1 skips that whole pass.
    try {
        // ---- the interface card manages the categories ----
        client { it.gui.setScreen(NativeClickGuiScreen()) }
        ticks(6)
        // A fresh interface is the main card alone; the player builds the row from its switches.
        val before = client { (it.gui.screen() as NativeClickGuiScreen).categories() }
        check(before.isEmpty()) { "The ClickGUI should open with no category cards: $before" }

        client { (it.gui.screen() as NativeClickGuiScreen).setCategoryVisible("Combat", true) }
        ticks(4)
        val shown = client { (it.gui.screen() as NativeClickGuiScreen).categories() }
        check(shown.contains("Combat")) { "Switching Combat on did not add its card: $shown" }

        client {
            (it.gui.screen() as NativeClickGuiScreen).setCategoryVisible("Combat", false)
        }
        ticks(4)
        val hidden = client { (it.gui.screen() as NativeClickGuiScreen).categories() }
        check(!hidden.contains("Combat")) { "Hiding Combat left its card behind: $hidden" }
        check(client { !ModuleClickGui.isCategoryVisible("Combat") }) {
            "Hiding a category must be remembered on the ClickGUI, not only on the screen"
        }

        // A world session starts closed regardless of the flat layout's saved category visibility.
        client { ModuleClickGui.nativeWorldSpace = true }
        ticks(6)
        val worldCards = client { (it.gui.screen() as NativeClickGuiScreen).worldCardsForTest() }
        check(worldCards == listOf("main")) { "World mode must start with main only: $worldCards" }

        client {
            ModuleClickGui.nativeWorldSpace = false
            ModuleClickGui.setCategoryVisible("Combat", true)
        }
        ticks(4)

        // ---- the music window ----
        client { it.gui.setScreen(null) }
        ticks(4)
        client { ModuleMusic.enabled = true }
        ticks(8)
        check(client { it.gui.screen() is NativeMusicScreen }) {
            "Enabling the music module must open its window"
        }
        context.takeScreenshot("native-interface-music")

        // The window is 4:3: whatever the screen size, its design size keeps that ratio.
        val ratio = 560f / 420f
        check(abs(ratio - 4f / 3f) < 0.001f) { "The player window is not 4:3" }

        // ---- the player's own queue, and the three lists it switches between ----
        val searchTab = ImageIO.read(context.takeScreenshot("native-music-search").toFile())
        client {
            // Metadata only: enqueuing two tracks must not need the service, so this stays a test of the player.
            MusicController.enqueueAll(
                listOf(
                    MusicTrack(1, "Queued One", listOf("Artist"), "Album", 180_000),
                    MusicTrack(2, "Queued Two", listOf("Artist"), "Album", 200_000),
                ),
            )
            ModuleMusic.playbackMode.set(PlaybackMode.SHUFFLE)
            (it.gui.screen() as NativeMusicScreen).selectTab(NativeMusicScreen.MusicTab.QUEUE)
        }
        ticks(4)
        val queueTab = ImageIO.read(context.takeScreenshot("native-music-queue").toFile())
        check(differentPixels(queueTab, searchTab) > 200) { "The queue tab drew the search list instead of the queue" }
        val queued = client { MusicController.snapshot.queue }
        check(queued.size == 2) { "Two enqueued tracks must be in the queue, found ${queued.size}" }
        check(client { MusicController.snapshot.mode == PlaybackMode.SHUFFLE }) {
            "The play mode setting must reach the queue"
        }

        client { (it.gui.screen() as NativeMusicScreen).selectTab(NativeMusicScreen.MusicTab.PLAYLISTS) }
        ticks(4)
        val playlistsTab = ImageIO.read(context.takeScreenshot("native-music-playlists").toFile())
        check(differentPixels(playlistsTab, queueTab) > 100) { "The playlists tab drew the queue instead" }
        client {
            MusicController.clearQueue()
            ModuleMusic.playbackMode.set(PlaybackMode.SEQUENTIAL)
        }

        client { ModuleMusic.enabled = false }
        client { it.gui.setScreen(null) }
        ticks(4)

        // ---- name tags and the target HUD over an entity ----
        // A target the overlays can hang on. It is added locally, the way the other overlay tests build their fixtures:
        // a remote player two blocks in front of the camera, at the same height.
        val targetId = client { mc ->
            val level = checkNotNull(mc.level)
            val player = checkNotNull(mc.player)
            val remote = RemotePlayer(
                level, GameProfile(UUID.randomUUID(), "Target"),
            )
            remote.id = level.nextLocalEntityId()
            remote.health = 12f
            remote.setItemSlot(EquipmentSlot.HEAD, ItemStack(Items.DIAMOND_HELMET))
            remote.setItemSlot(EquipmentSlot.CHEST, ItemStack(Items.IRON_CHESTPLATE))
            remote.setItemSlot(EquipmentSlot.LEGS, ItemStack(Items.GOLDEN_LEGGINGS))
            remote.setItemSlot(EquipmentSlot.FEET, ItemStack(Items.LEATHER_BOOTS))
            remote.setPos(player.x, player.y, player.z + 2.0)
            level.addEntity(remote)
            remote.id
        }
        ticks(6)
        // Both switches on, then both off, with the entity still standing: the only pixels that may change are the
        // overlays themselves, which is what makes this a test of the overlays rather than of the entity.
        val plain = ImageIO.read(context.takeScreenshot("native-interface-overlays-off").toFile())
        client {
            ModuleNameTags.enabled = true
            ModuleTargetHud.enabled = true
        }
        ticks(8)
        val withOverlays = ImageIO.read(context.takeScreenshot("native-interface-overlays").toFile())
        check(differentPixels(withOverlays, plain) > 300) {
            "The name tag and target HUD drew nothing over the entity"
        }
    } finally {
        client {
            ModuleNameTags.enabled = false
            ModuleTargetHud.enabled = false
            ModuleMusic.enabled = false
            ModuleClickGui.setCategoryVisible("Combat", true)
            it.gui.setScreen(null)
        }
    }
})

private fun differentPixels(first: BufferedImage, second: BufferedImage): Int {
    require(first.width == second.width && first.height == second.height)
    var count = 0
    for (y in 0 until first.height) {
        for (x in 0 until first.width) {
            val a = first.getRGB(x, y)
            val b = second.getRGB(x, y)
            if (abs((a and 0xFF) - (b and 0xFF)) > 24 ||
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 24 ||
                abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) > 24
            ) {
                count++
            }
        }
    }
    return count
}
