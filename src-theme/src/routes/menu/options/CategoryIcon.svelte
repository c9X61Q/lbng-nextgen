<script lang="ts">
    export let category: string;
</script>

{#if category === "general"}
    <span class="gear" aria-hidden="true"></span>
{:else}
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
         stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        {#if category === "video"}
            <rect x="2.5" y="4.5" width="19" height="13" rx="1.5"/>
            <path d="M8 21h8m-4-3.5V21"/>
        {:else if category === "sound"}
            <path d="M3 9h4l5-4v14l-5-4H3V9Zm12-.5c2.7 1.7 2.7 5.3 0 7m3-9.6c4.7 3.1 4.7 9.1 0 12.2"/>
        {:else if category === "controls"}
            <rect x="2.4" y="5.4" width="19.2" height="13.2" rx="1.6"/>
            <path d="M6 9.5h1m4.5 0h1m4.5 0h1m-12 4h1m3 1.2h4m3-1.2h1"/>
        {:else if category === "language"}
            <circle cx="12" cy="12" r="9"/>
            <ellipse cx="12" cy="12" rx="4" ry="9"/>
            <path d="M3 12h18"/>
        {:else if category === "packs"}
            <path d="m12 3 8.2 4.5v9L12 21l-8.2-4.5v-9L12 3Zm0 9 8.2-4.5M12 12 3.8 7.5M12 12v9M8.1 5.1l8.1 4.6"/>
        {:else if category === "chat"}
            <path d="M4 5.5h16v11H9l-5 3.2V5.5Zm4 5h8m-8 3h5"/>
        {:else if category === "access"}
            <circle cx="12" cy="5" r="2"/>
            <path d="m4 9 8 2 8-2m-8 2v4m-4 6 4-6 4 6"/>
        {/if}
    </svg>
{/if}

<style>
    .gear {
        width: 20px;
        height: 20px;
        background: currentColor;
        mask: url("/img/menu/icon-options.svg") center / contain no-repeat;
    }
</style>
