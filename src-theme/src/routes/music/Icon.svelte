<script lang="ts">
    export let name: string;
    export let size = 20;
    const paths: Record<string, string> = {
        music: "M4 10v5m4-9v12m4-10v8m4-13v18m4-12v5",
        search: "M18 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0m-2 5 5 6",
        close: "M5 5l14 14M5 19 19 5",
        lyrics: "M5 3h14q3 0 3 3v12q0 3-3 3H5q-3 0-3-3V6q0-3 3-3M7 9h10M7 14h6",
        user: "M16 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0M4 21v-2a8 5 0 0 1 16 0v2",
        palette: "M12 22a10 10 0 1 1 10-10c0 6-11 0-8 6q2 4-2 4ZM6 12h.3M9 7h.3M14 6h.3M18 10h.3",
        heart: "M12 21C8 17 2 14 2 8a5.5 5.5 0 0 1 10-3 5.5 5.5 0 0 1 10 3c0 6-6 9-10 13Z",
        SEQUENTIAL: "M3 5h18M3 12h12M3 19h18m-4-4 4 4-4 4",
        REPEAT_ALL: "M4 12V9q0-4 4-4h12l-3-3m0 6 3-3M20 12v3q0 4-4 4H4l3 3m0-6-3 3",
        REPEAT_ONE: "M3 11V8q0-4 4-4h13l-2-2M21 13v3q0 4-4 4H4l2 2M10 10l2-2v8",
        SHUFFLE: "M3 6h2c6 0 7 12 13 12h3l-3-3m0 6 3-3M3 18h2q3 0 5-4m4-5q2-3 5-3h2l-3-3m0 6 3-3",
        down: "M6 9l6 6 6-6", back: "M14 5l-7 7 7 7",
        plus: "M4 12h16M12 4v16", more: "M5 12h.1M12 12h.1M19 12h.1",
        trash: "M4 6h16M9 3h6M6 6l1 15h10l1-15m-8 4v7m4-7v7",
        volume: "M2 9h4l5-5v16l-5-5H2Zm13 0q3 3 0 6m3-10q7 7 0 14",
        mute: "M2 9h4l5-5v16l-5-5H2Zm13 0 6 6m-6 0 6-6",
        add: "M4 5h16M4 11h9M4 17h6m7-3v7m-3.5-3.5h7",
        settings: "M3 6h4m4 0h10M3 18h10m4 0h4M3 12h7m4 0h7M7 4v4h4V4ZM10 10v4h4v-4ZM13 16v4h4v-4Z",
    };
</script>
<svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
    {#if name === "pause"}
        <rect x="5" y="3" width="5" height="18" rx="1.4" fill="currentColor"/>
        <rect x="14" y="3" width="5" height="18" rx="1.4" fill="currentColor"/>
    {:else if name === "play"}
        <path d="M6 3Q6 1 8 2l14 9q1 1 0 2L8 22q-2 1-2-1Z" fill="currentColor"/>
    {:else if name === "previous" || name === "next"}
        <path transform={name === "next" ? "translate(24 0) scale(-1 1)" : ""} fill="currentColor"
            d="M2 4q0-2 3-1v18q-3 1-3-1ZM6 11l13-8q2-1 2 1v16q0 2-2 1L6 13q-1-1 0-2Z"/>
    {:else}
        <path d={paths[name]} stroke="currentColor" stroke-width={name === "more" ? 3.5 : name === "music" ? 2.8 : 1.8}
              stroke-linejoin="round" stroke-linecap="round"/>
    {/if}
</svg>
