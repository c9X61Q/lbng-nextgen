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
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.render.clipToViewport
import net.minecraft.client.gui.navigation.ScreenRectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeskPetBoundsTest {

    @Test
    fun `a saved offset from a larger window stays inside the current screen`() {
        assertEquals(0f to 380f, clampDeskPetOrigin(960f, 540f, 268f, 156f, -6f, 380f))
        assertEquals(692f to 384f, clampDeskPetOrigin(960f, 540f, 268f, 156f, 900f, 600f))
    }

    @Test
    fun `a pet larger than the viewport stays anchored at the visible corner`() {
        assertEquals(0f to 0f, clampDeskPetOrigin(320f, 180f, 480f, 276f, 50f, 20f))
    }

    @Test
    fun `partly visible pet bounds become a valid scissor and fully hidden bounds are skipped`() {
        assertEquals(
            ScreenRectangle(0, 380, 262, 156),
            ScreenRectangle(-6, 380, 268, 156).clipToViewport(960, 540),
        )
        assertNull(ScreenRectangle(-20, 600, 100, 50).clipToViewport(960, 540))
    }
}
