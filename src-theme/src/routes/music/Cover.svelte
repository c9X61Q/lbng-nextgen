<script lang="ts">
    import {base} from "./music";
    import SymbolIcon from "../clickgui/card/SymbolIcon.svelte";
    export let id: number | undefined;
    export let large = false;
    let failed: number | undefined;
</script>

<div class="cover" class:large>
    {#if id && failed !== id}
        {#key id}
            <img src={base + "/cover/" + id} alt="" referrerpolicy="no-referrer"
                 loading={large ? "eager" : "lazy"} on:error={() => failed = id}/>
        {/key}
    {:else}
        <SymbolIcon name="music" size={large ? "var(--cover-icon, 64px)" : 22}/>
    {/if}
</div>
<style>
    .cover { width: 42px; aspect-ratio: 1; border-radius: 10px; overflow: hidden; flex: none;
        display: grid; place-items: center;
        background: var(--md-primaryContainer); color: var(--md-onPrimaryContainer); }
    .large { width: var(--cover-width, 100%); border-radius: var(--cover-rounding, 20px); }
    img { display:block; width:100%; height:100%; object-fit:cover; }
</style>
