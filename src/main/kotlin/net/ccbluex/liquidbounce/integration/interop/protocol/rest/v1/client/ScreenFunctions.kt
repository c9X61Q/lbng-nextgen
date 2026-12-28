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
package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.screen.impl.CustomMinecraftScreen
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.utils.client.mc

// PUT /api/v1/client/hud-editor
private fun Route.putHudEditorState() = put("/hud-editor") {
    data class Request(val selected: Boolean)
    val selected = call.receive<Request>().selected

    withContext(Dispatchers.Main) {
        (mc.gui.screen() as? CustomStandaloneMinecraftScreen)?.hudEditorSelected = selected
    }
    call.respond(HttpStatusCode.NoContent)
}

private fun Route.putScreen() = put("/screen") {
    data class Request(val name: String)
    val name = call.receive<Request>().name
    if (!withContext(Dispatchers.Main) { ScreenManager.openFromMenu(name) }) {
        call.badRequest("Screen is unavailable")
    }
    call.respond(HttpStatusCode.NoContent)
}

private fun Route.postBasicMode() = post("/basic-mode") {
    withContext(Dispatchers.Main) { ScreenManager.useBasicMode() }
    call.respond(HttpStatusCode.NoContent)
}

private fun Route.putScreenEscape() = put("/screen/escape") {
    data class EscapeForm(val name: String, val keep: Boolean)
    val form = call.receive<EscapeForm>()
    withContext(Dispatchers.Main) {
        val screen = mc.gui.screen() as? CustomMinecraftScreen
        if (screen?.screenType?.routeName == form.name) screen.pageKeepsEscape = form.keep
    }
    call.respond(HttpStatusCode.NoContent)
}

internal fun Route.screenRoutes() {
    delete("/screen") {
        withContext(Dispatchers.Main) {
            (mc.gui.screen() as? CustomStandaloneMinecraftScreen)?.onClose()
        }
        call.respond(HttpStatusCode.NoContent)
    }
    putHudEditorState()
    putScreen()
    putScreenEscape()
    postBasicMode()
}
