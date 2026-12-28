/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.lyrics.LyricsEngine
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.interop.serviceUnavailable
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.integration.screen.impl.MusicScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen
import net.ccbluex.liquidbounce.utils.client.mc

private val covers = Semaphore(3)

private suspend fun ApplicationCall.player() = mc.gui.screen() as? MusicScreen
    ?: badRequest("Player closed")

internal fun Route.musicRoutes() = route("/music") {
    post("/open") {
        withContext(Dispatchers.Main) {
            if (mc.gui.screen() !is CustomStandaloneMinecraftScreen) call.badRequest("Unavailable screen")
            // Title-screen toggles defer onEnabled until a world is loaded.
            if (!ModuleMusic.enabled) {
                ModuleMusic.enabled = true
                MusicController.setVolume(ModuleMusic.volume.get())
            }
            ModuleMusic.openPlayer()
        }
        call.respond(HttpStatusCode.NoContent)
    }
    get {
        val known = call.request.queryParameters["revision"]?.toLongOrNull()
        val data = withContext(Dispatchers.Main) {
            val screen = call.player()
            val state = MusicController.snapshot
            val revision = screen.revision(state)
            state.pageState(revision, known != revision)
        }
        call.respond(data)
    }
    post {
        val change = call.receive<MusicAction>()
        withContext(Dispatchers.Main) { change.applyTo(call, call.player()) }
        call.respond(HttpStatusCode.NoContent)
    }
    musicLibraryRoutes()
}

private fun MusicSnapshot.pageState(revision: Long, changed: Boolean): Map<String, Any?> {
    val offset = ModuleMusic.lyricsOffset.get().toLong()
    val time = LyricsEngine.shiftedPosition(playback.positionMillis, offset)
    val frame = LyricsEngine.frameAt(lyrics, time)
    return buildMap {
        put("revision", revision)
        put("status", playback.status.name)
        put("position", playback.positionMillis)
        put("duration", playback.durationMillis)
        put("volume", playback.volume)
        put("error", playback.error)
        put("index", queueIndex)
        put("mode", mode.name)
        put("line", frame?.index ?: -1)
        put("offset", offset)
        put("sung", frame?.sungCharacters?.takeIf { frame.hasWordTimings && ModuleMusic.karaoke.get() })
        if (changed) {
            put("library", mapOf(
                "track" to track, "queue" to queue, "lists" to localPlaylists,
                "lyrics" to lyrics.lines.map { mapOf("time" to it.timeMillis, "text" to it.text, "translation" to it.translation) },
            ))
        }
    }
}

private suspend fun <T> ApplicationCall.providerRequest(block: suspend () -> T): T = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    serviceUnavailable("音乐服务暂时不可用，请检查网络或登录状态")
}

private fun Route.musicLibraryRoutes() {
    get("/playlists") {
        withContext(Dispatchers.Main) { call.player() }
        if (!MusicController.isSignedIn) call.badRequest("请先登录网易云音乐")
        call.respond(call.providerRequest { MusicController.playlists() })
    }
    get("/results") {
        val params = call.request.queryParameters
        val query = params["q"]?.trim().orEmpty()
        val playlist = params["playlist"]?.toLongOrNull()
        if (playlist == null && query.length !in 1..128) call.badRequest("请输入歌曲或歌手")
        val (screen, ticket) = withContext(Dispatchers.Main) {
            val screen = call.player()
            screen to ++screen.queryNumber
        }
        val songs = call.providerRequest {
            if (playlist != null) MusicController.playlistTracks(playlist) else MusicController.search(query)
        }
        withContext(Dispatchers.Main) {
            if (screen !== call.player() || screen.queryNumber != ticket) call.badRequest("查询已过期")
            screen.results = songs
        }
        call.respond(songs)
    }
    get("/cover/{id}") {
        val id = call.parameters["id"]?.toLongOrNull() ?: call.badRequest("Invalid cover")
        val allowed = withContext(Dispatchers.Main) {
            val screen = call.player()
            val state = MusicController.snapshot
            state.track?.id == id || state.queue.any { it.id == id } || screen.results.any { it.id == id } ||
                state.localPlaylists.any { list -> list.tracks.any { it.id == id } }
        }
        if (!allowed) call.badRequest("Unknown track")
        // NetEaseResponseParser only accepts HTTPS artwork on the provider's image CDN.
        val url = call.providerRequest { covers.withPermit { MusicController.coverUrl(id) } }
        if (url == null) call.respond(HttpStatusCode.NotFound) else call.respondRedirect(url)
    }
}

/** Accept only IDs and indices into a known collection. No account secrets or audio URLs cross the bridge. */
private data class MusicAction(
    val action: String,
    val index: Int?,
    val id: Long?,
    val list: Long?,
    val value: Double?,
    val name: String?,
) {
    suspend fun applyTo(call: ApplicationCall, screen: MusicScreen) {
        val state = MusicController.snapshot
        when (action) {
            "close" -> screen.onClose()
            "account", "settings" -> mc.gui.setScreen(NativeMusicScreen().openSettings(action == "account"))
            "toggle" -> toggle(state)
            "next" -> MusicController.next()
            "previous" -> MusicController.previous()
            "mode" -> ModuleMusic.playbackMode.set(state.mode.next())
            "volume" -> ModuleMusic.volume.set(value?.takeIf { it in 0.0..1.0 }?.toFloat() ?: call.badRequest("音量无效"))
            "seek" -> {
                val time = value?.takeIf { it.isFinite() && it >= 0 }?.toLong() ?: call.badRequest("进度无效")
                if (state.track?.id != id || !MusicController.seekTo(time)) call.badRequest("当前歌曲暂不支持跳转")
            }
            "clear" -> MusicController.clearQueue()
            "create" -> {
                val created = MusicController.createLocalPlaylist(name?.takeIf { it.isNotBlank() }
                    ?: call.badRequest("请输入歌单名"))
                if (id != null) MusicController.addToLocalPlaylist(created.id, song(call, screen, state))
            }
            "add" -> {
                if (list == null || !MusicController.addToLocalPlaylist(list, song(call, screen, state))) {
                    call.badRequest("歌曲已在歌单中，或歌单已删除")
                }
            }
            "enqueue" -> MusicController.enqueue(song(call, screen, state))
            "result" -> {
                val row = index ?: call.badRequest("请选择歌曲")
                if (screen.results.getOrNull(row)?.id != id || id == null) call.badRequest("请重新搜索")
                MusicController.replaceQueue(screen.results, row)
            }
            "play", "remove" -> {
                val row = index ?: call.badRequest("请选择歌曲")
                if (state.queue.getOrNull(row)?.id != id || id == null) call.badRequest("队列已变化")
                if (action == "play") MusicController.playQueueAt(row) else MusicController.removeQueueAt(row)
            }
            else -> editPlaylist(call, state)
        }
    }

    private suspend fun song(call: ApplicationCall, screen: MusicScreen, state: MusicSnapshot) =
        state.track?.takeIf { it.id == id } ?: state.queue.find { it.id == id } ?: screen.results.find { it.id == id }
        ?: state.localPlaylists.firstNotNullOfOrNull { list -> list.tracks.find { it.id == id } }
        ?: call.badRequest("没有找到歌曲")

    private suspend fun editPlaylist(call: ApplicationCall, state: MusicSnapshot) {
        val playlist = state.localPlaylists.find { it.id == list } ?: call.badRequest("没有找到歌单")
        when (action) {
            "delete" -> MusicController.deleteLocalPlaylist(playlist.id)
            "unlist" -> MusicController.removeFromLocalPlaylist(playlist.id, id ?: call.badRequest("请选择歌曲"))
            "listMode" -> {
                val next = if (playlist.mode == PlaybackMode.SEQUENTIAL) PlaybackMode.REPEAT_ONE else PlaybackMode.SEQUENTIAL
                MusicController.setLocalPlaylistMode(playlist.id, next)
                if (state.activePlaylistId == list) ModuleMusic.playbackMode.set(next)
            }
            "playList" -> {
                val row = index ?: 0
                if (id != null && playlist.tracks.getOrNull(row)?.id != id) call.badRequest("歌单已变化")
                val played = MusicController.playLocalPlaylist(playlist.id, row) ?: call.badRequest("歌单为空")
                ModuleMusic.playbackMode.set(played.mode)
            }
            else -> call.badRequest("未知操作")
        }
    }

    private fun toggle(state: MusicSnapshot) {
        when (state.playback.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.PAUSED -> MusicController.togglePause()
            PlaybackStatus.LOADING -> Unit
            else -> if (state.track != null) MusicController.play(state.track)
                else MusicController.playQueueAt(state.queueIndex.coerceAtLeast(0))
        }
    }
}
