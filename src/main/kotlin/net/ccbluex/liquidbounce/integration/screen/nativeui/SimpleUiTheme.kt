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

import net.ccbluex.liquidbounce.render.engine.type.Color4b

internal object SimpleUiTheme {
    val scrim = Color4b(0x99000000.toInt())
    val window = Color4b(0xE6000000.toInt())
    val sidebar = Color4b(0xAD000000.toInt())
    val surface = Color4b(0x5C000000)
    val raised = Color4b(0xCC000000.toInt())
    val hover = Color4b(0xD9000000.toInt())
    val outline = Color4b(0xFF000000.toInt())
    val text = Color4b(0xFFFFFFFF.toInt())
    val secondary = Color4b(0xFFD3D3D3.toInt())
    val muted = Color4b(0x99D3D3D3.toInt())
    val accent = Color4b(0xFF4677FF.toInt())
    val accentSoft = Color4b(0x1F4677FF)
    val off = Color4b(0xFF737373.toInt())
    val success = Color4b(0xFF4DAC68.toInt())
    val warning = Color4b(0xFFEFBF04.toInt())
    val error = Color4b(0xFFFC4130.toInt())

    val panelHeader = Color4b(0xE6000000.toInt())
    val panelBody = Color4b(0xCC000000.toInt())
    val settingsBody = Color4b(0x80000000.toInt())
    val input = Color4b(0x5C000000)
    val switchTrack = Color4b(0xFF737373.toInt())
    val switchTrackActive = Color4b(0xFF1D3166.toInt())
    val sliderTrack = Color4b(0xFF333333.toInt())
    val tag = Color4b(0xFFAAAAAA.toInt())

    const val RADIUS_SMALL = 3f
    const val RADIUS_CONTROL = 3f
    const val RADIUS_WINDOW = 5f
    const val SPACE_SMALL = 5f
    const val SPACE = 10f
    const val SPACE_LARGE = 15f
    const val TYPE_META = 0.82f
    const val TYPE_BODY = 0.92f
    const val TYPE_TITLE = 1f
}
