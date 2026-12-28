<script lang="ts">
    import type {GroupedModules, Module} from "../../integration/types";
    import Panel from "./Panel.svelte";
    import GlobalSettings from "./GlobalSettings.svelte";
    import Search from "./Search.svelte";
    import Description from "./Description.svelte";
    import {fade} from "svelte/transition";
    import {onMount} from "svelte";
    import {getCategories, getModules} from "../../integration/rest";
    import {groupByCategory} from "../../integration/util";
    import {gridSize, showGrid} from "./clickgui_store";
    import ScaledClickGuiContent from "./ScaledClickGuiContent.svelte";

    let categories = $state<GroupedModules>({});
    let modules = $state<Module[]>([]);
    let icons = $state<Record<string, string>>({});
    const searchTop = 70;
    let panelsHeight = $state(0);

    onMount(async () => {
        modules = await getModules();
        categories = groupByCategory(modules);
        icons = Object.fromEntries(
            (await getCategories())
                .filter(category => category.icon)
                .map(category => [category.name, category.icon!])
        );
    });
</script>

<ScaledClickGuiContent>
    <div
            class="clickgui"
            style:--search-top="{searchTop}px"
            transition:fade|global={{duration: 140}}
    >
        <Description/>
        <Search modules={structuredClone($state.snapshot(modules))}/>

        <div class="panels" class:grid={$showGrid} bind:clientHeight={panelsHeight}
             style:background-size="{$gridSize}px {$gridSize}px" style:--panels-height="{panelsHeight}px">
            {#each Object.entries(categories) as [category, modules], panelIndex (category)}
                <Panel {category} {modules} {panelIndex} {searchTop} icon={icons[category]}/>
            {/each}

            {#if Object.keys(categories).length > 0}
                <Panel
                        category="Settings"
                        panelIndex={Object.keys(categories).length}
                        {searchTop}
                        icon="img/clickgui/icon-client.svg"
                >
                    <GlobalSettings/>
                </Panel>
            {/if}
        </div>
    </div>
</ScaledClickGuiContent>

<style lang="scss">
  .clickgui {
    position: absolute;
    inset: 0;
    --search-height: 48px;
  }

  .panels {
    position: absolute;
    inset: calc(var(--search-top) + var(--search-height) + 8px) 0 0;
    z-index: 1;
    pointer-events: none;

    > :global(.panel) { pointer-events: auto; }

    &.grid {
      background-image: linear-gradient(to right, var(--clickgui-grid-color) 1px, transparent 1px),
      linear-gradient(to bottom, var(--clickgui-grid-color) 1px, transparent 1px);
    }
  }
</style>
