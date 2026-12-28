<script lang="ts">
    import {createEventDispatcher} from "svelte";
    import {fly} from "svelte/transition";
    import TitleButtonIcon from "./TitleButtonIcon.svelte";

    export let title: string;
    export let icon: string;
    export let index: number;
    export let element: HTMLDivElement | undefined = undefined;
    export let expanded: boolean | undefined = undefined;

    let hovered = false;

    const dispatch = createEventDispatcher();
</script>

<div class="main-button" class:expanded role="group" bind:this={element}
     on:mouseenter={() => { hovered = true; dispatch("mouseenter"); }} on:mouseleave={() => hovered = false}
     in:fly|global={{duration: 180, x: -40, delay: index * 25}}>
    <button class="card-action" type="button" aria-expanded={expanded}
            aria-controls={expanded ? "title-game-panel" : undefined} on:click={() => dispatch("click")}>
        <span class="icon"><TitleButtonIcon {icon} /></span>
        <span class="title">{title}</span>
    </button>

    <div class="wrapped-content">
        <slot parentHovered={hovered}/>
    </div>
</div>

<style lang="scss">

  .main-button {
    background-color: var(--menu-main-button-background-color);
    width: min(100%, 590px);
    display: grid;
    align-items: center;
    cursor: pointer;
    border-radius: 5px;

    background: linear-gradient(to left, var(--menu-main-button-background-color) 50%, var(--menu-main-button-accent-color) 50%);
    background-size: 200% 100%;
    background-position: right bottom;
    will-change: background-position;
    transition: background-position .15s cubic-bezier(0.23, 1, 0.32, 1);

    &:hover {
      background-position: left bottom;

      .icon {
        background-color: var(--menu-main-button-icon-hover-background-color);
        color: var(--menu-main-button-icon-hover-foreground-color);
      }
    }

    &.expanded {
      box-shadow: inset 0 0 0 2px var(--menu-main-button-accent-color);
    }
  }

  .card-action {
    grid-area: 1 / 1;
    display: flex;
    align-items: center;
    gap: 25px;
    padding: 25px clamp(16px, 5%, 35px);
    text-align: start;
    font: inherit;
    border: 0;
    border-radius: inherit;
    background: transparent;
    cursor: pointer;

    &:focus-visible { outline: 2px solid var(--menu-main-button-accent-color); }
  }

  .wrapped-content {
    grid-area: 1 / 1;
    justify-self: end;
    margin-inline-end: 25px;
    z-index: 1;
    &:empty { display: none; }
  }

  .main-button:has(.wrapped-content:not(:empty)) .card-action {
    padding-inline-end: 145px;
  }

  .icon {
    background-color: var(--menu-main-button-icon-background-color);
    color: var(--menu-main-button-icon-foreground-color);
    width: 90px;
    height: 90px;
    flex-shrink: 0;
    border-radius: 50%;
    transition: ease background-color 0.15s, ease color 0.15s;
    display: flex;
    align-items: center;
    justify-content: center;
  }

  .title {
    font-size: 26px;
    color: var(--menu-main-button-text-color);
    font-weight: 600;
  }

  @container (max-width: 445px) {
    .card-action { gap: 15px; padding-block: 18px; }
    .icon { width: 64px; height: 64px; }
    .title { font-size: 22px; }
    .wrapped-content { margin-inline-end: 12px; }
    .main-button:has(.wrapped-content:not(:empty)) .card-action { padding-inline-end: 114px; }
  }
</style>
