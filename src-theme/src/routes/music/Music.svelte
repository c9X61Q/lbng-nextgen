<script lang="ts">
    import {onMount, tick} from "svelte";
    import {escapeLayer} from "../../integration/escape";
    import {appearance, defaults, draft, editing, editAppearance} from "../../theme/appearance";
    import {materialPalette} from "../../theme/material";
    import SymbolIcon from "../clickgui/card/SymbolIcon.svelte";
    import {modes, request, time, type CloudList, type Library, type PlayerState, type Track} from "./music";
    import Icon from "./Icon.svelte";
    import Cover from "./Cover.svelte";

    let player: PlayerState = {revision: 0, status: "IDLE", position: 0, duration: 0, volume: .7, index: -1,
        mode: "SEQUENTIAL", line: -1, offset: 0};
    let library: Library = {queue: [], lists: [], lyrics: []};
    type View = "queue" | "lists" | "local" | "cloud" | "results" | "lyrics";
    let view: View = "queue";
    let query = "", heading = "", listName = "", notice = "", loading = false;
    let localId: number | undefined;
    let results: Track[] = [], cloud: CloudList[] = [];
    let search: HTMLInputElement;
    let scroll: HTMLDivElement;
    let seek: number | undefined, volume: number | undefined, unmuted = .7;
    let selected: Track | undefined;
    let dialog: "add" | "more" | "create" | "clear" | "delete" | undefined;
    let row = 0;
    let closed = false;
    let serial = 0;
    let timeout: number;
    let pending: AbortController | undefined;
    const lifetime = new AbortController();
    const layer = escapeLayer(() => dialog = undefined);
    $: layer.setOpen(!!dialog);
    $: theme = $editing ? $draft : $appearance;
    $: colors = materialPalette(theme.monet ? theme.seed : defaults.seed);
    $: current = library.track;
    $: duration = player.duration || current?.durationMillis || 0;
    $: playing = player.status === "PLAYING";
    $: line = library.lyrics[player.line];
    $: next = library.lyrics[player.line + 1];
    $: local = library.lists.find(item => item.id === localId);
    $: songs = view === "results" ? results : view === "local" ? local?.tracks ?? [] : library.queue;
    $: total = Math.floor(songs.reduce((sum, item) => sum + item.durationMillis, 0) / 1000);
    $: queueIndex = player.index;
    $: if (view === "queue" && queueIndex >= 0) revealTrack(queueIndex);
    $: if (view === "lyrics" && player.line >= 0) centerLyric(player.line);
    $: if (current?.id) resetSeek(current.id);

    function resetSeek(_id: number) { seek = undefined; }
    async function revealTrack(index: number) {
        await tick();
        if (view === "queue") scroll?.children[index]?.scrollIntoView({block: "nearest"});
    }

    async function centerLyric(index: number) {
        await tick();
        scroll?.children[index]?.scrollIntoView({block: "center", behavior: "smooth"});
    }

    function message(text: string) {
        clearTimeout(timeout);
        notice = text;
        timeout = window.setTimeout(() => notice = "", 2800);
    }

    async function refresh() {
        const n = ++serial;
        const state = await request<PlayerState>("?revision=" + player.revision, undefined, lifetime.signal);
        if (closed || serial !== n) return;
        if (state.library) library = state.library;
        player = state;
    }

    onMount(() => {
        let timer: number;
        async function poll() {
            try { await refresh(); }
            catch { if (!closed) message("正在重新连接播放器…"); }
            if (!closed) timer = window.setTimeout(poll, playing ? 220 : 650);
        }
        void poll();
        return () => {
            closed = true;
            lifetime.abort();
            pending?.abort();
            clearTimeout(timer);
            clearTimeout(timeout);
        };
    });

    async function act(action: string, data: object = {}, success = "") {
        try {
            await request("", {action, ...data});
            if (closed || ["close", "settings", "account"].includes(action)) return;
            dialog = undefined;
            if (success) message(success);
            await refresh();
        } catch (err) {
            if (!closed) message((err as Error).message);
        }
    }

    function change(to: View) {
        pending?.abort();
        loading = false;
        view = to;
        dialog = undefined;
        if (scroll) scroll.scrollTop = 0;
    }

    async function browse(playlist?: CloudList, showCloud = false) {
        if (!showCloud && !playlist && !query.trim()) { change("queue"); return; }
        change(showCloud ? "cloud" : "results");
        results = [];
        cloud = [];
        loading = true;
        const abort = pending = new AbortController();
        heading = playlist?.name ?? query.trim();
        try {
            if (showCloud) cloud = await request<CloudList[]>("/playlists", undefined, abort.signal);
            else {
                const key = playlist ? "playlist=" + playlist.id : "q=" + encodeURIComponent(heading);
                const data = await request<Track[]>("/results?" + key, undefined, abort.signal);
                if (!abort.signal.aborted) results = data;
            }
        } catch (err) {
            if (!abort.signal.aborted) message((err as Error).message);
        } finally {
            if (pending === abort) loading = false;
        }
    }

    function play(song: Track, index: number) {
        const action = view === "local" ? "playList" : view === "results" ? "result" : "play";
        void act(action, {index, id: song.id, list: localId});
    }

    function menu(kind: typeof dialog, item?: Track, index = 0) {
        selected = item;
        row = index;
        listName = "";
        dialog = kind;
    }

    function keydown(e: KeyboardEvent) {
        if ($editing || dialog || e.isComposing) return;
        if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "f") {
            e.preventDefault(); search.focus(); search.select();
        }
        if (e.code === "Space" && !(e.target instanceof HTMLInputElement) && !(e.target instanceof HTMLButtonElement)) {
            e.preventDefault();
            if (!e.repeat) void act("toggle");
        }
    }
</script>

<svelte:window on:keydown={keydown} on:resize={() => revealTrack(queueIndex)}/>

<div class="stage">
    <section class="player" class:glass={theme.glass} style={colors} aria-label="音乐播放器">
        <header>
            <span class="brand"><SymbolIcon name="music" size={24}/></span>
            <h1>音乐</h1>
            <button class="chip app-action" title="网易云音乐账户" aria-label="网易云音乐账户" on:click={() => act("account")}>
                <SymbolIcon name="person" size={20}/><span>网易云音乐</span>
            </button>
            <span class="space"></span>
            <button class="icon" title="外观" aria-label="外观" on:click={editAppearance}><SymbolIcon name="palette"/></button>
            <button class="icon" title="歌词设置" aria-label="歌词设置" on:click={() => act("settings")}><SymbolIcon name="settings"/></button>
            <button class="chip app-action" class:lit={view === "lyrics"} aria-label="同步歌词" title="同步歌词" aria-pressed={view === "lyrics"}
                on:click={() => change(view === "lyrics" ? "queue" : "lyrics")}>
                <Icon name="lyrics"/><span>歌词</span>
            </button>
            <button class="icon" aria-label="关闭播放器" on:click={() => act("close")}><SymbolIcon name="close"/></button>
        </header>

        <div class="columns">
            <article aria-label="当前曲目">
                <div class="artwork"><Cover id={current?.id} large/></div>
                <div class="track-info">
                    <div class="track-text">
                        <h2 title={current?.title}>{current?.title || "还没有播放歌曲"}</h2>
                        <p class="artist">{current?.artists.join(" / ") || "搜索歌曲或打开歌单"}</p>
                    </div>
                    {#if current}
                        <button class="favorite icon" title="收藏到歌单" aria-label="收藏到歌单" on:click={() => menu("add", current)}>
                            <SymbolIcon name="heart"/>
                        </button>
                    {/if}
                </div>
                {#if player.status === "ERROR"}
                    <p class="caption playback-error" role="status" title={player.error}>
                        <strong>播放失败，按播放键重试</strong>
                        {#if player.error}<span>{player.error}</span>{/if}
                    </p>
                {:else if current}
                    <button class="caption" class:has-line={!!line} title="查看完整歌词" on:click={() => change("lyrics")}>
                        {#if line}
                            <strong title={line.text}>{#if player.sung != null}{line.text.slice(0, player.sung)}<span>{line.text.slice(player.sung)}</span>{:else}{line.text}{/if}</strong>
                            {#if line.translation || next}<span>{line.translation || next?.text}</span>{/if}
                        {:else}
                            <strong>{player.status === "LOADING" ? "正在加载…" : "暂无同步歌词"}</strong>
                            {#if current.album}<span>{current.album}</span>{/if}
                        {/if}
                    </button>
                {/if}
            </article>

            <div class="library">
                <nav>
                    <div class="segments" role="group" aria-label="音乐库">
                        <button aria-pressed={view === "queue"} on:click={() => change("queue")}>
                            播放队列 <small>{library.queue.length}</small>
                        </button>
                        <button aria-pressed={["lists","local","cloud"].includes(view)} on:click={() => change("lists")}>
                            歌单
                        </button>
                    </div>
                    <form class="search" on:submit|preventDefault={() => browse()}>
                        <button aria-label="搜索" type="submit"><Icon name="search"/></button>
                        <input bind:this={search} bind:value={query} maxlength="128" placeholder="搜索歌曲、歌手" aria-label="搜索歌曲、歌手"/>
                        {#if query}<button type="button" aria-label="清除搜索" on:click={() => {query = ""; change("queue");}}><Icon name="close" size={16}/></button>{/if}
                    </form>
                    {#if view === "queue" && songs.length}
                        <button class="icon clear-queue" aria-label="清空队列" title="清空队列" on:click={() => menu("clear")}><Icon name="trash" size={19}/></button>
                    {/if}
                </nav>
                <div class="head" class:queue-head={view === "queue"}>
                    {#if view === "queue"}
                        <span class="number">#</span>曲目<span class="space"></span><span class="time">时长</span>
                    {:else if view === "lists" || view === "cloud"}
                        <button class="chip" class:lit={view === "lists"} on:click={() => change("lists")}>本地歌单</button>
                        <button class="chip" class:lit={view === "cloud"} on:click={() => browse(undefined, true)}>云端歌单</button>
                        <span class="space"></span>
                        {#if view === "lists"}<button on:click={() => menu("create")}><Icon name="plus" size={16}/>新建歌单</button>{/if}
                    {:else}
                        <button class="back" aria-label="返回" on:click={() => change(view === "local" ? "lists" : "queue")}><Icon name="back" size={18}/><span>返回</span></button>
                        <b>{view === "lyrics" ? "同步歌词" : view === "local" ? local?.name : heading}</b>
                        <span class="space"></span>
                        {#if view === "local" && local}
                            <button on:click={() => act("listMode", {list: localId})}>{local.mode === "Sequential" ? "顺序播放" : "单曲循环"}</button>
                            <button class="list-play" aria-label="播放全部" title="播放全部" on:click={() => act("playList", {list: localId})}><Icon name="play" size={15}/><span>播放全部</span></button>
                            <button class="icon" aria-label="删除歌单" title="删除歌单" on:click={() => menu("delete")}><Icon name="trash" size={18}/></button>
                        {/if}
                    {/if}
                </div>
                <div class="scroll" bind:this={scroll}>
                    {#if loading}
                        <p class="empty">正在加载…</p>
                    {:else if view === "lists"}
                        {#each library.lists as list (list.id)}
                            <button class="list" on:click={() => {localId = list.id; change("local");}}>
                                <Cover id={list.tracks[0]?.id}/><b>{list.name}</b><span class="space"></span>{list.tracks.length} 首
                            </button>
                        {:else}
                            <button class="empty" on:click={() => menu("create")}><Icon name="plus" size={24}/>新建第一个歌单</button>
                        {/each}
                    {:else if view === "cloud"}
                        {#each cloud as list (list.id)}
                            <button class="list" on:click={() => browse(list)}><Icon name="music"/><b>{list.name}</b><span class="space"></span>{list.trackCount} 首</button>
                        {:else}
                            <button class="empty" on:click={() => act("account")}><Icon name="user"/>登录或切换网易云账户</button>
                        {/each}
                    {:else if view === "lyrics"}
                        {#each library.lyrics as lyric, i}
                            <button class="lyric" class:lit={player.line === i} on:click={() => act("seek", {id: current?.id, value: Math.max(0, lyric.time + player.offset)})}>
                                {lyric.text}{#if lyric.translation}<span>{lyric.translation}</span>{/if}
                            </button>
                        {:else}<p class="empty">暂无同步歌词</p>{/each}
                    {:else}
                        {#each songs as song, i}
                            {@const active = song.id === current?.id && (view !== "queue" || i === player.index)}
                            <div class="row" class:active>
                                <button class="song" aria-current={active ? "true" : undefined} on:click={() => play(song, i)}>
                                    <span class="number">{#if active}<Icon name={playing ? "music" : "pause"} size={19}/>{:else}{String(i+1).padStart(2,"0")}{/if}</span>
                                    <Cover id={song.id}/>
                                    <span class="meta"><b>{song.title}</b><span>{song.artists.join(" / ")}</span></span>
                                </button>
                                <button class="add" title="添加到歌单" aria-label={"添加到歌单 " + song.title} on:click={() => menu("add", song, i)}><Icon name="plus" size={18}/></button>
                                <span class="time">{time(song.durationMillis)}</span>
                                <button class="more" aria-label={"更多操作 " + song.title} on:click={() => menu("more", song, i)}><Icon name="more"/></button>
                            </div>
                        {:else}
                            {#if view === "queue"}
                                <button class="empty" on:click={() => search.focus()}><Icon name="search" size={26}/>队列为空，搜索歌曲或歌手</button>
                            {:else}
                                <p class="empty">{view === "local" ? "歌单还没有歌曲" : "未找到歌曲"}</p>
                            {/if}
                        {/each}
                    {/if}
                </div>
                <div class="summary" class:queue-summary={view === "queue"}>
                    {#if view === "lists"}{library.lists.length} 个本地歌单
                    {:else if view === "cloud"}{cloud.length} 个云端歌单
                    {:else if view === "lyrics"}点击歌词跳转播放进度
                    {:else}
                        {songs.length} 首歌曲 · {Math.floor(total / 60)} 分 {total % 60} 秒
                    {/if}
                </div>
            </div>
        </div>

        <footer>
            <div class="progress">
                <span>{time(seek ?? player.position)}</span>
                <input type="range" aria-label="播放进度" min="0" max={duration || 1} disabled={!duration}
                    style:--amount={Math.min(100, 100 * (seek ?? player.position) / (duration || 1)) + "%"}
                    value={seek ?? player.position} on:input={e => seek = +e.currentTarget.value}
                    on:change={async e => {await act("seek", {id: current?.id, value: +e.currentTarget.value}); seek = undefined;}}/>
                <span>{time(duration)}</span>
            </div>
            <div class="transport">
                <button class="chip mode" title="切换播放模式" aria-label={"切换播放模式，当前为" + modes[player.mode]} on:click={() => act("mode")}>
                    <Icon name={player.mode}/><span>{modes[player.mode]}</span>
                </button>
                <div class="buttons">
                    <button class="icon" aria-label="上一首" on:click={() => act("previous")}><Icon name="previous" size={20}/></button>
                    <button class="play" aria-label={playing ? "暂停" : "播放"} disabled={player.status === "LOADING" || (!current && !library.queue.length)} on:click={() => act("toggle")}>
                        <Icon name={playing ? "pause" : "play"} size={24}/>
                    </button>
                    <button class="icon" aria-label="下一首" on:click={() => act("next")}><Icon name="next" size={20}/></button>
                </div>
                <div class="volume">
                    <button class="icon" aria-label={player.volume ? "静音" : "取消静音"}
                        on:click={() => {if (player.volume) unmuted = player.volume; act("volume", {value: player.volume ? 0 : unmuted});}}>
                        <Icon name={(volume ?? player.volume) ? "volume" : "mute"} size={21}/>
                    </button>
                    <input type="range" aria-label="音量" min="0" max="1" step=".01" value={volume ?? player.volume}
                        style:--amount={(volume ?? player.volume) * 100 + "%"} on:input={e => volume = +e.currentTarget.value}
                        on:change={async e => {await act("volume", {value: +e.currentTarget.value}); volume = undefined;}}/>
                    <span>{Math.round((volume ?? player.volume) * 100)}%</span>
                </div>
            </div>
        </footer>
        {#if dialog}
            <button class="backdrop" aria-label="取消" on:click={() => dialog = undefined}></button>
            <div role="dialog" aria-modal="true" aria-label="歌曲操作" class="dialog">
                <div class="dialog-title"><b>{dialog === "clear" ? "清空播放队列？" : dialog === "delete" ? "删除歌单「" + local?.name + "」？" : selected?.title || "新建歌单"}</b>
                    <button aria-label="关闭" on:click={() => dialog = undefined}><Icon name="close"/></button>
                </div>
                {#if dialog === "more" && selected}
                    <button on:click={() => dialog = "add"}><Icon name="plus"/>添加到歌单</button>
                    {#if view !== "queue"}<button on:click={() => act("enqueue", {id: selected?.id}, "已加入队列")}><Icon name="add"/>加入播放队列</button>{/if}
                    {#if view === "queue" || view === "local"}
                        <button on:click={() => act(view === "queue" ? "remove" : "unlist", {index: row, list: localId, id: selected?.id})}>
                            <Icon name="trash"/>{view === "queue" ? "从队列移除" : "从歌单移除"}
                        </button>
                    {/if}
                {:else if dialog === "clear" || dialog === "delete"}
                    <button class="lit" on:click={() => {const deleting = dialog === "delete"; act(deleting ? "delete" : "clear", {list: localId}).then(() => {if (deleting && !dialog) change("lists");});}}>
                        <Icon name="trash"/>{dialog === "clear" ? "确认清空" : "确认删除"}
                    </button>
                {:else}
                    {#if dialog === "add"}
                        <p>添加到歌单</p>
                        {#each library.lists as list (list.id)}
                            <button on:click={() => act("add", {id: selected?.id, list: list.id}, "已添加到「" + list.name + "」")}>
                                <Icon name="music"/><b>{list.name}</b>
                            </button>
                        {/each}
                    {/if}
                    <form on:submit|preventDefault={() => act("create", {name: listName, id: selected?.id}, selected ? "已创建歌单并添加歌曲" : "歌单已创建")}>
                        <input bind:value={listName} placeholder="新歌单名称" aria-label="新歌单名称" maxlength="48"/>
                        <button type="submit" class="lit" disabled={!listName.trim()}>{selected ? "新建并加入" : "新建"}</button>
                    </form>
                {/if}
            </div>
        {/if}
        {#if notice}<div class="notice" role="status">{notice}</div>{/if}
    </section>
</div>
<style lang="scss">
    .stage {
        position: fixed;
        inset: 0;
        display: grid;
        grid-template: minmax(0, 1fr) / minmax(0, 1fr);
        place-items: center;
        padding: 12px;
        background: #0003;
    }

    .player {
        --pane: var(--md-surfaceContainer);
        --row: var(--md-surfaceContainerHigh);
        --search-surface: var(--md-surfaceContainerHighest);
        --quiet: var(--md-onSurfaceVariant);
        position: relative;
        width: min(100%, 1120px);
        height: min(100%, 744px);
        min-height: 0;
        display: grid;
        grid-template-rows: auto minmax(0, 1fr) auto;
        overflow: hidden;
        background: var(--md-surface);
        color: var(--md-onSurface);
        border-radius: 28px;
        box-shadow: 0 12px 32px #050c204d, 0 2px 5px #03081830;
        font: 14px/1.4 "Roboto Variable", "Noto Sans CJK SC", "Microsoft YaHei", sans-serif;
        font-variant-numeric: tabular-nums;
        color-scheme: dark;

        &.glass {
            --pane: color-mix(in srgb, var(--md-surfaceContainerLow) 76%, transparent);
            --row: color-mix(in srgb, var(--md-surfaceContainerHigh) 68%, transparent);
            background: color-mix(in srgb, var(--md-surface) 77%, transparent);
            backdrop-filter: var(--frost);
        }
    }

    header, nav, .track-info, .volume, .buttons, .progress, .row, .head, .summary, .dialog-title, form {
        display: flex;
        align-items: center;
    }
    button, input { border: 0; background: none; font: inherit; color: inherit; }
    button {
        display: inline-flex;
        justify-content: center;
        align-items: center;
        gap: 8px;
        padding: 8px 12px;
        border-radius: 20px;
        color: var(--quiet);
        cursor: pointer;
        transition: background-color .16s, color .16s, border-radius .22s cubic-bezier(.2,0,0,1);
        &:hover:not(:disabled) { box-shadow: inset 0 0 0 100px color-mix(in srgb, currentColor 8%, transparent); }
        &:active:not(:disabled) { box-shadow: inset 0 0 0 100px color-mix(in srgb, currentColor 12%, transparent); }
        &:disabled { opacity: .57; cursor: default; }
        &:focus-visible { outline: 2px solid var(--md-primary); outline-offset: -2px; }
    }
    :is(button, input) { min-width: 0; }
    .space { flex: 1; }
    b, h2, .meta span, .artist, .caption > * { white-space: nowrap; text-overflow: ellipsis; overflow: hidden; }
    b { font-weight: 500; }
    .icon { width: 44px; height: 44px; flex: none; padding: 0; border-radius: 50%; }
    .chip { min-height: 40px; padding: 0 12px; border: 1px solid var(--md-outlineVariant); white-space: nowrap; }
    .lit, .chip.lit { color: var(--md-onSecondaryContainer); background: var(--md-secondaryContainer); border-color: transparent; }

    header { min-height: 56px; padding: 0 12px; gap: 4px; }
    .brand {
        display: grid; place-items: center; flex: none; width: 40px; height: 40px;
        border-radius: 15px; background: var(--md-primaryContainer); color: var(--md-onPrimaryContainer);
    }
    h1 { font-size: 22px; font-weight: 500; margin: 0 8px; }
    .columns { min-height: 0; display: grid; grid-template-rows: auto minmax(0, 1fr); gap: 8px; padding: 0 12px 8px; }
    article, .library { min-width: 0; min-height: 0; background: var(--pane); border-radius: 24px; }
    article {
        display: grid;
        grid-template-columns: 52px minmax(0, 1fr);
        align-items: center;
        gap: 8px 12px;
        padding: 8px 12px;
        border-radius: 20px;
    }
    .artwork { display: grid; place-items: center; align-self: stretch; --cover-icon: 26px; --cover-rounding: 12px; }
    .track-info { justify-content: space-between; gap: 8px; min-width: 0; }
    .track-text { min-width: 0; }
    h2 { margin: 0; font-size: 20px; line-height: 1.25; font-weight: 550; }
    .favorite { background: var(--md-secondaryContainer); color: var(--md-onSecondaryContainer); }
    .artist { margin: 4px 0 0; font-size: 14px; color: var(--quiet); line-height: 20px; }
    .caption {
        display: none; flex-direction: column; align-items: flex-start; justify-content: center;
        gap: 4px; min-height: 48px; margin: 0; padding: 8px 12px; text-align: left;
        background: var(--row); border-radius: 16px; min-width: 0;
    }
    .caption > * { width: 100%; }
    .caption strong { color: var(--md-onSurface); font-weight: 550; font-size: 16px; }
    .caption.has-line strong { color: var(--md-primary); }
    .caption span { color: var(--quiet); font-size: 13px; }
    .caption strong span { font-size: inherit; }
    .playback-error { display: flex; grid-column: 1 / -1; }
    .playback-error strong { color: var(--md-error); }

    .library { padding: 8px 12px; display: grid; grid-template-rows: auto auto minmax(0, 1fr) auto; }
    nav { min-width: 0; gap: 8px; margin-bottom: 8px; }
    .segments { display: flex; flex: none; border: 1px solid var(--md-outlineVariant); border-radius: 22px; overflow: hidden; }
    .segments button { height: 42px; padding: 0 14px; border-radius: 0; white-space: nowrap; font-weight: 500; }
    .segments button + button { border-left: 1px solid var(--md-outlineVariant); }
    .segments button[aria-pressed=true] { background: var(--md-secondaryContainer); color: var(--md-onSecondaryContainer); }
    small { border-radius: 8px; padding: 1px 6px; background: var(--md-surfaceContainerHighest); color: var(--quiet); font-size: 12px; }
    form { min-height: 44px; background: var(--search-surface); border-radius: 24px; padding: 0 4px; }
    form:focus-within { box-shadow: inset 0 0 0 2px var(--md-primary); }
    .search { flex: 1; min-width: 0; }
    .search button { width: 40px; height: 40px; padding: 0; flex: none; border-radius: 50%; }
    .search input { height: 42px; outline: none; }
    .clear-queue { background: var(--row); }
    input { flex: 1; user-select: text; }
    input::placeholder { color: var(--quiet); }
    .head, .summary { font-size: 13px; color: var(--quiet); gap: 5px; }
    .head { grid-row: 2; min-width: 0; flex-wrap: wrap; margin-bottom: 4px; }
    .head button { min-height: 40px; white-space: nowrap; }
    .head b { max-width: 240px; flex-shrink: 1; }
    .queue-head, .queue-summary { display: none; }
    .queue-head { padding-right: 60px; }
    .scroll { grid-row: 3; min-height: 0; overflow: auto; overscroll-behavior: contain; scrollbar-width: thin; scrollbar-color: var(--md-outlineVariant) transparent; }
    .scroll::-webkit-scrollbar, .dialog::-webkit-scrollbar { width: 4px; }
    .scroll::-webkit-scrollbar-thumb, .dialog::-webkit-scrollbar-thumb { background: var(--md-outlineVariant); }
    .row, .list, .lyric { min-height: 52px; border-radius: 5px; margin: 0 0 3px; background: var(--row); }
    .scroll > :first-child { border-top-left-radius: 18px; border-top-right-radius: 18px; }
    .scroll > :last-child { border-bottom-left-radius: 18px; border-bottom-right-radius: 18px; }
    .row { padding-right: 8px; transition: background-color .16s, border-radius .22s; }
    .row:hover, .row:focus-within { background: var(--md-surfaceContainerHighest); }
    .row.active { border-radius: 24px; color: var(--md-onSecondaryContainer); background: var(--md-secondaryContainer); }
    .row.active :is(.number, .meta span, .time) { color: inherit; }
    .number { width: 40px; flex: none; display: grid; place-items: center; color: var(--quiet); font-size: 13px; }
    .row.active .number { color: inherit; }
    .song { flex: 1; height: 52px; justify-content: flex-start; padding: 0; gap: 0; text-align: left; color: inherit; border-radius: inherit; }
    .song:hover:not(:disabled) { box-shadow: none; }
    .meta { display: grid; min-width: 0; gap: 2px; margin: 0 12px; }
    .meta b, .list b { font-size: 15px; color: var(--md-onSurface); }
    .row.active .meta b { color: inherit; }
    .meta span { color: var(--quiet); font-size: 12px; }
    .add, .more { width: 42px; height: 42px; padding: 0; flex: none; border-radius: 50%; }
    .add { color: inherit; }
    .row:hover .add, .row:focus-within .add { color: var(--md-onPrimaryContainer); background: var(--md-primaryContainer); }
    @media (hover: hover) {
        .add { opacity: 0; }
        .row:hover .add, .row:focus-within .add { opacity: 1; }
    }
    .time { width: 54px; flex: none; color: var(--quiet); text-align: right; }
    .more { margin-left: 6px; }
    .list { width: 100%; gap: 12px; padding: 0 14px; }
    .lyric { flex-direction: column; width: 100%; padding: 10px 14px; font-size: 17px; }
    .lyric.lit { border-radius: 22px; color: var(--md-onSecondaryContainer); font-size: 19px; font-weight: 550; }
    .lyric span { color: var(--quiet); font-size: 13px; }
    .empty { height: 100%; width: 100%; display: grid; place-content: center; gap: 8px; color: var(--quiet); }
    .empty :global(svg) { margin: auto; }
    .summary { grid-row: 4; min-height: 32px; padding: 0 4px; }

    footer { display: grid; padding: 4px 16px 8px; background: var(--pane); }
    .transport { display: grid; grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr); align-items: center; }
    .mode { justify-self: start; }
    .buttons { gap: 8px; }
    .buttons .icon { background: var(--row); color: var(--md-onSurface); }
    .play {
        width: 64px; height: 48px; border-radius: 18px; padding: 0;
        color: var(--md-onPrimary); background: var(--md-primary);
        &:active:not(:disabled) { border-radius: 24px; }
    }
    .volume, .progress { color: var(--quiet); font-size: 13px; gap: 12px; }
    .progress span { min-width: 40px; text-align: center; flex: none; }
    .volume { justify-self: end; gap: 6px; }
    .volume span { width: 36px; text-align: right; }
    input[type=range] {
        appearance: none; height: 28px; width: 96px; cursor: pointer;
        background: linear-gradient(to right, var(--md-primary) var(--amount), var(--md-secondaryContainer) var(--amount)) center / 100% 7px no-repeat;
        &:disabled { opacity: .6; cursor: default; }
        &:focus-visible { outline: 2px solid var(--md-primary); border-radius: 6px; }
    }
    input[type=range]::-webkit-slider-thumb { appearance: none; width: 4px; height: 20px; border-radius: 3px; background: var(--md-primary); }
    .progress input { width: auto; }

    .backdrop, .backdrop:hover:not(:disabled) {
        position: absolute; inset: 0; width: 100%; border-radius: 0;
        background: #0007; box-shadow: none; transition: none;
    }
    .dialog, .notice {
        position: absolute; left: 50%; transform: translate(-50%, -50%);
        background: var(--md-surfaceContainerHigh); color: var(--md-onSurface);
        padding: 19px; box-shadow: 0 20px 50px #0004; border-radius: 24px;
    }
    .dialog { top: 50%; width: min(384px, calc(100% - 24px)); max-height: 84%; overflow: auto; }
    .dialog-title { justify-content: space-between; font-size: 18px; margin-bottom: 9px; }
    .dialog > button { width: 100%; justify-content: flex-start; height: 43px; }
    .dialog p { color: var(--quiet); padding: 6px; }
    .dialog form { margin-top: 10px; padding-left: 12px; background: var(--md-surfaceContainerHighest); }
    .notice { bottom: 84px; transform: translateX(-50%); width: max-content; max-width: calc(100% - 24px); padding: 12px 22px; pointer-events: none; }

    @media (min-width: 680px) {
        article:has(.caption.has-line), article:has(.playback-error) {
            grid-template-columns: 52px minmax(0, 1.1fr) minmax(0, 1fr);
        }
        .caption.has-line, .playback-error { grid-column: auto; display: flex; }
    }

    @media (min-width: 900px) and (min-height: 528px) {
        .stage { padding: 24px; }
        header { min-height: 72px; gap: 8px; padding: 0 20px; }
        .brand { width: 46px; height: 46px; }
        h1 { font-size: 24px; }
        .columns {
            grid-template: minmax(0, 1fr) / minmax(256px, .82fr) minmax(0, 1.5fr);
            gap: 16px;
            padding: 0 16px 16px;
        }
        article, article:has(.caption.has-line), article:has(.playback-error) {
            grid-template: minmax(0, 1fr) auto auto / minmax(0, 1fr);
            align-items: stretch;
            gap: 12px;
            padding: 16px;
            border-radius: 24px;
        }
        .artwork {
            container-type: size;
            --cover-width: min(100cqw, 100cqh);
            --cover-icon: clamp(32px, 27cqh, 88px);
            --cover-rounding: 22px;
        }
        .track-info { padding: 0 4px; }
        h2 { font-size: 28px; }
        .artist { font-size: 15px; }
        .caption { display: flex; min-height: 56px; }
        .library { padding: 12px 12px 4px; }
        nav { gap: 12px; }
        .queue-head, .queue-summary { display: flex; }
        .queue-head { min-height: 24px; }
        .row, .list, .lyric, .song { min-height: 60px; }
        footer { padding: 4px 24px 12px; }
        .buttons { gap: 12px; }
    }

    @media (max-width: 600px) {
        .app-action { width: 44px; height: 44px; padding: 0; border-radius: 50%; }
        .app-action span, .volume > span { display: none; }
        .volume input { width: clamp(44px, 13vw, 76px); }
        .search button { width: 36px; }
        .time { width: 40px; }
        .number { width: 32px; }
    }

    @media (max-width: 440px) {
        .stage { padding: 8px; }
        .player { border-radius: 20px; }
        header { padding-inline: 8px; gap: 0; }
        h1 { margin-inline: 6px; }
        .columns { padding-inline: 8px; }
        .library { padding-inline: 8px; }
        .segments button { padding-inline: 10px; }
        .segments small, .time, .mode span, .head .back span, .head .list-play span { display: none; }
        .meta { margin: 0 8px; }
        .mode { width: 44px; padding: 0; }
        footer { padding-inline: 8px; }
        .buttons { gap: 4px; }
        .play { width: 52px; }
        .volume { gap: 2px; }
        .volume .icon { width: 40px; }
    }

    @media (prefers-reduced-motion: reduce) {
        button, .row { transition: none; }
    }
</style>
