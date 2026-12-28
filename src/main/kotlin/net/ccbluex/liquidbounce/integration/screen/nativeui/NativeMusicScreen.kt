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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.api.core.HttpClient
import net.ccbluex.liquidbounce.utils.io.ensurePngOrConvertJpeg
import net.ccbluex.liquidbounce.utils.render.readNativeImage
import net.ccbluex.liquidbounce.utils.render.registerTexture
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.Identifier
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.config.types.FileValue
import net.ccbluex.liquidbounce.features.module.modules.render.LyricsHudPosition
import net.ccbluex.liquidbounce.features.module.modules.render.LyricsSide
import net.ccbluex.liquidbounce.features.music.lyrics.LyricPlacement
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.integration.screen.impl.MusicScreen
import net.ccbluex.liquidbounce.features.music.LocalPlaylist
import net.ccbluex.liquidbounce.features.music.MusicAccount
import net.ccbluex.liquidbounce.features.music.MusicAccountsSnapshot
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicLogin
import net.ccbluex.liquidbounce.features.music.MusicPlaylist
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.kotlin.Minecraft
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.PreeditEvent
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sign
import net.ccbluex.liquidbounce.integration.screen.nativeui.MusicWindowLayout as Layout

/** The module and ClickGUI share this non-pausing window. Closing it never interrupts playback. */
@Suppress("LargeClass", "TooManyFunctions")
class NativeMusicScreen : Screen(ui(Strings.MUSIC).asPlainText()) {
    private val renderer = NativeGuiRenderer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Minecraft)
    private val viewport get() = MusicViewport(width, height)
    private val colors = musicColors
    private val accent = musicAmber

    private enum class Panel { PLAYER, ACCOUNT, LYRICS }
    private enum class Drag { VOLUME, DISTANCE, OFFSET, HUD_SCALE, HUD_OPACITY, HUD_X, HUD_Y }
    private enum class Field(val rect: MusicRect) {
        COOKIE(Layout.cookie), PHONE(Layout.phone), PASSWORD(Layout.password), CAPTCHA(Layout.code),
        SEARCH(Layout.search), LIST_NAME(Layout.search),
    }

    internal enum class LoginMode(val caption: Strings) {
        COOKIE(Strings.SESSION_COOKIE), PHONE(Strings.PHONE_LOGIN), QR(Strings.QR_LOGIN)
    }

    internal enum class MusicTab(val caption: Strings) {
        SEARCH(Strings.SEARCH_TAB), QUEUE(Strings.QUEUE_TAB), LISTS(Strings.LISTS_TAB),
        PLAYLISTS(Strings.PLAYLISTS_TAB),
    }

    private var panel = Panel.PLAYER
    private var returnToPlayer = false

    internal fun openSettings(account: Boolean) = apply {
        panel = if (account) Panel.ACCOUNT else Panel.LYRICS
        returnToPlayer = true
    }

    override fun onClose() {
        if (returnToPlayer) mc.gui.setScreen(MusicScreen.create())
        else super.onClose()
    }
    private var tab = if (MusicController.queueTracks.isEmpty()) MusicTab.SEARCH else MusicTab.QUEUE
    private var loginMode = LoginMode.COOKIE
    private var drag: Drag? = null
    private var seeking: MusicSeek? = null
    private val editors = Field.entries.associateWith { field ->
        MusicTextInput(
            readClipboard = { mc.keyboardHandler.clipboard.orEmpty() },
            writeClipboard = { mc.keyboardHandler.clipboard = it },
            sensitive = field == Field.COOKIE || field == Field.PASSWORD || field == Field.CAPTCHA,
            replaceOnPaste = field == Field.COOKIE,
        )
    }
    private var focus: Field? = null
    private var preedit = ""
    private val search get() = editors.getValue(Field.SEARCH)
    private val cookie get() = editors.getValue(Field.COOKIE)
    private val phone get() = editors.getValue(Field.PHONE)
    private val password get() = editors.getValue(Field.PASSWORD)
    private val code get() = editors.getValue(Field.CAPTCHA)
    private val listName get() = editors.getValue(Field.LIST_NAME)
    private var accountStatus = ui(if (MusicController.isSignedIn) Strings.SIGNED_IN else Strings.ANONYMOUS)
    private var accountJob: Job? = null
    private var qrJob: Job? = null
    private var qrCode: MusicLogin.QrCode? = null
    private var addingAccount = false
    private var accountsScroll = 0
    private var accountToRemove: MusicAccount? = null

    private var results: List<MusicTrack> = emptyList()
    private var playlists: List<MusicPlaylist> = emptyList()
    private val searchRequests = MusicRequestSlot(scope)
    private val playlistRequests = MusicRequestSlot(scope)
    private val coverRequests = MusicRequestSlot(scope)
    private val coverId = Identifier.fromNamespaceAndPath("liquidbounce", "music/current_cover")
    private var coverTrack: Long? = null
    private var coverTexture: AbstractTexture? = null
    private var searchStatus = ""
    private var playlistStatus = ""
    private var addTrack: MusicTrack? = null
    private var pendingPlaylistTrack: MusicTrack? = null
    private var openedListId: Long? = null
    private var listScroll = 0
    private var pickerScroll = 0
    private var pickerWheel = 0.0
    private var notice = ""
    private var noticeUntil = 0L
    private val scroll = IntArray(MusicTab.entries.size).apply {
        val snapshot = MusicController.snapshot
        this[MusicTab.QUEUE.ordinal] = MusicPage(snapshot.queue.size, snapshot.queueIndex - 4).first
    }
    private var wheel = 0.0

    override fun isPauseScreen() = false
    override fun isInGameUi() = true
    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val view = viewport
        val painter = MusicWindowPainter(graphics, renderer, view.point(mouseX.toFloat(), mouseY.toFloat()))
        val snapshot = MusicController.snapshot
        val position = seeking?.targetFor(snapshot) ?: snapshot.playback.positionMillis
        graphics.pose().withPush {
            translate(view.left, view.top)
            scale(view.scale)
            with(painter) {
                background()
                when (panel) {
                    Panel.PLAYER -> player(snapshot, position, coverFor(snapshot.track?.id))
                    Panel.ACCOUNT -> drawAccount()
                    Panel.LYRICS -> drawSettings()
                }
                segment(Layout.panels[0], musicLabel("Player", "播放"), panel == Panel.PLAYER)
                segment(Layout.panels[1], musicLabel("Account", "账户"), panel == Panel.ACCOUNT)
                segment(Layout.panels[2], musicLabel("Lyrics", "歌词"), panel == Panel.LYRICS)
                drawLibrary(snapshot)
                transport(snapshot, position)
                addTrack?.let { drawTrackListPicker(it, snapshot) }
            }
        }
    }

    private fun MusicWindowPainter.drawAccount() {
        text(ui(Strings.ACCOUNT), 24f, 26f, colors.text, 1.55f)
        val accounts = MusicController.accounts
        if (showAccounts(accounts)) {
            drawAccounts(accounts)
            return
        }
        if (addingAccount) button(Layout.accountBack, musicLabel("Back", "返回"))
        LoginMode.entries.forEach { mode ->
            val name = if (mode == LoginMode.COOKIE) "Cookie" else ui(mode.caption)
            segment(Layout.login[mode.ordinal], name, loginMode == mode, 1.08f)
        }
        when (loginMode) {
            LoginMode.COOKIE -> {
                caption(ui(Strings.SESSION_COOKIE), 94f)
                field(Field.COOKIE, ui(Strings.PASTE_COOKIE))
                button(Layout.verify, ui(Strings.VERIFY), true)
            }
            LoginMode.PHONE -> {
                caption(ui(Strings.PHONE_NUMBER), 94f)
                field(Field.PHONE, ui(Strings.PHONE_PLACEHOLDER))
                caption(ui(Strings.PASSWORD), 142f)
                field(Field.PASSWORD, ui(Strings.PASSWORD_OPTIONAL))
                caption(ui(Strings.CAPTCHA), 190f)
                field(Field.CAPTCHA, ui(Strings.CAPTCHA_PLACEHOLDER))
                button(Layout.send, ui(Strings.SEND_CODE), scale = 1.06f)
                button(Layout.logIn, ui(Strings.LOG_IN), true)
            }
            LoginMode.QR -> {
                qrCode?.let {
                    roundedRect(39f, 89f, 207f, 257f, 10f, Color4b.WHITE)
                    QrCodePainter.draw(this, it.content, 46f, 96f, 154f, Color4b.BLACK)
                }
                button(Layout.refresh, ui(Strings.RELOAD))
            }
        }
        text(accountStatus, 123f, 299f, accent, 1.02f, 204f, CardTextAlign.CENTER)
    }

    private fun showAccounts(accounts: MusicAccountsSnapshot = MusicController.accounts): Boolean =
        !addingAccount && (accounts.accounts.isNotEmpty() || accounts.canImportLegacy)

    private fun accountPage(accounts: MusicAccountsSnapshot) =
        MusicPage(accounts.accounts.size, accountsScroll, Layout.accountRows)

    private fun MusicWindowPainter.drawAccounts(accounts: MusicAccountsSnapshot) {
        button(Layout.addAccount, musicLabel("Add account", "添加账户"), primary = true, scale = 1.13f)
        if (accounts.activeId != null) {
            button(Layout.guestAccount, musicLabel("Sign out", "退出当前"), scale = 1.13f)
        } else {
            label(Layout.guestAccount, musicLabel("Guest", "访客"), colors.textMuted)
        }
        val page = accountPage(accounts)
        for ((slot, index) in (page.first until page.end).withIndex()) {
            val account = accounts.accounts[index]
            val rect = Layout.accountRows[slot]
            val selected = account.userId == accounts.activeId
            if (selected || pointer in rect) {
                fill(rect, if (selected) accent.alpha(38) else Color4b.WHITE.alpha(22))
            }
            val title = if (selected) musicLabel("Current · ", "当前 · ") + account.nickname else account.nickname
            text(title, rect.left + 7f, rect.cy - lineHeight(1.12f) / 2f,
                if (selected) accent else colors.text, 1.12f, rect.width - 38f)
            button(rect.action, "×", scale = 1.18f)
        }
        if (accounts.accounts.size > Layout.accountRows.size) {
            text(ui(Strings.RANGE_OF, page.first + 1, page.end, accounts.accounts.size), 221f, 310f,
                colors.textMuted, 0.9f, 100f, CardTextAlign.END)
        }
        val removal = accountToRemove
        if (removal != null) {
            text(musicLabel("Remove ${removal.nickname} from this device?", "从本机移除 ${removal.nickname}？"),
                24f, 251f, colors.text, 1.05f, 196f)
            button(Layout.confirmAccountRemoval, musicLabel("Remove", "移除"), primary = true)
            button(Layout.cancelAccountRemoval, musicLabel("Cancel", "取消"))
        } else if (accounts.canImportLegacy) {
            button(Layout.importLegacy, musicLabel("Import old session", "迁移旧会话"), primary = true, scale = 0.99f)
            button(Layout.discardLegacy, musicLabel("Clear old", "清除旧会话"), scale = 0.98f)
        }
        if (removal == null) {
            text(accountStatus, 123f, 294f, accent, 1.02f, 196f, CardTextAlign.CENTER)
        }
    }

    private fun MusicWindowPainter.caption(title: String, top: Float) =
        text(title, 24f, top, colors.textSecondary, 1.12f, 198f)

    private fun MusicWindowPainter.drawSettings() {
        text(ui(Strings.LYRICS), 24f, 26f, colors.text, 1.55f)
        segment(Layout.karaoke, ui(Strings.WORD_BY_WORD), ModuleMusic.karaoke.get(), 1.05f)
        segment(Layout.glow, musicLabel("Vanilla glow", "原版发光"), ModuleMusic.glow.get(), 1.08f)
        LyricsSide.entries.forEach { side ->
            val title = when (side) {
                LyricsSide.LEFT -> Strings.SIDE_LEFT
                LyricsSide.RIGHT -> Strings.SIDE_RIGHT
                LyricsSide.RANDOM -> Strings.SIDE_RANDOM
            }
            segment(Layout.sides[side.ordinal], ui(title), ModuleMusic.lyricsSide.get() == side, 1.06f)
        }
        fun slider(rect: MusicRect, name: String, value: String, amount: Float) {
            text(name, 24f, rect.cy - 5f, colors.textSecondary, 1.04f, 51f)
            text(value, 113f, rect.cy - 5f, accent, 1f, 39f, CardTextAlign.END)
            rail(rect, amount)
        }
        fun percent(value: Float) = "${(value * 100).roundToInt()}%"
        val distance = ModuleMusic.distance.get()
        val offset = ModuleMusic.lyricsOffset.get()
        slider(Layout.distance, musicLabel("Distance", "全息距离"), "%.1f m".format(distance), (distance - 2f) / 14f)
        slider(Layout.offset, musicLabel("Sync (ms)", "偏移 ms"), offset.toString(), (offset + 3000) / 6000f)
        val scale = ModuleMusic.hudScale.get()
        val opacity = ModuleMusic.hudOpacity.get()
        val x = ModuleMusic.hudX.get()
        val y = ModuleMusic.hudY.get()
        slider(Layout.hudScale, musicLabel("Size", "小窗大小"), percent(scale), (scale - 0.4f) / 1.1f)
        slider(Layout.hudOpacity, musicLabel("Opacity", "背景浓度"), percent(opacity), opacity)
        slider(Layout.hudX, musicLabel("Shift X", "水平偏移"), percent(x), (x + 1f) / 2f)
        slider(Layout.hudY, musicLabel("Shift Y", "垂直偏移"), percent(y), (y + 1f) / 2f)
        button(Layout.font, ui(Strings.FONT) + "   " + (ModuleMusic.lyricsFont.get()?.name ?: ui(Strings.BUNDLED)), scale = 1.06f)
        val placement = when (ModuleMusic.placement.get()) {
            LyricPlacement.DYNAMIC -> musicLabel("Dynamic", "动态空间")
            LyricPlacement.FIXED -> musicLabel("Fixed", "固定空间")
            LyricPlacement.FOLLOW -> musicLabel("Follow", "持续跟随")
        }
        button(Layout.lyricPlacement, placement, scale = 1.06f)
        segment(Layout.lyricsVisibility[0], musicLabel("World", "全息"), ModuleMusic.worldLyrics.get(), 1.05f)
        segment(Layout.lyricsVisibility[1], musicLabel("Screen", "小窗"), ModuleMusic.hud.get(), 1.05f)
        val dock = ModuleMusic.lyricsHudPosition.get()
        val dockName = when (dock) {
            LyricsHudPosition.BOTTOM -> musicLabel("Dock: Bottom", "小窗 · 下")
            LyricsHudPosition.TOP -> musicLabel("Dock: Top", "小窗 · 上")
            LyricsHudPosition.LEFT -> musicLabel("Dock: Left", "小窗 · 左")
            LyricsHudPosition.RIGHT -> musicLabel("Dock: Right", "小窗 · 右")
        }
        button(Layout.lyricHudPosition, dockName, scale = 1.04f)
        segment(Layout.lyricsVisibility[2], musicLabel("Depth", "遮挡"), ModuleMusic.depthTest.get(), 1.05f)
    }

    private fun MusicWindowPainter.field(field: Field, placeholder: String) {
        val editor = editors.getValue(field)
        val rect = field.rect
        val focused = focus == field
        val hidden = field == Field.COOKIE || field == Field.PASSWORD || field == Field.CAPTCHA
        val draft = if (focused) preedit else ""
        // IME composition previews the same replacement that committing text will perform.
        val before = if (draft.isEmpty()) editor.cursor else minOf(editor.anchor, editor.cursor)
        val after = if (draft.isEmpty()) editor.cursor else maxOf(editor.anchor, editor.cursor)
        val raw = if (hidden) {
            // The adding form is independent of the active session; it masks only this draft.
            "*".repeat((before + draft.length + editor.text.length - after).coerceAtMost(28))
        } else {
            editor.text.substring(0, before) + draft + editor.text.substring(after)
        }
        val caret = (before + draft.length).coerceAtMost(raw.length)
        val scale = 1.18f
        val y = rect.cy - lineHeight(scale) / 2f
        val inset = rect.left + 8f
        fill(rect, Color4b.BLACK.alpha(72), outline = if (focused) accent else Color4b.WHITE.alpha(44))
        if (raw.isEmpty() && !focused) {
            text(placeholder, inset, y, colors.textMuted, scale, rect.width - 16f)
            return
        }
        if (!focused) {
            text(raw, inset, y, colors.text, scale, rect.width - 16f)
            return
        }
        val cursorX = textWidth(raw.substring(0, caret), scale)
        val left = inset - (cursorX - rect.width + 18f).coerceAtLeast(0f)
        clip(inset, rect.top, rect.right - 6f, rect.bottom) {
            if (draft.isEmpty() && editor.anchor != editor.cursor) {
                val anchorX = textWidth(raw.substring(0, editor.anchor.coerceAtMost(raw.length)), scale)
                quad(left + minOf(cursorX, anchorX), y - 1f, left + maxOf(cursorX, anchorX),
                    y + lineHeight(scale) + 1f, accent.alpha(82))
            }
            text(raw, left, y, colors.text, scale)
            quad(left + cursorX, y - 1f, left + cursorX + 1f, y + lineHeight(scale) + 1f, accent)
        }
    }

    private fun openedList(snapshot: MusicSnapshot) = openedListId?.let { id ->
        snapshot.localPlaylists.firstOrNull { it.id == id }
    }

    private fun size(snapshot: MusicSnapshot) = when (tab) {
        MusicTab.SEARCH -> results.size
        MusicTab.QUEUE -> snapshot.queue.size
        MusicTab.LISTS -> openedList(snapshot)?.trackCount ?: snapshot.localPlaylists.size
        MusicTab.PLAYLISTS -> playlists.size
    }

    private fun page(snapshot: MusicSnapshot) = MusicPage(size(snapshot), scroll[tab.ordinal])

    private fun MusicWindowPainter.drawLibrary(snapshot: MusicSnapshot) {
        MusicTab.entries.forEach { entry ->
            val suffix = when (entry) {
                MusicTab.QUEUE -> "  ${snapshot.queue.size}"
                MusicTab.LISTS -> "  ${snapshot.localPlaylists.size}"
                else -> ""
            }
            segment(Layout.tabs[entry.ordinal], ui(entry.caption) + suffix, tab == entry, 1.28f)
        }
        val total = size(snapshot)
        val detail = openedList(snapshot)
        val signedIn = MusicController.isSignedIn
        when (tab) {
            MusicTab.SEARCH -> {
                field(Field.SEARCH, ui(Strings.TRACK_PLACEHOLDER))
                button(Layout.submit, ui(Strings.SEARCH_TAB), true)
                if (total == 0) {
                    empty(searchStatus.ifBlank { musicLabel("Find a song", "搜索音乐") },
                        musicLabel("Enter a title or artist above", "在上方输入歌名或歌手，回车搜索"))
                }
            }
            MusicTab.QUEUE -> {
                text("#", 266f, 70f, colors.textMuted, 1f, align = CardTextAlign.CENTER)
                text(musicLabel("TITLE", "歌曲"), 285f, 70f, colors.textMuted, 1f)
                text(musicLabel("ARTIST", "歌手"), 440f, 70f, colors.textMuted, 1f)
                text(musicLabel("TIME", "时长"), 586f, 70f, colors.textMuted, 1f, align = CardTextAlign.END)
                quad(251f, 89f, 620f, 90f, Color4b.WHITE.alpha(22))
                if (total == 0) empty(ui(Strings.QUEUE_EMPTY), ui(Strings.SEARCH_TO_QUEUE))
            }
            MusicTab.LISTS -> if (detail != null) {
                button(Layout.listBack, musicLabel("Back", "返回"), scale = 1.05f)
                text(detail.name + "  ·  " + total, 318f, 69f, colors.text, 1.15f, 224f)
                button(Layout.submit, musicLabel("Play all", "播放全部"), true, 1.06f)
                if (total == 0) empty(musicLabel("Empty list", "列表里还没有歌曲"),
                    musicLabel("Hover a song and press + to add it", "在歌曲上点 + 即可加入这个列表"))
            } else {
                field(Field.LIST_NAME, musicLabel("List name…", "歌曲列表名称…"))
                button(Layout.submit, musicLabel("New", "新建"), true)
                if (total == 0) {
                    empty(musicLabel("No lists yet", "还没有歌曲列表"),
                        musicLabel("Create one above, then hover a song and press +", "先在上方新建列表，再把歌曲悬停后点 + 加入"))
                }
            }
            MusicTab.PLAYLISTS -> {
                text(ui(Strings.PLAYLISTS_TAB) + "   " + total, 255f, 69f, colors.textMuted, 1.15f)
                button(Layout.submit, ui(if (signedIn) Strings.RELOAD else Strings.LOG_IN), true)
                if (total == 0) {
                    val hint = if (signedIn) ui(Strings.NO_PLAYLISTS) else musicLabel("Sign in to see your playlists",
                        "登录后即可查看你的歌单")
                    empty(playlistStatus.ifBlank { hint }, ui(Strings.NETEASE))
                }
            }
        }
        val page = page(snapshot)
        for (i in page.first until page.end) {
            val rect = Layout.rows[i - page.first]
            val playlist = if (tab == MusicTab.PLAYLISTS) playlists[i] else null
            val local = if (tab == MusicTab.LISTS && detail == null) snapshot.localPlaylists[i] else null
            val track = when (tab) {
                MusicTab.SEARCH -> results[i]
                MusicTab.QUEUE -> snapshot.queue[i]
                MusicTab.LISTS -> detail?.tracks?.get(i)
                MusicTab.PLAYLISTS -> null
            }
            val current = when {
                local != null -> local.id == snapshot.activePlaylistId
                track != null -> track.id == snapshot.track?.id &&
                    (tab != MusicTab.QUEUE || i == snapshot.queueIndex)
                else -> false
            }
            when {
                pointer in rect -> fill(rect, Color4b.WHITE.alpha(26))
                current -> fill(rect, accent.alpha(30))
            }
            if (current) {
                roundedRect(251f, rect.top + 5f, 253f, rect.bottom - 5f, 1f, accent)
                bars(266f, rect.cy, snapshot.playback.amplitude, snapshot.playback.positionMillis)
            } else {
                text((i + 1).toString().padStart(2, '0'), 266f, rect.cy - 5f, colors.textMuted, 1.05f, 27f, CardTextAlign.CENTER)
            }
            val title = track?.title ?: local?.name ?: playlist?.name.orEmpty()
            text(title, 285f, rect.cy - 5.5f, if (current) accent else colors.text, 1.18f,
                if (track != null || local != null) 144f else 227f)
            if (track != null) {
                text(track.artist, 440f, rect.cy - 5f, colors.textMuted, 1.04f, 101f)
                if (pointer !in rect) {
                    text(musicTime(track.durationMillis), 586f, rect.cy - 5f, colors.textMuted, 1.04f, 41f,
                        CardTextAlign.END)
                }
                if (tab == MusicTab.SEARCH) {
                    if (pointer in rect) {
                        if (pointer in rect.action) fill(rect.action, Color4b.WHITE.alpha(30))
                        label(rect.action, "+", if (pointer in rect.action) accent else colors.textSecondary, 1.55f)
                    }
                } else if (pointer in rect) {
                    if (pointer in rect.addAction) fill(rect.addAction, Color4b.WHITE.alpha(30))
                    label(rect.addAction, "+", if (pointer in rect.addAction) accent else colors.textSecondary, 1.55f)
                    if (pointer in rect.action) fill(rect.action, Color4b.WHITE.alpha(30))
                    label(rect.action, "×", if (pointer in rect.action) accent else colors.textSecondary, 1.55f)
                }
            } else if (local != null) {
                val playRect = Layout.listPlay[i - page.first]
                if (pointer in playRect) fill(playRect, Color4b.WHITE.alpha(32))
                label(playRect, musicLabel("Play", "播放"), accent, 0.98f)
                val modeRect = Layout.listModes[i - page.first]
                if (pointer in modeRect) fill(modeRect, Color4b.WHITE.alpha(32))
                label(modeRect, local.mode.listModeLabel(), if (pointer in modeRect) accent else colors.textSecondary, 0.92f)
                text(local.trackCount.toString(), 581f, rect.cy - 5f, colors.textMuted, 1.02f, 25f, CardTextAlign.CENTER)
                if (pointer in rect) {
                    if (pointer in rect.action) fill(rect.action, Color4b.WHITE.alpha(30))
                    label(rect.action, "×", if (pointer in rect.action) accent else colors.textSecondary, 1.55f)
                }
            } else if (playlist != null) {
                text("${playlist.trackCount} ${ui(Strings.TRACKS)}", 612f, rect.cy - 5f, colors.textMuted,
                    1.05f, 90f, CardTextAlign.END)
            }
        }
        val hint = when {
            System.currentTimeMillis() < noticeUntil -> notice
            tab == MusicTab.PLAYLISTS && total > 0 -> playlistStatus
            tab == MusicTab.SEARCH && total > 0 -> musicLabel("Click to play  /  hover + to add to a list",
                "点歌名播放，悬停后点 + 加入歌曲列表")
            detail != null -> musicLabel("Click to play  /  × removes from this list", "点歌名播放，× 从此列表移除")
            tab == MusicTab.LISTS && total > 0 ->
                musicLabel("Click a list to view songs  /  × deletes list", "点列表名查看歌曲，× 删除整个列表")
            tab == MusicTab.QUEUE && total > 0 ->
                musicLabel("× removes from queue only", "× 仅移出队列，编辑歌单请到歌曲列表")
            else -> ""
        }
        text(hint, 254f, 355f, accent, 1.04f, 236f)
        if (total > Layout.rows.size) {
            val fraction = Layout.list.height / total
            val y = Layout.list.top + page.first * fraction
            roundedRect(624f, y, 627f, y + fraction * Layout.rows.size, 1.5f, accent.alpha(135))
            text(ui(Strings.RANGE_OF, page.first + 1, page.end, total), 620f, 355f, colors.textMuted,
                1.04f, 122f, CardTextAlign.END)
        }
    }

    internal fun selectTab(tab: MusicTab) {
        val previous = this.tab
        if (openedListId != null) {
            openedListId = null
            scroll[MusicTab.LISTS.ordinal] = listScroll
        }
        if (previous == MusicTab.PLAYLISTS && tab != previous) {
            playlistRequests.cancel()
            playlistStatus = ""
        }
        if (previous == MusicTab.LISTS && tab != previous) {
            pendingPlaylistTrack = null
            listName.replace("")
        }
        addTrack = null
        this.tab = tab
        wheel = 0.0
        setFocus(null)
        if (tab == MusicTab.QUEUE) {
            val snapshot = MusicController.snapshot
            scroll[tab.ordinal] = MusicPage(snapshot.queue.size, snapshot.queueIndex - 4).first
        } else if (tab == MusicTab.PLAYLISTS && playlists.isEmpty()) {
            loadPlaylists()
        }
    }

    private fun selectPanel(value: Panel) {
        if (returnToPlayer && value == Panel.PLAYER) return onClose()
        setFocus(null)
        val leavingAccount = panel == Panel.ACCOUNT && value != Panel.ACCOUNT
        panel = value
        if (leavingAccount) {
            cancelAccountDraft()
            addingAccount = false
            accountToRemove = null
        } else if (value == Panel.ACCOUNT && !showAccounts() && loginMode == LoginMode.QR) {
            showQr()
        }
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return false
        val p = viewport.point(click.x.toFloat(), click.y.toFloat())
        val snapshot = MusicController.snapshot
        if (addTrack != null) {
            clickTrackListPicker(p, snapshot)
            return true
        }
        setFocus(null)
        when {
            p in Layout.close -> onClose()
            p in Layout.toggle -> toggle(snapshot)
            p in Layout.previous -> MusicController.previous()
            p in Layout.next -> MusicController.next()
            p in Layout.mode -> ModuleMusic.playbackMode.set(snapshot.mode.next())
            p in Layout.seek -> seeking = MusicSeek.start(snapshot, p.first)
            p in Layout.volume -> startDrag(Drag.VOLUME, p.first)
            Layout.tabs.any { p in it } -> selectTab(MusicTab.entries[Layout.tabs.indexOfFirst { p in it }])
            Layout.panels.any { p in it } -> selectPanel(Panel.entries[Layout.panels.indexOfFirst { p in it }])
            p in Layout.search && tab == MusicTab.SEARCH -> setFocus(Field.SEARCH)
            p in Layout.submit && tab == MusicTab.SEARCH -> runSearch()
            tab == MusicTab.LISTS && openedListId != null && p in Layout.listBack -> selectTab(MusicTab.LISTS)
            tab == MusicTab.LISTS && openedListId != null && p in Layout.submit ->
                openedList(snapshot)?.let { playLocalPlaylist(it) }
            p in Layout.search && tab == MusicTab.LISTS && openedListId == null -> setFocus(Field.LIST_NAME)
            p in Layout.submit && tab == MusicTab.LISTS -> createLocalPlaylist()
            p in Layout.submit && tab == MusicTab.PLAYLISTS -> {
                if (MusicController.isSignedIn) loadPlaylists(refresh = true) else selectPanel(Panel.ACCOUNT)
            }
            p in Layout.list -> clickRow(p, snapshot)
            panel == Panel.ACCOUNT -> clickAccount(p)
            panel == Panel.LYRICS -> clickSettings(p)
        }
        return true
    }

    private fun clickAccount(p: Pair<Float, Float>) {
        val accounts = MusicController.accounts
        if (showAccounts(accounts)) {
            clickAccountList(p, accounts)
            return
        }
        if (addingAccount && p in Layout.accountBack) {
            cancelAccountDraft()
            addingAccount = false
            accountStatus = currentAccountStatus()
            return
        }
        val mode = LoginMode.entries.getOrNull(Layout.login.indexOfFirst { p in it })
        if (mode != null) {
            if (mode == loginMode) return
            cancelAccountDraft()
            loginMode = mode
            accountStatus = currentAccountStatus()
            if (mode == LoginMode.QR) showQr()
            return
        }
        when (loginMode) {
            LoginMode.COOKIE -> when {
                p in Layout.cookie -> setFocus(Field.COOKIE)
                p in Layout.verify -> verify()
            }
            LoginMode.PHONE -> when {
                p in Layout.phone -> setFocus(Field.PHONE)
                p in Layout.password -> setFocus(Field.PASSWORD)
                p in Layout.code -> setFocus(Field.CAPTCHA)
                p in Layout.send -> sendCode()
                p in Layout.logIn -> login()
            }
            LoginMode.QR -> if (p in Layout.refresh) showQr(refresh = true)
        }
    }

    private fun clickAccountList(p: Pair<Float, Float>, accounts: MusicAccountsSnapshot) {
        if (accountJob?.isActive == true) return
        val removal = accountToRemove
        if (removal != null) {
            when {
                p in Layout.confirmAccountRemoval -> {
                    accountToRemove = null
                    changeAccount { MusicController.removeAccount(removal.userId) }
                }
                p in Layout.cancelAccountRemoval -> accountToRemove = null
            }
            return
        }
        when {
            p in Layout.addAccount -> {
                cancelAccountDraft()
                addingAccount = true
                loginMode = LoginMode.COOKIE
                accountStatus = musicLabel("Add a NetEase account", "添加网易云账户")
                setFocus(Field.COOKIE)
            }
            p in Layout.guestAccount && accounts.activeId != null -> changeAccount { MusicController.signOutAccount() }
            p in Layout.importLegacy && accounts.canImportLegacy -> authenticate(
                Strings.COOKIE_REJECTED, { MusicController.importLegacyAccount() }, clearLegacy = true,
            )
            p in Layout.discardLegacy && accounts.canImportLegacy ->
                changeAccount(clearLegacy = true) { MusicController.discardLegacyAccount() }
            p in Layout.accountList -> {
                val page = accountPage(accounts)
                val slot = page.slotAt(p) ?: return
                val account = accounts.accounts[page.first + slot]
                if (p in Layout.accountRows[slot].action) accountToRemove = account
                else if (account.userId != accounts.activeId) changeAccount { MusicController.selectAccount(account.userId) }
            }
        }
    }

    private fun clickSettings(p: Pair<Float, Float>) {
        when {
            p in Layout.glow -> ModuleMusic.glow.set(!ModuleMusic.glow.get())
            p in Layout.hudScale -> startDrag(Drag.HUD_SCALE, p.first)
            p in Layout.hudOpacity -> startDrag(Drag.HUD_OPACITY, p.first)
            p in Layout.hudX -> startDrag(Drag.HUD_X, p.first)
            p in Layout.hudY -> startDrag(Drag.HUD_Y, p.first)
            p in Layout.karaoke -> ModuleMusic.karaoke.set(!ModuleMusic.karaoke.get())
            p in Layout.distance -> startDrag(Drag.DISTANCE, p.first)
            p in Layout.offset -> startDrag(Drag.OFFSET, p.first)
            p in Layout.font -> chooseFont()
            p in Layout.lyricPlacement -> {
                val modes = LyricPlacement.entries
                ModuleMusic.placement.set(modes[(ModuleMusic.placement.get().ordinal + 1) % modes.size])
            }
            p in Layout.lyricsVisibility[0] -> ModuleMusic.worldLyrics.set(!ModuleMusic.worldLyrics.get())
            p in Layout.lyricsVisibility[1] -> ModuleMusic.hud.set(!ModuleMusic.hud.get())
            p in Layout.lyricHudPosition -> {
                val current = ModuleMusic.lyricsHudPosition.get()
                ModuleMusic.lyricsHudPosition.set(LyricsHudPosition.entries[(current.ordinal + 1) % 4])
                ModuleMusic.hudX.set(0f)
                ModuleMusic.hudY.set(0f)
            }
            p in Layout.lyricsVisibility[2] -> ModuleMusic.depthTest.set(!ModuleMusic.depthTest.get())
            else -> LyricsSide.entries.getOrNull(Layout.sides.indexOfFirst { p in it })?.let {
                ModuleMusic.lyricsSide.set(it)
            }
        }
    }

    private fun clickRow(point: Pair<Float, Float>, snapshot: MusicSnapshot) {
        val page = page(snapshot)
        val slot = page.slotAt(point) ?: return
        val index = page.first + slot
        val action = point in Layout.rows[slot].action
        when (tab) {
            MusicTab.SEARCH -> {
                val track = results[index]
                if (action) {
                    openTrackListPicker(track)
                } else {
                    MusicController.replaceQueue(results, index)
                }
            }
            MusicTab.QUEUE -> when {
                action -> {
                    MusicController.removeQueueAt(index)
                    scroll[tab.ordinal] = MusicPage(snapshot.queue.size - 1, page.first).first
                }
                point in Layout.rows[slot].addAction -> openTrackListPicker(snapshot.queue[index])
                else -> MusicController.playQueueAt(index)
            }
            MusicTab.LISTS -> {
                if (openedListId != null) {
                    val detail = openedList(snapshot) ?: return
                    val song = detail.tracks[index]
                    when {
                        action -> if (MusicController.removeFromLocalPlaylist(detail.id, song.id)) {
                            scroll[tab.ordinal] = MusicPage(detail.trackCount - 1, page.first).first
                            notify(musicLabel("Removed ${song.title}", "已移除《${song.title}》"))
                        }
                        point in Layout.rows[slot].addAction -> openTrackListPicker(song)
                        else -> playLocalPlaylist(detail, index)
                    }
                    return
                }
                val list = snapshot.localPlaylists[index]
                when {
                    action -> {
                        MusicController.deleteLocalPlaylist(list.id)
                        scroll[tab.ordinal] = MusicPage(snapshot.localPlaylists.size - 1, page.first).first
                        notify(musicLabel("Deleted ${list.name}", "已删除 ${list.name}"))
                    }
                    point in Layout.listModes[slot] -> toggleLocalPlaylistMode(list, snapshot)
                    point in Layout.listPlay[slot] -> playLocalPlaylist(list)
                    else -> {
                        listScroll = page.first
                        openedListId = list.id
                        scroll[tab.ordinal] = 0
                        wheel = 0.0
                        noticeUntil = 0L
                    }
                }
            }
            MusicTab.PLAYLISTS -> openPlaylist(playlists[index])
        }
    }

    private fun pickerPage(size: Int) = MusicPage(size, pickerScroll, Layout.pickerRows)

    private fun MusicWindowPainter.drawTrackListPicker(track: MusicTrack, snapshot: MusicSnapshot) {
        val lists = snapshot.localPlaylists
        fill(Layout.picker, Color4b(31, 29, 25, 246), 11f, accent.alpha(112))
        text(fitLyric("+ ${track.title}", 1.08f, 176f), 390f, 68f, accent, 1.08f, 176f)
        if (pointer in Layout.pickerClose) fill(Layout.pickerClose, Color4b.WHITE.alpha(30), 5f)
        label(Layout.pickerClose, "×", if (pointer in Layout.pickerClose) accent else colors.textSecondary, 1.2f)

        val total = lists.size + 1
        val page = pickerPage(total)
        for (slot in 0 until page.end - page.first) {
            val index = page.first + slot
            val rect = Layout.pickerRows[slot]
            if (pointer in rect) fill(rect, Color4b.WHITE.alpha(28), 5f)
            if (index == 0) {
                text(musicLabel("Play queue", "播放队列"), rect.left + 7f, rect.cy - 5f, accent,
                    1.1f, rect.width - 52f)
                text(snapshot.queue.size.toString(), rect.right - 6f, rect.cy - 4.5f, colors.textMuted,
                    1.02f, 34f, CardTextAlign.END)
            } else {
                val list = lists[index - 1]
                text(list.name, rect.left + 7f, rect.cy - 5f, colors.text, 1.1f, rect.width - 52f)
                text(list.trackCount.toString(), rect.right - 6f, rect.cy - 4.5f, colors.textMuted,
                    1.02f, 34f, CardTextAlign.END)
            }
        }
        if (total > Layout.pickerRows.size) {
            text(ui(Strings.RANGE_OF, page.first + 1, page.end, total), 611f, 85f,
                colors.textMuted, 0.82f, 78f, CardTextAlign.END)
        }
        button(Layout.pickerNew, musicLabel("+ New list", "+ 新建列表"), scale = 1.08f)
    }

    private fun openTrackListPicker(track: MusicTrack) {
        setFocus(null)
        addTrack = track
        pickerScroll = 0
        pickerWheel = 0.0
    }

    private fun clickTrackListPicker(point: Pair<Float, Float>, snapshot: MusicSnapshot) {
        val track = addTrack ?: return
        when {
            point in Layout.pickerClose -> addTrack = null
            point in Layout.pickerNew -> {
                pendingPlaylistTrack = track
                addTrack = null
                selectTab(MusicTab.LISTS)
                setFocus(Field.LIST_NAME)
            }
            point in Layout.picker -> {
                val page = pickerPage(snapshot.localPlaylists.size + 1)
                val slot = page.slotAt(point) ?: return
                val index = page.first + slot
                if (index == 0) {
                    MusicController.enqueue(track)
                    notify(ui(Strings.QUEUED, track.title))
                    addTrack = null
                } else {
                    addTrackToLocalPlaylist(snapshot.localPlaylists[index - 1], track)
                }
            }
            else -> addTrack = null
        }
    }

    private fun addTrackToLocalPlaylist(list: LocalPlaylist, track: MusicTrack) {
        val added = MusicController.addToLocalPlaylist(list.id, track)
        notify(
            if (added) {
                musicLabel("Added ${track.title} to ${list.name}", "已加入 ${list.name}：${track.title}")
            } else {
                musicLabel("${track.title} is already in ${list.name}", "${list.name} 中已有 ${track.title}")
            },
        )
        addTrack = null
    }

    private fun createLocalPlaylist() {
        val fallbackNumber = MusicController.snapshot.localPlaylists.size + 1
        val requested = listName.text.trim().ifEmpty {
            musicLabel("Playlist $fallbackNumber", "歌曲列表 $fallbackNumber")
        }
        val created = MusicController.createLocalPlaylist(requested)
        listName.replace("")
        setFocus(null)
        val pending = pendingPlaylistTrack
        pendingPlaylistTrack = null
        if (pending != null) {
            MusicController.addToLocalPlaylist(created.id, pending)
            notify(musicLabel("Created ${created.name} and added ${pending.title}",
                "已新建 ${created.name} 并加入 ${pending.title}"))
        } else {
            notify(musicLabel("Created ${created.name}", "已新建 ${created.name}"))
        }
        val listCount = MusicController.snapshot.localPlaylists.size
        scroll[MusicTab.LISTS.ordinal] = MusicPage(listCount, listCount).first
    }

    private fun toggleLocalPlaylistMode(list: LocalPlaylist, snapshot: MusicSnapshot) {
        val next = if (list.mode == PlaybackMode.REPEAT_ONE) {
            PlaybackMode.SEQUENTIAL
        } else {
            PlaybackMode.REPEAT_ONE
        }
        val updated = MusicController.setLocalPlaylistMode(list.id, next) ?: return
        if (snapshot.activePlaylistId == list.id) ModuleMusic.playbackMode.set(updated.mode)
        notify("${list.name}: ${updated.mode.listModeLabel()}")
    }

    private fun playLocalPlaylist(list: LocalPlaylist, startAt: Int = 0) {
        if (list.tracks.isEmpty()) {
            notify(musicLabel("${list.name} is empty", "${list.name} 是空列表"))
            return
        }
        val played = MusicController.playLocalPlaylist(list.id, startAt) ?: return
        ModuleMusic.playbackMode.set(played.mode)
        if (openedListId == null) selectTab(MusicTab.QUEUE)
        notify(musicLabel("Playing ${played.name}", "正在播放 ${played.name}"))
    }

    private fun toggle(snapshot: MusicSnapshot) {
        when (snapshot.playback.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.PAUSED -> MusicController.togglePause()
            PlaybackStatus.LOADING -> Unit
            else -> when {
                snapshot.track != null -> MusicController.play(snapshot.track)
                snapshot.queue.isNotEmpty() -> MusicController.playQueueAt(snapshot.queueIndex.coerceAtLeast(0))
            }
        }
    }

    override fun mouseScrolled(
        mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double,
    ): Boolean {
        val point = viewport.point(mouseX.toFloat(), mouseY.toFloat())
        if (addTrack != null) {
            if (point !in Layout.picker) return false
            val snapshot = MusicController.snapshot
            pickerWheel += verticalAmount
            val step = pickerWheel.toInt()
            pickerWheel -= step
            pickerScroll = MusicPage(snapshot.localPlaylists.size + 1, pickerScroll - step, Layout.pickerRows).first
            return true
        }
        if (panel == Panel.ACCOUNT && point in Layout.accountList) {
            val accounts = MusicController.accounts
            if (showAccounts(accounts)) {
                if (accountToRemove == null) {
                    val step = sign(verticalAmount).toInt()
                    accountsScroll = MusicPage(accounts.accounts.size, accountPage(accounts).first - step,
                        Layout.accountRows).first
                }
                return true
            }
        }
        if (point !in Layout.list) return false
        val snapshot = MusicController.snapshot
        wheel += verticalAmount
        val step = wheel.toInt()
        wheel -= step
        scroll[tab.ordinal] = MusicPage(size(snapshot), page(snapshot).first - step).first
        return true
    }

    private fun startDrag(type: Drag, x: Float) {
        drag = type
        dragTo(x)
    }

    private fun dragTo(x: Float) {
        when (drag) {
            Drag.VOLUME -> ModuleMusic.volume.set(Layout.volume.fraction(x))
            Drag.HUD_SCALE -> ModuleMusic.hudScale.set(0.4f + Layout.hudScale.fraction(x) * 1.1f)
            Drag.HUD_OPACITY -> ModuleMusic.hudOpacity.set(Layout.hudOpacity.fraction(x))
            Drag.HUD_X -> ModuleMusic.hudX.set(Layout.hudX.fraction(x) * 2f - 1f)
            Drag.HUD_Y -> ModuleMusic.hudY.set(Layout.hudY.fraction(x) * 2f - 1f)
            Drag.DISTANCE -> ModuleMusic.distance.set(2f + Layout.distance.fraction(x) * 14f)
            Drag.OFFSET -> ModuleMusic.lyricsOffset.set((Layout.offset.fraction(x) * 60).roundToInt() * 100 - 3000)
            null -> seeking?.dragTo(x)
        }
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT || (drag == null && seeking == null)) return false
        dragTo(viewport.point(click.x.toFloat(), click.y.toFloat()).first)
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return false
        if (drag == null && seeking == null) return false
        seeking?.let {
            it.dragTo(viewport.point(click.x.toFloat(), click.y.toFloat()).first)
            it.targetFor(MusicController.snapshot)?.let(MusicController::seekTo)
        }
        drag = null
        seeking = null
        return true
    }

    private fun setFocus(field: Field?) {
        if (focus == field) return
        if (focus != null) mc.textInputManager().stopTextInput(this)
        focus = field
        preedit = ""
        if (field == null) return
        val view = viewport
        val rect = field.rect
        val manager = mc.textInputManager()
        manager.startTextInput(this)
        manager.setTextInputArea(
            (view.left + rect.left * view.scale).roundToInt(), (view.top + rect.top * view.scale).roundToInt(),
            (view.left + rect.right * view.scale).roundToInt(), (view.top + rect.bottom * view.scale).roundToInt(),
        )
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        val field = focus
        if (input.key == InputConstants.KEY_ESCAPE) {
            when {
                addTrack != null -> addTrack = null
                openedListId != null && field == null -> selectTab(MusicTab.LISTS)
                field != null -> {
                    if (field == Field.LIST_NAME) pendingPlaylistTrack = null
                    setFocus(null)
                }
                accountToRemove != null -> accountToRemove = null
                panel == Panel.ACCOUNT && addingAccount -> {
                    cancelAccountDraft()
                    addingAccount = false
                    accountStatus = currentAccountStatus()
                }
                else -> onClose()
            }
            return true
        }
        if (field == null) {
            when (input.key) {
                InputConstants.KEY_SPACE -> toggle(MusicController.snapshot)
                InputConstants.KEY_F -> if (input.hasControlDown()) {
                    selectTab(MusicTab.SEARCH)
                    setFocus(Field.SEARCH)
                } else return super.keyPressed(input)
                else -> return super.keyPressed(input)
            }
            return true
        }
        val editor = editors.getValue(field)
        when (input.key) {
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> when (field) {
                Field.SEARCH -> runSearch()
                Field.LIST_NAME -> createLocalPlaylist()
                Field.COOKIE -> verify()
                else -> login()
            }
            else -> return editor.keyPressed(input) || super.keyPressed(input)
        }
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val field = focus ?: return false
        if (!event.isAllowedChatCharacter) return false
        preedit = ""
        editors.getValue(field).insert(event.codepointAsString())
        return true
    }

    override fun preeditUpdated(event: PreeditEvent?): Boolean {
        if (focus == null) return false
        preedit = event?.fullText.orEmpty()
        return true
    }

    // Only the IO call leaves the client thread. A cancelled request cannot publish stale rows or start a song.
    private suspend fun <T> request(action: suspend () -> T): Result<T> = try {
        Result.success(withContext(Dispatchers.IO) { action() })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    private fun notify(message: String) {
        notice = message
        noticeUntil = System.currentTimeMillis() + 2800
    }

    private fun runSearch() {
        val query = search.text.trim()
        results = emptyList()
        scroll[MusicTab.SEARCH.ordinal] = 0
        if (query.isEmpty()) {
            searchRequests.cancel()
            searchStatus = ""
            setFocus(Field.SEARCH)
            return
        }
        searchStatus = ui(Strings.SEARCHING)
        searchRequests.submit({ request { MusicController.search(query) } }) { result ->
            result.onSuccess {
                results = it
                searchStatus = if (it.isEmpty()) ui(Strings.NO_RESULTS, query) else ""
            }.onFailure { searchStatus = ui(Strings.SEARCH_FAILED) }
        }
    }

    private fun resetPlaylists() {
        playlistRequests.cancel()
        playlists = emptyList()
        playlistStatus = ""
        scroll[MusicTab.PLAYLISTS.ordinal] = 0
    }

    private fun loadPlaylists(refresh: Boolean = false) {
        if (!MusicController.isSignedIn || (!refresh && playlistRequests.isActive)) return
        playlistStatus = ui(Strings.PLAYLISTS_LOADING)
        playlistRequests.submit({ request { MusicController.playlists() } }) { result ->
            result.onSuccess {
                playlists = it
                scroll[MusicTab.PLAYLISTS.ordinal] = 0
                playlistStatus = ""
            }.onFailure { playlistStatus = ui(Strings.PLAYLISTS_FAILED) }
        }
    }

    private fun openPlaylist(playlist: MusicPlaylist) {
        playlistStatus = ui(Strings.LOADING_PLAYLIST, playlist.name)
        playlistRequests.submit({ request { MusicController.playlistTracks(playlist.id) } }) { result ->
            result.onSuccess {
                if (it.isEmpty()) {
                    playlistStatus = ui(Strings.PLAYLIST_EMPTY, playlist.name)
                } else {
                    playlistStatus = ""
                    MusicController.replaceQueue(it)
                    selectTab(MusicTab.QUEUE)
                    notify(ui(Strings.PLAYING_PLAYLIST, playlist.name))
                }
            }.onFailure { playlistStatus = ui(Strings.PLAYLIST_FAILED, playlist.name) }
        }
    }

    private fun cancelAccountDraft() {
        accountJob?.cancel()
        qrJob?.cancel()
        MusicController.cancelQrLogin()
        qrCode = null
        cookie.replace("")
        phone.replace("")
        password.replace("")
        code.replace("")
    }

    private fun currentAccountStatus(): String {
        val state = MusicController.accounts
        val selected = state.accounts.firstOrNull { it.userId == state.activeId }
        return selected?.let { ui(Strings.SIGNED_IN_AS, it.nickname) } ?: ui(Strings.ANONYMOUS)
    }

    private fun accountChanged() {
        resetPlaylists()
        addingAccount = false
        accountToRemove = null
        accountStatus = currentAccountStatus()
        cookie.replace("")
        phone.replace("")
        password.replace("")
        code.replace("")
        setFocus(null)
        val state = MusicController.accounts
        val selected = state.accounts.indexOfFirst { it.userId == state.activeId }
        accountsScroll = MusicPage(state.accounts.size, if (selected >= 0) selected else accountsScroll,
            Layout.accountRows).first
        if (tab == MusicTab.PLAYLISTS) loadPlaylists()
    }

    private fun changeAccount(clearLegacy: Boolean = false, action: () -> Boolean) {
        if (accountJob?.isActive == true) return
        cancelAccountDraft()
        resetPlaylists()
        accountStatus = ui(Strings.WORKING)
        accountJob = scope.launch {
            if (request { action() }.getOrDefault(false)) {
                if (clearLegacy) ModuleMusic.clearLegacyCookie()
                accountChanged()
            } else {
                accountStatus = musicLabel("Could not update saved accounts", "无法更新本地账户")
                if (tab == MusicTab.PLAYLISTS) loadPlaylists()
            }
        }
    }

    private fun authenticate(failure: Strings, action: suspend () -> Boolean, clearLegacy: Boolean = false) {
        if (accountJob?.isActive == true) return
        accountStatus = ui(Strings.WORKING)
        accountJob = scope.launch {
            when (request { action() }.getOrNull()) {
                true -> {
                    if (clearLegacy) ModuleMusic.clearLegacyCookie()
                    accountChanged()
                }
                false -> accountStatus = ui(failure)
                null -> accountStatus = ui(Strings.VERIFICATION_FAILED)
            }
        }
    }

    private fun verify() {
        if (accountJob?.isActive == true) return
        val value = cookie.text.trim()
        if (value.isEmpty()) {
            accountStatus = ui(Strings.COOKIE_REQUIRED)
            return
        }
        authenticate(Strings.COOKIE_REJECTED, { MusicController.verifyCookie(value) })
    }

    private fun login() {
        if (accountJob?.isActive == true) return
        val number = phone.text.trim()
        val sms = code.text.trim()
        val secret = password.text
        if (number.isBlank() || (secret.isEmpty() && sms.isEmpty())) {
            accountStatus = ui(if (number.isBlank()) Strings.PHONE_REQUIRED else Strings.PASSWORD_CAPTCHA_HINT)
            return
        }
        authenticate(Strings.PHONE_REJECTED, {
            if (sms.isNotEmpty()) MusicController.loginWithPhoneCode(number, sms)
            else MusicController.loginWithPhone(number, secret)
        })
    }

    private fun sendCode() {
        if (accountJob?.isActive == true) return
        val number = phone.text.trim()
        if (number.isEmpty()) {
            accountStatus = ui(Strings.PHONE_REQUIRED)
            return
        }
        accountStatus = ui(Strings.WORKING)
        accountJob = scope.launch {
            val sent = request { MusicController.sendPhoneCode(number) }.getOrDefault(false)
            accountStatus = ui(if (sent) Strings.CODE_SENT else Strings.CODE_SEND_FAILED)
        }
    }

    private fun showQr(refresh: Boolean = false) {
        qrJob?.cancel()
        qrCode = null
        accountStatus = ui(Strings.QR_WAITING)
        qrJob = scope.launch {
            val pending = MusicController.pendingQr.takeUnless { refresh }
            qrCode = pending ?: request { MusicController.startQrLogin() }.getOrNull()
            if (qrCode == null) {
                accountStatus = ui(Strings.NO_CODE)
                return@launch
            }
            while (true) {
                when (request { MusicController.pollQrLogin() }.getOrNull()) {
                    MusicLogin.QrState.AUTHORIZED -> {
                        qrCode = null
                        accountChanged()
                        break
                    }
                    MusicLogin.QrState.EXPIRED -> {
                        accountStatus = ui(Strings.QR_EXPIRED)
                        break
                    }
                    MusicLogin.QrState.SCANNED -> accountStatus = ui(Strings.QR_SCANNED)
                    MusicLogin.QrState.WAITING -> accountStatus = ui(Strings.SCAN_WITH_APP)
                    null -> {
                        accountStatus = ui(Strings.VERIFICATION_FAILED)
                        break
                    }
                }
                delay(1500L)
            }
        }
    }

    private fun chooseFont() {
        val value = ModuleMusic.lyricsFont
        val picker = value as? FileValue ?: return
        picker.dialogMode.selectFiles(picker.supportedExtensions).thenAccept { paths: List<String> ->
            paths.firstOrNull()?.let { path -> mc.execute { value.set(File(path)) } }
        }
    }

    private fun coverFor(id: Long?): AbstractTexture? {
        if (coverTrack == id) return coverTexture
        coverTrack = id
        coverRequests.cancel()
        releaseCover()
        if (id == null) return null
        coverRequests.submit({
            request {
                val url = MusicController.coverUrl(id) ?: return@request null
                val call = HttpClient.defaultClient.newCall(Request.Builder().url(url).build())
                call.executeAsync().use { response ->
                    if (!response.isSuccessful) return@request null
                    val source = response.body.source()
                    if (source.request(2_097_153L)) return@request null
                    source.ensurePngOrConvertJpeg().readByteArray()
                }
            }.getOrNull()
        }) { bytes ->
            if (bytes != null && coverTrack == id) {
                coverTexture = runCatching { bytes.inputStream().readNativeImage().registerTexture(coverId) }.getOrNull()
            }
        }
        return null
    }

    private fun releaseCover() {
        if (coverTexture != null) mc.textureManager.release(coverId)
        coverTexture = null
    }

    override fun removed() {
        releaseCover()
        cancelAccountDraft()
        scope.cancel()
        setFocus(null)
        super.removed()
    }
}
