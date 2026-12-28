<script lang="ts">
    import MainButton from "./buttons/MainButton.svelte";
    import ChildButton from "./buttons/ChildButton.svelte";
    import ConfettiBackground from "./ConfettiBackground.svelte";
    import ButtonContainer from "../common/buttons/ButtonContainer.svelte";
    import IconTextButton from "../common/buttons/IconTextButton.svelte";
    import IconButton from "../common/buttons/IconButton.svelte";
    import Singleplayer from "../singleplayer/Singleplayer.svelte";
    import Multiplayer from "../multiplayer/Multiplayer.svelte";
    import {genie} from "./genie";
    import {
        openLink,
        exitClient,
        getClientUpdate,
        openScreen,
        toggleBasicMode
    } from "../../../integration/rest";
    import {fly} from "svelte/transition";
    import {onMount} from "svelte";
    import {notification} from "../common/header/notification_store";
    import {isAnniversary} from "../../../util/utils";
    import {escapeLayer} from "../../../integration/escape";
    import {prefetchServers} from "../multiplayer/server_store";
    import {toggleMenuWallpaper} from "../menu_wallpaper";
    import {editAppearance} from "../../../theme/appearance";
    import {openMusic} from "../../music/music";

    let regularButtonsShown = true;
    let clientButtonsShown = false;
    type GamePanel = "singleplayer" | "multiplayer";
    let requestedPanel: GamePanel | null = null;
    let activePanel: GamePanel | null = null;
    let singleplayerCard: HTMLDivElement | undefined;
    let multiplayerCard: HTMLDivElement | undefined;

    function closeGamePanel() {
        requestedPanel = null;
    }

    function toggleGamePanel(panel: GamePanel) {
        requestedPanel = requestedPanel === panel ? null : panel;
        activePanel ??= requestedPanel;
    }

    function finishPanelClose() {
        activePanel = requestedPanel;
    }

    onMount(() => {
        setTimeout(async () => {
            const clientUpdate = await getClientUpdate();

            if (clientUpdate.update) {
                notification.set({
                    title: `LiquidBounce ${clientUpdate.update.clientVersion} has been released!`,
                    message: `Download it from liquidbounce.net!`,
                    error: false,
                    delay: 99999999
                });
            }
        }, 2000);
    });

    function toggleButtons() {
        closeGamePanel();
        if (clientButtonsShown) {
            clientButtonsShown = false;
            regularButtonsShown = true;
        } else {
            regularButtonsShown = false;
            clientButtonsShown = true;
        }
    }

    const layer = escapeLayer(toggleButtons);
    $: layer.setOpen(clientButtonsShown);
    const gamePanelLayer = escapeLayer(closeGamePanel);
    $: gamePanelLayer.setOpen(requestedPanel !== null);
</script>

<div class="title-screen">
    {#if isAnniversary()}
        <ConfettiBackground/>
    {/if}

    <div class="content">
        <div class="main-buttons">
            {#if regularButtonsShown}
                <MainButton title="Singleplayer" icon="singleplayer" index={0} bind:element={singleplayerCard}
                            expanded={activePanel === "singleplayer" && requestedPanel === "singleplayer"}
                            on:click={() => toggleGamePanel("singleplayer")}/>

                <MainButton title="Multiplayer" icon="multiplayer" let:parentHovered
                            bind:element={multiplayerCard}
                            expanded={activePanel === "multiplayer" && requestedPanel === "multiplayer"}
                            on:mouseenter={prefetchServers}
                            on:click={() => toggleGamePanel("multiplayer")} index={1}>
                    <ChildButton title="Realms" icon="realms" {parentHovered}
                                 on:click={() => openScreen("multiplayer_realms")}/>
                </MainButton>
                <MainButton title="LiquidBounce" icon="liquidbounce" on:click={toggleButtons} index={2}/>
                <MainButton title="Options" icon="options" on:click={() => openScreen("options")} index={3}/>
            {:else if clientButtonsShown}
                <MainButton title="Proxy Manager" icon="proxymanager" on:click={() => openScreen("proxymanager")}
                            index={0}/>
                <MainButton title="Click GUI" icon="clickgui" on:click={() => openScreen("clickgui")} index={1}/>
                <!-- <MainButton title="Scripts" icon="scripts" index={2}/> -->
                <MainButton title="Back" icon="back-large" on:click={toggleButtons} index={2}/>
            {/if}
        </div>

        <div class="game-panel-space">
            {#if activePanel && activePanel === requestedPanel}
                {@const singleplayer = activePanel === "singleplayer"}
                <section id="title-game-panel" class="game-panel" aria-labelledby="title-game-heading"
                         transition:genie={singleplayer ? singleplayerCard : multiplayerCard}
                         on:outroend={finishPanelClose}>
                    <h1 id="title-game-heading">{singleplayer ? "Singleplayer" : "Multiplayer"}</h1>
                    <div class="game-panel-content">
                        {#if singleplayer}
                            <Singleplayer onBack={closeGamePanel}/>
                        {:else}
                            <Multiplayer onBack={closeGamePanel}/>
                        {/if}
                    </div>
                </section>
            {/if}
        </div>

        <div class="footers">
            <div in:fly|global={{duration: 180, y: 20}}>
                <ButtonContainer>
                    <IconTextButton icon="icon-exit.svg" title="Exit" on:click={exitClient}/>
                    <IconTextButton icon="icon-eye.svg" title="Basic Mode" on:click={toggleBasicMode}/>
                    <IconButton icon="change-background" title="Toggle Background" on:click={toggleMenuWallpaper}/>
                    <IconButton icon="music" title="Music" on:click={openMusic}/>
                    <IconButton icon="palette" title="外观" on:click={editAppearance}/>
                </ButtonContainer>
            </div>

            <div in:fly|global={{duration: 180, y: 20}}>
                <ButtonContainer>
                    <IconButton title="Forum" icon="nodebb" on:click={() => openLink("MAINTAINER_FORUM")}/>
                    <IconButton title="GitHub" icon="github" on:click={() => openLink("MAINTAINER_GITHUB")}/>
                    <IconButton title="Discord" icon="discord" on:click={() => openLink("MAINTAINER_DISCORD")}/>
                    <IconButton title="Twitter" icon="twitter" on:click={() => openLink("MAINTAINER_TWITTER")}/>
                    <IconButton title="YouTube" icon="youtube" on:click={() => openLink("MAINTAINER_YOUTUBE")}/>
                    <IconTextButton title="liquidbounce.net" icon="icon-liquidbounce.net.svg"
                                    on:click={() => openLink("CLIENT_WEBSITE")}/>
                </ButtonContainer>
            </div>
        </div>
    </div>
</div>

<style>
    .title-screen {
        position: relative;
        isolation: isolate;
        display: flex;
        flex: 1;
        flex-direction: column;
        min-height: 0;
    }

    .content {
        flex: 1;
        display: grid;
        grid-template-areas:
            "a panel"
            "footer footer";
        grid-template-rows: minmax(0, 1fr) auto;
        grid-template-columns: minmax(0, min(38%, 590px)) minmax(0, 1fr);
        gap: 18px 32px;
        min-height: 0;
    }

    .main-buttons {
        display: flex;
        flex-direction: column;
        row-gap: 25px;
        grid-area: a;
        container-type: inline-size;
    }

    .game-panel-space {
        grid-area: panel;
        position: relative;
        min-width: 0;
    }

    .game-panel {
        position: absolute;
        inset: 0;
        display: flex;
        flex-direction: column;
        padding: 20px;
        gap: 14px;
        border-radius: 16px;
        background: var(--menu-button-container-background-color);
        color: var(--menu-text-color);
    }

    h1 {
        font-size: 26px;
        font-weight: 600;
        margin-inline: 6px;
    }

    .game-panel-content {
        display: flex;
        flex: 1;
        flex-direction: column;
        min-height: 0;
    }

    .game-panel-content :global(.option-bar) {
        z-index: 1;
        flex-wrap: wrap;
        gap: 10px 14px;
        padding: 10px;
        margin-bottom: 10px;
    }

    .game-panel-content :global(.option-bar .search) { flex: 1 0 100%; min-width: 0; }
    .game-panel-content :global(.option-bar .select),
    .game-panel-content :global(.option-bar .wrapped-setting) { min-width: 0; }
    .game-panel-content :global(.option-bar .header) { gap: 10px; padding: 10px 14px; }
    .game-panel-content :global(.option-bar .divider) { display: none; }
    .game-panel-content :global(.menu-list) { min-height: 0; margin-bottom: 10px; }
    .game-panel-content :global(.menu-list-items) { padding-inline: 6px; }
    .game-panel-content :global(.bottom-button-wrapper) { flex-wrap: wrap; gap: 8px; }
    .game-panel-content :global(.button-container) { padding: 8px; gap: 8px; }
    .game-panel-content :global(.icon-text-button .title) { padding-inline: 14px; }

    .footers {
        grid-area: footer;
        display: flex;
        justify-content: space-between;
        align-items: flex-end;
        flex-wrap: wrap;
        gap: 10px;
    }

</style>
