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
package net.ccbluex.liquidbounce.render

import java.awt.Font
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BundledFontTest {

    @Test
    fun `modern UI font is bundled and readable by AWT`() {
        val stream = javaClass.getResourceAsStream("/resources/liquidbounce/fonts/InterVariable.ttf")
        assertNotNull(stream, "The native UI must not depend on an installed system font")
        val font = stream.use { Font.createFont(Font.TRUETYPE_FONT, it) }

        assertTrue(font.family.contains("Inter", ignoreCase = true))
        assertNotNull(javaClass.getResource("/resources/liquidbounce/fonts/Inter-OFL.txt"))
    }
}
