import swords from "@material-symbols/svg-400/rounded/swords-fill.svg?url";
import person from "@material-symbols/svg-400/rounded/person.svg?url";
import run from "@material-symbols/svg-400/rounded/directions_run.svg?url";
import world from "@material-symbols/svg-400/rounded/public.svg?url";
import eye from "@material-symbols/svg-400/rounded/visibility.svg?url";
import more from "@material-symbols/svg-400/rounded/more_horiz.svg?url";
import settings from "@material-symbols/svg-400/rounded/settings.svg?url";
import search from "@material-symbols/svg-400/rounded/search.svg?url";
import moon from "@material-symbols/svg-400/rounded/dark_mode.svg?url";
import sun from "@material-symbols/svg-400/rounded/light_mode.svg?url";
import minimize from "@material-symbols/svg-400/rounded/remove.svg?url";
import close from "@material-symbols/svg-400/rounded/close.svg?url";
import filter from "@material-symbols/svg-400/rounded/filter_list.svg?url";
import tick from "@material-symbols/svg-400/rounded/check.svg?url";
import next from "@material-symbols/svg-400/rounded/arrow_forward.svg?url";
import chevron from "@material-symbols/svg-400/rounded/chevron_right.svg?url";
import reset from "@material-symbols/svg-400/rounded/restart_alt.svg?url";
import collapse from "@material-symbols/svg-400/rounded/right_panel_close.svg?url";
import keyboard from "@material-symbols/svg-400/rounded/keyboard.svg?url";
import shield from "@material-symbols/svg-400/rounded/shield-fill.svg?url";
import swap from "@material-symbols/svg-400/rounded/swap_horiz.svg?url";
import mace from "@material-symbols/svg-400/rounded/hardware-fill.svg?url";
import target from "@material-symbols/svg-400/rounded/my_location.svg?url";
import bolt from "@material-symbols/svg-400/rounded/bolt.svg?url";
import sprint from "@material-symbols/svg-400/rounded/sprint.svg?url";
import cube from "@material-symbols/svg-400/rounded/deployed_code.svg?url";
import music from "@material-symbols/svg-400/rounded/music_note.svg?url";
import star from "@material-symbols/svg-400/rounded/star.svg?url";
import bag from "@material-symbols/svg-400/rounded/backpack.svg?url";
import palette from "@material-symbols/svg-400/rounded/palette.svg?url";
import hud from "@material-symbols/svg-400/rounded/dashboard_customize.svg?url";
import card from "@material-symbols/svg-400/rounded/view_sidebar.svg?url";
import play from "@material-symbols/svg-400/rounded/play_arrow.svg?url";
import fun from "@material-symbols/svg-400/rounded/sports_esports.svg?url";
import misc from "@material-symbols/svg-400/rounded/extension.svg?url";
import exploit from "@material-symbols/svg-400/rounded/code.svg?url";
import tune from "@material-symbols/svg-400/rounded/tune.svg?url";
import clock from "@material-symbols/svg-400/rounded/history.svg?url";
import camera from "@material-symbols/svg-400/rounded/photo_camera.svg?url";
import cloud from "@material-symbols/svg-400/rounded/cloud.svg?url";
import box from "@material-symbols/svg-400/rounded/inventory_2.svg?url";
import flight from "@material-symbols/svg-400/rounded/flight.svg?url";
import heart from "@material-symbols/svg-400/rounded/favorite.svg?url";
import cross from "@material-symbols/svg-400/rounded/add.svg?url";
import speed from "@material-symbols/svg-400/rounded/speed.svg?url";
import walk from "@material-symbols/svg-400/rounded/directions_walk.svg?url";
import tag from "@material-symbols/svg-400/rounded/sell.svg?url";
import lock from "@material-symbols/svg-400/rounded/lock.svg?url";
import arrow from "@material-symbols/svg-400/rounded/near_me.svg?url";
import hand from "@material-symbols/svg-400/rounded/back_hand.svg?url";
import spark from "@material-symbols/svg-400/rounded/flare.svg?url";
import tool from "@material-symbols/svg-400/rounded/build.svg?url";

export const icons = {
    swords, person, run, world, eye, more, settings, search, moon, sun, minimize, close, filter, tick, next, chevron, reset, collapse, keyboard, shield, swap, mace, target,
    bolt, sprint, cube, music, star, bag, palette, hud,
    card, play, fun, misc, exploit, tune, clock, camera, cloud, box, flight,
    heart, cross, speed, walk, tag, lock, arrow, hand, spark, tool
};

export type SymbolName = keyof typeof icons;

const categoryIcons: Record<string, SymbolName> = {
    Combat: "swords", Movement: "run", Player: "person", Render: "eye", World: "world",
    Fun: "fun", Misc: "misc", Exploit: "exploit"
};

const moduleIcons: Record<string, SymbolName> = {
    Velocity: "shield", QuickSwap: "swap", AutoMace: "mace", MaceKill: "mace", Aimbot: "target",
    AimBot: "target", Criticals: "bolt", KeepSprint: "sprint", Sprint: "sprint", KillAura: "swords",
    Telly: "cube", Scaffold: "cube", Music: "music", AutoGapple: "heart", AutoArmor: "shield",
    AutoWeapon: "swap", AutoTool: "tool", Backtrack: "clock", BowAimbot: "target", TargetHUD: "hud",
    HUD: "hud", ClickGUI: "card", FullBright: "sun", FreeCam: "camera", Crosshair: "cross",
    CustomAmbience: "cloud", Nametags: "tag", Speed: "speed", Fly: "flight", InventoryCleaner: "bag",
    ChestStealer: "box", AutoClicker: "hand", Trigger: "target", Hitbox: "cube", Particles: "spark",
    NoSlow: "walk", Tracers: "arrow", AutoBlock: "shield", ItemTags: "tag", StorageESP: "box"
};

export function symbolFor(category: string, name?: string): SymbolName {
    return (name && moduleIcons[name]) || categoryIcons[category] || "misc";
}
