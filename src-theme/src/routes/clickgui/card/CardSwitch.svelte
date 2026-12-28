<script lang="ts">
    import SymbolIcon from "./SymbolIcon.svelte";
    let {checked, label, disabled = false, onchange}: {
        checked: boolean; label: string; disabled?: boolean; onchange: () => void;
    } = $props();
</script>

<button type="button" role="switch" aria-checked={checked} aria-label={label} {disabled} onclick={onchange}>
    <span class="track"><span class="thumb">{#if checked}<SymbolIcon name="tick" size={15}/>{/if}</span></span>
</button>

<style>
    button { display: grid; place-items: center; width: 52px; height: 42px; flex: none; border-radius: 21px; }
    .track {
        width: 44px; height: 27px; border-radius: 14px; position: relative; display: flex; align-items: center;
        background: var(--md-surfaceContainerHighest); border: 2px solid var(--md-outline); transition: .18s;
    }
    .thumb {
        width: 14px; height: 14px; border-radius: 50%; background: var(--md-outline); position: absolute;
        left: 4.5px; display: grid; place-items: center; color: var(--md-primary);
        transition: all .2s cubic-bezier(.2,.8,.25,1.15);
    }
    [aria-checked=true] .track { border-color: var(--md-primary); background: var(--md-primary); }
    [aria-checked=true] .thumb { background: var(--md-onPrimary); width: 20px; height: 20px; left: 18.5px; }
    button:hover .thumb { box-shadow: 0 0 0 7px color-mix(in srgb, var(--md-onSurface) 10%, transparent); }
    button:active .thumb { scale: 1.1; }
</style>
