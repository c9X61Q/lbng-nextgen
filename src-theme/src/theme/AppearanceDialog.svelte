<script lang="ts">
    import {defaults, draft, editing, saveAppearance} from "./appearance";
    import {escapeLayer} from "../integration/escape";
    import {intToHex} from "../integration/util";
    import {createInlineColorPicker} from "../routes/clickgui/setting/inline_color_picker";

    let error = false;
    let saving = false;
    function close() { if (!saving) $editing = false; }
    const layer = escapeLayer(close);
    $: layer.setOpen($editing);
    $: color = parseInt($draft.seed.slice(1), 16) | ($draft.alpha << 24);
    $: hex = intToHex(color);

    function previewColor(value: number) {
        $draft = {...$draft, seed: intToHex(value).slice(0, 7), alpha: value >>> 24};
    }

    function palette(element: HTMLButtonElement, value: number) {
        let selected = value;
        const picker = createInlineColorPicker(element, value, next => {
            selected = next;
            previewColor(next);
        });
        return {
            update(next: number) {
                if (next === selected) return;
                selected = next;
                picker.setColor(intToHex(next), true);
            },
            destroy: () => picker.destroyAndRemove(),
        };
    }

    function editHex(input: HTMLInputElement) {
        const value = input.value.trim().replace(/^#/, "");
        if (!/^[0-9a-f]{6}([0-9a-f]{2})?$/i.test(value)) {
            input.value = hex;
            return;
        }
        const alpha = value.length === 8 ? parseInt(value.slice(6), 16) : 255;
        const parsed = parseInt(value.slice(0, 6), 16) | (alpha << 24);
        previewColor(parsed);
        input.value = intToHex(parsed);
    }

    async function save() {
        saving = true;
        error = false;
        try { await saveAppearance(); }
        catch { error = true; }
        finally { saving = false; }
    }
</script>

{#if $editing}
    <div class="veil">
        <button class="dismiss" aria-label="取消" on:click={close}></button>
        <div class="panel" role="dialog" aria-label="外观" aria-modal="true">
            <header><strong>外观</strong><button on:click={() => $draft = {...defaults}}>恢复默认</button></header>
            <label class="theme-color">主题色
                <span class="color-value">
                    <input aria-label="主题色十六进制" type="text" value={hex} maxlength="9" spellcheck="false"
                        on:change={event => editHex(event.currentTarget)}
                        on:keydown={event => { if (event.key === "Enter") event.currentTarget.blur(); }}/>
                    <span class="color-preview" aria-hidden="true"><span style:background-color={hex}></span></span>
                </span>
            </label>
            <div class="palette">
                <button use:palette={color} type="button" aria-label="主题色盘" hidden></button>
            </div>
            <label>莫奈配色<input type="checkbox" bind:checked={$draft.monet}/></label>
            <div class="materials" role="group" aria-label="界面材质">
                <button aria-pressed={!$draft.glass} on:click={() => $draft.glass = false}>纯色 MD3</button>
                <button aria-pressed={$draft.glass} on:click={() => $draft.glass = true}>冷玻璃</button>
            </div>
            <p>{error ? "保存失败，请重试" : "同步至音乐、HUD、ClickGUI 和主菜单"}</p>
            <footer><button on:click={close}>取消</button><button class="apply" disabled={saving} on:click={save}>应用</button></footer>
        </div>
    </div>
{/if}

<style>
    .veil, .dismiss { position: fixed; inset: 0; }
    .veil { display: grid; place-items: center; z-index: 2147483647; color: var(--text-color); }
    .dismiss { background: #030a183d; width: 100%; }
    .panel { position: relative; width: min(400px, 94vw); max-height: 96vh; overflow: auto; padding: 20px;
        background: var(--glass-panel); border: 1px solid var(--rim); border-radius: 20px;
        box-shadow: 0 20px 70px #02091866; backdrop-filter: var(--frost); }
    header, label, .color-value, footer { display:flex; align-items:center; justify-content:space-between; }
    header { font-size: 20px; margin-bottom: 12px; }
    label { font-size: 15px; padding: 10px 0; cursor: pointer; }
    button, input { cursor: pointer; color: inherit; border: none; background: transparent; font: inherit; }
    button { font-size: 14px; color: var(--text-dimmed-color); }
    button:hover { color: var(--text-color); }
    button:focus-visible, input:focus-visible { outline: 2px solid var(--theme-light); }
    .color-value { gap: 10px; }
    input[type=text] { background: var(--field); border: 1px solid var(--rim); border-radius: 8px;
        width: 112px; text-align:center; padding: 6px; cursor: text; user-select: text; font-family: monospace; text-transform: uppercase; }
    .color-preview { display: block; width: 34px; height: 26px; border: 1px solid var(--rim); border-radius: 6px;
        overflow: hidden; background: conic-gradient(#767676 25%, #343434 0 50%, #767676 0 75%, #343434 0) 0 0 / 8px 8px; }
    .color-preview span { display: block; height: 100%; }
    input[type=checkbox] { width: 18px; height: 18px; accent-color: var(--theme-light); }
    .palette { padding: 5px 8px 8px; }
    .palette :global(.pcr-app) { margin: 0; max-width: none; box-shadow: none; }
    .palette :global(.pcr-color-palette) { height: clamp(92px, 26vh, 186px) !important; }
    .palette :global(.pcr-slider) { width: 12px !important; }
    .palette :global(.pcr-color-chooser), .palette :global(.pcr-color-opacity) { margin-left: 14px !important; }
    .materials { display: flex; border-radius: 24px; border: 1px solid var(--rim); margin: 8px 0 12px; }
    .materials button { flex: 1; border-radius: 24px; padding: 10px; }
    .materials button[aria-pressed=true] { color: var(--theme-light); background: var(--selected); font-weight: 600; }
    p { font-size: 13px; color: var(--text-dimmed-color); margin: 8px 0 14px; }
    footer { justify-content: flex-end; gap: 22px; }
    .apply { background: var(--theme-light); color: #101b26; padding: 8px 22px; border-radius: 10px; }
    .apply:hover { color: #101b26; filter: brightness(1.08); }
</style>
