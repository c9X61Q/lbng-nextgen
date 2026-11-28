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
package net.ccbluex.liquidbounce.features.command.commands.client

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import net.ccbluex.liquidbounce.features.command.CommandException
import net.ccbluex.liquidbounce.features.command.CommandRegistrar
import net.ccbluex.liquidbounce.features.command.brigadier.ClientCommandSource
import net.ccbluex.liquidbounce.features.command.brigadier.get
import net.ccbluex.liquidbounce.features.command.brigadier.register
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.markAsError
import net.ccbluex.liquidbounce.utils.client.regular
import net.ccbluex.liquidbounce.utils.client.variable

object CommandMusic : CommandRegistrar {
    @Suppress("LongMethod")
    override fun register(dispatcher: CommandDispatcher<ClientCommandSource>) {
        dispatcher.register("music", aliases = listOf("netease")) {
            literal("search") {
                argument("query", StringArgumentType.greedyString()) { query ->
                    execSuspend { ctx ->
                        val tracks = MusicController.search(ctx.get(query))
                        if (tracks.isEmpty()) throw CommandException(regular("No tracks found"))
                        tracks.take(10).forEachIndexed { index, track ->
                            chat(regular("${index + 1}. "), variable(track.title), regular(" - ${track.artist}"))
                        }
                        1
                    }
                }
            }
            literal("play") {
                argument("query", StringArgumentType.greedyString()) { query ->
                    execSuspend { ctx ->
                        val track = MusicController.playFirst(ctx.get(query))
                        ModuleMusic.enabled = true
                        chat(regular("Loading "), variable(track.title), regular(" - ${track.artist}"))
                        1
                    }
                }
            }
            literal("pause") {
                exec {
                    MusicController.setPaused(true)
                    chat(regular("Music paused"))
                    1
                }
            }
            literal("resume") {
                exec {
                    MusicController.setPaused(false)
                    chat(regular("Music resumed"))
                    1
                }
            }
            literal("toggle") {
                exec {
                    MusicController.togglePause()
                    1
                }
            }
            literal("next") {
                exec {
                    MusicController.next()
                    chat(regular("Next track"))
                    1
                }
            }
            literal("previous") {
                exec {
                    MusicController.previous()
                    chat(regular("Previous track"))
                    1
                }
            }
            literal("mode") {
                exec {
                    val next = ModuleMusic.playbackMode.get().next()
                    ModuleMusic.playbackMode.set(next)
                    chat(regular("Play mode: "), variable(next.tag))
                    1
                }
            }
            literal("clear") {
                exec {
                    MusicController.clearQueue()
                    chat(regular("Queue cleared"))
                    1
                }
            }
            literal("stop") {
                exec {
                    MusicController.stop()
                    chat(regular("Music stopped"))
                    1
                }
            }
            literal("volume") {
                argument("percent", IntegerArgumentType.integer(0, 100)) { percent ->
                    exec { ctx ->
                        MusicController.setVolume(ctx.get(percent) / 100f)
                        chat(regular("Music volume: ${ctx.get(percent)}%"))
                        1
                    }
                }
            }
            literal("status") {
                exec {
                    val snapshot = MusicController.snapshot
                    val current = snapshot.track
                    if (current == null) {
                        chat(regular("No track selected"))
                    } else {
                        chat(regular("${snapshot.playback.status}: "), variable(current.title))
                        val position = formatTime(snapshot.playback.positionMillis)
                        val duration = formatTime(current.durationMillis)
                        chat(regular("$position / $duration"))
                        snapshot.playback.error?.let { chat(markAsError(it)) }
                    }
                    1
                }
            }
        }
    }

    private fun formatTime(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}
