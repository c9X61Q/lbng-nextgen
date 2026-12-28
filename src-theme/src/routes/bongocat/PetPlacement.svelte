<script lang="ts">
    import {onMount} from "svelte";
    import {REST_BASE} from "../../integration/host";
    import {listen} from "../../integration/ws";

    const endpoint = REST_BASE + "/api/v1/client/bongocat/layout";
    type Layout = {rect: [number, number, number, number]; width: number; height: number};
    let layout = $state<Layout>();
    let surface = $state<HTMLDivElement>();
    let drag: {x: number; y: number} | undefined;
    let error = $state(false);

    async function refresh() {
        if (drag) return;
        const response = await fetch(endpoint, {cache: "no-store"});
        if (!response.ok) throw new Error("BongoCat layout unavailable");
        layout = response.status === 204 ? undefined : await response.json();
    }

    function reload() { refresh().catch(() => { error = true; }); }
    onMount(reload);
    listen("scaleFactorChange", reload);
    listen("moduleActivation", event => { if (event.moduleName === "BongoCat") reload(); });

    function begin(event: MouseEvent) {
        if (!layout || event.button !== 0) return;
        const marker = event.currentTarget as HTMLButtonElement;
        const rect = marker.getBoundingClientRect();
        drag = {x: event.clientX - rect.left, y: event.clientY - rect.top};
    }

    function move(event: MouseEvent) {
        if (!layout || !surface || !drag) return;
        const bounds = surface.getBoundingClientRect();
        const [, , width, height] = layout.rect;
        const left = (event.clientX - bounds.left - drag.x) * layout.width / bounds.width;
        const top = (event.clientY - bounds.top - drag.y) * layout.height / bounds.height;
        layout.rect[0] = Math.max(0, Math.min(layout.width - width, left));
        layout.rect[1] = Math.max(0, Math.min(layout.height - height, top));
    }

    async function save(reset = false) {
        if (!layout) return;
        const [x, y] = layout.rect;
        try {
            const response = await fetch(endpoint, {method: "POST", headers: {"Content-Type": "application/json"},
                body: JSON.stringify({x, y, reset})});
            error = !response.ok;
            await refresh();
        } catch { error = true; }
    }

    function end() {
        if (!drag) return;
        drag = undefined;
        void save();
    }
</script>

<svelte:window onresize={reload} onmousemove={move} onmouseup={end} onblur={end}/>
<div class="surface" bind:this={surface}>
    {#if layout}
        <button class="marker" class:error aria-label="BongoCat" title="BongoCat"
            style:left={layout.rect[0] / layout.width * 100 + "%"}
            style:top={layout.rect[1] / layout.height * 100 + "%"}
            style:width={layout.rect[2] / layout.width * 100 + "%"}
            style:height={layout.rect[3] / layout.height * 100 + "%"}
            onmousedown={begin}
            oncontextmenu={e => { e.preventDefault(); void save(true); }}>
            <span>BongoCat</span>
        </button>
    {/if}
</div>

<style>
    .surface { position: absolute; inset: 0; pointer-events: none; }
    .marker { position: absolute; pointer-events: auto; cursor: grab; touch-action: none; padding: 0; border: 1px dashed #ccc9; border-radius: 6px; color: white; background: transparent; }
    .marker:active { cursor: grabbing; background: #0008; }
    .marker.error { border-color: #f88; }
    span { position: absolute; top: 1px; left: 2px; padding: 2px 5px; background: #000b; border-radius: 4px; font-size: 11px; }
</style>
