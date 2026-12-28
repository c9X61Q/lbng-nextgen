/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.hud.ClientHudElement
import net.ccbluex.liquidbounce.features.hud.HudBounds
import net.ccbluex.liquidbounce.features.module.ModuleManager.modulesConfig
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.utils.client.mc

private data class NativeHudUpdate(val nativeRenderer: Boolean?)
private data class HudWidgetUpdate(val shown: Boolean?, val x: Float?, val y: Float?, val scale: Float?)
internal data class HudWidget(val id: String, val label: String, val chinese: String, val shown: Boolean,
                              val x: Float, val y: Float, val scale: Float, val bounds: HudBounds)
internal data class NativeHud(
    val width: Float,
    val height: Float,
    val nativeRenderer: Boolean,
    val nativeRendererRequired: Boolean,
    val awaitingCompanion: Boolean,
    val widgets: List<HudWidget>,
)

internal fun Route.nativeHudRoutes() = route("/hud/native") {
    get {
        call.respond(withContext(Dispatchers.Main) { nativeHudSnapshot() })
    }

    post("/ready") {
        call.respond(HttpStatusCode.NoContent)
    }

    put {
        val update = call.receive<NativeHudUpdate>()
        val enabled = update.nativeRenderer ?: call.badRequest("Missing nativeRenderer")
        val state = withContext(Dispatchers.Main) {
            ModuleHud.nativeRenderer = enabled
            ConfigSystem.store(modulesConfig)
            nativeHudSnapshot()
        }
        call.respond(state)
    }

    put("/{widget}") {
        val id = call.parameters["widget"]
        val widget = ClientHudElement.entries.firstOrNull { it.label == id }
            ?: call.badRequest("Unknown native HUD widget")
        val update = call.receive<HudWidgetUpdate>()
        val shown = update.shown ?: call.badRequest("Missing shown")
        val x = update.x?.takeIf(::isValidPosition) ?: call.badRequest("Invalid x")
        val y = update.y?.takeIf(::isValidPosition) ?: call.badRequest("Invalid y")
        val scale = update.scale?.takeIf { it in 0.5f..2f } ?: call.badRequest("Invalid scale")
        val state = withContext(Dispatchers.Main) {
            ModuleHud.setDisplayed(widget, shown)
            widget.layout.setPosition(x, y)
            widget.layout.scale = scale
            ConfigSystem.store(modulesConfig)
            nativeHudSnapshot()
        }
        call.respond(state)
    }
}

private fun isValidPosition(value: Float) = value == -1f || value in 0f..1f

internal fun nativeHudSnapshot(awaitingCompanion: Boolean = false): NativeHud {
    val width = mc.window.guiScaledWidth.toFloat().coerceAtLeast(1f)
    val height = mc.window.guiScaledHeight.toFloat().coerceAtLeast(1f)
    val widgets = ClientHudElement.entries.map { element ->
        val layout = element.layout
        HudWidget(element.label, element.label, element.chinese, ModuleHud.isDisplayed(element),
            layout.xFraction, layout.yFraction, layout.scale, element.bounds(width, height))
    }
    val nativeRendererRequired = ClientInteropServer.isSkipping
    return NativeHud(width, height, nativeRendererRequired || ModuleHud.nativeRenderer,
        nativeRendererRequired, awaitingCompanion, widgets)
}
