/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.theme

import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.interop.middleware.AuthConfig
import net.ccbluex.liquidbounce.integration.screen.CustomScreenType
import net.ccbluex.liquidbounce.integration.theme.component.BundledHudComponent

internal object ThemeManager {
    const val ID = "liquidbounce"
    const val ROUTE = "/resource/liquidbounce"
    const val RESOURCES = "resources/liquidbounce/themes/liquidbounce"

    fun pageUrl(screen: CustomScreenType): String =
        "${ClientInteropServer.url}$ROUTE/?${AuthConfig.AUTH_CODE_PARAM}=${ClientInteropServer.AUTH_CODE}" +
            "#/${screen.routeName}?static"

    fun companionUrl(): String = "${ClientInteropServer.url}$ROUTE/?" +
        "${AuthConfig.AUTH_CODE_PARAM}=${ClientInteropServer.AUTH_CODE}#/companion"

    fun load() {
        val components = ValueGroup("UpstreamComponents")
        for (name in listOf("arraylist", "keybinds", "notifications", "targethud")) {
            val stream = checkNotNull(javaClass.getResourceAsStream("/$RESOURCES/components/$name.json"))
            val definition = stream.bufferedReader().use {
                interopGson.fromJson(it, BundledHudComponent::class.java)
            }
            components.tree(definition.createComponent())
        }
        ModuleHud.registerThemeComponents(components)
    }
}
