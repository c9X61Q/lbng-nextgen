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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.FileValue
import net.ccbluex.liquidbounce.config.types.RangedValue
import net.ccbluex.liquidbounce.config.types.Value
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.minecraft.core.Vec3i
import net.minecraft.world.phys.Vec3
import org.joml.Vector2f
import org.joml.Vector2fc
import java.io.File
import kotlin.math.roundToInt

@Suppress("UNCHECKED_CAST")
fun setNumericFromFraction(value: Value<*>, fraction: Float, handle: RangeHandle) {
    val ranged = value as RangedValue<Any>
    val range = ranged.range
    val t = fraction.coerceIn(0f, 1f)

    when (val current = ranged.get()) {
        is Int -> {
            val bounds = range as IntRange
            ranged.set((bounds.first + (bounds.last - bounds.first) * t).roundToInt())
        }

        is Float -> {
            val bounds = range as ClosedFloatingPointRange<Float>
            ranged.set(bounds.start + (bounds.endInclusive - bounds.start) * t)
        }

        is Double -> {
            val bounds = range as ClosedFloatingPointRange<Double>
            ranged.set(bounds.start + (bounds.endInclusive - bounds.start) * t)
        }

        is IntRange -> {
            val bounds = range as IntRange
            val selected = (bounds.first + (bounds.last - bounds.first) * t).roundToInt()
            ranged.set(
                if (handle == RangeHandle.START) {
                    selected.coerceAtMost(current.last)..current.last
                } else {
                    current.first..selected.coerceAtLeast(current.first)
                },
            )
        }

        is ClosedFloatingPointRange<*> -> {
            val bounds = range as ClosedFloatingPointRange<Float>
            val selected = bounds.start + (bounds.endInclusive - bounds.start) * t
            val currentFloats = current as ClosedFloatingPointRange<Float>
            ranged.set(
                if (handle == RangeHandle.START) {
                    selected.coerceAtMost(currentFloats.endInclusive)..currentFloats.endInclusive
                } else {
                    currentFloats.start..selected.coerceAtLeast(currentFloats.start)
                },
            )
        }

        else -> throw IllegalArgumentException(ui(Strings.NOT_NUMERIC, valueDisplayName(value.name)))
    }
}

fun cycleChoice(value: Value<*>, direction: Int) {
    val names = when (value) {
        is ChoiceListValue<*> -> value.getChoicesStrings()
        is ModeValueGroup<*> -> value.getModeStrings()
        else -> throw IllegalArgumentException(ui(Strings.NOT_A_CHOICE, valueDisplayName(value.name)))
    }
    if (names.isEmpty()) return
    val currentName = when (value) {
        is ChoiceListValue<*> -> value.get().tag
        is ModeValueGroup<*> -> value.activeMode.name
        else -> return
    }
    val currentIndex = names.indexOfFirst { it.equals(currentName, ignoreCase = true) }.coerceAtLeast(0)
    val nextIndex = Math.floorMod(currentIndex + direction, names.size)
    value.setByString(names[nextIndex])
}

@Suppress("UNCHECKED_CAST")
fun applyTextValue(value: Value<*>, text: String) {
    when (value.get()) {
        is Vec3i -> {
            val parts = numericParts(text, 3)
            (value as Value<Vec3i>).set(Vec3i(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()))
        }

        is Vec3 -> {
            val parts = numericParts(text, 3)
            (value as Value<Vec3>).set(Vec3(parts[0], parts[1], parts[2]))
        }

        is Vector2fc -> {
            val parts = numericParts(text, 2)
            (value as Value<Vector2fc>).set(Vector2f(parts[0].toFloat(), parts[1].toFloat()))
        }

        else -> value.setByString(text)
    }
}

private fun numericParts(text: String, expected: Int): List<Double> {
    val parts = text.trim().split(',', ' ', ';').filter(String::isNotBlank).map(String::toDouble)
    require(parts.size == expected) { ui(Strings.NUMERIC_COMPONENTS, expected) }
    return parts
}

fun formatValue(value: Value<*>): String = when (val current = value.get()) {
    is InputBind -> current.boundKey.displayName.string
    is InputConstants.Key -> current.displayName.string
    is Color4b -> "#${current.argb.toUInt().toString(16).padStart(8, '0')}"
    is Vec3i -> "${current.x}, ${current.y}, ${current.z}"
    is Vec3 -> "${current.x}, ${current.y}, ${current.z}"
    is Vector2fc -> "${current.x()}, ${current.y()}"
    is FileValue -> current.absoluteFile.path
    is File -> current.path
    is ClosedFloatingPointRange<*> -> "${current.start}..${current.endInclusive}"
    is IntRange -> "${current.first}..${current.last}"
    is Collection<*> -> current.joinToString(",") { element -> element?.toString() ?: "" }
    else -> value.getValue().toString()
}

/** Compact label for a value chip: short enough to fit a card, precise enough to read. */
fun formatValueShort(value: Value<*>): String = when (value) {
    // A mode group and a choice list hold their options as a collection, so the generic collection branch below would
    // print "N selected" and hide the current choice. Show what is actually selected.
    is ModeValueGroup<*> -> optionDisplayName(value.activeMode.name)
    is ChoiceListValue<*> -> optionDisplayName(value.get().tag)
    else -> formatValueOfInner(value.get())
}

private fun formatValueOfInner(current: Any?): String = when (current) {
    is Boolean -> if (current) ui(Strings.ON) else ui(Strings.OFF)
    is Tagged -> optionDisplayName(current.tag)
    is InputBind -> current.boundKey.displayName.string
    is ClosedFloatingPointRange<*> -> "${trimFloat((current.start as Number).toFloat())}–" +
        trimFloat((current.endInclusive as Number).toFloat())
    is IntRange -> "${current.first}–${current.last}"
    is Float -> trimFloat(current)
    is Double -> trimFloat(current.toFloat())
    // A plain group row is a container, not a value: its children are the rows below it.
    is Collection<*> -> ""
    else -> current?.toString()?.let { if (it.length > 16) it.take(15) + "…" else it } ?: ""
}

/**
 * The names a choice lets the player pick, in order. Empty for anything that is not a choice value.
 */
fun choiceOptions(value: Value<*>): List<String> = when (value) {
    is ChoiceListValue<*> -> value.getChoicesStrings().toList()
    is ModeValueGroup<*> -> value.getModeStrings().toList()
    else -> emptyList()
}

/** The option currently selected, or `null` when the value does not hold a single choice. */
fun selectedChoice(value: Value<*>): String? = when (value) {
    is ChoiceListValue<*> -> value.get().tag
    is ModeValueGroup<*> -> value.activeMode.name
    else -> null
}

/** `true` when clicking [value] opens a list of options rather than flipping a switch or dragging a slider. */
fun isChoiceValue(value: Value<*>): Boolean = choiceOptions(value).isNotEmpty()

private fun trimFloat(value: Float): String =
    if (value == value.toInt().toFloat()) value.toInt().toString() else String.format("%.2f", value)
