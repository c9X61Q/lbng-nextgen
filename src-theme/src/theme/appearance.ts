import {get, writable} from "svelte/store";
import {getModuleSettings, setModuleSettings} from "../integration/rest";
import type {ConfigurableSetting} from "../integration/types";
import {listenAlways} from "../integration/ws";
import {intToHex} from "../integration/util";

export const defaults = {seed: "#4677ff", alpha: 255, monet: true, glass: false};
export const appearance = writable(defaults);
export const editing = writable(false);
export const draft = writable(defaults);

// Derive a tonal palette from the chosen seed in OKLab. Limit chroma for light
// text on dark surfaces and preserve neutral grays when the user selects one.
function tones(seed: string) {
    const [r, g, b] = seed.slice(1).match(/../g)!.map(pair => {
        const c = parseInt(pair, 16) / 255;
        return c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4;
    });
    const l = Math.cbrt(.41222147*r + .53633254*g + .05144599*b);
    const m = Math.cbrt(.21190350*r + .68069955*g + .10739696*b);
    const s = Math.cbrt(.08830246*r + .28171884*g + .62997870*b);
    const a = 1.9779985*l - 2.4285922*m + .4505937*s;
    const y = .0259040*l + .7827718*m - .8086758*s;
    const hue = Math.atan2(y, a) * 180 / Math.PI;
    const chroma = Math.hypot(a, y);
    return (light: number, saturation: number) =>
        "oklch(" + light + "% " + Math.min(chroma, saturation) + " " + hue + ")";
}

function paint({seed, monet, glass}: typeof defaults) {
    const root = document.documentElement;
    const tone = tones(seed);
    root.classList.toggle("monet", monet);
    root.classList.toggle("cold-glass", glass);
    const colors: Record<string, string> = {
        "--seed": seed,
        "--tone-light": tone(91, .065),
        "--tone-active": tone(80, .12),
        "--tone-solid": tone(48, .16),
        "--tone-panel": tone(29, .045),
        "--tone-shadow": tone(19, .024),
        "--tone-surface": tone(20, .014),
        "--tone-container": tone(24, .018),
        "--tone-high": tone(29, .022),
        "--tone-selected": tone(36, .078),
        "--tone-primary": tone(82, .095),
    };
    for (const [key, value] of Object.entries(colors)) root.style.setProperty(key, value);
}

function apply(settings: ConfigurableSetting) {
    const read = (name: string) => settings.value.find(v => v.name === name)?.value;
    const color = read("ThemeColor");
    appearance.set({
        seed: typeof color === "number" ? intToHex(color).slice(0, 7) : defaults.seed,
        alpha: typeof color === "number" ? color >>> 24 : defaults.alpha,
        monet: read("Monet") !== false,
        glass: read("ColdGlass") === true,
    });
}

export function startAppearance() {
    let latest = 0;
    const reload = async () => {
        const n = ++latest;
        const settings = await getModuleSettings("ClickGUI");
        if (latest === n) apply(settings);
    };
    appearance.subscribe(value => { if (!get(editing)) paint(value); });
    draft.subscribe(value => { if (get(editing)) paint(value); });
    editing.subscribe(open => paint(get(open ? draft : appearance)));
    listenAlways("clickGuiValueChange", ({configurable}) => {
        latest++;
        apply(configurable);
    });
    listenAlways("socketReady", () => reload().catch(console.error));
    reload().catch(console.error);
}

export function editAppearance() {
    draft.set({...get(appearance)});
    editing.set(true);
}

export async function saveAppearance() {
    const value = get(draft);
    const config = await getModuleSettings("ClickGUI");
    const fields = config.value.filter(v => ["ThemeColor", "Monet", "ColdGlass"].includes(v.name));
    for (const field of fields) {
        if (field.name === "ThemeColor") field.value = parseInt(value.seed.slice(1), 16) | (value.alpha << 24);
        else field.value = field.name === "Monet" ? value.monet : value.glass;
    }
    if (fields.length !== 3) throw new Error("Missing theme settings");
    await setModuleSettings("ClickGUI", {...config, value: fields});
    appearance.set({...value});
    editing.set(false);
}
