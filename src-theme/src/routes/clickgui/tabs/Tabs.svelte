<script lang="ts">
    import type {Component} from "svelte";
    import {fly} from "svelte/transition";
    import {scaleFactor} from "../clickgui_store";
    import {editAppearance} from "../../../theme/appearance";
    import {openMusic} from "../../music/music";
    import Icon from "../../music/Icon.svelte";

    type Tab = {
        title: string;
        content: Component;
    };

    let {tabs, activeTab = $bindable(0)} = $props<{
        tabs: Tab[];
        activeTab?: number;
    }>();

    const Active = $derived(tabs[activeTab]?.content);
</script>

<div class="tabs" transition:fly={{duration: 150, y: -15}}>
    <div class="tab-strip">
        <div class="available-tabs" style:zoom={$scaleFactor / 2}>
                {#each tabs as tab, index (tab.title)}
                    <button
                            class="tab-button"
                            class:active={index === activeTab}
                            onclick={() => (activeTab = index)}
                            type="button"
                    >
                        {tab.title}
                    </button>
                {/each}
                <button class="tab-button action" onclick={openMusic} type="button" title="音乐" aria-label="音乐">
                    <Icon name="music" size={18}/>
                </button>
                <button class="tab-button action" onclick={editAppearance} type="button" title="外观" aria-label="外观">
                    <Icon name="palette" size={18}/>
                </button>
        </div>
    </div>

    <div class="content">
        {#if Active}
            {@render Active()}
        {/if}
    </div>
</div>

<style lang="scss">

  .tab-strip {
    position: absolute;
    inset: 0 0 auto;
    z-index: 2147483646;
    display: flex;
    justify-content: center;
    pointer-events: none;
  }

  .available-tabs {
    margin-top: 15px;
    pointer-events: auto;
    display: flex;
    gap: 5px;
    padding: 6px;
    border-radius: 999px;
    background-color: var(--clickgui-tabs-background-color);
    box-shadow: 0 0 10px var(--clickgui-tabs-shadow-color);
    white-space: nowrap;
  }

  .tab-button {
    &.action {
      display: grid;
      place-items: center;
      padding: 6px 9px;
    }
    background: transparent;
    color: var(--clickgui-text-dimmed-color);
    padding: 6px 14px;
    font-size: 14px;
    font-weight: 600;
    border-radius: 999px;
    cursor: pointer;
    transition: ease background-color 0.2s, ease color 0.2s;
    border: solid 1px transparent;

    &:hover {
      color: var(--clickgui-text-color);
      background-color: var(--clickgui-tab-hover-background-color);
    }

    &.active {
      color: var(--clickgui-text-color);
      background-color: var(--clickgui-tab-active-background-color);
      border: 1px solid var(--clickgui-tab-active-border-color);
    }
  }
</style>
