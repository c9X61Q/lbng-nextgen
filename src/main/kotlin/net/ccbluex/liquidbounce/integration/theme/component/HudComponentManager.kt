/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.theme.component

import com.google.gson.JsonObject
import net.ccbluex.liquidbounce.config.gson.accessibleInteropGson
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.ComponentsUpdateEvent
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.integration.theme.component.components.WebHudComponent
import net.ccbluex.liquidbounce.utils.render.Alignment

internal class BundledHudComponent(
    private val name: String,
    private val description: String,
    private val enabled: Boolean,
    private val alignment: JsonObject,
    private val values: Array<JsonObject>?,
) {
    fun createComponent() = WebHudComponent(
        name, enabled, accessibleInteropGson.fromJson(alignment, Alignment::class.java),
        values = values ?: emptyArray(), description = description,
    )
}

internal object HudComponentManager {
    private val components get() = ModuleHud.themeComponents

    fun getComponents(id: String?) = if (id == ThemeManager.ID) components else emptyList()

    fun getComponent(id: String) = components.find { it.id.toString() == id }

    fun getComponentCatalog(id: String) = getComponents(id).map { component ->
        CatalogEntry(component.name, component.componentDescription, component.id.toString(), true, !component.enabled)
    }

    fun addComponent(id: String) = getComponent(id)?.takeUnless { it.enabled }?.apply { enabled = true }

    fun bringComponentToFront(component: HudComponent): Int {
        component.zIndex = (components.maxOfOrNull { it.zIndex } ?: 0) + 1
        return component.zIndex
    }

    fun updateComponents() = EventManager.callEvent(ComponentsUpdateEvent(ThemeManager.ID, components))

    data class CatalogEntry(
        val name: String,
        val description: String,
        val id: String,
        val singleton: Boolean,
        val canAdd: Boolean,
    )
}
