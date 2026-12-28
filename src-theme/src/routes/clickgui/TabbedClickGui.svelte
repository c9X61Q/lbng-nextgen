<script lang="ts">
    import ClickGui from "./ClickGui.svelte";
    import CardClickGui from "./card/CardClickGui.svelte";
    import Tabs from "./tabs/Tabs.svelte";
    import {darken, gridSize, os, scaleFactor, snappingEnabled} from "./clickgui_store";
    import type {ConfigurableSetting, TogglableSetting} from "../../integration/types";
    import {onMount} from "svelte";
    import {
        getClientInfo,
        getGameWindow,
        getModuleSettings,
        setHudEditorSelected,
        setTyping
    } from "../../integration/rest";
    import {listen} from "../../integration/ws";
    import {renderScale} from "../../integration/host";
    import type {ClickGuiValueChangeEvent, ScaleFactorChangeEvent} from "../../integration/events";
    import HudEditor from "./tabs/hud_editor/HudEditor.svelte";
    import {isTextEntry} from "../../util/utils";
    import {persistentDataLoaded, setItem} from "../../integration/persistent_storage";

    const TAB_KEY = "clickgui.tab";

    const tabs = [
        {title: "ClickGUI", content: ClickGui},
        {title: "HUD Editor", content: HudEditor},
    ];

    let activeTab = $state(0);
    let card = $state(false);
    let ready = $state(false);
    let zh = $state(false);
    let autoFocus = $state(false);
    let tabRestored = false;
    let minecraftScaleFactor = $state(2);
    let clickGuiScaleFactor = $state(1);

    $effect(() => {
        $scaleFactor = minecraftScaleFactor * renderScale * clickGuiScaleFactor;
    });

    $effect(() => {
        const title = tabs[activeTab].title;
        if (tabRestored) {
            setItem(TAB_KEY, title);
        }
    });

    async function restoreTab() {
        await persistentDataLoaded;
        const stored = tabs.findIndex(tab => tab.title === localStorage.getItem(TAB_KEY));
        if (stored >= 0) {
            activeTab = stored;
        }
        tabRestored = true;
    }

    /**
     * The client has to know whether the user is typing, otherwise key presses
     * that are meant for a text field are also handled as game input - see
     * `ModuleClickGui.isInSearchBar`.
     *
     * Focus events bubble, so tracking them here covers every text field of the
     * ClickGUI, including the ones rendered by the HUD editor.
     */
    async function handleFocusIn(event: FocusEvent) {
        await setTyping(isTextEntry(event.target));
    }

    async function handleFocusOut(event: FocusEvent) {
        // `relatedTarget` is the element that receives the focus, so moving
        // from one text field to another does not report a pause in typing.
        await setTyping(isTextEntry(event.relatedTarget));
    }

    function applyValues(configurable: ConfigurableSetting) {
        card = configurable.value.some(v => v.name === "LayoutMode" && v.value === "Card");
        autoFocus = configurable.value.some(v => v.name === "SearchBarAutoFocus" && v.value === true);
        const scaleValue = configurable.value.find(v => v.name === "Scale");
        const snappingValue = configurable.value.find(v => v.name === "Snapping") as TogglableSetting | undefined;

        if (scaleValue) {
            clickGuiScaleFactor = scaleValue.value as number;
        }

        if (snappingValue) {
            $snappingEnabled = snappingValue.value.find(v => v.name === "Enabled")?.value as boolean ?? true;
            $gridSize = snappingValue.value.find(v => v.name === "GridSize")?.value as number ?? 10;
        }
    }

    onMount(async () => {
        restoreTab();
        try {
            const [info, gameWindow, settings] = await Promise.all([
                getClientInfo(), getGameWindow(), getModuleSettings("ClickGUI"), setHudEditorSelected(false), setTyping(false)
            ]);
            $os = info.os;
            zh = info.language?.startsWith("zh") ?? false;
            minecraftScaleFactor = gameWindow.scaleFactor;
            applyValues(settings);
        } finally {
            ready = true;
        }
    });

    listen("scaleFactorChange", (e: ScaleFactorChangeEvent) => {
        minecraftScaleFactor = e.scaleFactor;
    });

    listen("clickGuiValueChange", (e: ClickGuiValueChangeEvent) => {
        applyValues(e.configurable);
    });
</script>

<svelte:window onfocusin={handleFocusIn} onfocusout={handleFocusOut}/>

<div
        class="tabbed-clickgui"
        class:darken={$darken}
        class:card-centered={card && activeTab === 0}
>
    {#if ready && card && activeTab === 0}
        <CardClickGui {zh} {autoFocus} {clickGuiScaleFactor} onhud={() => activeTab = 1}/>
    {:else if ready}
        <Tabs {tabs} bind:activeTab/>
    {/if}
</div>

<style lang="scss">
  .tabbed-clickgui {
    overflow: hidden;
    position: absolute;
    inset: 0;
    transition: ease background-color .2s;

    &.darken {
      background-color: var(--clickgui-overlay-background-color);
    }

    &.card-centered {
      display: grid;
      place-items: center;
    }
  }
</style>
