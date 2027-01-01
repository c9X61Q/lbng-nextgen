<script lang="ts">
    import {createEventDispatcher} from "svelte";
    import type {ChooseSetting, ModuleSetting,} from "../../../integration/types";
    import Dropdown from "./common/Dropdown.svelte";

    export let setting: ModuleSetting;

    const cSetting = setting as ChooseSetting & {choiceLabels?: Record<string, string>};

    const dispatch = createEventDispatcher();

    function handleChange() {
        setting = { ...cSetting };
        dispatch("change");
    }
</script>

<div class="setting">
    <Dropdown
        on:change={handleChange}
        bind:value={cSetting.value}
        options={cSetting.choices}
        labels={cSetting.choiceLabels}
        name={cSetting.displayName || cSetting.name}
    />
</div>

<style lang="scss">
    .setting {
        padding: 7px 0px;
    }
</style>
