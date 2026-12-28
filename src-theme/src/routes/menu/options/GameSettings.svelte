<script lang="ts">
    import {onMount, tick} from "svelte";
    import LiquidBounceLogo from "../../../components/LiquidBounceLogo.svelte";
    import {escapeLayer} from "../../../integration/escape";
    import CategoryIcon from "./CategoryIcon.svelte";
    import GameSettingControl from "./GameSettingControl.svelte";
    import {
        changeGameSetting, closeGameSettings, loadGameSettings, openGameSetting,
        type GameSettingsState, type SettingsPage, type SettingValue,
    } from "./game_settings";

    let state: GameSettingsState | undefined;
    let category = "video";
    let search = "";
    let error = false;
    let pending = false;
    let pane: HTMLElement;

    $: chinese = state?.language.startsWith("zh") ?? false;
    $: labels = chinese ? {
        title: "游戏设置", general: "常规", video: "视频", videoTitle: "视频设置",
        sound: "音乐与声音", controls: "控制", chat: "聊天", access: "辅助功能",
        search: "搜索设置…", back: "返回", done: "完成", open: "打开",
        loading: "正在读取设置…", empty: "没有匹配的设置", error: "无法读取或保存设置", retry: "重试",
    } : {
        title: "Game settings", general: "General", video: "Video", videoTitle: "Video settings",
        sound: "Music & Sounds", controls: "Controls", chat: "Chat", access: "Accessibility",
        search: "Search settings…", back: "Back", done: "Done", open: "Open",
        loading: "Loading settings…", empty: "No matching settings", error: "Could not read or save settings", retry: "Retry",
    };
    $: current = state?.pages.find(page => page.id === category);
    $: categoryNames = new Map([
        ["general", labels.general], ["video", labels.video], ["sound", labels.sound],
        ["controls", labels.controls], ["chat", labels.chat], ["access", labels.access],
    ]);
    $: query = search.trim().toLocaleLowerCase();
    $: visible = query ? searchPages(state?.pages ?? [], query) : current ? [current] : [];

    const searchLayer = escapeLayer(() => search = "");
    $: searchLayer.setOpen(search.length > 0);

    async function load() {
        error = false;
        try {
            state = await loadGameSettings();
            category = state.category;
        } catch (failure) {
            console.error(failure);
            error = true;
        }
    }

    onMount(() => { void load(); });

    function searchPages(pages: SettingsPage[], term: string) {
        const matches = (value: string) => value.toLocaleLowerCase().includes(term);
        return pages.map(page => ({
            ...page,
            groups: page.groups.map(group => ({
                ...group,
                rows: group.rows.filter(row => matches(page.label) || matches(group.label) || matches(row.label)),
            })).filter(group => group.rows.length > 0),
        })).filter(page => page.groups.length > 0);
    }

    function selectCategory(id: string) {
        category = id;
        search = "";
        pane?.scrollTo(0, 0);
    }

    async function run(action: () => Promise<void>) {
        if (pending) return;
        pending = true;
        error = false;
        try {
            await action();
        } catch (failure) {
            console.error(failure);
            error = true;
        } finally {
            pending = false;
        }
    }

    function update(page: string, id: string, value: SettingValue) {
        return run(async () => { state = await changeGameSetting(page, id, value); });
    }

    async function searchChanged() {
        await tick();
        pane?.scrollTo(0, 0);
    }
</script>

<div class="options-screen" lang={state?.language.replaceAll("_", "-")}>
    <div class="branding"><LiquidBounceLogo width="157px" height="59px"/></div>
    <div class="content">
        <nav aria-label={labels.title}>
            {#each state?.pages ?? [] as page (page.id)}
                <button type="button" class:active={category === page.id && !query}
                        aria-current={category === page.id && !query ? "page" : undefined}
                        on:click={() => selectCategory(page.id)}>
                    <span class="category-icon"><CategoryIcon category={page.id}/></span>
                    {categoryNames.get(page.id) ?? page.label}
                </button>
            {/each}
        </nav>

        <div class="settings">
            <div class="option-bar">
                <h1>{query ? labels.title : category === "video" ? labels.videoTitle : current?.label ?? labels.title}</h1>
                <input type="search" aria-label={labels.search} placeholder={labels.search} autocomplete="off"
                       spellcheck="false" bind:value={search} on:input={searchChanged}>
            </div>

            <div class="setting-list" bind:this={pane}>
                {#if error}
                    <p class="status" role="alert">{labels.error} <button type="button" on:click={load}>{labels.retry}</button></p>
                {/if}
                {#if !state && !error}
                    <p class="status" role="status">{labels.loading}</p>
                {:else if state && visible.length === 0}
                    <p class="status">{labels.empty}</p>
                {/if}

                {#each visible as page (page.id)}
                    {#if query}<h2>{page.label}</h2>{/if}
                    {#each page.groups as group (group.label)}
                        <section aria-label={group.label || page.label}>
                            {#if group.label}<h3>{group.label}</h3>{/if}
                            {#each group.rows as row (row.id)}
                                <GameSettingControl {row} disabled={pending} openLabel={labels.open}
                                                    onUpdate={(value) => update(page.id, row.id, value)}
                                                    onOpen={() => run(() => openGameSetting(page.id, row.id))}/>
                            {/each}
                        </section>
                    {/each}
                {/each}
            </div>
        </div>
    </div>

    <footer>
        <button type="button" disabled={pending} on:click={() => run(closeGameSettings)}>
            <span class="footer-icon">
                <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true">
                    <path d="m11 5-7 7 7 7M4 12h16" fill="none" stroke="currentColor" stroke-width="1.8"/>
                </svg>
            </span>
            <span>{labels.back}</span>
        </button>
        <button type="button" disabled={pending} on:click={() => run(closeGameSettings)}>
            <span class="footer-icon">
                <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true">
                    <path d="m5 12 4.5 4.5L19 7" fill="none" stroke="currentColor" stroke-width="1.8"/>
                </svg>
            </span>
            <span>{labels.done}</span>
        </button>
    </footer>
</div>

<style>
    .options-screen {
        position: fixed;
        inset: 0;
        display: grid;
        grid-template-rows: 59px minmax(0, 1fr) 43px;
        gap: 38px;
        padding: 30px;
        color: var(--menu-text-color);
    }
    .content {
        display: grid;
        grid-template-rows: minmax(0, 1fr);
        grid-template-columns: minmax(165px, 29%) minmax(0, 1fr);
        gap: 30px;
        min-height: 0;
    }
    nav {
        display: flex;
        flex-direction: column;
        gap: 10px;
        overflow-y: auto;
    }
    button { border: 0; color: inherit; font: inherit; cursor: pointer; }
    button:disabled { cursor: default; opacity: .6; }
    button:focus-visible { outline: 2px solid var(--text-color); outline-offset: -2px; }
    nav button {
        display: flex;
        align-items: center;
        flex: 0 0 50px;
        gap: 14px;
        padding: 0 14px;
        border-radius: 3px;
        background: linear-gradient(to left, var(--menu-main-button-background-color) 50%, var(--accent-color) 50%);
        background-size: 200% 100%;
        background-position: right bottom;
        transition: background-position .15s cubic-bezier(.23, 1, .32, 1);
        font-size: 17px;
        font-weight: 600;
        text-align: start;
    }
    nav button:hover, nav button.active { background-position: left bottom; }
    .category-icon {
        display: grid;
        place-items: center;
        width: 34px;
        height: 34px;
        flex: none;
        border-radius: 50%;
        background: var(--menu-main-button-icon-background-color);
        color: var(--menu-main-button-icon-foreground-color);
    }
    nav button:hover .category-icon, nav button.active .category-icon {
        background: var(--menu-main-button-icon-hover-background-color);
        color: var(--menu-main-button-icon-hover-foreground-color);
    }

    .settings { display: grid; grid-template-rows: 54px minmax(0, 1fr); gap: 15px; min-width: 0; min-height: 0; }
    .option-bar, .setting-list { background: var(--menu-button-container-background-color); border-radius: 3px; }
    .option-bar { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 0 18px; }
    h1 { font-size: 21px; font-weight: 600; }
    .option-bar input {
        width: min(230px, 48%);
        height: 34px;
        border: 0;
        border-radius: 3px;
        border-bottom: 3px solid var(--menu-search-border-color);
        background: var(--menu-search-background-color) url("/img/menu/icon-search.svg") 12px center / 15px no-repeat;
        color: inherit;
        padding: 0 10px 0 38px;
        font: inherit;
        font-size: 13px;
    }
    .option-bar input::placeholder { color: var(--menu-text-dimmed-color); }
    .option-bar input:focus-visible { outline: 1px solid var(--accent-color); }
    .setting-list {
        overflow-y: auto;
        min-height: 0;
        padding: 13px 18px 20px;
        overscroll-behavior: contain;
    }
    section { display: flex; flex-direction: column; gap: 5px; }
    section + section { margin-top: 13px; }
    h2 { margin: 12px 0 8px; font-size: 16px; }
    h3 { color: var(--menu-text-dimmed-color); margin-bottom: 4px; font-size: 13px; font-weight: 500; }
    .status { color: var(--menu-text-dimmed-color); font-size: 14px; margin: 6px 0 12px; }
    .status button { background: var(--menu-button-background-color); padding: 5px 12px; border-radius: 3px; }

    footer { display: flex; justify-content: space-between; }
    footer button {
        display: flex;
        align-items: center;
        gap: 16px;
        min-width: 117px;
        border-radius: 3px;
        padding: 5px 7px;
        background: var(--menu-button-container-background-color);
        font-size: 14px;
        font-weight: 500;
    }
    footer button:hover { background: var(--menu-icon-text-button-accent-color); }
    .footer-icon {
        display: grid;
        place-items: center;
        width: 33px;
        height: 33px;
        border-radius: 2px;
        background: var(--menu-icon-text-button-icon-background-color);
    }

    @media (max-width: 1100px), (max-height: 630px) { .options-screen { zoom: .8; } }
    @media (max-width: 900px), (max-height: 530px) { .options-screen { zoom: .667; } }
    @media (max-width: 650px), (max-height: 390px) { .options-screen { zoom: .5; } }
</style>
