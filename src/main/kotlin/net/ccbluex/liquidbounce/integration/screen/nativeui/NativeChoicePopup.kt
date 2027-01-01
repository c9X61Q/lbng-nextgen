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
import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue
import net.ccbluex.liquidbounce.config.types.list.ItemListValue
import net.ccbluex.liquidbounce.config.types.list.MultiChoiceListValue
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.PursuitOrder

/**
 * One row of a multi-select popup. [isSelected] reads the owning [Value] instead of a copy, so the popup cannot
 * drift away from the configuration.
 */
class ChoiceEntry(
    val label: String,
    val isSelected: () -> Boolean,
    val toggle: () -> Unit,
)

/**
 * A multi-select popup built from a real `Value`; the screen only draws it and forwards clicks.
 */
class ChoicePopup(
    val title: String,
    val entries: List<ChoiceEntry>,
)

internal fun pursuitSlotPopup(value: Value<*>, order: PursuitOrder, index: Int) = ChoicePopup(
    "${valueDisplayName(value.name)} ${index + 1}",
    order.choicesAt(index).map { choice ->
        ChoiceEntry(
            label = optionDisplayName(choice?.label ?: PursuitOrder.EMPTY),
            isSelected = { (value.get() as PursuitOrder).slots[index] == choice },
            toggle = {
                val current = value.get() as PursuitOrder
                if (choice in current.choicesAt(index)) value.setByString(current.replace(index, choice).tag)
            },
        )
    },
)

fun choicePopupFor(value: Value<*>): ChoicePopup? = when (value) {
    is ChoiceListValue<*> -> singleChoicePopup(value)
    is MultiChoiceListValue<*> -> multiChoicePopup(value)
    is ItemListValue<*, *> -> itemListPopup(value)
    else -> {
        val options = choiceOptions(value)
        if (options.isEmpty()) {
            null
        } else {
            ChoicePopup(
                valueDisplayName(value.name),
                options.map { option ->
                    ChoiceEntry(
                        label = optionDisplayName(option),
                        isSelected = { selectedChoice(value) == option },
                        toggle = { value.setByString(option) },
                    )
                },
            )
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun singleChoicePopup(value: ChoiceListValue<*>): ChoicePopup {
    val single = value as ChoiceListValue<Tagged>
    return ChoicePopup(
        valueDisplayName(value.name),
        single.choices.map { choice ->
            ChoiceEntry(
                label = optionDisplayName(choice.tag),
                isSelected = { single.get().tag == choice.tag },
                toggle = { single.set(choice) },
            )
        },
    )
}

@Suppress("UNCHECKED_CAST")
private fun multiChoicePopup(value: MultiChoiceListValue<*>): ChoicePopup {
    val multi = value as MultiChoiceListValue<Tagged>
    return ChoicePopup(
        valueDisplayName(value.name),
        multi.choices.map { choice ->
            ChoiceEntry(
                label = optionDisplayName(choice.tag),
                isSelected = { multi.get().contains(choice) },
                toggle = { multi.toggle(choice) },
            )
        },
    )
}

@Suppress("UNCHECKED_CAST")
private fun itemListPopup(value: ItemListValue<*, *>): ChoicePopup {
    val itemList = value as ItemListValue<MutableSet<Any?>, Any?>
    return ChoicePopup(
        valueDisplayName(value.name),
        itemList.items.map { item ->
            ChoiceEntry(
                label = item.name,
                isSelected = { itemList.get().contains(item.value) },
                toggle = {
                    val selected = itemList.get()
                    if (!selected.remove(item.value)) {
                        selected.add(item.value)
                    }
                    itemList.set(selected) { }
                },
            )
        },
    )
}
