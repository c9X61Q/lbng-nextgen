<script lang="ts">
    import {createEventDispatcher, onMount} from "svelte";
    import type {ColorSetting, ModuleSetting,} from "../../../integration/types.js";
    import type Pickr from "@simonwep/pickr";
    import {convertToSpacedString, spaceSeperatedNames} from "../../../theme/theme_config";
    import {intToHex} from "../../../integration/util";
    import {escapeLayer} from "../../../integration/escape";
    import {createInlineColorPicker} from "./inline_color_picker";

    export let setting: ModuleSetting;

    const cSetting = setting as ColorSetting;

    const dispatch = createEventDispatcher();

    let colorPicker: HTMLElement;
    let pickr: Pickr;
    let hidden = true;

    let hex = intToHex(cSetting.value);

    const layer = escapeLayer(() => hidden = true);
    $: layer.setOpen(!hidden);

    onMount(() => {
        pickr = createInlineColorPicker(colorPicker, cSetting.value, color => {
            hex = intToHex(color);
            cSetting.value = color;
            setting = { ...cSetting };
            dispatch("change");
        });
    });

    function handleValueInput() {
        pickr.setColor(hex);
    }
</script>

<div class="setting">
    <div class="name">{cSetting.displayName || ($spaceSeperatedNames ? convertToSpacedString(cSetting.name) : cSetting.name)}</div>
    <div class="value-spot">
        <input
            class="value"
            bind:value={hex}
            on:input={handleValueInput}
        />
        <!-- svelte-ignore a11y_consider_explicit_label -->
        <button
            class="color-pickr-button"
            on:click={() => (hidden = !hidden)}
            style="background-color: {hex};"
        ></button>
    </div>
    <!-- svelte-ignore a11y_consider_explicit_label -->
    <div class="color-picker" class:hidden>
        <!-- svelte-ignore element_invalid_self_closing_tag -->
        <button bind:this={colorPicker} />
    </div>
</div>

<style lang="scss">

    .setting {
        display: grid;
        grid-template-areas:
            "a b"
            "c c";
        padding: 7px 0px;
    }

    .name {
        grid-area: a;
        font-weight: 500;
        color: var(--clickgui-text-color);
        font-size: 12px;
    }

    .hidden {
        height: 0px;
        display: none;
    }

    .value {
        font-weight: 500;
        color: var(--clickgui-text-color);
        text-align: right;
        font-size: 12px;
        cursor: text;
        text-transform: uppercase;
        background-color: transparent;
        border: none;
        padding: 0;
        margin: 0;
        margin-right: 15px;
        margin-left: auto;
        width: 70px;
        font-family: monospace;
    }

    .value-spot {
        grid-area: b;
        display: flex;

        align-items: stretch;
    }

    .color-picker {
        grid-area: c;
    }

    .color-pickr-button {
        margin-top: -2px;
        margin-bottom: -2px;
        width: 30px;
        border-radius: 3px;
        background-color: blue;
        border-style: none;
    }
    .color-pickr-button:focus {
        outline: 3px solid #ffffff;
    }
</style>
