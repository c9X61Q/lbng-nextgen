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
package net.ccbluex.liquidbounce.features.music

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NetEaseResponseParserTest {
    @Test
    fun `only the requested album artwork on the music CDN is loaded`() {
        fun url(host: String, id: Long = 42) = NetEaseResponseParser.cover(
            """{"code":200,"songs":[{"id":$id,"album":{"picUrl":"http://$host/cover.jpg"}}]}""", 42L,
        )
        assertEquals("https://p1.music.126.net/cover.jpg?param=400y400", url("p1.music.126.net"))
        assertEquals(null, url("p1.music.126.net.example.com"))
        assertEquals(null, url("p1.music.126.net", 43))
    }

    @Test
    fun `search response becomes immutable track metadata`() {
        val tracks = NetEaseResponseParser.search(
            """
            {"code":200,"result":{"songs":[{"id":347230,"name":"Song","artists":[{"name":"Artist A"},{"name":"Artist B"}],"album":{"name":"Album"},"duration":183000}]}}
            """.trimIndent(),
        )

        assertEquals(
            listOf(MusicTrack(347230, "Song", listOf("Artist A", "Artist B"), "Album", 183_000)),
            tracks,
        )
    }

    @Test
    fun `playback response rejects unavailable tracks instead of inventing a url`() {
        val error = assertFailsWith<MusicServiceException> {
            NetEaseResponseParser.playback("""{"code":200,"data":[{"id":1,"url":null,"code":404}]}""")
        }

        assertTrue(error.message!!.contains("unavailable"))
    }

    @Test
    fun `lyrics response pairs translations by timestamp`() {
        val timeline = NetEaseResponseParser.lyrics(
            """
            {"code":200,"lrc":{"lyric":"[00:01.00]Hello\n[00:03.00]World"},"tlyric":{"lyric":"[00:01.00]你好\n[00:03.00]世界"}}
            """.trimIndent(),
        )

        assertEquals("你好", timeline.lines[0].translation)
        assertEquals("世界", timeline.lines[1].translation)
    }

    @Test
    fun `word by word lyrics win over the plain line`() {
        val timeline = NetEaseResponseParser.lyrics(
            """
            {"code":200,"yrc":{"lyric":"[1000,900](1000,300,0)Hello (1300,600,0)world"},
             "lrc":{"lyric":"[00:01.00]Hello world"},"ytlrc":{"lyric":"[00:01.00]你好世界"}}
            """.trimIndent(),
        )

        val line = timeline.lines.single()
        assertEquals("Hello world", line.text)
        assertEquals(listOf("Hello ", "world"), line.words?.map { it.text })
        assertEquals("你好世界", line.translation)
    }

    @Test
    fun `a response without word timings keeps the plain line`() {
        val timeline = NetEaseResponseParser.lyrics(
            """{"code":200,"lrc":{"lyric":"[00:01.00]Hello"},"yrc":{"lyric":""}}""",
        )

        val line = timeline.lines.single()
        assertEquals("Hello", line.text)
        assertEquals(null, line.words)
    }

    @Test
    fun `null word lyrics and invalid translated lyrics do not hide valid plain lyrics`() {
        val timeline = NetEaseResponseParser.lyrics(
            """{"code":200,"lrc":{"lyric":"[00:01.00]雨夜"},"yrc":{"lyric":null},
                "ytlrc":{"lyric":[]},"tlyric":{"lyric":"[00:01.00]Rainy night"}}""",
        )
        assertEquals("雨夜", timeline.lines.single().text)
        assertEquals("Rainy night", timeline.lines.single().translation)
    }

    @Test
    fun `an out of range word timestamp falls back to plain lyrics`() {
        val timeline = NetEaseResponseParser.lyrics(
            """{"code":200,"lrc":{"lyric":"[00:01.00]Rain"},"yrc":{"lyric":
                "[999999999999999999999999,300](999999999999999999999999,300,0)Rain"}}""",
        )
        assertEquals("Rain", timeline.lines.single().text)
        assertEquals(null, timeline.lines.single().words)
    }

    @Test
    fun `user playlists are read from the account response`() {
        val playlists = NetEaseResponseParser.playlists(
            """
            {"code":200,"more":true,"playlist":[
              {"id":24381616,"name":"Favourites","trackCount":42,"userId":1},
              {"id":705123491,"name":"Night drive","trackCount":18,"userId":1}]}
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                MusicPlaylist(24381616, "Favourites", 42),
                MusicPlaylist(705123491, "Night drive", 18),
            ),
            playlists,
        )
    }

    @Test
    fun `playlist detail reads tracks in both the v6 and the legacy shape`() {
        val modern = NetEaseResponseParser.playlistTracks(
            """
            {"code":200,"playlist":{"id":1,"tracks":[
              {"id":10,"name":"Modern","ar":[{"name":"A"}],"al":{"name":"AL"},"dt":200000}]}}
            """.trimIndent(),
        )
        val legacy = NetEaseResponseParser.playlistTracks(
            """
            {"code":200,"playlist":{"id":1,"tracks":[
              {"id":11,"name":"Legacy","artists":[{"name":"B"}],"album":{"name":"AL"},"duration":210000}]}}
            """.trimIndent(),
        )

        assertEquals(MusicTrack(10, "Modern", listOf("A"), "AL", 200_000), modern.single())
        assertEquals(MusicTrack(11, "Legacy", listOf("B"), "AL", 210_000), legacy.single())
    }

    @Test
    fun `a private playlist reports the service code instead of looking empty`() {
        val error = assertFailsWith<MusicServiceException> {
            NetEaseResponseParser.playlistTracks("""{"code":403,"playlist":null}""")
        }

        assertTrue(error.message!!.contains("403"))
    }

    @Test
    fun `a fresh code carries the key the poll is made with`() {
        val key = NetEaseResponseParser.qrKey("""{"code":200,"unikey":"abc-123"}""")

        assertEquals("abc-123", key)
    }

    @Test
    fun `a refused code reports why instead of returning null`() {
        val error = assertFailsWith<MusicServiceException> {
            NetEaseResponseParser.qrKey("""{"code":400,"message":"参数错误"}""")
        }

        assertTrue(error.message!!.contains("400"))
    }

    @Test
    fun `every scan state maps to its own answer`() {
        val states = listOf(801, 802, 800, 803).map { code ->
            NetEaseResponseParser.qrState("""{"code":$code}""")
        }

        assertEquals(
            listOf(
                MusicLogin.QrState.WAITING,
                MusicLogin.QrState.SCANNED,
                MusicLogin.QrState.EXPIRED,
                MusicLogin.QrState.AUTHORIZED,
            ),
            states,
        )
    }

    @Test
    fun `an sms request keeps the provider's refusal message`() {
        NetEaseResponseParser.requireSmsSuccess("""{"code":200,"msg":"发送成功"}""")

        val error = assertFailsWith<MusicServiceException> {
            NetEaseResponseParser.requireSmsSuccess("""{"code":503,"msg":"操作过于频繁"}""")
        }
        assertEquals("操作过于频繁", error.message)
    }

    @Test
    fun `a failing login is an error, and a good one is not`() {
        NetEaseResponseParser.requireLoginSuccess("""{"code":200,"account":{"id":1}}""")

        val error = assertFailsWith<MusicServiceException> {
            NetEaseResponseParser.requireLoginSuccess("""{"code":502,"msg":"账号或密码错误"}""")
        }
        // The service's own sentence is what the window shows, not a generic failure.
        assertEquals("账号或密码错误", error.message)
    }
}
