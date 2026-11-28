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
import net.ccbluex.liquidbounce.config.types.list.Tagged.Companion.asTagged
import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.core.Vec3i
import org.joml.Vector2f
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeValueSupportTest {

    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `numeric editor clamps fractions to the declared range`() {
        val group = ValueGroup("Root")
        val speed = group.float("Speed", 0.5f, 0f..1f)

        setNumericFromFraction(speed, 0.25f, RangeHandle.SINGLE)
        assertEquals(0.25f, speed.get())

        setNumericFromFraction(speed, 2f, RangeHandle.SINGLE)
        assertEquals(1f, speed.get())
    }

    @Test
    fun `range editor updates the selected endpoint without reversing the range`() {
        val group = ValueGroup("Root")
        val delay = group.intRange("Delay", 2..4, 0..10)

        setNumericFromFraction(delay, 0.8f, RangeHandle.START)
        assertEquals(4..4, delay.get())

        setNumericFromFraction(delay, 0.2f, RangeHandle.END)
        assertEquals(4..4, delay.get())
    }

    @Test
    fun `vector and choice values use their real Value objects`() {
        val group = ValueGroup("Root")
        val position = group.vec3i("Position", Vec3i.ZERO)
        val scale = group.vec2f("Scale", Vector2f(1f, 1f))
        val choice = group.enumChoice("Choice", "First".asTagged(), setOf("First".asTagged(), "Second".asTagged()))

        applyTextValue(position, "3, 4, 5")
        applyTextValue(scale, "0.5, 2")
        cycleChoice(choice, 1)

        assertEquals(Vec3i(3, 4, 5), position.get())
        assertEquals(Vector2f(0.5f, 2f), scale.get())
        assertEquals("Second", choice.get().tag)
        assertEquals(ValueType.VECTOR2_F, scale.valueType)
    }
}
