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

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The interface's language table, checked as a table.
 *
 * A missing translation is invisible in the English build and only shows up as one English word on a Chinese screen,
 * which is what makes it worth a test rather than a reading pass: every entry has to differ between the two languages,
 * and every category the client ships has to have a name.
 */
class UILanguageTest {

    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `every string is actually translated`() {
        val untranslated = Strings.entries.filter { it.english == it.chinese }
        assertEquals(emptyList(), untranslated.map { it.name }, "these entries are the same in both languages")
    }

    @Test
    fun `no chinese entry is left in english`() {
        // A copied English sentence is the other half of the same failure: text present, translation absent.
        val latin = Regex("[A-Za-z]{3,}")
        val copied = Strings.entries.filter { entry ->
            entry.chinese.any { it.code in 0x4E00..0x9FFF }.not() && latin.containsMatchIn(entry.chinese)
        }
        assertEquals(emptyList(), copied.map { it.name to it.chinese }, "these entries have no Chinese text")
    }

    @Test
    fun `every built-in category has a name in each language`() {
        val tags = listOf("Combat", "Movement", "Player", "World", "Render", "Misc", "Exploit", "Fun")
        val original = UILanguage.current
        try {
            for (language in UILanguageChoice.entries) {
                UILanguage.set(language)
                for (tag in tags) {
                    assertEquals(language.text(categoryStringFor(tag)), categoryName(tag), "$tag in $language")
                }
            }
        } finally {
            UILanguage.set(original)
        }
    }

    @Test
    fun `a category the table does not know keeps its own name`() {
        assertEquals("Addon", categoryName("Addon"))
    }

    /** The entry the table maps [tag] to, so the assertion above compares against the table and not a literal. */
    private fun categoryStringFor(tag: String): Strings = when (tag) {
        "Combat" -> Strings.CAT_COMBAT
        "Movement" -> Strings.CAT_MOVEMENT
        "Player" -> Strings.CAT_PLAYER
        "World" -> Strings.CAT_WORLD
        "Render" -> Strings.CAT_RENDER
        "Misc" -> Strings.CAT_MISC
        "Exploit" -> Strings.CAT_EXPLOIT
        "Fun" -> Strings.CAT_FUN
        else -> error("no entry for $tag")
    }
}
