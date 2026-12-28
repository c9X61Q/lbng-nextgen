<script lang="ts">
    import {onMount, tick} from "svelte";
    import "@fontsource-variable/roboto";
    import {getModules, getModule, setModuleEnabled, deleteScreen} from "../../../integration/rest";
    import {listen} from "../../../integration/ws";
    import {escapeLayer} from "../../../integration/escape";
    import {persistentDataLoaded, setItem} from "../../../integration/persistent_storage";
    import {appearance, defaults, draft, editing, editAppearance} from "../../../theme/appearance";
    import {materialPalette} from "../../../theme/material";
    import {isTextEntry, UNKNOWN_KEY} from "../../../util/utils";
    import type {Module} from "../../../integration/types";
    import {scaleFactor} from "../clickgui_store";
    import {openMusic} from "../../music/music";
    import GlobalSettings from "../GlobalSettings.svelte";
    import BindDisplay from "../setting/bind/BindDisplay.svelte";
    import {symbolFor} from "./icons";
    import {categoryText} from "./material";
    import SymbolIcon from "./SymbolIcon.svelte";
    import CardSwitch from "./CardSwitch.svelte";
    import CardSettings from "./CardSettings.svelte";
    import "./card.scss";

    let {zh, autoFocus, clickGuiScaleFactor, onhud}: {
        zh: boolean; autoFocus: boolean; clickGuiScaleFactor: number; onhud: () => void;
    } = $props();

    const primary = ["Combat", "Movement", "Player", "Render", "World"];
    const storageKey = "clickgui.card";
    const mainWidth = 720, height = 532, detailWidth = height * 9 / 16;
    let width = $state(window.innerWidth), screenHeight = $state(window.innerHeight);
    let modules = $state<Module[]>([]);
    let category = $state("Combat");
    let selected = $state("");
    let query = $state("");
    let onlyEnabled = $state(false);
    let dark = $state(true), mini = $state(false), ready = $state(false);
    let search = $state<HTMLInputElement>(), scroller = $state<HTMLDivElement>();
    let problem = $state("");
    let pending = $state<string[]>([]);
    let generation = 0;
    let zoom = $state(1);
    let resize: {x: number; y: number; scale: number} | undefined;
    const userTheme = $derived($editing ? $draft : $appearance);
    const colors = $derived(materialPalette(userTheme.monet ? userTheme.seed : defaults.seed, dark));
    const current = $derived(modules.find(m => m.name === selected));
    const extras = $derived([...new Set(modules.map(m => m.category))].filter(c => !primary.includes(c)));
    const more = $derived(extras.includes(category));
    const term = $derived(query.trim().toLowerCase());
    const settings = $derived(!term && category === "Settings");
    const available = $derived(modules.filter(m => term
        ? [m.name, m.displayName, m.description, ...m.aliases].some(v => v?.toLowerCase().includes(term))
        : m.category === category));
    const visible = $derived(available.filter(m => !onlyEnabled || m.enabled));
    const preferred = $derived(Math.min($scaleFactor / 2, clickGuiScaleFactor *
        Math.min(width * .84 / (mainWidth + detailWidth), screenHeight * .8 / height)));
    const scale = $derived(Math.max(.1, Math.min(preferred * zoom,
        (width - 16) / (mainWidth + detailWidth), (screenHeight - 16) / height)));
    const escape = escapeLayer(() => {
        if (mini) mini = false;
        else if (selected) selected = "";
        else if (query) query = "";
        else if (settings) changeCategory("Combat");
    });
    $effect(() => escape.setOpen(Boolean(mini || selected || query || settings)));
    $effect(() => {
        if (selected && !visible.some(m => m.name === selected)) selected = "";
    });

    function clamp(n: number, min: number, max: number) { return Math.max(min, Math.min(max, n)); }
    function persist() {
        if (ready) void setItem(storageKey, JSON.stringify({zoom, dark, category}));
    }
    function restore() {
        try {
            const last = JSON.parse(localStorage.getItem(storageKey) || "{}");
            if (Number.isFinite(last.zoom)) zoom = clamp(last.zoom, .35, 3);
            if (typeof last.dark === "boolean") dark = last.dark;
            if (modules.some(m => m.category === last.category)) category = last.category;
        } catch { /* Use the centered layout when the persisted state is invalid. */ }
    }
    async function refresh() {
        const revision = ++generation;
        try {
            const data = await getModules();
            if (revision === generation) {
                modules = data;
                problem = "";
            }
        } catch { problem = zh ? "读取失败，点击重试" : "Loading failed. Retry"; }
    }
    onMount(async () => {
        await Promise.all([refresh(), persistentDataLoaded]);
        restore();
        ready = true;
        await tick();
        if (autoFocus) search?.focus();
    });
    listen("moduleToggle", e => {
        const m = modules.find(m => m.name === e.moduleName);
        if (m) m.enabled = e.enabled;
    });
    listen("moduleActivation", e => {
        if (e.moduleName === "ClickGUI") {
            mini = false;
            void refresh();
        }
    });
    listen("clientLanguageChanged", refresh);
    function changeCategory(next: string) {
        query = "";
        selected = "";
        category = next;
        onlyEnabled = false;
        if (scroller) scroller.scrollTop = 0;
        persist();
    }
    async function toggle(m: Module) {
        if (pending.includes(m.name)) return;
        pending.push(m.name);
        try {
            await setModuleEnabled(m.name, !m.enabled);
            const updated = await getModule(m.name);
            const index = modules.findIndex(v => v.name === m.name);
            if (index >= 0) modules[index] = updated;
        } catch { problem = zh ? "开关更新失败，点击刷新" : "Toggle failed. Refresh"; }
        finally { pending = pending.filter(v => v !== m.name); }
    }
    function startResize(e: PointerEvent) {
        if (e.button !== 0) return;
        e.preventDefault();
        (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
        resize = {x: e.clientX, y: e.clientY, scale};
    }
    function moveResize(e: PointerEvent) {
        if (!resize) return;
        const dx = (e.clientX - resize.x) / (mainWidth + (current ? detailWidth : 0));
        const dy = (e.clientY - resize.y) / height;
        const delta = Math.abs(dx) > Math.abs(dy) ? dx : dy;
        zoom = clamp((resize.scale + 2 * delta) / preferred, .35, 3);
    }
    function endResize() {
        if (!resize) return;
        resize = undefined;
        persist();
    }
    function keydown(e: KeyboardEvent) {
        if (e.key !== "/" || isTextEntry(e.target) || $editing || mini || e.ctrlKey || e.metaKey) return;
        e.preventDefault();
        search?.focus();
    }
</script>

<svelte:window bind:innerWidth={width} bind:innerHeight={screenHeight} onkeydown={keydown}/>

<div class="card-ui" class:light={!dark} class:mini class:glass={userTheme.glass}
    lang={zh ? "zh-CN" : "en"} style={colors} style:zoom={scale}>
    {#if mini}
        <button class="restore" onclick={() => mini = false}><span class="drop"></span>LiquidBounce<SymbolIcon name="chevron"/></button>
    {:else}
        <nav aria-label={zh ? "分类" : "Categories"}>
            <button class="brand" title={zh ? "外观与主题色" : "Appearance"} onclick={editAppearance}>
                <span class="drop"></span>
            </button>
            {#each [...primary, "More", "Settings"] as group}
                {@const active = !term && (group === "More" ? more : category === group)}
                <button class="rail" aria-pressed={active} disabled={group === "More" && !extras.length}
                    onclick={() => changeCategory(group === "More" ? extras[0] : group)}>
                    <span><SymbolIcon name={group === "More" ? "more" : group === "Settings" ? "settings" : symbolFor(group)}/></span>
                    {categoryText(group, zh)}
                </button>
            {/each}
        </nav>
        <section class="card-main">
            <header>
                <h1>{term ? (zh ? "搜索结果" : "Search") : categoryText(category, zh)}</h1>
                {#if !settings}
                    <button class="filter" aria-pressed={onlyEnabled} onclick={() => onlyEnabled = !onlyEnabled}>
                        <SymbolIcon name={onlyEnabled ? "tick" : "filter"} size={18}/>
                        {zh ? "已开启" : "Enabled"} {available.filter(m => m.enabled).length}
                    </button>
                {/if}
                <label class="query">
                    <SymbolIcon name="search"/>
                    <input bind:this={search} bind:value={query} placeholder={zh ? "搜索模块" : "Search modules"}
                        oninput={() => {onlyEnabled = false; if (scroller) scroller.scrollTop = 0}}
                        onkeydown={e => {if (e.key === "Enter" && !e.isComposing && visible.length) selected = visible[0].name}}/>
                    {#if query}
                        <button aria-label="Clear" onclick={() => query = ""}><SymbolIcon name="close" size={18}/></button>
                    {:else}<span>/</span>{/if}
                </label>
                <button class="icon" title={zh ? "切换明暗" : "Toggle brightness"} onclick={() => {dark = !dark; persist()}}>
                    <SymbolIcon name={dark ? "sun" : "moon"}/>
                </button>
                <button class="icon" title={zh ? "最小化" : "Minimize"} onclick={() => mini = true}><SymbolIcon name="minimize"/></button>
                <button class="icon" title={zh ? "关闭" : "Close"} onclick={deleteScreen}><SymbolIcon name="close"/></button>
            </header>
            {#if more && !term}
                <div class="extra">
                    {#each extras as c}
                        <button aria-pressed={category === c} onclick={() => changeCategory(c)}>{categoryText(c, zh)}</button>
                    {/each}
                </div>
            {/if}
            <div class="module-scroll" bind:this={scroller}>
                {#if problem}<button class="error" onclick={refresh}>{problem}</button>{/if}
                {#if settings}
                    <div class="shortcuts">
                        <button onclick={onhud}><SymbolIcon name="hud"/>HUD Editor</button>
                        <button onclick={openMusic}><SymbolIcon name="music"/>{zh ? "音乐" : "Music"}</button>
                        <button onclick={editAppearance}><SymbolIcon name="palette"/>{zh ? "外观" : "Appearance"}</button>
                    </div>
                    <div class="global"><GlobalSettings/></div>
                {:else}
                    {#each visible as m (m.name)}
                        {@const chosen = m.name === selected}
                        {@const name = m.displayName || m.name}
                        <div class="module-row" class:chosen class:enabled={m.enabled} data-module={m.name}>
                            <button class="open" aria-expanded={chosen} title={m.name + " · " + m.description}
                                onclick={() => selected = chosen ? "" : m.name}>
                                <span class="medal"><SymbolIcon name={symbolFor(m.category, m.name)}/></span>
                                <span class="caption">
                                    <strong>{name}</strong>
                                    <small>{m.description || m.tag || m.name}</small>
                                </span>
                                {#if m.keyBind?.boundKey && m.keyBind.boundKey !== UNKNOWN_KEY}
                                    <span class="shortcut"><BindDisplay boundKey={m.keyBind.boundKey} modifiers={m.keyBind.modifiers}/></span>
                                {/if}
                                <SymbolIcon name={chosen ? "next" : "chevron"} size={21}/>
                            </button>
                            {#if m.name === "ClickGUI"}
                                <button class="icon action" title={name} onclick={() => selected = chosen ? "" : m.name}><SymbolIcon name="tune"/></button>
                            {:else if m.action}
                                <button class="icon action" title={name} onclick={() => toggle(m)}><SymbolIcon name="play"/></button>
                            {:else}
                                <CardSwitch checked={m.enabled} label={name} disabled={pending.includes(m.name)} onchange={() => toggle(m)}/>
                            {/if}
                        </div>
                    {:else}
                        <p class="empty">{ready ? (zh ? "没有匹配的模块" : "No matching modules") : "…"}</p>
                    {/each}
                {/if}
            </div>
        </section>
        {#if current}
            {#key current.name}
                <CardSettings module={current} {zh} onclose={() => selected = ""}
                    onbind={(name, bind) => {
                        const changed = modules.find(m => m.name === name);
                        if (changed) changed.keyBind = bind;
                    }}/>
            {/key}
        {/if}
        <button class="resize" aria-label={zh ? "缩放窗口" : "Resize window"}
            onpointerdown={startResize} onpointermove={moveResize} onlostpointercapture={endResize}
            ondblclick={() => {zoom = 1; persist()}}></button>
    {/if}
</div>
