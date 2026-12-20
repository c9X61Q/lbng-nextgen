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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.addon.AddonApi

/**
 * The language of the native interface, as a choice the player makes in the interface itself.
 *
 * The client already has a translation system, but it is keyed for chat messages and commands - a screen draws literal
 * labels, and those labels have to be readable in the language the player picked without a second translation file per
 * string. A small table over the labels the native surfaces draw is the smallest thing that does that, and it keeps the
 * English wording in one place instead of scattered through the painters.
 *
 * It is its own value group rather than a value of the ClickGUI because the HUD reads it too: switching the language in
 * the ClickGUI changes the array list, keybinds and notifications in the same frame.
 */
@AddonApi
object UILanguage : ValueGroup("Interface") {

    private val languageValue = enumChoice("Language", UILanguageChoice.ENGLISH)

    val current: UILanguageChoice get() = languageValue.get()

    fun set(choice: UILanguageChoice) {
        languageValue.set(choice)
    }

    /** `s` for the current language. */
    fun t(s: Strings): String = current.text(s)
}

/** The two languages the native interface is written in. */
@AddonApi
enum class UILanguageChoice(override val tag: String) : Tagged {
    ENGLISH("English"),
    CHINESE("中文");

    /** The label a card writes, in the language itself rather than in the one that is currently active. */
    val label: String get() = tag

    fun text(s: Strings): String = if (this == CHINESE) s.chinese else s.english

    companion object {
        val DEFAULT: UILanguageChoice = ENGLISH
    }
}

/**
 * One label of the native interface, in both languages.
 *
 * An enum rather than `when (key)` at every call site: the compiler then refuses to add a translation that misses one
 * of the two languages, which is the only way a table like this stays complete.
 */
@Suppress("TooManyFunctions")
enum class Strings(val english: String, val chinese: String) {
    // ---- interface card ----
    INTERFACE_TITLE("INTERFACE", "界面"),
    INTERFACE_SUBTITLE("interface", "主界面"),
    SEARCH_MODULES("Search modules", "搜索模块"),
    CATEGORIES("CATEGORIES", "分类"),
    CLICK_GUI_CLIENT("CLIENT", "客户端"),
    MAIN_CARD("MAIN", "主界面"),
    CATEGORY("CATEGORY", "分类"),
    ALL_MODULES("ALL MODULES", "全部模块"),
    SEARCH_RESULTS("RESULTS", "搜索结果"),

    // ---- categories ----
    CAT_COMBAT("Combat", "战斗"),
    CAT_MOVEMENT("Movement", "移动"),
    CAT_PLAYER("Player", "玩家"),
    CAT_WORLD("World", "世界"),
    CAT_RENDER("Render", "渲染"),
    CAT_MISC("Misc", "杂项"),
    CAT_EXPLOIT("Exploit", "利用"),
    CAT_FUN("Fun", "娱乐"),

    // ---- card contents ----
    MUSIC("Music", "音乐"),
    DESK_PET("Desk pet", "桌宠"),
    SETTINGS("Settings", "设置"),
    TRACKS("tracks", "首曲目"),
    SETTINGS_COUNT("%d settings", "%d 项设置"),
    MODULE_COUNT("%d modules", "%d 个模块"),
    RESET_TO_DEFAULTS("Reset to defaults", "恢复默认"),
    MODULES_HEADING("MODULES", "模块"),
    KEYBINDS_HEADING("KEYBINDS", "按键"),

    // ---- status lines ----
    RESTORED_MODULE("Restored %s", "已恢复 %s"),
    RESTORED_VALUE("Restored %s", "已恢复 %s"),
    CLOSED_MODULE("Closed %s", "已关闭 %s"),
    SETTINGS_OF("%s settings", "%s 设置"),
    VALUE_SET("%s: %s", "%s：%s"),
    DEDICATED_EDITOR("%s uses its dedicated editor", "%s 使用独立编辑器"),
    INVALID_VALUE("Invalid value: %s", "无效的值：%s"),
    FILE_FAILED("File selection failed: %s", "选择文件失败：%s"),
    ANONYMOUS("Anonymous session", "未登录"),
    SIGNED_IN("Signed in", "已登录"),
    SIGNED_IN_AS("Signed in as %s", "已登录：%s"),
    WORKING("working…", "处理中…"),
    NOTHING_PLAYING("Nothing playing", "暂无播放"),
    QUEUE_EMPTY("Queue is empty", "队列为空"),
    NOTHING_QUEUED("No tracks in the queue", "队列中没有曲目"),
    SIGN_IN_FOR_PLAYLISTS("Sign in above to see your playlists", "请先登录以查看歌单"),
    NO_PLAYLISTS("No playlists returned", "没有返回歌单"),
    PLAYLISTS_LOADING("Loading…", "加载中…"),

    // ---- music window ----
    ACCOUNT("ACCOUNT", "账户"),
    SESSION_COOKIE("Session cookie", "会话 Cookie"),
    PASTE_COOKIE("Paste MUSIC_U…", "粘贴 MUSIC_U…"),
    VERIFY("Verify", "验证"),
    SIGN_OUT("Sign out", "退出登录"),
    PHONE_LOGIN("Phone", "手机号"),
    QR_LOGIN("QR code", "扫码"),
    PHONE_NUMBER("Phone number", "手机号"),
    PHONE_PLACEHOLDER("+86 138…", "手机号"),
    PASSWORD("Password", "密码"),
    PASSWORD_OPTIONAL("Optional", "可选"),
    SEND_CODE("Send code", "发送验证码"),
    CAPTCHA("Code", "验证码"),
    CAPTCHA_PLACEHOLDER("6-digit code", "6 位验证码"),
    PHONE_REJECTED("Phone or code rejected", "手机号或验证码无效"),
    CODE_SEND_FAILED("Could not send the code", "验证码发送失败"),
    NO_CODE("No QR code returned", "未获取到二维码"),
    LOG_IN("Log in", "登录"),
    SCAN_WITH_APP("Scan with the NetEase app", "用网易云音乐 App 扫码"),
    QR_EXPIRES("The code refreshes by itself", "二维码会自动刷新"),
    QR_WAITING("Waiting for the scan…", "等待扫码…"),
    QR_SCANNED("Scanned - confirm on your phone", "已扫码，请在手机上确认"),
    QR_EXPIRED("The code expired", "二维码已过期"),
    QR_FAILED("Sign-in failed: %s", "登录失败：%s"),
    CODE_SENT("Code sent, enter it to log in", "验证码已发送，请输入"),
    PHONE_REQUIRED("Enter a phone number first", "请先输入手机号"),
    PASSWORD_REQUIRED("Enter the password", "请输入密码"),
    PASSWORD_CAPTCHA_HINT("Password login needs a captcha code", "密码登录需要验证码"),
    LYRICS("LYRICS", "歌词"),
    WORD_BY_WORD("Word by word", "逐字显示"),
    DISTANCE_LABEL("Distance  %s m", "距离  %s 米"),
    SIDE("Side", "位置"),
    FONT("Font", "字体"),
    UPLOAD_TTF("Upload TTF", "导入 TTF"),
    BUNDLED("Bundled", "内置"),
    SEARCH_TAB("Search", "搜索"),
    QUEUE_TAB("Queue", "队列"),
    LISTS_TAB("Lists", "歌曲列表"),
    PLAYLISTS_TAB("Playlists", "歌单"),
    RELOAD("Reload", "刷新"),
    TRACK_PLACEHOLDER("Track, artist…", "曲目、歌手…"),
    SEARCHING("Searching…", "搜索中…"),
    NO_RESULTS_YET("No results yet", "暂无结果"),
    NO_RESULTS("No results for \"%s\"", "没有找到 \"%s\""),
    SEARCH_FAILED("Search failed", "搜索失败"),

    // ---- desk pet window ----
    PET_MODEL("Model", "模型"),
    PET_SIZE("Size", "大小"),
    PET_REACT("React to keys", "响应按键"),

    // ---- world hints ----
    HINT_TYPE("type to filter · esc to walk again", "输入以筛选 · esc 恢复行走"),
    HINT_DRAG("scroll to push or pull · release to drop", "滚轮推远或拉近 · 松开放下"),
    HINT_HOVER("left toggles · right opens settings · hold a header to move", "左键开关 · 右键设置 · 长按标题拖动"),
    HINT_IDLE("aim with the crosshair · hold the key to close", "用准星瞄准 · 长按按键关闭"),

    // ---- language card ----
    LANGUAGE("Language", "语言"),
    LANGUAGE_HINT("Applies to the interface and the HUD", "应用于界面与 HUD"),

    // ---- settings, values and editors ----
    RESET("Reset to defaults", "恢复默认"),
    ON("On", "开"),
    OFF("Off", "关"),
    ENABLED("Enabled", "已启用"),
    DISABLED("Disabled", "已禁用"),
    SELECTED_COUNT("%d selected", "已选 %d 项"),
    NOT_NUMERIC("%s is not numeric", "%s 不是数字"),
    NOT_A_CHOICE("%s is not a choice", "%s 不是可选项"),
    NUMERIC_COMPONENTS("Expected %d numeric components", "需要 %d 个数字"),
    PRESS_KEY("Press a key to bind, or click a mouse button · Esc cancels", "按下按键或点击鼠标绑定 · Esc 取消"),
    PICK_OPTION("Left click an option · right click or Esc closes", "左键选择 · 右键或 Esc 关闭"),
    EDIT_VALUE("Left click changes a value · right click restores it · Esc closes the window",
        "左键修改 · 右键恢复 · Esc 关闭窗口"),

    // ---- desk pet window ----
    DESK_PET_TITLE("DESK PET", "桌宠"),
    DESK_PET_SUBTITLE("What you tune here is what the pet does in the game", "这里调的就是桌宠在游戏里的表现"),
    SCREEN_SECTION("SCREEN", "画面"),
    SCREEN_HINT("drag the pet · right click resets", "拖动桌宠 · 右键复位"),

    // ---- view model window ----
    VIEW_MODEL("View model", "手持物品"),
    VIEW_MODEL_HINT("Drag to move · wheel for depth · Esc to finish", "拖动移动 · 滚轮调深度 · Esc 完成"),

    // ---- world music card ----
    UP_NEXT("UP NEXT", "接下来"),
    SEARCH_TO_QUEUE("Search a track to start a queue", "搜索一首歌来建立队列"),
    SIGN_IN_TO_QUEUE("Sign in to load a queue", "登录后加载队列"),
    SEARCH_IN_PLAYER("search in the player window", "在播放器窗口中搜索"),
    NETEASE("netease cloud music", "网易云音乐"),
    PLAYBACK_ERROR("playback error", "播放出错"),

    // ---- music status lines ----
    COOKIE_REQUIRED("Paste your NetEase cookie first", "请先粘贴网易云 Cookie"),
    COOKIE_REJECTED("Cookie rejected", "Cookie 无效"),
    VERIFICATION_FAILED("Verification failed", "验证失败"),
    PLAYLISTS_FAILED("Could not load playlists", "无法加载歌单"),
    PLAYLIST_EMPTY("%s has no playable tracks", "%s 没有可播放的曲目"),
    PLAYLIST_FAILED("Could not open %s", "无法打开 %s"),
    QUEUED("Queued %s", "已加入队列：%s"),
    LOADING_PLAYLIST("Loading %s…", "正在加载 %s…"),
    PLAYING_PLAYLIST("Playing %s", "正在播放 %s"),
    RANGE_OF("%d-%d of %d", "第 %d-%d 项，共 %d 项"),
    SIDE_LEFT("Left", "左侧"),
    SIDE_RIGHT("Right", "右侧"),
    SIDE_RANDOM("Random", "随机"),

    // ---- minimap window ----
    MAP("Map", "地图"),
    MAP_SCALE("Scale bar", "比例尺"),
    MAP_COMPASS("Compass", "东南西北"),
    MAP_GRID("Grid", "经纬网格"),
    MAP_ARROW("Player arrow", "玩家箭头"),
    MAP_ZOOM("Zoom", "缩放"),

    // ---- position editor ----
    POSITIONS("Positions", "设置位置"),
    POSITIONS_HINT("Drag a module to place it · right click resets", "拖动模块摆放 · 右键复位"),
    ;

    /** The label with its arguments substituted, in the current language. */
    fun format(language: UILanguageChoice, vararg args: Any?): String =
        String.format(language.text(this), *args)
}

/** `s` in the language the player picked. */
internal fun ui(s: Strings): String = UILanguage.t(s)

/** [s] in the player's language with [args] substituted. */
@Suppress("SpreadOperator")
internal fun ui(s: Strings, vararg args: Any?): String = s.format(UILanguage.current, *args)

/**
 * A module category's name as the interface writes it.
 *
 * The tags are the client's own ("Combat", "Movement", ...) and add-ons may register their own, so an unknown tag is
 * shown as it is rather than dropped: a category the table does not know is still a category the player switched on.
 */
internal fun categoryName(tag: String): String = when (tag.uppercase()) {
    "COMBAT" -> ui(Strings.CAT_COMBAT)
    "MOVEMENT" -> ui(Strings.CAT_MOVEMENT)
    "PLAYER" -> ui(Strings.CAT_PLAYER)
    "WORLD" -> ui(Strings.CAT_WORLD)
    "RENDER" -> ui(Strings.CAT_RENDER)
    "MISC" -> ui(Strings.CAT_MISC)
    "EXPLOIT" -> ui(Strings.CAT_EXPLOIT)
    "FUN" -> ui(Strings.CAT_FUN)
    else -> tag
}
