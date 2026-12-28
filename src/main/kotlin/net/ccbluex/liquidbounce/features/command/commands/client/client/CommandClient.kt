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

package net.ccbluex.liquidbounce.features.command.commands.client.client

import com.mojang.brigadier.CommandDispatcher
import net.ccbluex.liquidbounce.features.command.CommandRegistrar
import net.ccbluex.liquidbounce.features.command.brigadier.ClientCommandSource
import net.ccbluex.liquidbounce.features.command.brigadier.register
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.copyable
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.network.chat.Component

/**
 * Client Command
 *
 * Provides subcommands for client management.
 */
object CommandClient : CommandRegistrar {

    /**
     * Registers the client command with a variety of subcommands.
     */
    override fun register(dispatcher: CommandDispatcher<ClientCommandSource>) {
        dispatcher.register("client") {
            with(CommandClientInfoSubcommand) { info() }
            with(CommandClientLanguageSubcommand) { language() }
            with(CommandClientPrefixSubcommand) { prefix() }
            with(CommandClientDestructSubcommand) { destruct() }
            with(CommandClientAccountSubcommand) { account() }
            with(CommandClientCosmeticsSubcommand) { cosmetics() }
            with(CommandClientConfigSubcommand) { config() }
            literal("companion") {
                exec {
                    val chinese = mc.options.languageCode.startsWith("zh")
                    if (ClientInteropServer.isSkipping) {
                        chat(Component.literal(if (chinese) "本机 Web 接口已禁用。" else "The local web interface is disabled."))
                        return@exec 0
                    }

                    val url = ThemeManager.companionUrl()
                    mc.keyboardHandler.clipboard = url
                    val message = if (chinese) "已复制伴生页面地址，请在这台设备的浏览器中打开。"
                        else "Companion link copied. Open it in a browser on this device."
                    chat(Component.literal(message).copyable(url))
                    1
                }
            }
        }
    }

}
