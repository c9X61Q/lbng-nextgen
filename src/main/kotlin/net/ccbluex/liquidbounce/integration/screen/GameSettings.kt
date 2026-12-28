/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.integration.screen

import com.google.gson.JsonPrimitive
import net.ccbluex.liquidbounce.integration.screen.impl.GameOptionsScreen
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.GraphicsPreset
import net.minecraft.client.OptionInstance
import net.minecraft.client.Options
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen
import net.minecraft.client.gui.screens.options.ChatOptionsScreen
import net.minecraft.client.gui.screens.options.LanguageSelectScreen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.gui.screens.options.SkinCustomizationScreen
import net.minecraft.client.gui.screens.options.SoundOptionsScreen
import net.minecraft.client.gui.screens.options.VideoSettingsScreen
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen
import net.minecraft.client.gui.screens.packs.PackSelectionScreen
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundSource
import kotlin.math.roundToInt

internal object GameSettings {
    private val options get() = mc.options

    data class Snapshot(val category: String, val language: String, val pages: List<Page>)
    data class Page(val id: String, val label: String, val groups: List<Group>)
    data class Group(val label: String, val rows: List<Row>)
    data class Choice(val value: String, val label: String)
    data class Range(val min: Int, val max: Int, val step: Int = 1, val suffix: String = "")
    data class Row(
        val id: String,
        val label: String,
        val kind: String,
        val value: JsonPrimitive? = null,
        val choices: List<Choice> = emptyList(),
        val range: Range? = null,
        val detail: String? = null,
    )

    private data class Setting(
        val row: Row,
        val update: (JsonPrimitive) -> Boolean = { false },
        val open: ((Screen) -> Screen)? = null,
    )

    private data class Section(val label: String, val settings: List<Setting>)

    private enum class Category(val id: String, val labelKey: String) {
        GENERAL("general", "options.title"), VIDEO("video", "options.video"), SOUND("sound", "options.sounds"),
        CONTROLS("controls", "options.controls"), LANGUAGE("language", "options.language"),
        PACKS("packs", "options.resourcepack"), CHAT("chat", "options.chat"), ACCESS("access", "options.accessibility"),
    }

    fun snapshot(screen: GameOptionsScreen) = Snapshot(screen.category, options.languageCode, Category.entries.map {
        Page(it.id, text(it.labelKey).trimEnd('.', '…'), sections(it).map { group ->
            Group(group.label, group.settings.map(Setting::row))
        })
    })

    fun update(category: String, id: String, value: JsonPrimitive): Boolean {
        if (find(category, id)?.update?.invoke(value) != true) return false
        options.save()
        return true
    }

    fun open(screen: GameOptionsScreen, category: String, id: String): Boolean {
        val factory = find(category, id)?.open ?: return false
        screen.category = category
        mc.gui.setScreen(factory(screen))
        return true
    }

    private fun find(category: String, id: String): Setting? = Category.entries.find { it.id == category }
        ?.let(::sections)?.flatMap(Section::settings)?.find { it.row.id == id }

    private fun sections(category: Category) = when (category) {
        Category.GENERAL -> listOf(Section("", listOf(
            integer("fov", options.fov(), suffix = "°"),
            toggle("bobView", options.bobView()),
            action("skin", text("options.skinCustomisation")) { SkinCustomizationScreen(it, options) },
            action("vanilla", bilingual("原版设置", "Minecraft options")) { OptionsScreen(it, options) },
        )))
        Category.VIDEO -> video()
        Category.SOUND -> sound()
        Category.CONTROLS -> controls()
        Category.LANGUAGE -> language()
        Category.PACKS -> packs()
        Category.CHAT -> chat()
        Category.ACCESS -> accessibility()
    }

    private fun video(): List<Section> {
        val guiScale = options.guiScale()
        val allowedScales = guiScale.values() as OptionInstance.IntRangeBase
        val preset = options.graphicsPreset()
        val presets = listOf(GraphicsPreset.FAST, GraphicsPreset.FANCY, preset.get()).distinct()
        return listOf(
            Section(bilingual("显示", "Display"), listOf(
                toggle("fullscreen", options.fullscreen()),
                choice("guiScale", guiScale, (allowedScales.minInclusive()..allowedScales.maxInclusive()).toList(),
                    label = { if (it == 0) text("options.guiScale.auto") else it.toString() }),
                percent("gamma", options.gamma()),
            )),
            Section(bilingual("渲染与性能", "Rendering & performance"), listOf(
                choice("graphicsPreset", preset, presets, { text(it.key) }, ::applyGraphicsPreset),
                integer("renderDistance", options.renderDistance(), suffix = bilingual(" 区块", " chunks")),
                integer("simulationDistance", options.simulationDistance(), suffix = bilingual(" 区块", " chunks")),
                toggle("vsync", options.enableVsync()),
                integer("framerate", options.framerateLimit(), Range(10, Options.UNLIMITED_FRAMERATE_CUTOFF, 10, " fps")),
                action("advancedVideo", bilingual("高级视频设置", "Advanced video settings")) {
                    VideoSettingsScreen(it, mc, options)
                },
            )),
        )
    }

    private fun applyGraphicsPreset(preset: GraphicsPreset) {
        if (options.graphicsPreset().get() == preset) return
        options.graphicsPreset().set(preset)
        mc.updateMaxMipLevel(options.mipmapLevels().get())
        mc.delayTextureReload()
    }

    private fun sound() = listOf(
        Section(bilingual("音量", "Volume"), SoundSource.entries.map { source ->
            percent(source.name, options.getSoundSourceOptionInstance(source))
        }),
        Section("", listOf(
            toggle("subtitles", options.showSubtitles()),
            toggle("directional", options.directionalAudio()),
            action("advancedSound", bilingual("高级声音设置", "Advanced sound settings")) { SoundOptionsScreen(it, options) },
        )),
    )

    private fun controls() = listOf(Section("", listOf(
        percent("sensitivity", options.sensitivity(), max = 200),
        toggle("invertX", options.invertMouseX()),
        toggle("invertY", options.invertMouseY()),
        toggle("autoJump", options.autoJump()),
        integer("sprintWindow", options.sprintWindow()),
        action("keybinds", text("controls.keybinds")) { KeyBindsScreen(it, options) },
    )))

    private fun language() = listOf(Section("", listOf(
        action("pickLanguage", text("options.language"),
            mc.languageManager.languages[mc.languageManager.selected]?.toComponent()?.string) {
            LanguageSelectScreen(it, options, mc.languageManager)
        },
        toggle("unicode", options.forceUnicodeFont()),
        toggle("japaneseGlyphs", options.japaneseGlyphVariants()),
    )))

    private fun packs() = listOf(Section("", listOf(
        action("editPacks", bilingual("管理资源包", "Manage resource packs")) { parent ->
            PackSelectionScreen(mc.resourcePackRepository, { repository ->
                options.updateResourcePacks(repository)
                mc.gui.setScreen(parent)
            }, mc.resourcePackDirectory, Component.translatable("resourcePack.title"))
        },
    )), Section(bilingual("已启用", "Active"), mc.resourcePackRepository.selectedPacks.reversed().map { pack ->
        Setting(Row(pack.id, pack.title.string, "info"))
    }))

    private fun chat() = listOf(Section("", listOf(
        toggle("colors", options.chatColors()),
        toggle("links", options.chatLinks()),
        toggle("linksPrompt", options.chatLinksPrompt()),
        toggle("suggestions", options.autoSuggestions()),
        toggle("drafts", options.saveChatDrafts()),
        percent("opacity", options.chatOpacity()),
        percent("scale", options.chatScale()),
        action("advancedChat", bilingual("高级聊天设置", "Advanced chat settings")) { ChatOptionsScreen(it, options) },
    )))

    private fun accessibility() = listOf(Section("", listOf(
        toggle("subtitles", options.showSubtitles()),
        toggle("highContrast", options.highContrast()),
        toggle("hideLightning", options.hideLightningFlash()),
        toggle("narratorHotkey", options.narratorHotkey()),
        percent("darkness", options.darknessEffectScale()),
        percent("damageTilt", options.damageTiltStrength()),
        integer("blur", options.menuBackgroundBlurriness()),
        action("advancedAccess", bilingual("高级辅助功能", "Advanced accessibility settings")) {
            AccessibilityOptionsScreen(it, options)
        },
    )))

    private fun action(id: String, label: String, detail: String? = null, factory: (Screen) -> Screen) =
        Setting(Row(id, label.trimEnd('.', '…'), "action", detail = detail), open = factory)

    private fun toggle(id: String, option: OptionInstance<Boolean>) =
        Setting(Row(id, option.toString(), "toggle", JsonPrimitive(option.get())), update = { value ->
            if (value.isBoolean) {
                option.set(value.asBoolean)
                true
            } else {
                false
            }
        })

    private fun integer(id: String, option: OptionInstance<Int>, range: Range? = null, suffix: String = ""): Setting {
        val limits = range ?: (option.values() as OptionInstance.IntRangeBase).let {
            Range(it.minInclusive(), it.maxInclusive(), suffix = suffix)
        }
        return slider(id, option.toString(), option.get(), limits) { option.set(it) }
    }

    private fun percent(id: String, option: OptionInstance<Double>, max: Int = 100) =
        slider(id, option.toString(), (option.get() * max).roundToInt(), Range(0, max, suffix = "%")) {
            option.set(it.toDouble() / max)
        }

    private fun slider(id: String, label: String, current: Int, range: Range, setter: (Int) -> Unit) =
        Setting(Row(id, label, "range", JsonPrimitive(current), range = range), update = { value ->
            val number = if (value.isNumber) value.asString.toIntOrNull() else null
            if (number == null || number !in range.min..range.max || (number - range.min) % range.step != 0) {
                false
            } else {
                setter(number)
                true
            }
        })

    private fun <T : Any> choice(
        id: String,
        option: OptionInstance<T>,
        allowed: List<T>,
        label: (T) -> String,
        setter: (T) -> Unit = option::set,
    ) = Setting(Row(id, option.toString(), "select", JsonPrimitive(option.get().toString()),
        allowed.map { Choice(it.toString(), label(it)) }), update = { value ->
        val chosen = allowed.find { value.isString && it.toString() == value.asString }
        if (chosen == null) false else {
            setter(chosen)
            true
        }
    })

    private fun text(key: String) = Component.translatable(key).string

    private fun bilingual(chinese: String, english: String) =
        if (options.languageCode.startsWith("zh")) chinese else english
}
