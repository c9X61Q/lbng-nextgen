/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen

import com.mojang.realmsclient.RealmsMainScreen
import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.GameRenderTaskQueueEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.integration.backend.browser.IntegrationBrowserSettings
import net.ccbluex.liquidbounce.integration.screen.impl.AndroidTitleScreen
import net.ccbluex.liquidbounce.integration.screen.impl.CustomMinecraftScreen
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.utils.client.clientLogger
import net.ccbluex.liquidbounce.utils.client.env
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.usesViaFabricPlus
import net.ccbluex.liquidbounce.utils.client.vfp.VfpCompatibility
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen

internal object ScreenManager : EventListener {
    val browserSettings = IntegrationBrowserSettings(0, ModuleClickGui::invalidate)
    private val logger = clientLogger("ScreenManager")
    private var basicMode = env("LB_UI_BASIC_MODE", "net.ccbluex.liquidbounce.ui.basicMode")?.toBoolean() ?: false
    private var androidTitleFallback = false

    private fun replaceTitleScreen() {
        if (basicMode || !LiquidBounce.isInitialized || mc.gui.screen() !is TitleScreen) {
            return
        }
        runCatching {
            val screen = when {
                androidTitleFallback -> AndroidTitleScreen()
                BrowserBackendManager.isInitialized && !ClientInteropServer.isSkipping ->
                    CustomStandaloneMinecraftScreen(screenType = CustomScreenType.TITLE)
                else -> return
            }
            mc.gui.setScreen(screen)
        }.onFailure { menuLoadFailed() }
    }

    fun useBasicMode() {
        basicMode = true
        mc.gui.setScreen(TitleScreen())
    }

    fun useAndroidTitleFallback() {
        androidTitleFallback = true
    }

    fun openFromMenu(name: String): Boolean {
        return when (val current = mc.gui.screen()) {
            is CustomStandaloneMinecraftScreen -> current.isMenu && openFromMenu(name, TitleScreen())
            else -> false
        }
    }

    fun openFromMenu(name: String, parent: Screen): Boolean {
        val next = when (name) {
            "title" -> parent
            "singleplayer" -> SelectWorldScreen(parent)
            "create_world" -> {
                CreateWorldScreen.openFresh(mc) { mc.gui.setScreen(parent) }
                return true
            }
            "multiplayer" -> if (mc.options.skipMultiplayerWarning) {
                JoinMultiplayerScreen(parent)
            } else {
                SafetyScreen(parent)
            }
            "multiplayer_realms" -> RealmsMainScreen(parent)
            "options" -> OptionsScreen(parent, mc.options)
            "viafabricplus_protocol_selection" -> {
                if (!usesViaFabricPlus) return false
                VfpCompatibility.INSTANCE.unsafeOpenVfpProtocolSelection(parent)
                return true
            }
            "clickgui" -> CustomStandaloneMinecraftScreen(parent = parent)
            "altmanager" -> CustomStandaloneMinecraftScreen(screenType = CustomScreenType.ALT_MANAGER, parent = parent)
            "proxymanager" -> CustomStandaloneMinecraftScreen(
                screenType = CustomScreenType.PROXY_MANAGER, parent = parent,
            )
            else -> return false
        }
        mc.gui.setScreen(next)
        return true
    }

    fun menuLoadFailed() {
        logger.warn("LiquidBounce menu did not load. Opening Minecraft's menu for this session.")
        useBasicMode()
    }

    @Suppress("unused")
    private val textInputHandler = handler<GameRenderTaskQueueEvent> {
        replaceTitleScreen()
        val textInput = mc.textInputManager()
        if (mc.gui.screen() is CustomMinecraftScreen) {
            textInput.startTextInput(this)
        } else {
            textInput.stopTextInput(this)
        }
    }
}
