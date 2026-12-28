/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import com.google.gson.JsonPrimitive
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.screen.GameSettings
import net.ccbluex.liquidbounce.integration.screen.impl.GameOptionsScreen
import net.ccbluex.liquidbounce.utils.client.mc

private data class ChangeRequest(val category: String, val id: String, val value: JsonPrimitive)
private data class OpenRequest(val category: String, val id: String)

internal fun Route.gameSettingsRoutes() = route("/game-settings") {
    get {
        val state = withContext(Dispatchers.Main) { activeSettings()?.let(GameSettings::snapshot) }
        if (state == null) call.badRequest("Game settings are unavailable") else call.respond(state)
    }
    put {
        val request = call.receive<ChangeRequest>()
        val state = withContext(Dispatchers.Main) {
            val screen = activeSettings() ?: return@withContext null
            if (!GameSettings.update(request.category, request.id, request.value)) return@withContext null
            GameSettings.snapshot(screen)
        }
        if (state == null) call.badRequest("Invalid game setting") else call.respond(state)
    }
    post("/open") {
        val request = call.receive<OpenRequest>()
        val opened = withContext(Dispatchers.Main) {
            val screen = activeSettings() ?: return@withContext false
            GameSettings.open(screen, request.category, request.id)
        }
        if (!opened) call.badRequest("Game settings page is unavailable") else call.respond(HttpStatusCode.NoContent)
    }
    delete {
        withContext(Dispatchers.Main) { activeSettings()?.onClose() }
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun activeSettings() = mc.gui.screen() as? GameOptionsScreen
