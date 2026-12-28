<script lang="ts">
    import {onMount, tick} from "svelte";
    import CardSwitch from "../clickgui/card/CardSwitch.svelte";
    import {acknowledgeNativeHud, getNativeHud, setNativeHud, setWidget, type NativeHud, type Widget, type WidgetLayout} from "./native_hud";

    let {zh}: {zh: boolean} = $props();
    let hud = $state<NativeHud>();
    let selected = $state("ArrayList");
    let preview = $state<HTMLDivElement>();
    let busy = $state(false);
    let failed = $state(false);
    let startupReady = $state(false);
    let drag = $state<{id: string; pointer: number; dx: number; dy: number; x: number; y: number}>();
    const active = $derived(hud?.widgets.find(widget => widget.id === selected));
    const label = (widget: Widget) => zh ? widget.chinese : widget.label;
    const clamp = (position: number) => Math.min(1, Math.max(0, position));

    async function run(action: () => Promise<NativeHud>) {
        if (busy) return;
        busy = true;
        try {
            hud = await action();
            if (hud.awaitingCompanion && !startupReady) {
                await tick();
                await acknowledgeNativeHud();
                startupReady = true;
            }
            failed = false;
        } catch {
            failed = true;
        } finally {
            busy = false;
        }
    }

    onMount(() => { void run(getNativeHud); });

    function edit(widget: Widget, changes: Partial<WidgetLayout>) {
        const {shown, x, y, scale} = widget;
        void run(() => setWidget(widget.id, {shown, x, y, scale, ...changes}));
    }

    function startDrag(widget: Widget, event: PointerEvent) {
        if (busy || drag || !hud || !preview || event.button !== 0) return;
        const rect = preview.getBoundingClientRect();
        const {left, top} = widget.bounds;
        selected = widget.id;
        drag = {
            id: widget.id, pointer: event.pointerId, x: left, y: top,
            dx: (event.clientX - rect.left) * hud.width / rect.width - left,
            dy: (event.clientY - rect.top) * hud.height / rect.height - top,
        };
        preview.setPointerCapture(event.pointerId);
    }

    function moveDrag(event: PointerEvent) {
        if (!hud || !preview || !drag || event.pointerId !== drag.pointer) return;
        const widget = hud.widgets.find(widget => widget.id === drag?.id);
        if (!widget) return;
        const rect = preview.getBoundingClientRect();
        const availableX = Math.max(0, hud.width - widget.bounds.width);
        const availableY = Math.max(0, hud.height - widget.bounds.height);
        drag.x = Math.min(availableX, Math.max(0, (event.clientX - rect.left) * hud.width / rect.width - drag.dx));
        drag.y = Math.min(availableY, Math.max(0, (event.clientY - rect.top) * hud.height / rect.height - drag.dy));
    }

    function finishDrag(event: PointerEvent) {
        if (!hud || !drag || event.pointerId !== drag.pointer) return;
        const {id, x, y} = drag;
        drag = undefined;
        const widget = hud.widgets.find(widget => widget.id === id);
        if (!widget || x === widget.bounds.left && y === widget.bounds.top) return;
        edit(widget, {
            x: clamp(x / Math.max(1, hud.width - widget.bounds.width)),
            y: clamp(y / Math.max(1, hud.height - widget.bounds.height)),
        });
    }

    function cancelDrag(event: PointerEvent) {
        if (event.pointerId === drag?.pointer) drag = undefined;
    }

    function axisPosition(widget: Widget, axis: "x" | "y") {
        if (!hud) return 0;
        if (widget[axis] >= 0) return widget[axis];
        return axis === "x" ? clamp(widget.bounds.left / Math.max(1, hud.width - widget.bounds.width))
            : clamp(widget.bounds.top / Math.max(1, hud.height - widget.bounds.height));
    }
</script>

<svelte:window onpointermove={moveDrag} onpointerup={finishDrag} onpointercancel={cancelDrag}/>

{#if failed}
    <p class="error" role="alert">{zh ? "无法读取或保存 HUD。" : "Could not read or save the HUD."}
        <button type="button" onclick={() => run(getNativeHud)}>{zh ? "重试" : "Retry"}</button>
    </p>
{/if}
{#if hud}
    {#if startupReady}
        <p class="startup-ready" role="status">{zh ? "HUD 已就绪，可以返回游戏。" : "HUD is ready. You can return to Minecraft."}</p>
    {/if}
    <section class="mode">
        <div>
            <h2>{zh ? "游戏内原生绘制" : "Native in-game HUD"}</h2>
            <p>{zh ? "使用下方布局。关闭网页后仍会显示。" : "Apply this layout in Minecraft. It stays visible when the browser closes."}</p>
        </div>
        <CardSwitch checked={hud.nativeRenderer} label={zh ? "游戏内原生绘制" : "Native in-game HUD"}
            disabled={busy || hud.nativeRendererRequired} onchange={() => run(() => setNativeHud(!hud!.nativeRenderer))}/>
    </section>

    <div class="layout">
        <section class="preview-card">
            <h2>{zh ? "布局预览" : "Layout preview"}</h2>
            <div class="preview" bind:this={preview} style:aspect-ratio={hud.width + "/" + hud.height}>
                {#each hud.widgets as widget (widget.id)}
                    {@const left = drag?.id === widget.id ? drag.x : widget.bounds.left}
                    {@const top = drag?.id === widget.id ? drag.y : widget.bounds.top}
                    <button type="button" class="widget" class:hidden={!widget.shown} aria-pressed={selected === widget.id}
                        title={label(widget)}
                        style:left={left / hud.width * 100 + "%"} style:top={top / hud.height * 100 + "%"}
                        style:width={Math.min(100, widget.bounds.width / hud.width * 100) + "%"}
                        style:height={Math.min(100, widget.bounds.height / hud.height * 100) + "%"}
                        onclick={() => selected = widget.id}
                        onpointerdown={event => startDrag(widget, event)}>
                        {label(widget)}
                    </button>
                {/each}
            </div>
        </section>

        {#if active}
            <section class="properties">
                <label>
                    <span>{zh ? "组件" : "Widget"}</span>
                    <span class="widget-select">
                        <select bind:value={selected}>
                            {#each hud.widgets as widget (widget.id)}<option value={widget.id}>{label(widget)}</option>{/each}
                        </select>
                    </span>
                </label>
                <div class="visibility">
                    <span>{zh ? "显示" : "Visible"}</span>
                    <CardSwitch checked={active.shown} label={label(active)} disabled={busy}
                        onchange={() => edit(active!, {shown: !active!.shown})}/>
                </div>
                {#each ["x", "y"] as axis}
                    {@const coordinate = axis as "x" | "y"}
                    <label class="slider">
                        <span>{coordinate === "x" ? (zh ? "水平位置" : "Horizontal position") : (zh ? "垂直位置" : "Vertical position")}</span>
                        <input type="range" min="0" max="1" step="0.01" value={axisPosition(active, coordinate)}
                            disabled={busy} onchange={event => edit(active!, {[coordinate]: event.currentTarget.valueAsNumber})}>
                    </label>
                {/each}
                <label class="slider">
                    <span>{zh ? "缩放" : "Scale"} <output>{Math.round(active.scale * 100)}%</output></span>
                    <input type="range" min="0.5" max="2" step="0.05" value={active.scale}
                        disabled={busy} onchange={event => edit(active!, {scale: event.currentTarget.valueAsNumber})}>
                </label>
                <button type="button" class="reset" disabled={busy} onclick={() => edit(active!, {x: -1, y: -1, scale: 1})}>
                    {zh ? "恢复默认位置和大小" : "Reset position and size"}
                </button>
            </section>
        {/if}
    </div>
{:else if busy}
    <p role="status">{zh ? "正在读取 HUD…" : "Loading HUD…"}</p>
{/if}

<style>
    h2 { font-size: 1.125rem; font-weight: 550; }
    p { color: var(--md-onSurfaceVariant); }
    .startup-ready {
        padding: 12px 18px; margin-bottom: 14px; border-radius: 16px;
        background: var(--md-primaryContainer); color: var(--md-onPrimaryContainer);
    }
    .mode, .preview-card, .properties { background: var(--md-surfaceContainer); border-radius: 22px; padding: 18px; }
    .mode { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 14px; }
    .mode p { margin-top: 4px; }
    .layout { display: grid; grid-template-columns: minmax(0, 1fr) minmax(240px, 290px); gap: 14px; }
    .preview {
        position: relative; overflow: hidden; margin-top: 14px; border-radius: 14px; background: var(--md-surfaceContainerLowest);
        background-image: linear-gradient(90deg, var(--md-outlineVariant) 1px, transparent 1px),
            linear-gradient(var(--md-outlineVariant) 1px, transparent 1px);
        background-size: 10% 10%;
    }
    .widget {
        position: absolute; touch-action: none; cursor: grab; overflow: hidden; white-space: nowrap; text-overflow: ellipsis;
        padding: 0 5px; border-radius: 5px; border: 1px solid var(--md-outline); font-size: clamp(.55rem, 2vw, .8rem);
        color: var(--md-onSurface); background: var(--md-surfaceContainerHighest);
    }
    .widget[aria-pressed=true] { color: var(--md-onPrimaryContainer); background: var(--md-primaryContainer); z-index: 1; }
    .widget.hidden { opacity: .5; border-style: dashed; }
    .widget:active { cursor: grabbing; }
    .properties { display: grid; align-content: start; gap: 10px; }
    .properties label, .visibility { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
    .widget-select { position: relative; }
    .widget-select::after {
        content: ""; position: absolute; inset: 45% 14px auto auto; width: 7px; height: 7px;
        border: solid var(--md-onSurfaceVariant); border-width: 0 2px 2px 0; transform: rotate(45deg); pointer-events: none;
    }
    .widget-select select {
        appearance: none; min-height: 44px; padding: 0 35px 0 12px; border-radius: 12px; border: 1px solid var(--md-outline);
        background: var(--md-surfaceContainerHigh); color: var(--md-onSurface); font: inherit;
    }
    .widget-select select:focus-visible { outline: 2px solid var(--md-primary); outline-offset: 2px; }
    .properties .slider { display: grid; justify-content: stretch; gap: 4px; }
    .slider output { margin-left: 5px; color: var(--md-onSurfaceVariant); }
    .slider input { width: 100%; accent-color: var(--md-primary); min-height: 32px; }
    .reset, .error button {
        min-height: 40px; padding: 0 12px; background: var(--md-secondaryContainer); color: var(--md-onSecondaryContainer);
        border: 0; border-radius: 20px; cursor: pointer; font: inherit;
    }
    .error { color: var(--md-error); margin-bottom: 12px; }
    @media (max-width: 650px) { .layout { grid-template-columns: 1fr; } }
</style>
