<script lang="ts">
    import {icons, type SymbolName} from "./icons";
    let {name, size = 22}: {name: SymbolName; size?: number | string} = $props();
    const length = $derived(typeof size === "number" ? size + "px" : size);
</script>

<i aria-hidden="true" class:mace={name === "mace"} style:width={length} style:height={length}
    style:mask-image={`url("${icons[name]}")`}></i>

<style>
    i { display: inline-block; flex: none; background: currentColor; mask-size: contain; mask-repeat: no-repeat; mask-position: center; }
    .mace { transform: rotate(42deg); }
</style>
