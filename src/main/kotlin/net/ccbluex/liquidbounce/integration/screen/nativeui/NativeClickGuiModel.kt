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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.group.ValueGroup

class ScrollState(
    var contentHeight: Float = 0f,
    var viewportHeight: Float = 0f,
) {
    var offset: Float = 0f
        private set

    val maxOffset: Float
        get() = (contentHeight - viewportHeight).coerceAtLeast(0f)

    fun scrollBy(delta: Double) {
        offset = (offset - delta.toFloat() * SCROLL_STEP).coerceIn(0f, maxOffset)
    }

    /** Moves the content with a touch drag; [deltaPixels] is the distance the finger travelled. */
    fun dragBy(deltaPixels: Float) {
        offset = (offset - deltaPixels).coerceIn(0f, maxOffset)
    }

    fun clamp() {
        offset = offset.coerceIn(0f, maxOffset)
    }

    fun reset() {
        offset = 0f
    }

    private companion object {
        const val SCROLL_STEP = 28f
    }
}

class TextEditorState(initialText: String = "") {
    var text: String = initialText
        private set
    var cursor: Int = initialText.length
        private set

    fun replace(text: String) {
        this.text = text
        cursor = text.length
    }

    fun insert(value: String) {
        text = text.substring(0, cursor) + value + text.substring(cursor)
        cursor += value.length
    }

    fun backspace() {
        if (cursor == 0) return
        val previous = text.offsetByCodePoints(cursor, -1)
        text = text.removeRange(previous, cursor)
        cursor = previous
    }

    fun delete() {
        if (cursor == text.length) return
        val next = text.offsetByCodePoints(cursor, 1)
        text = text.removeRange(cursor, next)
    }

    fun moveLeft() {
        if (cursor > 0) cursor = text.offsetByCodePoints(cursor, -1)
    }

    fun moveRight() {
        if (cursor < text.length) cursor = text.offsetByCodePoints(cursor, 1)
    }

    fun moveHome() {
        cursor = 0
    }

    fun moveEnd() {
        cursor = text.length
    }
}

fun matchesModuleQuery(name: String, aliases: List<String>, description: String?, query: String): Boolean {
    val normalized = query.trim()
    if (normalized.isEmpty()) return true
    return name.contains(normalized, ignoreCase = true) ||
        moduleDisplayName(name).contains(normalized, ignoreCase = true) ||
        aliases.any { it.contains(normalized, ignoreCase = true) } ||
        description?.contains(normalized, ignoreCase = true) == true
}

internal class TextMeasurementCache(
    private val capacity: Int = 2048,
    private val measure: (String, Float) -> Float,
) {
    private data class Key(val text: String, val scale: Float)

    private val widths = object : LinkedHashMap<Key, Float>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Float>) = size > capacity
    }

    fun width(text: String, scale: Float): Float {
        if (text.isEmpty()) return 0f
        val key = Key(text, scale)
        widths[key]?.let { return it }
        return measure(text, scale).also { widths[key] = it }
    }
}

internal inline fun forEachVisibleCardRow(
    count: Int,
    rowHeight: Float,
    scroll: Float,
    viewportHeight: Float,
    draw: (index: Int, top: Float) -> Unit,
) {
    require(rowHeight > 0f)
    val top = OriginalClickGuiMetrics.HEADER_HEIGHT
    val first = ((scroll / rowHeight).toInt() - 1).coerceAtLeast(0)
    var y = top + first * rowHeight - scroll
    for (index in first until count) {
        if (y >= top + viewportHeight) break
        if (y + rowHeight >= top) draw(index, y)
        y += rowHeight
    }
}

fun flattenValueRows(root: ValueGroup): List<Value<*>> {
    val rows = mutableListOf<Value<*>>()

    fun append(group: ValueGroup) {
        for (value in group.inner) {
            if (value.notAnOption || !value.visibleCondition.asBoolean) continue
            rows += value
            when (value) {
                // A feature that is switched off keeps its switch on screen but folds its settings away, so a module
                // with a dozen optional features is one short list instead of a wall of rows.
                is ToggleableValueGroup -> if (value.enabled) append(value)
                is ModeValueGroup<*> -> append(value.activeMode)
                is ValueGroup -> append(value)
                else -> Unit
            }
        }
    }

    append(root)
    return rows
}
