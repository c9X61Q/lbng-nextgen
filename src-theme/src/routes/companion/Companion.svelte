<script lang="ts">
    import "@fontsource-variable/roboto";
    import {onMount} from "svelte";
    import {getClientInfo, getModules, setModuleEnabled} from "../../integration/rest";
    import type {Module} from "../../integration/types";
    import {listen} from "../../integration/ws";
    import {appearance, defaults, editAppearance} from "../../theme/appearance";
    import {materialPalette} from "../../theme/material";
    import CardSettings from "../clickgui/card/CardSettings.svelte";
    import CardSwitch from "../clickgui/card/CardSwitch.svelte";
    import SymbolIcon from "../clickgui/card/SymbolIcon.svelte";
    import CompanionHud from "./CompanionHud.svelte";
    import "../clickgui/card/card.scss";

    let zh = $state(navigator.language.startsWith("zh"));
    let tab = $state<"hud" | "modules">("hud");
    let modules = $state<Module[]>([]);
    let selected = $state("");
    let query = $state("");
    let pending = $state<string[]>([]);
    let loading = $state(false);
    let error = $state(false);
    let revision = 0;
    const displayedName = (module: Module) => module.displayName || module.name;
    const active = $derived(modules.find(module => module.name === selected));
    const search = $derived(query.trim().toLowerCase());
    const filtered = $derived(modules.filter(module => [module.name, module.displayName, module.category, ...module.aliases]
        .some(value => value?.toLowerCase().includes(search))));

    async function reload() {
        const request = ++revision;
        loading = true;
        try {
            const values = await getModules();
            if (request !== revision) return;
            if (!Array.isArray(values)) throw new Error("Modules unavailable");
            modules = values;
            error = false;
        } catch {
            if (request === revision) error = true;
        } finally {
            if (request === revision) loading = false;
        }
    }

    function changeTab(next: "hud" | "modules") {
        tab = next;
        if (next === "modules") void reload();
    }

    async function toggle(module: Module) {
        pending = [...pending, module.name];
        try {
            await setModuleEnabled(module.name, !module.enabled);
            await reload();
        } catch {
            error = true;
        } finally {
            pending = pending.filter(name => name !== module.name);
        }
    }

    onMount(() => {
        getClientInfo().then(info => { zh = info.language?.startsWith("zh") ?? zh; }).catch(() => {});
    });
    listen("moduleToggle", ({moduleName, enabled, hidden}) => {
        const module = modules.find(item => item.name === moduleName);
        if (module) {
            module.enabled = enabled;
            module.hidden = hidden;
        }
    });
</script>

<div class="companion" lang={zh ? "zh-CN" : "en"}
    style={materialPalette($appearance.monet ? $appearance.seed : defaults.seed)}>
    <div class="content">
        <header>
            <h1>{zh ? "LiquidBounce 伴生面板" : "LiquidBounce Companion"}</h1>
            <button type="button" class="palette" aria-label={zh ? "外观" : "Appearance"} onclick={editAppearance}>
                <SymbolIcon name="palette" size={22}/>
            </button>
        </header>
        <nav aria-label={zh ? "面板" : "Panels"}>
            <button type="button" aria-pressed={tab === "hud"} onclick={() => changeTab("hud")}>HUD</button>
            <button type="button" aria-pressed={tab === "modules"} onclick={() => changeTab("modules")}>{zh ? "模块" : "Modules"}</button>
        </nav>
        {#if tab === "hud"}
            <CompanionHud {zh}/>
        {:else}
            <div class="modules">
                <section class="module-list">
                    <input class="search" type="search" bind:value={query} placeholder={zh ? "搜索模块" : "Search modules"}
                        aria-label={zh ? "搜索模块" : "Search modules"}>
                    {#if error}
                        <button type="button" class="retry" onclick={reload}>{zh ? "操作失败，重新读取" : "Update failed. Reload"}</button>
                    {:else if loading && !modules.length}
                        <p role="status">{zh ? "正在读取模块…" : "Loading modules…"}</p>
                    {:else if !filtered.length}
                        <p>{zh ? "没有匹配的模块" : "No matching modules"}</p>
                    {/if}
                    {#each filtered as module (module.name)}
                        <div class="row" class:selected={module.name === selected}>
                            <button type="button" class="row-name" aria-pressed={module.name === selected}
                                onclick={() => selected = module.name === selected ? "" : module.name}>
                                <strong>{displayedName(module)}</strong><small>{module.category}</small>
                            </button>
                            {#if !module.action}
                                <CardSwitch checked={module.enabled} label={displayedName(module)} disabled={pending.includes(module.name)}
                                    onchange={() => toggle(module)}/>
                            {/if}
                        </div>
                    {/each}
                </section>
                {#if active}
                    {#key active.name}
                        <div class="card-ui companion-settings">
                            <CardSettings module={active} {zh} onclose={() => selected = ""}
                                onbind={(name, bind) => {
                                    const module = modules.find(item => item.name === name);
                                    if (module) module.keyBind = bind;
                                }}/>
                        </div>
                    {/key}
                {/if}
            </div>
        {/if}
    </div>
</div>

<style>
    .companion {
        position: fixed; inset: 0; overflow: auto; color-scheme: dark; scrollbar-width: thin;
        background: var(--md-surface); color: var(--md-onSurface); font: 15px/1.45 "Roboto Variable", system-ui, sans-serif;
    }
    .content { width: min(100%, 1100px); margin: auto; padding: 22px clamp(14px, 4vw, 40px) 40px; }
    header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
    h1 { font-size: clamp(1.35rem, 4vw, 1.9rem); font-weight: 550; }
    nav { display: flex; gap: 8px; margin: 18px 0; }
    nav button, .palette, .retry { border: 0; cursor: pointer; font: inherit; min-height: 44px; border-radius: 22px; }
    nav button { min-width: 96px; background: var(--md-surfaceContainerHigh); color: var(--md-onSurfaceVariant); }
    nav button[aria-pressed=true], .palette { background: var(--md-secondaryContainer); color: var(--md-onSecondaryContainer); }
    .palette { width: 44px; display: grid; place-items: center; }
    .modules { display: grid; grid-template-columns: minmax(0, 1fr) minmax(290px, .68fr); align-items: start; gap: 14px; }
    .module-list { padding: 12px; border-radius: 22px; background: var(--md-surfaceContainerLow); }
    .search {
        width: 100%; height: 48px; padding: 0 16px; border: none; border-radius: 24px; margin-bottom: 10px;
        background: var(--md-surfaceContainerHighest); color: var(--md-onSurface); font: inherit; user-select: text;
    }
    .row { display: flex; align-items: center; gap: 6px; border-radius: 14px; margin: 3px 0; padding-right: 9px; }
    .row.selected { background: var(--md-secondaryContainer); }
    .row-name { cursor: pointer; flex: 1; min-height: 50px; color: inherit; text-align: left; border: none; background: none; padding: 5px 12px; }
    .row-name strong, .row-name small { display: block; }
    .row-name strong { font: 500 15px/1.4 "Roboto Variable", sans-serif; }
    .row-name small, .module-list p { color: var(--md-onSurfaceVariant); }
    .module-list p { padding: 12px; }
    .retry { padding: 0 12px; color: var(--md-error); background: var(--md-surfaceContainerHigh); }
    .companion-settings.card-ui { position: sticky; top: 14px; width: 100%; height: min(560px, 78dvh); box-shadow: none; }
    .companion-settings :global(.card-details) { width: 100%; }
    .companion :global(button[role="switch"]) { background: transparent; border: 0; cursor: pointer; }
    .companion :global(button:focus-visible), .companion :global(input:focus-visible), .companion :global(select:focus-visible) {
        outline: 2px solid var(--md-primary); outline-offset: 2px;
    }
    @media (max-width: 700px) {
        .modules { display: flex; flex-direction: column; }
        .module-list { width: 100%; }
        .companion-settings.card-ui { order: -1; position: static; height: min(480px, 64dvh); }
    }
</style>
