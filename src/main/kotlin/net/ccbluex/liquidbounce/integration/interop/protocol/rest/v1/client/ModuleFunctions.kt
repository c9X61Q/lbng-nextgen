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

import com.google.gson.JsonObject
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.autoconfig.AutoConfig
import net.ccbluex.liquidbounce.config.gson.interopGson
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.ModuleManager.modulesConfig
import net.ccbluex.liquidbounce.integration.interop.ClientInteropServer
import net.ccbluex.liquidbounce.integration.interop.badRequest
import net.ccbluex.liquidbounce.integration.interop.forbidden
import net.ccbluex.liquidbounce.integration.screen.nativeui.chineseDisplayName
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc

private fun ClientModule.toJsonObject() = JsonObject().apply {
    addProperty("name", name)
    if (mc.options.languageCode.startsWith("zh")) addProperty("displayName", chineseDisplayName(name))
    addProperty("action", disableActivation)
    addProperty("category", category.tag)
    add("keyBind", interopGson.toJsonTree(bind))
    addProperty("enabled", enabled)
    addProperty("description", description.get())
    addProperty("tag", this@toJsonObject.tag)
    addProperty("hidden", hidden)
    add("aliases", interopGson.toJsonTree(aliases))
}

// GET /api/v1/client/modules
private fun Route.getModules() = get {
    call.respond(ModuleManager.map { it.toJsonObject() })
}

// GET /api/v1/client/module/{name}
private fun Route.getModule() = get("/module/{name}") {
    val name = call.parameters["name"] ?: call.forbidden("Module not found")
    val module = ModuleManager[name] ?: call.forbidden("Module not found")

    call.respond(module.toJsonObject())
}

// GET /api/v1/client/modules/settings
private fun Route.getSettings() = get {
    val name = call.queryParameters["name"] ?: call.badRequest("Missing parameter 'name'")
    val module = ModuleManager[name] ?: call.forbidden("Module '$name' not found")
    val settings = ConfigSystem.serializeValueGroup(module, gson = interopGson)
    if (mc.options.languageCode.startsWith("zh")) settings.localizeFields()
    call.respond(settings)
}

private fun JsonObject.localizeFields() {
    for (element in get("value")?.takeIf { it.isJsonArray }?.asJsonArray ?: return) {
        if (!element.isJsonObject) continue
        val field = element.asJsonObject
        field.addProperty("displayName", chineseDisplayName(field["name"].asString))
        when (field["valueType"]?.asString) {
            "TOGGLEABLE", "CONFIGURABLE" -> field.localizeFields()
            "CHOOSE" -> {
                val labels = JsonObject()
                field.getAsJsonArray("choices")?.forEach { choice ->
                    labels.addProperty(choice.asString, chineseDisplayName(choice.asString))
                }
                field.add("choiceLabels", labels)
            }
        }
    }
}

// Only reset editable parameters. Keep the module's active state, key binding and HUD visibility.
private fun Route.resetSettings() = delete {
    val name = call.queryParameters["name"] ?: call.badRequest("Missing parameter 'name'")
    val module = ModuleManager[name] ?: call.forbidden("Module '$name' not found")
    withContext(Dispatchers.Main) {
        module.inner.filter {
            !it.notAnOption && it.visibleCondition.asBoolean && it !== module.bindValue && it.name != "Hidden"
        }.forEach { it.restore() }
        ConfigSystem.store(modulesConfig)
    }
    call.respond(HttpStatusCode.NoContent)
}

// PUT /api/v1/client/modules/settings
private fun Route.putSettings() = put {
    val name = call.queryParameters["name"] ?: call.badRequest("Missing parameter 'name'")
    val module = ModuleManager[name] ?: call.forbidden("Module '$name' not found")
    val request = call.receiveText()
    withContext(Dispatchers.Main) {
        ConfigSystem.deserializeValueGroup(module, request)
        ConfigSystem.store(modulesConfig)
    }
    call.respond(HttpStatusCode.NoContent)
}

// POST /api/v1/client/modules/panic
private fun Route.postPanic() = post("/panic") {
    withContext(Dispatchers.Main) {
        AutoConfig.withLoading {
            runCatching {
                for (module in ModuleManager) {
                    if (module.category == ModuleCategories.RENDER) {
                        continue
                    }

                    module.enabled = false
                }

                ConfigSystem.store(modulesConfig)
            }.onFailure {
                logger.error("Failed to panic disable modules", it)
            }
        }
    }

    call.respond(HttpStatusCode.NoContent)
}

@JvmRecord
private data class ModuleRequest(val name: String) {
    suspend fun handle(call: ApplicationCall) {
        val module = ModuleManager[this.name] ?: call.forbidden("Module '${this.name}' not found")
        val supposedNew = call.request.httpMethod == HttpMethod.Put ||
            (call.request.httpMethod == HttpMethod.Post && !module.enabled)
        if (module.enabled == supposedNew) {
            call.forbidden("${this.name} already ${if (supposedNew) "enabled" else "disabled"}")
        }
        withContext(Dispatchers.Main) {
            try {
                module.enabled = supposedNew
                ConfigSystem.store(modulesConfig)
            } catch (e: Exception) {
                logger.error("Failed to toggle module ${this@ModuleRequest.name}", e)
            }
        }
        call.respond(HttpStatusCode.NoContent)
    }
}

// GET /api/v1/client/modules/categories
private fun Route.getCategories() = get("/categories") {
    call.respond(
        ModuleCategories.entries.map { category ->
            JsonObject().apply {
                addProperty("name", category.tag)
                addProperty("icon", category.icon?.let { "${ClientInteropServer.url}/api/v1/client/resource?id=$it" })
            }
        }
    )
}

internal fun Route.moduleRoutes() {
    route("/modules") {
        getModules()
        getCategories()
        route("/toggle") {
            put { call.receive<ModuleRequest>().handle(call) }
            delete { call.receive<ModuleRequest>().handle(call) }
            post { call.receive<ModuleRequest>().handle(call) }
        }
        route("/settings") {
            getSettings()
            putSettings()
            resetSettings()
        }
        postPanic()
    }
    getModule()
}
