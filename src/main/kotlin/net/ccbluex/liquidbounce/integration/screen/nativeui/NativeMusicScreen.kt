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
import net.ccbluex.liquidbounce.config.types.FileValue
import net.ccbluex.liquidbounce.features.module.modules.render.LyricsSide
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicPlaylist
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.lyrics.LyricsEngine
import net.ccbluex.liquidbounce.features.music.MusicAccount
import net.ccbluex.liquidbounce.features.music.MusicLogin
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.gui.screens.Screen
import kotlinx.coroutines.CoroutineScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * The music player: one 4:3 window, in the same material as the rest of the interface.
 *
 * Four regions, and nothing else:
 * - **account**: a session cookie and the state it resolves to. There is no embedded browser and therefore no login
 *   page; a NetEase session lives in the player's own browser, and the only thing the API needs from it is the
 *   `MUSIC_U` cookie. The field is masked, the value is never logged, and clearing it signs out.
 * - **search**: a query, a list of results, and a click to play.
 * - **lyrics**: word-by-word reveal, the distance at which the hologram hangs, which side of the view it takes, and the
 *   font file it draws with.
 * - **now playing**: what is playing, with a rail for position and a pause control.
 *
 * All network work runs on [scope]; the screen only ever reads [MusicController.snapshot] and local state it was
 * handed, so a slow request cannot stall a frame.
 */
@Suppress("LargeClass", "TooManyFunctions")
class NativeMusicScreen : Screen(ui(Strings.MUSIC).asPlainText()) {

    private val renderer = NativeGuiRenderer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cookieField = TextEditorState(if (MusicController.isSignedIn) "********" else "")
    private val phoneField = TextEditorState()
    private val passwordField = TextEditorState()
    private val captchaField = TextEditorState()
    private val searchField = TextEditorState()
    private var focusedField: Field? = null

    private var status: String = if (MusicController.isSignedIn) ui(Strings.SIGNED_IN) else ui(Strings.ANONYMOUS)
    private var account: MusicAccount? = null
    private var results: List<MusicTrack> = emptyList()
    private var resultScroll = 0
    private var queueScroll = 0
    private var playlists: List<MusicPlaylist> = emptyList()
    private var playlistScroll = 0
    private var busy = false
    private var tab = MusicTab.SEARCH
    private var seeking = false

    /** Which sign-in the account column is showing. */
    private var loginMode = LoginMode.COOKIE

    /** The code the window is showing, and what polling it last reported. */
    private var qrCode: MusicLogin.QrCode? = null
    private var qrState: MusicLogin.QrState? = null
    @Volatile
    private var qrPolling = false

    private enum class Field { COOKIE, PHONE, PASSWORD, CAPTCHA, SEARCH }

    /** The three ways in: the session cookie, a phone number, or a scan. */
    internal enum class LoginMode(private val caption: Strings) {
        COOKIE(Strings.SESSION_COOKIE),
        PHONE(Strings.PHONE_LOGIN),
        QR(Strings.QR_LOGIN),
        ;

        val label: String get() = ui(caption)
    }

    /** What the right column is showing; one list at a time, in the same rows. */
    internal enum class MusicTab(private val caption: Strings) {
        SEARCH(Strings.SEARCH_TAB),
        QUEUE(Strings.QUEUE_TAB),
        PLAYLISTS(Strings.PLAYLISTS_TAB),
        ;

        val label: String get() = ui(caption)
    }

    /** Test hook: switches the right column without a mouse, so a gametest can screenshot every tab. */
    internal fun selectTab(tab: MusicTab) {
        this.tab = tab
    }

    override fun isPauseScreen() = false

    override fun isInGameUi() = true

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    // ---- layout ----

    /** Design size of the window: 4:3, as asked, so every measurement below is in this space. */
    private companion object {
        const val WIDTH = 640f
        const val HEIGHT = 480f
        const val PADDING = 14f
        const val LEFT_WIDTH = 240f
        const val ROW = 20f
        const val HEADER = 26f
        const val RESULT_ROWS = 10

        /** Design-space top of the account block's content, under its title and mode tabs. */
        const val ACCOUNT_CONTENT_TOP = PADDING + 8f + HEADER + 26f

        /** Design-space top of the lyrics block. It clears the tallest account form, which is the QR code. */
        const val LYRICS_TOP = 296f

        // The lyric rows, derived once so painting and hit testing cannot drift apart.
        const val LYRICS_TOGGLE_Y = LYRICS_TOP + HEADER
        const val LYRICS_DISTANCE_Y = LYRICS_TOGGLE_Y + 24f
        const val LYRICS_RAIL_Y = LYRICS_DISTANCE_Y + 18f
        const val LYRICS_SIDE_LABEL_Y = LYRICS_RAIL_Y + 22f
        const val LYRICS_SIDE_Y = LYRICS_SIDE_LABEL_Y + 16f
        const val LYRICS_FONT_Y = LYRICS_SIDE_Y + 26f

        /** Right column, where the lists and the transport live. */
        const val TAB_Y = 22f
        const val TAB_HEIGHT = 24f
        const val SEARCH_FIELD_Y = 52f
        const val LIST_TOP = 84f
        const val SEPARATOR_Y = 352f
        const val TITLE_Y = 358f
        const val ARTIST_Y = 375f
        const val LYRIC_Y = 391f
        const val RAIL_Y = 409f
        const val TIMES_Y = 416f
        const val BUTTONS_Y = 430f
        const val BUTTON_HEIGHT = 18f

        /** Distance of each transport control's left edge from the column's right edge. */
        const val PREV_OFFSET = 178f
        const val PLAY_OFFSET = 146f
        const val NEXT_OFFSET = 100f
        const val MODE_OFFSET = 68f
        const val PREV_WIDTH = 26f
        const val PLAY_WIDTH = 40f
        const val NEXT_WIDTH = 26f
        const val MODE_WIDTH = 68f
    }

    private var scale = 1f
    private var originX = 0f
    private var originY = 0f

    private fun updateLayout() {
        val fit = min(width / WIDTH, height / HEIGHT) * 0.92f
        scale = fit.coerceAtLeast(0.2f)
        originX = (width - WIDTH * scale) / 2f
        originY = (height - HEIGHT * scale) / 2f
    }

    // ---- painting ----

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        updateLayout()
        val canvas = GuiCardCanvas(graphics, renderer)
        val tokens = LiquidGlass.Window
        val pointer = ((mouseX.toFloat() - originX) / scale) to ((mouseY.toFloat() - originY) / scale)
        val snapshot = MusicController.snapshot

        graphics.pose().withPush {
            translate(originX, originY)
            scale(scale)

            // The window itself, then the two columns. One material, one radius, one border: the same pane the
            // interface uses everywhere else.
            canvas.glass(0f, 0f, WIDTH, HEIGHT, 16f, tokens.glassTint, density = 0.8f, body = 0.82f)

            drawAccount(canvas, tokens, pointer)
            drawLyricsSettings(canvas, tokens, pointer)
            drawTabs(canvas, tokens, pointer)
            drawTabContent(canvas, tokens, pointer, snapshot)
            drawNowPlaying(canvas, tokens, snapshot, pointer)
        }
    }

    private fun drawAccount(canvas: CardCanvas, tokens: LiquidGlassTokens, pointer: Pair<Float, Float>) {
        val left = PADDING
        var y = PADDING + 8f
        canvas.text(ui(Strings.ACCOUNT), left, y, tokens.textMuted, 0.72f)
        y += HEADER

        // The three ways in share one row so the column does not grow a second set of tabs: the choice is what the
        // fields below mean, not a mode of the window.
        val segmentWidth = (LEFT_WIDTH - PADDING * 2f) / LoginMode.entries.size
        LoginMode.entries.forEachIndexed { index, mode ->
            val x = left + index * segmentWidth
            val selected = loginMode == mode
            val hovered = inside(pointer, x, y, x + segmentWidth - 2f, y + 18f)
            if (selected) {
                LiquidGlass.selection(canvas, x, y, x + segmentWidth - 2f, y + 18f, tokens, 1f,
                    ClickGuiPalette.blue)
            } else if (hovered) {
                canvas.roundedRect(x, y, x + segmentWidth - 2f, y + 18f, 9f, tokens.refract.fade(0.12f))
            }
            canvas.text(mode.label, x + 8f, y + 3f, if (selected) tokens.text else tokens.textSecondary, 0.6f,
                segmentWidth - 14f)
        }
        y += 26f

        when (loginMode) {
            LoginMode.COOKIE -> drawCookieLogin(canvas, tokens, pointer, left, y)
            LoginMode.PHONE -> drawPhoneLogin(canvas, tokens, pointer, left, y)
            LoginMode.QR -> drawQrLogin(canvas, tokens, pointer, left, y)
        }
    }

    private fun drawCookieLogin(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        left: Float,
        top: Float,
    ) {
        val width = LEFT_WIDTH - PADDING * 2f
        var y = top
        canvas.text(ui(Strings.SESSION_COOKIE), left, y + 2f, tokens.textSecondary, 0.66f)
        y = ACCOUNT_CONTENT_TOP + 16f
        field(canvas, tokens, left, y, width, 24f,
            if (focusedField == Field.COOKIE) cookieField.text else mask(cookieField.text),
            focusedField == Field.COOKIE, ui(Strings.PASTE_COOKIE))
        y = ACCOUNT_CONTENT_TOP + 46f

        val verifyHovered = inside(pointer, left, y, left + 96f, y + 18f)
        button(canvas, tokens, left, y, 96f, 18f, ui(Strings.VERIFY), verifyHovered, ClickGuiPalette.blue)
        val signOutHovered = inside(pointer, left + 102f, y, left + 190f, y + 18f)
        button(canvas, tokens, left + 102f, y, 88f, 18f, ui(Strings.SIGN_OUT), signOutHovered)
        y += 26f
        drawAccountStatus(canvas, tokens, left, y)
    }

    /** The phone form: number, optional password, SMS code, and the two actions that use them. */
    private fun drawPhoneLogin(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        left: Float,
        top: Float,
    ) {
        val width = LEFT_WIDTH - PADDING * 2f
        var y = top + 2f
        canvas.text(ui(Strings.PHONE_NUMBER), left, y, tokens.textSecondary, 0.66f)
        y = ACCOUNT_CONTENT_TOP + 16f
        field(canvas, tokens, left, y, width, 24f, phoneField.text, focusedField == Field.PHONE,
            ui(Strings.PHONE_PLACEHOLDER))
        y = ACCOUNT_CONTENT_TOP + 46f
        canvas.text(ui(Strings.PASSWORD), left, y, tokens.textSecondary, 0.66f)
        y = ACCOUNT_CONTENT_TOP + 62f
        field(canvas, tokens, left, y, width, 24f,
            if (focusedField == Field.PASSWORD) passwordField.text else mask(passwordField.text),
            focusedField == Field.PASSWORD, ui(Strings.PASSWORD_OPTIONAL))
        y = ACCOUNT_CONTENT_TOP + 92f
        canvas.text(ui(Strings.CAPTCHA), left, y, tokens.textSecondary, 0.66f)
        y = ACCOUNT_CONTENT_TOP + 108f
        val sendWidth = 76f
        field(canvas, tokens, left, y, width - sendWidth - 6f, 24f, captchaField.text,
            focusedField == Field.CAPTCHA, ui(Strings.CAPTCHA_PLACEHOLDER))
        val sendHovered = inside(pointer, left + width - sendWidth, y, left + width, y + 24f)
        button(canvas, tokens, left + width - sendWidth, y, sendWidth, 24f, ui(Strings.SEND_CODE), sendHovered)
        y = ACCOUNT_CONTENT_TOP + 138f
        val logInHovered = inside(pointer, left, y, left + 96f, y + 18f)
        button(canvas, tokens, left, y, 96f, 18f, ui(Strings.LOG_IN), logInHovered, ClickGuiPalette.blue)
        y += 26f
        drawAccountStatus(canvas, tokens, left, y)
    }

    /** The QR code, the sentence under it, and a refresh button. */
    private fun drawQrLogin(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        left: Float,
        top: Float,
    ) {
        val width = LEFT_WIDTH - PADDING * 2f
        val code = qrCode
        if (code == null) {
            canvas.text(ui(Strings.QR_WAITING), left, top + 6f, tokens.textMuted, 0.62f, width)
            val refreshHovered = inside(pointer, left, top + 24f, left + 96f, top + 42f)
            button(canvas, tokens, left, top + 24f, 96f, 18f, ui(Strings.RELOAD), refreshHovered)
            return
        }
        // The code is drawn on a pale plate: a QR on glass over a bright scene cannot be scanned, and a plate the size
        // of the symbol is the smallest surface that makes it readable without hiding the window's material.
        val size = min(width, 116f)
        canvas.roundedRect(left, top, left + size + 12f, top + size + 12f, 8f,
            Color4b(0xF2FFFFFF.toInt()))
        QrCodePainter.draw(canvas, code.content, left + 6f, top + 6f, size, Color4b(0xFF10141C.toInt()))
        var y = top + size + 18f
        canvas.text(qrHint(), left, y, tokens.textSecondary, 0.62f, width)
        y += 16f
        val refreshHovered = inside(pointer, left, y, left + 72f, y + 16f)
        button(canvas, tokens, left, y, 72f, 16f, ui(Strings.RELOAD), refreshHovered)
    }

    private fun sideLabel(side: LyricsSide): String = when (side) {
        LyricsSide.LEFT -> ui(Strings.SIDE_LEFT)
        LyricsSide.RIGHT -> ui(Strings.SIDE_RIGHT)
        LyricsSide.RANDOM -> ui(Strings.SIDE_RANDOM)
    }

    private fun qrHint(): String = when (qrState) {
        MusicLogin.QrState.SCANNED -> ui(Strings.QR_SCANNED)
        MusicLogin.QrState.EXPIRED -> ui(Strings.QR_EXPIRED)
        MusicLogin.QrState.AUTHORIZED -> ui(Strings.SIGNED_IN)
        else -> ui(Strings.SCAN_WITH_APP)
    }

    private fun drawAccountStatus(canvas: CardCanvas, tokens: LiquidGlassTokens, left: Float, top: Float) {
        val name = account?.nickname ?: status
        canvas.text(name, left, top, if (account != null) tokens.text else tokens.textMuted, 0.66f,
            LEFT_WIDTH - PADDING * 2f)
        canvas.text(if (busy) ui(Strings.WORKING) else "", left, top + 14f, tokens.textMuted, 0.62f)
    }

    private fun drawLyricsSettings(canvas: CardCanvas, tokens: LiquidGlassTokens, pointer: Pair<Float, Float>) {
        val left = PADDING
        val railRight = left + LEFT_WIDTH - PADDING * 2f
        canvas.text(ui(Strings.LYRICS), left, LYRICS_TOP, tokens.textMuted, 0.72f)

        // Word-by-word reveal.
        val y = LYRICS_TOGGLE_Y
        val karaokeHovered = inside(pointer, left, y, railRight, y + 16f)
        canvas.text(ui(Strings.WORD_BY_WORD), left, y + 2f, tokens.textSecondary, 0.66f)
        LiquidGlass.toggle(canvas, left + LEFT_WIDTH - PADDING * 2f - 24f, y, left + LEFT_WIDTH - PADDING * 2f,
            y + 14f, ModuleMusic.karaoke.get(), tokens, 1f, ClickGuiPalette.blue,
            travel = if (ModuleMusic.karaoke.get()) 1f else 0f)
        if (karaokeHovered) {
            canvas.quad(left - 4f, y - 1f, left + LEFT_WIDTH - PADDING * 2f + 4f, y + 15f,
                tokens.refract.fade(0.08f))
        }

        // Distance.
        val distanceY = LYRICS_DISTANCE_Y
        canvas.text(ui(Strings.DISTANCE_LABEL, "%.0f".format(ModuleMusic.distance.get())), left, distanceY,
            tokens.textSecondary, 0.66f)
        LiquidGlass.rail(canvas, left, railRight, LYRICS_RAIL_Y, 4f, 0f,
            ((ModuleMusic.distance.get() - 2f) / 14f).coerceIn(0f, 1f), tokens, 1f, ClickGuiPalette.blue)

        // Side.
        canvas.text(ui(Strings.SIDE), left, LYRICS_SIDE_LABEL_Y, tokens.textSecondary, 0.66f)
        val sideY = LYRICS_SIDE_Y
        val segmentWidth = (LEFT_WIDTH - PADDING * 2f) / 3f
        LyricsSide.entries.forEachIndexed { index, side ->
            val x = left + index * segmentWidth
            val selected = ModuleMusic.lyricsSide.get() == side
            val hovered = inside(pointer, x, sideY, x + segmentWidth - 2f, sideY + 18f)
            if (selected) {
                LiquidGlass.selection(canvas, x, sideY, x + segmentWidth - 2f, sideY + 18f, tokens, 1f,
                    ClickGuiPalette.blue)
            } else if (hovered) {
                canvas.roundedRect(x, sideY, x + segmentWidth - 2f, sideY + 18f, 9f, tokens.refract.fade(0.12f))
            }
            canvas.text(sideLabel(side), x + 8f, sideY + 3f,
                if (selected) tokens.text else tokens.textSecondary, 0.64f, segmentWidth - 14f)
        }

        // Font file.
        val fontY = LYRICS_FONT_Y
        val fontName = ModuleMusic.lyricsFont.get()?.name ?: ui(Strings.BUNDLED)
        canvas.text(ui(Strings.FONT), left, fontY, tokens.textSecondary, 0.66f)
        canvas.text(fontName, left + 40f, fontY, tokens.textMuted, 0.62f, railRight - left - 100f)
        val uploadHovered = inside(pointer, railRight - 74f, fontY - 2f, railRight, fontY + 14f)
        button(canvas, tokens, railRight - 74f, fontY - 2f, 74f, 16f, ui(Strings.UPLOAD_TTF), uploadHovered)
    }

    private fun drawTabs(canvas: CardCanvas, tokens: LiquidGlassTokens, pointer: Pair<Float, Float>) {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        val width = (right - left) / MusicTab.entries.size
        MusicTab.entries.forEachIndexed { index, entry ->
            val x = left + index * width
            val selected = tab == entry
            val hovered = inside(pointer, x, TAB_Y, x + width - 2f, TAB_Y + TAB_HEIGHT)
            if (selected) {
                LiquidGlass.selection(canvas, x, TAB_Y, x + width - 2f, TAB_Y + TAB_HEIGHT, tokens, 1f,
                    ClickGuiPalette.blue)
            } else if (hovered) {
                canvas.roundedRect(x, TAB_Y, x + width - 2f, TAB_Y + TAB_HEIGHT, 8f, tokens.refract.fade(0.12f))
            }
            val label = when (entry) {
                MusicTab.QUEUE -> "${entry.label} ${MusicController.queueTracks.size}"
                MusicTab.PLAYLISTS -> entry.label
                MusicTab.SEARCH -> entry.label
            }
            canvas.text(label, x + 10f, TAB_Y + 6f, if (selected) tokens.text else tokens.textSecondary, 0.64f,
                width - 16f)
        }
    }

    private fun drawTabContent(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        snapshot: MusicSnapshot,
    ) {
        when (tab) {
            MusicTab.SEARCH -> drawSearchContent(canvas, tokens, pointer)
            MusicTab.QUEUE -> drawQueueContent(canvas, tokens, pointer, snapshot)
            MusicTab.PLAYLISTS -> drawPlaylistsContent(canvas, tokens, pointer)
        }
    }

    private fun drawSearchContent(canvas: CardCanvas, tokens: LiquidGlassTokens, pointer: Pair<Float, Float>) {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        field(canvas, tokens, left, SEARCH_FIELD_Y, right - left - 62f, 24f, searchField.text,
            focusedField == Field.SEARCH, ui(Strings.TRACK_PLACEHOLDER))
        val goHovered = inside(pointer, right - 56f, SEARCH_FIELD_Y, right, SEARCH_FIELD_Y + 24f)
        button(canvas, tokens, right - 56f, SEARCH_FIELD_Y, 56f, 24f, ui(Strings.SEARCH_TAB), goHovered,
            ClickGuiPalette.blue)

        if (results.isEmpty()) {
            canvas.text(if (busy) ui(Strings.SEARCHING) else ui(Strings.NO_RESULTS_YET), left, LIST_TOP,
                tokens.textMuted, 0.66f)
        }
        listRows(canvas, tokens, pointer, results.size, resultScroll) { index, top ->
            val track = results[index]
            row(canvas, tokens, left, right, top, track.title, track.artist, highlighted = false)
            addBadge(canvas, tokens, pointer, right, top)
        }
    }

    private fun drawQueueContent(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        snapshot: MusicSnapshot,
    ) {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        val queue = snapshot.queue
        val queueLine = if (queue.isEmpty()) {
            ui(Strings.QUEUE_EMPTY)
        } else {
            "${queue.size} ${ui(Strings.TRACKS)} · ${optionDisplayName(snapshot.mode.tag)}"
        }
        canvas.text(
            queueLine,
            left,
            SEARCH_FIELD_Y + 6f,
            tokens.textMuted,
            0.64f,
            right - left,
        )
        if (queue.isEmpty()) return
        listRows(canvas, tokens, pointer, queue.size, queueScroll) { index, top ->
            val track = queue[index]
            val current = index == snapshot.queueIndex
            row(canvas, tokens, left, right - 16f, top, "${index + 1}  ${track.title}", track.artist, current)
            val removeHovered = inside(pointer, right - 14f, top, right, top + ROW - 3f)
            canvas.text("×", right - 12f, top + 3f,
                if (removeHovered) tokens.text else tokens.textMuted, 0.7f)
        }
    }

    private fun drawPlaylistsContent(canvas: CardCanvas, tokens: LiquidGlassTokens, pointer: Pair<Float, Float>) {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        val hint = when {
            busy -> ui(Strings.PLAYLISTS_LOADING)
            !MusicController.isSignedIn -> ui(Strings.SIGN_IN_FOR_PLAYLISTS)
            playlists.isEmpty() -> ui(Strings.NO_PLAYLISTS)
            else -> "${playlists.size} playlists"
        }
        canvas.text(hint, left, SEARCH_FIELD_Y + 6f, tokens.textMuted, 0.64f, right - left - 70f)
        val reloadHovered = inside(pointer, right - 62f, SEARCH_FIELD_Y, right, SEARCH_FIELD_Y + 20f)
        button(canvas, tokens, right - 62f, SEARCH_FIELD_Y, 62f, 20f, ui(Strings.RELOAD), reloadHovered)
        if (playlists.isEmpty()) return
        listRows(canvas, tokens, pointer, playlists.size, playlistScroll) { index, top ->
            val list = playlists[index]
            row(canvas, tokens, left, right, top, list.name, "${list.trackCount} tracks", false)
        }
    }

    /**
     * Draws the visible slice of a list and reports each row's index and top, so painting and hit testing work from the
     * same arithmetic. [content] only draws; the caller decides what a row means.
     */
    private fun listRows(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        total: Int,
        scroll: Int,
        content: (index: Int, top: Float) -> Unit,
    ) {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        val visible = (total - scroll).coerceAtMost(RESULT_ROWS).coerceAtLeast(0)
        for (row in 0 until visible) {
            val top = LIST_TOP + row * ROW
            val hovered = inside(pointer, left, top, right, top + ROW - 2f)
            if (hovered) {
                canvas.roundedRect(left - 2f, top, right, top + ROW - 3f, 6f, tokens.refract.fade(0.14f))
            }
            content(scroll + row, top)
        }
        if (total > RESULT_ROWS) {
            val first = scroll + 1
            val last = (scroll + RESULT_ROWS).coerceAtMost(total)
            canvas.text(ui(Strings.RANGE_OF, first, last, total), right - 70f, SEPARATOR_Y - 12f,
                tokens.textMuted, 0.56f)
        }
    }

    private fun addBadge(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        right: Float,
        top: Float,
    ) {
        val hovered = inside(pointer, right - 18f, top, right, top + ROW - 3f)
        canvas.text("+", right - 12f, top + 2f, if (hovered) tokens.text else tokens.textSecondary, 0.72f)
    }

    private fun row(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        left: Float,
        right: Float,
        top: Float,
        title: String,
        detail: String,
        highlighted: Boolean,
    ) {
        val titleWidth = (right - left) * 0.58f
        canvas.text(title, left + 4f, top + 3f, if (highlighted) tokens.text else tokens.textSecondary, 0.68f,
            titleWidth)
        canvas.text(detail, left + 4f + titleWidth, top + 4f, tokens.textMuted, 0.62f, (right - left) * 0.42f - 6f)
        if (highlighted) {
            canvas.roundedRect(left - 6f, top + 2f, left - 3f, top + ROW - 6f, 1.5f, ClickGuiPalette.blue)
        }
    }

    private fun drawNowPlaying(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        snapshot: MusicSnapshot,
        pointer: Pair<Float, Float>,
    ) {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        val track = snapshot.track
        canvas.quad(left, SEPARATOR_Y, right, SEPARATOR_Y + 1f, tokens.refract.fade(0.25f))

        drawTransport(canvas, tokens, pointer, snapshot)
        if (track == null) {
            canvas.text(ui(Strings.NOTHING_PLAYING), left, TITLE_Y, tokens.textMuted, 0.68f)
            return
        }
        canvas.text(track.title, left, TITLE_Y, tokens.text, 0.86f, right - left - 150f)
        canvas.text(track.artist, left, ARTIST_Y, tokens.textSecondary, 0.68f, right - left - 150f)

        val lyric = snapshot.lyrics.currentLineAt(lyricPosition(snapshot))?.text?.takeIf { it.isNotBlank() } ?: "—"
        canvas.text(lyric, left, LYRIC_Y, tokens.textMuted, 0.62f, right - left)

        val duration = track.durationMillis
        val progress = if (duration > 0L) {
            (snapshot.playback.positionMillis.toFloat() / duration).coerceIn(0f, 1f)
        } else {
            0f
        }
        LiquidGlass.rail(canvas, left, right, RAIL_Y, 4f, 0f, progress, tokens, 1f, ClickGuiPalette.blue)
        canvas.text(formatTime(snapshot.playback.positionMillis), left, TIMES_Y, tokens.textMuted, 0.6f)
        val total = formatTime(duration)
        canvas.text(total, right - canvas.textWidth(total, 0.6f), TIMES_Y, tokens.textMuted, 0.6f)
    }

    /** Prev, play/pause, next and the mode, in one row over the progress rail. */
    private fun drawTransport(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        snapshot: MusicSnapshot,
    ) {
        val right = WIDTH - PADDING
        val playing = snapshot.playback.status == PlaybackStatus.PLAYING
        transportButton(canvas, tokens, pointer, right - PREV_OFFSET, PREV_WIDTH, "|<", accent = null)
        transportButton(canvas, tokens, pointer, right - PLAY_OFFSET, PLAY_WIDTH, if (playing) "||" else ">")
        transportButton(canvas, tokens, pointer, right - NEXT_OFFSET, NEXT_WIDTH, ">|", accent = null)
        transportButton(canvas, tokens, pointer, right - MODE_OFFSET, MODE_WIDTH, snapshot.mode.tag)
        val position = if (snapshot.queueIndex < 0) "-" else "${snapshot.queueIndex + 1}"
        val counter = if (snapshot.queue.isEmpty()) "" else "$position/${snapshot.queue.size}"
        canvas.text(counter, right - PREV_OFFSET - 8f - canvas.textWidth(counter, 0.6f), BUTTONS_Y + 5f,
            tokens.textMuted, 0.6f)
    }

    private fun transportButton(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        pointer: Pair<Float, Float>,
        left: Float,
        width: Float,
        label: String,
        accent: Color4b? = ClickGuiPalette.blue,
    ) {
        val hovered = inside(pointer, left, BUTTONS_Y, left + width, BUTTONS_Y + BUTTON_HEIGHT)
        canvas.roundedRect(left, BUTTONS_Y, left + width, BUTTONS_Y + BUTTON_HEIGHT, BUTTON_HEIGHT / 2f,
            tokens.refract.fade(if (hovered) 0.24f else 0.14f),
            outline = (accent ?: tokens.refract).fade(if (hovered) 0.6f else 0.3f), outlineWidth = 1f)
        val scale = if (label.length > 4) 0.56f else 0.62f
        canvas.text(label, left + (width - canvas.textWidth(label, scale)) / 2f, BUTTONS_Y + 5f,
            tokens.textSecondary, scale)
    }

    private fun lyricPosition(snapshot: MusicSnapshot): Long =
        LyricsEngine.shiftedPosition(snapshot.playback.positionMillis, ModuleMusic.lyricsOffset.get().toLong())

    // ---- widget primitives ----

    private fun inside(point: Pair<Float, Float>, left: Float, top: Float, right: Float, bottom: Float) =
        point.first in left..right && point.second in top..bottom

    private fun field(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        text: String,
        focused: Boolean,
        placeholder: String,
    ) {
        canvas.roundedRect(left, top, left + width, top + height, 8f, tokens.absorb.fade(0.42f),
            outline = (if (focused) tokens.selectionEdge else tokens.refract).fade(if (focused) 0.8f else 0.3f),
            outlineWidth = 1f)
        val shown = if (text.isEmpty() && !focused) placeholder else text
        val color = if (text.isEmpty() && !focused) tokens.textMuted else tokens.text
        val caret = if (focused) "|" else ""
        canvas.text(shown + caret, left + 8f, top + 6f, color, 0.66f, width - 16f)
    }

    private fun button(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        label: String,
        hovered: Boolean,
        accent: Color4b = tokens.selectionEdge,
    ) {
        canvas.roundedRect(left, top, left + width, top + height, height / 2f,
            tokens.refract.fade(if (hovered) 0.24f else 0.14f),
            outline = accent.fade(if (hovered) 0.6f else 0.3f), outlineWidth = 1f)
        canvas.text(label, left + (width - canvas.textWidth(label, 0.64f)) / 2f,
            top + (height - canvas.lineHeight(0.64f)) / 2f, tokens.textSecondary, 0.64f)
    }

    private fun mask(text: String): String = if (text.isEmpty()) "" else "*".repeat(text.length.coerceAtMost(28))

    private fun formatTime(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    // ---- interaction ----

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        updateLayout()
        val point = ((click.x.toFloat() - originX) / scale) to ((click.y.toFloat() - originY) / scale)
        val handled = clickAccount(point) || clickLyrics(point) || clickTabs(point) ||
            clickTabContent(point) || clickTransport(point) || clickRail(point)
        if (!handled) {
            focusedField = null
            syncTextInput()
        }
        return true
    }

    /** The account column: the mode tabs, then the fields of the mode that is showing. */
    private fun clickAccount(point: Pair<Float, Float>): Boolean {
        val left = PADDING
        if (clickLoginTabs(point)) return true
        return when (loginMode) {
            LoginMode.COOKIE -> clickCookieLogin(point, left)
            LoginMode.PHONE -> clickPhoneLogin(point, left)
            LoginMode.QR -> clickQrLogin(point, left)
        }
    }

    /** The Cookie / Phone / QR tabs. */
    private fun clickLoginTabs(point: Pair<Float, Float>): Boolean {
        val left = PADDING
        val top = PADDING + 8f + HEADER
        if (point.second !in top..(top + 18f)) return false
        val width = (LEFT_WIDTH - PADDING * 2f) / LoginMode.entries.size
        val index = ((point.first - left) / width).toInt()
        val mode = LoginMode.entries.getOrNull(index) ?: return false
        if (loginMode == mode) return true
        loginMode = mode
        focusedField = null
        syncTextInput()
        if (mode == LoginMode.QR) ensureQrCode()
        return true
    }

    private fun clickCookieLogin(point: Pair<Float, Float>, left: Float): Boolean {
        val width = LEFT_WIDTH - PADDING * 2f
        if (inside(point, left, ACCOUNT_CONTENT_TOP + 16f, left + width, ACCOUNT_CONTENT_TOP + 40f)) {
            focusedField = Field.COOKIE
            syncTextInput()
            return true
        }
        val buttonsTop = ACCOUNT_CONTENT_TOP + 46f
        if (inside(point, left, buttonsTop, left + 96f, buttonsTop + 18f)) {
            verify()
            return true
        }
        if (inside(point, left + 102f, buttonsTop, left + 190f, buttonsTop + 18f)) {
            ModuleMusic.cookie.set("")
            cookieField.replace("")
            account = null
            status = ui(Strings.ANONYMOUS)
            return true
        }
        return false
    }

    private fun clickPhoneLogin(point: Pair<Float, Float>, left: Float): Boolean {
        val width = LEFT_WIDTH - PADDING * 2f
        val phoneFieldTop = ACCOUNT_CONTENT_TOP + 16f
        if (inside(point, left, phoneFieldTop, left + width, phoneFieldTop + 24f)) {
            focusedField = Field.PHONE
            syncTextInput()
            return true
        }
        val passwordTop = phoneFieldTop + 46f
        if (inside(point, left, passwordTop, left + width, passwordTop + 24f)) {
            focusedField = Field.PASSWORD
            syncTextInput()
            return true
        }
        val captchaTop = phoneFieldTop + 92f
        val sendWidth = 76f
        if (inside(point, left, captchaTop, left + width - sendWidth - 6f, captchaTop + 24f)) {
            focusedField = Field.CAPTCHA
            syncTextInput()
            return true
        }
        if (inside(point, left + width - sendWidth, captchaTop, left + width, captchaTop + 24f)) {
            sendPhoneCode()
            return true
        }
        val logInTop = captchaTop + 30f
        if (inside(point, left, logInTop, left + 96f, logInTop + 18f)) {
            logInWithPhone()
            return true
        }
        return false
    }

    private fun clickQrLogin(point: Pair<Float, Float>, left: Float): Boolean {
        val top = PADDING + 8f + HEADER + 26f
        if (qrCode == null) {
            if (inside(point, left, top + 24f, left + 96f, top + 42f)) {
                refreshQrCode()
                return true
            }
            return false
        }
        val size = min(LEFT_WIDTH - PADDING * 2f, 116f)
        val refreshTop = top + size + 18f + 16f
        if (inside(point, left, refreshTop, left + 72f, refreshTop + 16f)) {
            refreshQrCode()
            return true
        }
        return false
    }

    private fun clickTabs(point: Pair<Float, Float>): Boolean {
        if (point.second !in TAB_Y..(TAB_Y + TAB_HEIGHT)) return false
        val left = LEFT_WIDTH + PADDING
        val width = (WIDTH - PADDING - left) / MusicTab.entries.size
        val index = ((point.first - left) / width).toInt()
        val selected = MusicTab.entries.getOrNull(index) ?: return false
        tab = selected
        focusedField = null
        syncTextInput()
        if (selected == MusicTab.PLAYLISTS) loadPlaylists()
        return true
    }

    private fun clickTabContent(point: Pair<Float, Float>): Boolean = when (tab) {
        MusicTab.SEARCH -> clickSearch(point)
        MusicTab.QUEUE -> clickQueue(point)
        MusicTab.PLAYLISTS -> clickPlaylist(point)
    }

    private fun clickSearch(point: Pair<Float, Float>): Boolean {
        val left = LEFT_WIDTH + PADDING
        val right = WIDTH - PADDING
        if (inside(point, left, SEARCH_FIELD_Y, right - 62f, SEARCH_FIELD_Y + 24f)) {
            focusedField = Field.SEARCH
            syncTextInput()
            return true
        }
        if (inside(point, right - 56f, SEARCH_FIELD_Y, right, SEARCH_FIELD_Y + 24f)) {
            runSearch()
            return true
        }
        val (index, top) = listRowAt(point, results.size, resultScroll) ?: return false
        val track = results.getOrNull(index) ?: return false
        if (inside(point, right - 18f, top, right, top + ROW - 3f)) {
            MusicController.enqueue(track)
            status = ui(Strings.QUEUED, track.title)
            return true
        }
        // Playing a result makes the results the queue, which is what makes the next track mean something.
        MusicController.replaceQueue(results, index)
        focusedField = null
        syncTextInput()
        return true
    }

    private fun clickQueue(point: Pair<Float, Float>): Boolean {
        val right = WIDTH - PADDING
        val queue = MusicController.queueTracks
        val (index, top) = listRowAt(point, queue.size, queueScroll) ?: return false
        if (inside(point, right - 14f, top, right, top + ROW - 3f)) {
            MusicController.removeQueueAt(index)
            return true
        }
        MusicController.playQueueAt(index)
        return true
    }

    private fun clickPlaylist(point: Pair<Float, Float>): Boolean {
        val right = WIDTH - PADDING
        if (inside(point, right - 62f, SEARCH_FIELD_Y, right, SEARCH_FIELD_Y + 20f)) {
            loadPlaylists(force = true)
            return true
        }
        val (index, _) = listRowAt(point, playlists.size, playlistScroll) ?: return false
        playlists.getOrNull(index)?.let(::openPlaylist)
        return true
    }

    /** Which visible list row [point] is on, and where that row starts. */
    private fun listRowAt(
        point: Pair<Float, Float>,
        total: Int,
        scroll: Int,
    ): Pair<Int, Float>? {
        if (point.second < LIST_TOP) return null
        val row = ((point.second - LIST_TOP) / ROW).toInt()
        if (row !in 0 until RESULT_ROWS) return null
        val index = scroll + row
        if (index !in 0 until total) return null
        return index to (LIST_TOP + row * ROW)
    }

    private fun clickTransport(point: Pair<Float, Float>): Boolean {
        if (point.second !in BUTTONS_Y..(BUTTONS_Y + BUTTON_HEIGHT)) return false
        val right = WIDTH - PADDING
        return when {
            inButton(point.first, right - PREV_OFFSET, PREV_WIDTH) -> {
                MusicController.previous()
                true
            }
            inButton(point.first, right - PLAY_OFFSET, PLAY_WIDTH) -> {
                MusicController.togglePause()
                true
            }
            inButton(point.first, right - NEXT_OFFSET, NEXT_WIDTH) -> {
                MusicController.next()
                true
            }
            inButton(point.first, right - MODE_OFFSET, MODE_WIDTH) -> {
                ModuleMusic.playbackMode.set(ModuleMusic.playbackMode.get().next())
                true
            }
            else -> false
        }
    }

    private fun inButton(x: Float, left: Float, width: Float) = x in left..(left + width)

    /** The progress rail is a scrubber: a press starts a drag, which [mouseDragged] turns into a seek. */
    private fun clickRail(point: Pair<Float, Float>): Boolean {
        if (point.second !in (RAIL_Y - 4f)..(RAIL_Y + 10f)) return false
        if (point.first !in (LEFT_WIDTH + PADDING)..(WIDTH - PADDING)) return false
        seeking = true
        seekToPointer(point.first)
        return true
    }

    private fun seekToPointer(x: Float): Boolean {
        val duration = MusicController.snapshot.track?.durationMillis ?: return false
        if (duration <= 0L) return false
        val left = LEFT_WIDTH + PADDING
        val width = WIDTH - PADDING - left
        val fraction = ((x - left) / width).coerceIn(0f, 1f)
        return MusicController.seekTo((duration * fraction).toLong())
    }

    /** The lyric controls: karaoke, hologram distance, which side it takes and the font file. */
    private fun clickLyrics(point: Pair<Float, Float>): Boolean {
        val left = PADDING
        val railRight = left + LEFT_WIDTH - PADDING * 2f
        if (inside(point, left, LYRICS_TOGGLE_Y, railRight, LYRICS_TOGGLE_Y + 16f)) {
            ModuleMusic.karaoke.set(!ModuleMusic.karaoke.get())
            return true
        }
        if (inside(point, left, LYRICS_RAIL_Y - 6f, railRight, LYRICS_RAIL_Y + 10f)) {
            val fraction = ((point.first - left) / (railRight - left)).coerceIn(0f, 1f)
            ModuleMusic.distance.set(2f + fraction * 14f)
            return true
        }
        val segmentWidth = (LEFT_WIDTH - PADDING * 2f) / 3f
        if (point.second in LYRICS_SIDE_Y..(LYRICS_SIDE_Y + 18f)) {
            val index = ((point.first - left) / segmentWidth).toInt()
            LyricsSide.entries.getOrNull(index)?.let {
                ModuleMusic.lyricsSide.set(it)
                return true
            }
        }
        if (inside(point, railRight - 74f, LYRICS_FONT_Y - 2f, railRight, LYRICS_FONT_Y + 14f)) {
            chooseFont()
            return true
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        val step = verticalAmount.toInt()
        when (tab) {
            MusicTab.SEARCH -> resultScroll = scrolled(resultScroll, results.size, step)
            MusicTab.QUEUE -> queueScroll = scrolled(queueScroll, MusicController.queueTracks.size, step)
            MusicTab.PLAYLISTS -> playlistScroll = scrolled(playlistScroll, playlists.size, step)
        }
        return true
    }

    private fun scrolled(current: Int, total: Int, step: Int): Int =
        (current - step).coerceIn(0, (total - RESULT_ROWS).coerceAtLeast(0))

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (!seeking) return super.mouseDragged(click, offsetX, offsetY)
        updateLayout()
        seekToPointer((click.x.toFloat() - originX) / scale)
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        val wasSeeking = seeking
        seeking = false
        return if (wasSeeking) true else super.mouseReleased(click)
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        val field = focusedField
        if (input.key == InputConstants.KEY_ESCAPE) return escape(field)
        if (field == null) return super.keyPressed(input)
        if (input.key == InputConstants.KEY_RETURN || input.key == InputConstants.KEY_NUMPADENTER) {
            when (field) {
                Field.COOKIE -> verify()
                Field.PHONE, Field.PASSWORD, Field.CAPTCHA -> logInWithPhone()
                Field.SEARCH -> runSearch()
            }
            return true
        }
        val editor = editorFor(field)
        val handled = editorKey(input.key, editor)
        return handled || super.keyPressed(input)
    }

    /** Escape leaves the field it was editing, and closes the window only when nothing has focus. */
    private fun escape(field: Field?): Boolean {
        if (field != null) {
            focusedField = null
            syncTextInput()
        } else {
            closeWindow()
        }
        return true
    }

    private fun editorKey(key: Int, editor: TextEditorState): Boolean {
        when (key) {
            InputConstants.KEY_BACKSPACE -> editor.backspace()
            InputConstants.KEY_DELETE -> editor.delete()
            InputConstants.KEY_LEFT -> editor.moveLeft()
            InputConstants.KEY_RIGHT -> editor.moveRight()
            InputConstants.KEY_HOME -> editor.moveHome()
            InputConstants.KEY_END -> editor.moveEnd()
            else -> return false
        }
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (!event.isAllowedChatCharacter) return false
        val field = focusedField ?: return false
        editorFor(field).insert(event.codepointAsString())
        return true
    }

    // ---- behaviour ----

    private fun verify() {
        val cookie = cookieField.text.trim()
        if (cookie.isEmpty() || cookie == "********") {
            status = ui(Strings.COOKIE_REQUIRED)
            return
        }
        ModuleMusic.cookie.set(cookie)
        busy = true
        status = ui(Strings.WORKING)
        scope.launch {
            runCatching { MusicController.account() }
                .onSuccess {
                    account = it
                    status = it?.let { user -> ui(Strings.SIGNED_IN_AS, user.nickname) } ?: ui(Strings.COOKIE_REJECTED)
                }
                .onFailure { status = it.message ?: ui(Strings.VERIFICATION_FAILED) }
            busy = false
        }
    }

    /** Shows the sign-in already in progress, or asks for one. A code the client issued outlives this window. */
    private fun ensureQrCode() {
        val pending = MusicController.pendingQr
        if (pending != null && qrCode?.key == pending.key) {
            startQrPolling()
            return
        }
        if (pending != null) {
            qrCode = pending
            qrState = MusicLogin.QrState.WAITING
            startQrPolling()
            return
        }
        refreshQrCode()
    }

    /** Fetches a code, shows it, and starts polling the phone it was printed for. */
    private fun refreshQrCode() {
        if (busy) return
        busy = true
        qrState = null
        qrPolling = false
        status = ui(Strings.QR_WAITING)
        scope.launch {
            runCatching { MusicController.startQrLogin() }
                .onSuccess { code ->
                    qrCode = code
                    if (code == null) {
                        status = ui(Strings.NO_CODE)
                    } else {
                        qrState = MusicLogin.QrState.WAITING
                        startQrPolling()
                    }
                }
                .onFailure { status = ui(Strings.QR_FAILED, it.message ?: "") }
            busy = false
        }
    }

    /**
     * Polls the issued code until it is authorized or expires.
     *
     * The loop is owned by the window and stops with it, so a closed window cannot keep asking. Each pass is a
     * suspension point on [scope], which keeps the frame free.
     */
    private fun startQrPolling() {
        if (qrPolling) return
        qrPolling = true
        scope.launch {
            while (qrPolling) {
                val state = runCatching { MusicController.pollQrLogin() }.getOrNull()
                if (state == null) {
                    qrPolling = false
                    break
                }
                qrState = state
                when (state) {
                    MusicLogin.QrState.AUTHORIZED -> {
                        qrPolling = false
                        account = runCatching { MusicController.account() }.getOrNull()
                        status = account?.let { ui(Strings.SIGNED_IN_AS, it.nickname) }
                            ?: ui(Strings.SIGNED_IN)
                        cookieField.replace("********")
                        break
                    }
                    MusicLogin.QrState.EXPIRED -> {
                        qrPolling = false
                        break
                    }
                    else -> delay(1_500L)
                }
            }
        }
    }

    /** Signs in with the password or the SMS code entered in the phone form. */
    private fun logInWithPhone() {
        val phone = phoneField.text.trim()
        if (phone.isEmpty()) {
            status = ui(Strings.PHONE_REQUIRED)
            return
        }
        val code = captchaField.text.trim()
        val password = passwordField.text
        if (code.isEmpty() && password.isEmpty()) {
            status = ui(Strings.PASSWORD_CAPTCHA_HINT)
            return
        }
        if (busy) return
        busy = true
        status = ui(Strings.WORKING)
        scope.launch {
            runCatching {
                if (code.isNotEmpty()) {
                    MusicController.loginWithPhoneCode(phone, code)
                } else {
                    MusicController.loginWithPhone(phone, password)
                }
            }
                .onSuccess { ok ->
                    if (!ok) {
                        status = ui(Strings.PHONE_REJECTED)
                    } else {
                        account = runCatching { MusicController.account() }.getOrNull()
                        status = account?.let { ui(Strings.SIGNED_IN_AS, it.nickname) }
                            ?: ui(Strings.SIGNED_IN)
                        cookieField.replace("********")
                        passwordField.replace("")
                        captchaField.replace("")
                    }
                }
                .onFailure { status = it.message ?: ui(Strings.PHONE_REJECTED) }
            busy = false
        }
    }

    /** Asks the service to text a sign-in code to the number in the form. */
    private fun sendPhoneCode() {
        val phone = phoneField.text.trim()
        if (phone.isEmpty()) {
            status = ui(Strings.PHONE_REQUIRED)
            return
        }
        if (busy) return
        busy = true
        status = ui(Strings.WORKING)
        scope.launch {
            runCatching { MusicController.sendPhoneCode(phone) }
                .onSuccess { sent ->
                    status = if (sent) ui(Strings.CODE_SENT) else ui(Strings.CODE_SEND_FAILED)
                }
                .onFailure { status = it.message ?: ui(Strings.CODE_SEND_FAILED) }
            busy = false
        }
    }

    private fun runSearch() {
        val query = searchField.text.trim()
        if (query.isEmpty()) return
        busy = true
        resultScroll = 0
        scope.launch {
            runCatching { MusicController.search(query) }
                .onSuccess { results = it; if (it.isEmpty()) status = ui(Strings.NO_RESULTS, query) }
                .onFailure { status = it.message ?: ui(Strings.SEARCH_FAILED) }
            busy = false
        }
    }

    /**
     * Fills the playlists tab from the signed-in account.
     *
     * It runs only when the tab is opened or reloaded, so switching tabs does not hammer the service, and the result is
     * cached until the player asks again.
     */
    private fun loadPlaylists(force: Boolean = false) {
        if (busy) return
        if (!force && playlists.isNotEmpty()) return
        busy = true
        scope.launch {
            runCatching { MusicController.playlists() }
                .onSuccess { loaded ->
                    playlists = loaded
                    playlistScroll = 0
                    if (loaded.isEmpty()) status = ui(Strings.NO_PLAYLISTS)
                }
                .onFailure { status = it.message ?: ui(Strings.PLAYLISTS_FAILED) }
            busy = false
        }
    }

    /** Loads a playlist into the queue and starts it, which is what clicking one means. */
    private fun openPlaylist(playlist: MusicPlaylist) {
        busy = true
        status = ui(Strings.LOADING_PLAYLIST, playlist.name)
        scope.launch {
            runCatching { MusicController.playlistTracks(playlist.id) }
                .onSuccess { tracks ->
                    if (tracks.isEmpty()) {
                        status = ui(Strings.PLAYLIST_EMPTY, playlist.name)
                    } else {
                        MusicController.replaceQueue(tracks)
                        tab = MusicTab.QUEUE
                        queueScroll = 0
                        status = ui(Strings.PLAYING_PLAYLIST, playlist.name)
                    }
                }
                .onFailure { status = it.message ?: ui(Strings.PLAYLIST_FAILED, playlist.name) }
            busy = false
        }
    }

    /**
     * Asks the player for a font file.
     *
     * The dialog lives on [FileValue], so this is the same picker the ClickGUI uses for its own file settings - one
     * implementation, one set of filters, and the chosen file arrives on the render thread.
     */
    private fun chooseFont() {
        val value = ModuleMusic.lyricsFont
        val picker = value as? FileValue ?: return
        picker.dialogMode.selectFiles(picker.supportedExtensions).thenAccept { paths: List<String> ->
            paths.firstOrNull()?.let { path -> mc.execute { value.set(File(path)) } }
        }
    }

    private fun editorFor(field: Field): TextEditorState = when (field) {
        Field.COOKIE -> cookieField
        Field.PHONE -> phoneField
        Field.PASSWORD -> passwordField
        Field.CAPTCHA -> captchaField
        Field.SEARCH -> searchField
    }

    private fun syncTextInput() {
        val manager = mc.textInputManager()
        val field = focusedField
        if (field == null) {
            manager.stopTextInput(this)
            return
        }
        manager.startTextInput(this)
        val left = LEFT_WIDTH + PADDING
        val rect = when (field) {
            Field.SEARCH -> floatArrayOf(left, SEARCH_FIELD_Y, WIDTH - PADDING - 62f - left, 24f)
            Field.COOKIE -> floatArrayOf(PADDING, ACCOUNT_CONTENT_TOP + 16f, LEFT_WIDTH - PADDING * 2f, 24f)
            Field.PHONE -> floatArrayOf(PADDING, ACCOUNT_CONTENT_TOP + 16f, LEFT_WIDTH - PADDING * 2f, 24f)
            Field.PASSWORD -> floatArrayOf(PADDING, ACCOUNT_CONTENT_TOP + 62f, LEFT_WIDTH - PADDING * 2f, 24f)
            Field.CAPTCHA -> floatArrayOf(
                PADDING, ACCOUNT_CONTENT_TOP + 108f, LEFT_WIDTH - PADDING * 2f - 82f, 24f,
            )
        }
        manager.setTextInputArea(
            (originX + rect[0] * scale).toInt(),
            (originY + rect[1] * scale).toInt(),
            ((rect[0] + rect[2]) * scale).toInt(),
            ((rect[1] + rect[3]) * scale).toInt(),
        )
    }

    override fun removed() {
        // Only the loop is the window's; the issued code stays in the controller, so reopening resumes it.
        qrPolling = false
        scope.cancel()
        mc.textInputManager().stopTextInput(this)
        super.removed()
    }

    private fun closeWindow() {
        mc.gui.setScreen(null)
    }

}
