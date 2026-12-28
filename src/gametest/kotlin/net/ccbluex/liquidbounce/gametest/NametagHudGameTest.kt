/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.hud.ClientHudElement
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.features.module.modules.render.nametags.ModuleNametags
import net.ccbluex.liquidbounce.features.module.modules.render.nametags.NametagTextFormatter
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.interfaces.EntityRenderStateAddition
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.world.entity.LivingEntity
import java.io.File
import javax.imageio.ImageIO

/** Checks the upstream named-mob label with and without the module enabled. */
class NametagHudGameTest : SingleplayerGameTest({
    val y = origin.y
    val name = "荒野旅人 Alex"
    val subject = "@e[tag=ui_preview,limit=1]"
    val notifications = client { ModuleHud.isDisplayed(ClientHudElement.NOTIFICATIONS) }
    val language = client { UILanguage.current }
    val scale = client { it.options.guiScale().get() }
    val modules = client { listOf(ModuleHud, ModuleNametags).associateWith { it.enabled } }

    fun capture(file: String) {
        val frame = ImageIO.read(context.takeScreenshot(file).toFile())
        val out = File("../../reports/hud/$file.png")
        out.parentFile.mkdirs()
        check(ImageIO.write(frame, "png", out) && frame.width > 0 && frame.height > 0)
    }

    try {
        run("time set noon")
        run("weather clear")
        run("difficulty easy")
        run("gamemode creative $playerName")
        run("""summon husk 0.5 $y 3.6 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[180f,0f],CustomName:"$name",CustomNameVisible:1b,Tags:["ui_preview"]}""")
        run("""summon villager 4.5 $y 8.5 {NoAI:1b,Silent:1b,Rotation:[155f,0f],CustomName:"村民 Lin",CustomNameVisible:1b}""")
        run("item replace entity $subject weapon.mainhand with minecraft:iron_axe")
        run("attribute $subject minecraft:max_health base set 14")
        run("data merge entity $subject {Health:14f}")
        run("tp $playerName 0.5 $y 0.5 0 7")
        context.input.resizeWindow(1080, 608)
        client {
            it.options.guiScale().set(2)
            UILanguage.set(UILanguageChoice.CHINESE)
            ModuleHud.setDisplayed(ClientHudElement.NOTIFICATIONS, false)
            ModuleNametags.enabled = true
            ModuleHud.enabled = true
        }
        ticks(50)
        client { it.gui.hud.chat.clearMessages(false) }
        ticks(8)
        val target = client { it.crosshairPickEntity as? LivingEntity }
        check(target != null && target.name.string == name) { "Expected the vanilla crosshair on the named target" }
        val state = client {
            EntityRenderState().apply { (this as EntityRenderStateAddition).`liquid_bounce$setEntity`(target) }
        }
        check(client { ModuleNametags.running && !ModuleNametags.shouldRenderVanillaNametag(state) })
        val text = client {
            buildString {
                NametagTextFormatter.format(target).accept { _, _, codePoint ->
                    appendCodePoint(codePoint)
                    true
                }
            }
        }
        check(name in text && "14 HP" in text) { "Expected the entity name and health in the label: $text" }
        capture("nametag-hud")

        client { ModuleNametags.enabled = false }
        ticks(8)
        check(client { ModuleNametags.shouldRenderVanillaNametag(state) })
        capture("nametag-hud-vanilla")
    } finally {
        client {
            modules.forEach { (module, enabled) -> module.enabled = enabled }
            ModuleHud.setDisplayed(ClientHudElement.NOTIFICATIONS, notifications)
            it.options.guiScale().set(scale)
            UILanguage.set(language)
        }
    }
})
