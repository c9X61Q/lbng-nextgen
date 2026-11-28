/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.lang

import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The two shipped languages have to cover the same keys.
 *
 * English is the source of truth: a key added there is a sentence the client can print. When the Chinese file does not
 * carry it, [ClientLanguage] falls back to English, so a Chinese client shows one English sentence inside an otherwise
 * Chinese window - which reads as a bug, and is invisible to anyone testing in English. This test is the only thing
 * that notices.
 */
class ClientLanguageParityTest {

    private fun load(code: String): Map<String, String> {
        val stream = requireNotNull(javaClass.getResourceAsStream("/resources/liquidbounce/lang/$code.json")) {
            "the shipped language file $code.json is missing"
        }
        return stream.use { input ->
            JsonParser.parseReader(input.reader()).asJsonObject.entrySet()
                .associate { (key, value) -> key to value.asString }
        }
    }

    @Test
    fun `chinese covers every english key`() {
        val english = load("en_us")
        val chinese = load("zh_cn")

        val missing = english.keys.filterNot { it in chinese }.sorted()

        assertEquals(emptyList(), missing, "these keys have no Chinese translation")
    }

    @Test
    fun `no chinese entry is left in plain english`() {
        // A copied English sentence is the other half of the same failure: the key is present, the translation is not.
        // A single token is a proper name or a placeholder ("Guilded", "%s") and is legitimately the same in both
        // languages; sentence has several words, and an untranslated one always does.
        val chinese = load("zh_cn")
        val english = load("en_us")
        val han = Regex("[\\u4E00-\\u9FFF]")
        val copied = chinese.filter { (key, value) ->
            value == english[key] && !han.containsMatchIn(value) && letterWords(value) >= 2
        }

        assertTrue(copied.isEmpty(), "these entries were copied from English: ${copied.keys.sorted()}")
    }

    /** How many whitespace-separated words of [value] contain a letter. */
    private fun letterWords(value: String): Int =
        value.split(Regex("\\s+")).count { word -> word.any { it.isLetter() } }
}
