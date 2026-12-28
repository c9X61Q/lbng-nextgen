<script lang="ts">
    import ArmorStatus from "./ArmorStatus.svelte";
    import {listen} from "../../../../integration/ws.js";
    import type {PlayerData} from "../../../../integration/types";
    import {REST_BASE} from "../../../../integration/host";
    import {fly} from "svelte/transition";
    import HealthProgress from "./HealthProgress.svelte";
    import type {TargetChangeEvent} from "../../../../integration/events";
    import {onDestroy} from "svelte";

    export let preview = false;

    type TargetDisplay = Pick<PlayerData, "username" | "actualHealth" | "maxHealth" | "absorption" | "armor" | "armorItems"> & {
        uuid?: string;
    };

    const previewTarget: TargetDisplay = {
        username: "Target HUD",
        actualHealth: 16,
        maxHealth: 20,
        absorption: 0,
        armor: 12,
        armorItems: [],
    };
    let activeTarget: PlayerData | null = null;
    let hideTimeout: ReturnType<typeof setTimeout> | undefined;
    $: target = preview ? previewTarget : activeTarget;

    listen("targetChange", (data: TargetChangeEvent) => {
        activeTarget = data.target;
        clearTimeout(hideTimeout);
        hideTimeout = setTimeout(() => {
            activeTarget = null;
        }, 1000);
    });

    onDestroy(() => clearTimeout(hideTimeout));
</script>

{#if target != null}
    <div class="targethud" transition:fly={{ y: -10, duration: 150 }}>
        <div class="main-wrapper">
            <div class="avatar">
                {#if target.uuid}
                    <img src="{REST_BASE}/api/v1/client/resource/skin?uuid={target.uuid}" alt="avatar" />
                {/if}
            </div>
    
            <div class="name">{target.username}</div>
            <div class="health-stats">
                <div class="stat">
                    <div class="value">{Math.floor(target.actualHealth)}</div>
                    <img
                            class="icon"
                            src="img/hud/targethud/icon-health.svg"
                            alt="health"
                    />
                </div>
                {#if target.absorption > 0}
                    <div class="stat">
                        <div class="value">{Math.floor(target.absorption)}</div>
                        <img
                                class="icon"
                                src="img/hud/targethud/icon-absorption.svg"
                                alt="absorption"
                        />
                    </div>
                {/if}
                <div class="stat">
                    <div class="value">{Math.floor(target.armor)}</div>
                    <img
                            class="icon"
                            src="img/hud/targethud/icon-armor.svg"
                            alt="armor"
                    />
                </div>
            </div>
            <div class="armor-stats">
                {#each target.armorItems.slice().reverse() as stack}
                    {#if stack.count > 0}
                        <ArmorStatus itemStack={stack} />
                    {/if}
                {/each}
            </div>
        </div>    
        
        <HealthProgress maxHealth={target.maxHealth + target.absorption} health={target.actualHealth + target.absorption} />
    </div>
{/if}

<style lang="scss">

    .targethud {
        background-color: var(--targethud-background-color);
        border-radius: 5px;
        overflow: hidden;
    }

    .main-wrapper {
        display: grid;
        grid-template-areas:
            "a b d"
            "a c d";
        column-gap: 10px;
        padding: 10px 15px;
    }

    .name {
        grid-area: b;
        color: var(--targethud-text-color);
        font-weight: 500;
        align-self: flex-end;
    }

    .health-stats {
        grid-area: c;
        display: flex;
        column-gap: 10px;

        .stat {
            .value {
                color: var(--targethud-text-dimmed-color);
                font-size: 14px;
                min-width: 18px;
                display: inline-block;
            }
        }
    }

    .armor-stats {
        grid-area: d;
        display: flex;
        align-items: center;
        column-gap: 10px;
        padding-left: 5px;
    }

    .avatar {
        grid-area: a;
        height: 50px;
        width: 50px;
        position: relative;
        image-rendering: pixelated;
        background-image: url("/img/steve.png");
        background-repeat: no-repeat;
        background-size: cover;
        border-radius: 5px;
        overflow: hidden;

        // Face is the 8x8 square at (8, 8) of a 64-wide skin, at whatever resolution the texture has.
        img {
            position: absolute;
            width: 800%;
            left: -100%;
            top: -100%;
        }
    }
</style>
