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

import net.ccbluex.liquidbounce.config.types.ValueType
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.ItemListValue
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import org.joml.Vector2f
import java.util.EnumSet
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeChoicePopupTest {

    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `multi choice rows toggle the underlying value`() {
        val group = ValueGroup("Root")
        val colors = group.multiEnumChoice<StringTag>(
            "Colors",
            default = EnumSet.of(StringTag.Red),
            choices = EnumSet.allOf(StringTag::class.java),
            canBeNone = true,
            isOrderSensitive = false,
        )

        val popup = assertNotNull(choicePopupFor(colors))
        assertEquals("Colors", popup.title)
        assertEquals(2, popup.entries.size)

        val blue = popup.entries.first { it.label == "Blue" }
        assertFalse(blue.isSelected())
        blue.toggle()
        assertTrue(blue.isSelected())

        val red = popup.entries.first { it.label == "Red" }
        assertTrue(red.isSelected())
        red.toggle()
        assertFalse(red.isSelected())
    }

    @Test
    fun `single choice rows replace the underlying value`() {
        val group = ValueGroup("Root")
        val model = group.enumChoice(
            "Model",
            StringTag.Red,
            linkedSetOf(StringTag.Red, StringTag.Blue),
        )
        val popup = assertNotNull(choicePopupFor(model))
        assertEquals(2, popup.entries.size)
        val blue = popup.entries.first { it.label == "Blue" }
        assertFalse(blue.isSelected())
        blue.toggle()
        assertEquals(StringTag.Blue, model.get())
        assertTrue(blue.isSelected())
        assertFalse(popup.entries.first { it.label == "Red" }.isSelected())
    }

    @Test
    fun `item list rows toggle the underlying set`() {
        val group = ValueGroup("Root")
        val items = group.itemList(
            "Items",
            mutableSetOf<Vector2f>(),
            setOf(
                ItemListValue.NamedItem("Point1", Vector2f(1f, 1f)),
                ItemListValue.NamedItem("Point2", Vector2f(2f, 2f)),
            ),
            ValueType.VECTOR2_F,
        )

        val popup = assertNotNull(choicePopupFor(items))
        val first = popup.entries.first()
        assertFalse(first.isSelected())
        first.toggle()
        assertTrue(first.isSelected())
        assertEquals(1, items.get().size)
    }

    @Test
    fun `plain values have no popup`() {
        val group = ValueGroup("Root")
        assertNull(choicePopupFor(group.boolean("Enabled", true)))
    }

    private enum class StringTag(override val tag: String) : Tagged {
        Red("Red"),
        Blue("Blue"),
    }
}
