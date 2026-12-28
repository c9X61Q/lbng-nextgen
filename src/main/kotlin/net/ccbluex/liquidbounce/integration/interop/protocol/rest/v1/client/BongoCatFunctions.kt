/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.FileDialogMode
import net.ccbluex.liquidbounce.features.hud.live2d.BongoCatModelImport
import net.ccbluex.liquidbounce.features.module.ModuleManager.modulesConfig
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.utils.client.mc
import java.nio.file.Path

internal fun Route.bongoCatRoutes() = route("/bongocat") {
    post("/import") { modelImportLock.withLock { call.importBongoCatModel() } }
    get("/frame") {
        val after = call.request.queryParameters["after"]?.toIntOrNull()
        val data = withContext(Dispatchers.Main) { ModuleDeskPet.webFrame(after) }
        if (data == null) call.respond(HttpStatusCode.NoContent) else call.respondBytes(data)
    }
    get("/model/{id}") {
        val id = call.parameters["id"]?.toIntOrNull()
        val asset = withContext(Dispatchers.Main) { ModuleDeskPet.webAsset() }
        if (asset == null || asset.web.id != id) call.respond(HttpStatusCode.NotFound)
        else call.respond(asset.web.description)
    }
    get("/atlas/{id}") {
        val id = call.parameters["id"]?.toIntOrNull()
        val asset = withContext(Dispatchers.Main) { ModuleDeskPet.webAsset() }
        if (asset == null || asset.web.id != id) call.respond(HttpStatusCode.NotFound)
        else call.respondBytes(asset.atlasPng, ContentType.Image.PNG)
    }
    post("/ready") {
        val id = call.request.queryParameters["model"]?.toIntOrNull()
        withContext(Dispatchers.Main) { ModuleDeskPet.hudReady(id) }
        call.respond(HttpStatusCode.NoContent)
    }
    get("/layout") {
        val layout = withContext(Dispatchers.Main) {
            if (ModuleDeskPet.enabled) {
                val width = mc.window.guiScaledWidth.toFloat()
                val height = mc.window.guiScaledHeight.toFloat()
                mapOf("rect" to ModuleDeskPet.screenRect(width, height), "width" to width, "height" to height)
            } else null
        }
        if (layout == null) call.respond(HttpStatusCode.NoContent) else call.respond(layout)
    }
    post("/layout") {
        val change = call.receive<BongoCatPosition>()
        withContext(Dispatchers.Main) {
            val editor = mc.gui.screen() as? CustomStandaloneMinecraftScreen
            if (editor?.hudEditorSelected != true) call.badRequest("HUD editor closed")
            if (change.reset) {
                ModuleDeskPet.resetPosition()
            } else {
                val x = change.x?.takeIf(Float::isFinite) ?: call.badRequest("Invalid horizontal position")
                val y = change.y?.takeIf(Float::isFinite) ?: call.badRequest("Invalid vertical position")
                ModuleDeskPet.movePet(x, y, mc.window.guiScaledWidth.toFloat(), mc.window.guiScaledHeight.toFloat())
            }
            ConfigSystem.store(modulesConfig)
        }
        call.respond(HttpStatusCode.NoContent)
    }
}

private val modelImportLock = Mutex()

private suspend fun ApplicationCall.importBongoCatModel() {
    val mode = if (request.queryParameters["source"] == "folder") FileDialogMode.OPEN_DIRECTORY
        else FileDialogMode.OPEN_FILE
    val dialog = withContext(Dispatchers.Main) {
        val screen = mc.gui.screen() as? CustomStandaloneMinecraftScreen
        if (screen == null || screen.isMenu) badRequest("ClickGUI closed")
        mode.selectFiles(listOf("zip"))
    }
    val source = dialog.await().firstOrNull()
    if (source == null) {
        respond(BongoCatImportResult(null))
        return
    }
    val installed = withContext(Dispatchers.IO) {
        runCatching { BongoCatModelImport.install(Path.of(source), ModuleDeskPet.modelDirectory) }
    }.getOrElse { error -> badRequest(error.message ?: "Cannot import this model") }
    val selected = withContext(Dispatchers.Main) {
        ModuleDeskPet.selectImportedModel(installed)?.also { ConfigSystem.store(modulesConfig) }
    }
    if (selected == null) {
        withContext(Dispatchers.IO) { BongoCatModelImport.remove(installed) }
        badRequest("The model could not be loaded")
    }
    respond(BongoCatImportResult(selected))
}

private data class BongoCatPosition(val x: Float?, val y: Float?, val reset: Boolean)
private data class BongoCatImportResult(val name: String?)
