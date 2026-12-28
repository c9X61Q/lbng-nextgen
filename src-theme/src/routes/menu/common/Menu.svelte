<script lang="ts">
    import Header from "./header/Header.svelte";
    import {fly} from "svelte/transition";
    import {location} from "svelte-spa-router";

    let width = window.innerWidth;
    let height = window.innerHeight;
    // Fit the header, both columns and the footer together. Keep the other menu routes' own zoom.
    $: titleScale = Math.min(1, width / 1920, height / 1080);
</script>

<svelte:window bind:innerWidth={width} bind:innerHeight={height}/>

<div class="menu" style:zoom={$location === "/title" ? titleScale : undefined}>
    <div in:fly|global={{duration: 180, y: -20}}>
        <Header/>
    </div>

    <div class="menu-wrapper">
        <slot/>
    </div>
</div>

<style lang="scss">
  .menu {
    padding: 50px;
    display: flex;
    flex-direction: column;
    // Not sized in vh, which not every browser scales with zoom
    position: fixed;
    inset: 0;
  }

  .menu-wrapper {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    will-change: transform;
  }

  @media screen and (max-width: 1366px) {
    .menu {
      zoom: 0.8;
    }
  }

  @media screen and (max-width: 1200px) {
    .menu {
      zoom: 0.5;
    }
  }

  @media screen and (max-height: 1100px) {
    .menu {
      zoom: 0.8;
    }
  }

  @media screen and (max-height: 700px) {
    .menu {
      zoom: 0.5;
    }
  }

  @media screen and (max-height: 540px) {
    .menu {
      zoom: 0.4;
    }
  }
</style>
