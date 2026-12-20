package net.ccbluex.liquidbounce.features.music.lyrics

private fun close(actual: Float, expected: Float) =
    check(kotlin.math.abs(actual - expected) < 1e-4f) { "$actual != $expected" }

fun main() {
    val timeline = LrcParser.parse("[00:01.00]第一行\n[00:03.00]第二行\n[00:03.10]第三行")
    val atSecond = checkNotNull(screenLyricsFrame(timeline, 3_250L, 250L))
    check(atSecond.current.text == "第二行" && atSecond.previous?.text == "第一行" && atSecond.next?.text == "第三行")
    close(atSecond.scrollRows, 1f)
    close(checkNotNull(screenLyricsFrame(timeline, 3_350L, 250L)).scrollRows, 1f)
    val beforeNext = checkNotNull(screenLyricsFrame(timeline, 3_349L, 250L))
    check(beforeNext.scrollRows < 0.001f) { "Short lines must settle before the next line rolls in" }
    check(screenLyricsFrame(timeline, 3_250L, 250L) == atSecond) { "Pausing or seeking must use only song time" }
    check(TimedLyricReveal(timeline.lines[0]).at(1_100L) == null) { "Plain LRC must not invent word timings" }

    val timed = YrcParser.parse("[1000,800](1000,400,0) 雨(1400,400,0)🌙夜 ").lines.single()
    val reveal = TimedLyricReveal(timed)
    val mid = checkNotNull(reveal.at(1_500L))
    check(mid.start == 1 && mid.end == 3) { "The partial span must contain the whole moon grapheme" }
    close(mid.fraction, 0.5f)
    check(reveal.at(1_800L)?.start == timed.text.length)
    check(reveal.at(700L)?.start == 0 && reveal.at(700L)?.end == 0)
    check(reveal.at(1_500L) == mid) { "Seeking backwards cannot leave the old highlight in place" }
    val grapheme = "e\u0301"
    val split = LyricLine(800, grapheme, words = listOf(LyricWord(800, 100, "e"), LyricWord(900, 100, "\u0301")))
    check(TimedLyricReveal(split).at(950L) == null) { "Malformed timings must never split a grapheme" }

    for ((w, h) in listOf(960f to 540f, 320f to 180f, 40f to 75f)) {
        val bounds = ScreenLyricsDock.entries.map { screenLyricBounds(w, h, it) }
        bounds.forEach {
            check(it.scale > 0f && it.x >= 0f && it.y >= 0f && it.right <= w && it.bottom <= h)
        }
        check(bounds[0].y > bounds[1].y && bounds[2].x < bounds[3].x)
    }
    println("Screen lyric checks: audio-offset, rolling rows, LRC fallback, YRC graphemes, seek, and anchors PASS")
}
