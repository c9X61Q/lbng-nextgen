<script lang="ts">
    import {escapeLayer} from "../../../integration/escape";
    import type {SettingRow, SettingValue} from "./game_settings";

    export let row: SettingRow;
    export let disabled: boolean;
    export let openLabel: string;
    export let onUpdate: (value: SettingValue) => void;
    export let onOpen: () => void;

    let dropdown: HTMLElement;
    let trigger: HTMLButtonElement;
    let expanded = false;
    let draft: number;

    function closeDropdown(restoreFocus: boolean) {
        expanded = false;
        if (restoreFocus) trigger?.focus();
    }

    function closeOutside(event: MouseEvent) {
        if (expanded && !dropdown.contains(event.target as Node)) closeDropdown(false);
    }

    const layer = escapeLayer(() => closeDropdown(true));
    $: layer.setOpen(expanded);
    $: draft = Number(row.value);
    $: range = row.range;
    $: fill = range && range.max > range.min ? (draft - range.min) / (range.max - range.min) * 100 : 0;
</script>

<svelte:window on:click={closeOutside}/>

<div class="setting">
    <span class="label">{row.label}</span>
    {#if row.kind === "toggle"}
        <button class="switch" type="button" role="switch" aria-label={row.label} aria-checked={row.value === true}
                {disabled} on:click={() => onUpdate(row.value !== true)}><span></span></button>
    {:else if row.kind === "range" && range}
        <div class="range">
            <input type="range" aria-label={row.label} min={range.min} max={range.max} step={range.step}
                   style:--fill={fill + "%"} bind:value={draft} {disabled}
                   on:change={(event) => onUpdate(event.currentTarget.valueAsNumber)}>
            <span>{draft}{range.suffix}</span>
        </div>
    {:else if row.kind === "select"}
        <div class="dropdown" bind:this={dropdown}>
            <button class="blue-button" type="button" aria-label={row.label} aria-expanded={expanded} bind:this={trigger}
                    {disabled} on:click={() => expanded = !expanded}>
                {row.choices.find(choice => choice.value === row.value)?.label}
                <img src="img/menu/icon-select-arrow.svg" alt="">
            </button>
            {#if expanded}
                <div class="choices">
                    {#each row.choices as choice (choice.value)}
                        <button type="button" class:chosen={choice.value === row.value} {disabled}
                                on:click={() => { closeDropdown(true); onUpdate(choice.value); }}>{choice.label}</button>
                    {/each}
                </div>
            {/if}
        </div>
    {:else if row.kind === "action"}
        <button type="button" class="blue-button action" aria-label={row.label} {disabled} on:click={onOpen}>
            <span>{row.detail ?? openLabel}</span>
            <svg width="13" height="13" viewBox="0 0 16 16" aria-hidden="true">
                <path d="m6 3 5 5-5 5" stroke="currentColor" fill="none" stroke-width="1.5"/>
            </svg>
        </button>
    {/if}
</div>

<style>
    .setting {
        display: flex;
        justify-content: space-between;
        align-items: center;
        gap: 14px;
        min-height: 42px;
        padding: 5px 12px 5px 14px;
        border-radius: 3px;
        background: var(--menu-list-item-background-color);
        color: var(--menu-text-color);
        font-size: 14px;
        font-weight: 500;
    }
    .label { font-size: 15px; overflow-wrap: anywhere; }
    button { font: inherit; color: inherit; border: 0; cursor: pointer; }
    button:disabled, input:disabled { cursor: default; }
    :is(button, input):focus-visible { outline: 2px solid var(--text-color); outline-offset: 2px; }

    .blue-button {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 12px;
        width: 144px;
        min-height: 32px;
        padding: 0 12px 0 16px;
        border-radius: 3px;
        text-align: start;
        background: var(--menu-select-header-background-color);
    }
    .blue-button:hover { background: var(--menu-button-hover-background-color); }
    .blue-button img { width: 12px; }
    .action { width: auto; min-width: 90px; max-width: 55%; }
    .action span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .action svg { flex: none; }
    .dropdown { position: relative; }
    .dropdown:has(.choices) { z-index: 1; }
    .choices {
        position: absolute;
        inset: calc(100% + 3px) 0 auto;
        max-height: 166px;
        overflow-y: auto;
        background: var(--menu-select-options-background-color);
        box-shadow: 0 2px 8px var(--menu-base-50-color);
        border-radius: 3px;
    }
    .choices button {
        display: block;
        width: 100%;
        min-height: 30px;
        padding: 5px 16px;
        text-align: start;
        background: transparent;
    }
    .choices button:hover, .choices button:focus-visible { background: var(--accent-subtle-background-color); }
    .choices .chosen { color: var(--accent-color); }

    .switch { width: 42px; height: 30px; background: transparent; padding: 0 6px; }
    .switch span {
        display: block;
        width: 28px;
        height: 10px;
        border-radius: 5px;
        background: var(--menu-switch-track-color);
        position: relative;
    }
    .switch span::after {
        content: "";
        position: absolute;
        inset: -3px auto auto -3px;
        width: 16px;
        height: 16px;
        border-radius: 50%;
        background: var(--menu-switch-thumb-color);
        transition: transform .15s ease, background-color .15s ease;
    }
    .switch[aria-checked="true"] span { background: var(--menu-switch-track-active-color); }
    .switch[aria-checked="true"] span::after {
        background: var(--menu-switch-thumb-active-color);
        transform: translateX(24px);
    }

    .range {
        display: flex;
        align-items: center;
        justify-content: flex-end;
        gap: 12px;
        width: min(310px, 58%);
    }
    .range span { flex: 0 0 75px; text-align: end; font-variant-numeric: tabular-nums; }
    .range input {
        flex: 1 1 auto;
        min-width: 0;
        height: 20px;
        appearance: none;
        background: transparent;
        cursor: pointer;
    }
    .range input::-webkit-slider-runnable-track {
        height: 4px;
        border-radius: 2px;
        background: linear-gradient(to right, var(--accent-color) var(--fill), var(--clickgui-slider-track-color) var(--fill));
    }
    .range input::-webkit-slider-thumb {
        appearance: none;
        width: 12px;
        height: 12px;
        margin-top: -4px;
        border: 0;
        border-radius: 50%;
        background: var(--clickgui-slider-handle-color);
    }
</style>
