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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * English identifiers are the client's API, not its labels.
 *
 * The module registry, the config files and the commands all speak `KillAura` and `AttackCooldown`. Only a drawn label
 * may become Chinese, and it has to stay derived from that identifier so a module name never needs a second key that
 * can drift away from it.
 */
class DisplayNamesTest {

    private lateinit var original: UILanguageChoice

    @BeforeTest
    fun useChinese() {
        MinecraftBootstrap.ensureInitialized()
        original = UILanguage.current
        UILanguage.set(UILanguageChoice.CHINESE)
    }

    @AfterTest
    fun restoreLanguage() {
        UILanguage.set(original)
    }

    @Test
    fun `module names are translated without touching their identifier`() {
        assertEquals("杀戮光环", moduleDisplayName("KillAura"))
        assertEquals("自动搭路", moduleDisplayName("Scaffold"))
        assertEquals("目标界面", moduleDisplayName("TargetHUD"))
    }

    @Test
    fun `setting names are translated from their identifier`() {
        assertEquals("攻击冷却", valueDisplayName("AttackCooldown"))
        assertEquals("范围", valueDisplayName("Range"))
        assertEquals("仅在地面", valueDisplayName("OnlyOnGround"))
    }

    @Test
    fun `choice tags are translated but brands survive`() {
        assertEquals("数据包", optionDisplayName("Packet"))
        assertEquals("平滑", optionDisplayName("Smooth"))
        assertEquals("Hypixel", optionDisplayName("Hypixel"))
    }

    @Test
    fun `unknown identifiers fall back to their own name instead of a broken compound`() {
        assertEquals("Acme", optionDisplayName("Acme"))
    }

    @Test
    fun `English leaves every identifier alone`() {
        UILanguage.set(UILanguageChoice.ENGLISH)

        assertEquals("KillAura", moduleDisplayName("KillAura"))
        assertEquals("AttackCooldown", valueDisplayName("AttackCooldown"))
        assertEquals("Packet", optionDisplayName("Packet"))
    }
}
