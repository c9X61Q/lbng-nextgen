<script lang="ts">
    import type {FloatSetting} from "../../../integration/types";

    let {setting, label, zh, onchange}: {
        setting: FloatSetting; label: string; zh: boolean; onchange: (n: number) => void;
    } = $props();
    const min = $derived(Math.min(setting.range.from, setting.value));
    const max = $derived(Math.max(setting.range.to, setting.value));
    const step = $derived(setting.valueType === "INT" ? 1 :
        max > 100 ? .1 : max <= .1 ? .0001 : max <= 1 ? .001 : .01);
    let draft = $state<number>();
    const value = $derived(draft ?? setting.value);
    const fraction = $derived((value - min) / (max - min || 1));
    function commit(e: Event) {
        const input = e.currentTarget as HTMLInputElement;
        const n = input.valueAsNumber;
        if (Number.isFinite(n)) {
            const bounded = Math.max(min, Math.min(max, setting.valueType === "INT" ? Math.round(n) : n));
            if (bounded !== setting.value) onchange(bounded);
            input.value = String(bounded);
        } else input.value = String(setting.value);
        draft = undefined;
    }
</script>

<div class="card-range">
    <div>
        <span>{label}</span>
        <input type="number" aria-label={label} {min} {max} {step} {value} onchange={commit}
            onkeydown={e => {if (e.key === "Enter") e.currentTarget.blur()}}/>
        {zh && setting.suffix === "m" ? "格" : setting.suffix ?? ""}
    </div>
    <div class="bar" style:--pos={fraction * 100 + "%"}>
        <span class="start"></span><span class="end"></span><span class="handle"></span>
        <input type="range" aria-label={label} {min} {max} {step} {value}
            oninput={e => draft = e.currentTarget.valueAsNumber} onchange={commit}
            onpointercancel={() => draft = undefined}/>
    </div>
</div>

<style>
    .card-range { width: 100%; }
    .card-range > div:first-child { display: flex; align-items: center; color: var(--md-primary); font-size: 14px; font-weight: 600; }
    .card-range > div:first-child span { margin-right: auto; font-size: 14.5px; font-weight: 500; color: var(--md-onSurface); }
    input[type=number] { appearance: textfield; text-align: right; width: 66px; font-weight: 600; margin-right: 4px; }
    input::-webkit-inner-spin-button, input::-webkit-outer-spin-button { appearance: none; }
    .bar { height: 34px; position: relative; display: flex; align-items: center; }
    .bar span { position: absolute; height: 12px; background: var(--md-primary); }
    .start { left: 0; right: calc(100% - var(--pos) + 6px); border-radius: 6px 2px 2px 6px; }
    .end { left: calc(var(--pos) + 6px); right: 0; background: var(--md-secondaryContainer) !important; border-radius: 2px 6px 6px 2px; overflow: hidden; }
    .end::after { content: ""; position: absolute; top: 4px; right: 4px; width: 4px; height: 4px; border-radius: 50%; background: var(--md-onSecondaryContainer); }
    .bar .handle { left: var(--pos); width: 4px; height: 26px; border-radius: 3px; transform: translateX(-50%); }
    .bar:active .handle { width: 2px; height: 29px; }
    .bar:focus-within { outline: 1px solid var(--md-primary); border-radius: 5px; }
    input[type=range] { position: absolute; height: 100%; width: calc(100% + 16px); left: -8px; opacity: 0; cursor: ew-resize; }
</style>
