<script lang="ts">
    import {createEventDispatcher} from "svelte";
    import type {ChooseSetting, ModuleSetting} from "../../../integration/types";

    export let setting: ModuleSetting;

    const separator = " → ";
    const dispatch = createEventDispatcher();
    let order: ChooseSetting & {choiceLabels?: Record<string, string>};

    $: order = setting as typeof order;
    $: slots = order.value.split(separator);
    $: labels = slots.map((_, index) => optionsAt(index, slots, order));

    function optionsAt(index: number, current: string[], order: ChooseSetting & {choiceLabels?: Record<string, string>}) {
        return ["Projectiles", "Weapons", "Elytra", "Empty"].flatMap(value => {
            const next = current.map((part, slot) => slot === index ? value : part).join(separator);
            if (!order.choices.includes(next)) return [];
            const label = order.choiceLabels?.[next]?.split(separator)[index] ?? value;
            return [{value, label, next}];
        });
    }

    function selectOrder(value: string) {
        if (!order.choices.includes(value)) return;
        setting = {...order, value};
        dispatch("change");
    }
</script>

<div class="order" role="group" aria-label={order.displayName || "Pursuit order"}>
    {#each slots as value, index}
        {#if index > 0}<span aria-hidden="true">→</span>{/if}
        <select aria-label={(order.displayName || "Pursuit order") + " " + (index + 1)} value={value} on:change={event => {
            const choice = labels[index].find(option => option.value === event.currentTarget.value);
            if (choice) selectOrder(choice.next);
        }}>
            {#each labels[index] as option (option.value)}
                <option value={option.value}>{option.label}</option>
            {/each}
        </select>
    {/each}
</div>

<style>
    .order {
        display: grid;
        grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr) auto minmax(0, 1fr);
        align-items: center;
        gap: 3px;
        margin: 4px 0 8px;
        color: var(--clickgui-text-color);
    }

    select {
        appearance: none;
        min-width: 0;
        height: 30px;
        padding: 0 3px;
        color: inherit;
        text-align: center;
        font-family: inherit;
        font-size: 11px;
        background: var(--clickgui-input-background-color);
        border: 1px solid var(--md-outlineVariant, currentColor);
        border-radius: 7px;
        cursor: pointer;
        color-scheme: dark;
    }

    select:focus-visible {
        outline: 1px solid var(--md-primary, currentColor);
        outline-offset: 1px;
    }
</style>
