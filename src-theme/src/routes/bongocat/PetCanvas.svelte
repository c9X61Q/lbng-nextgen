<script lang="ts">
    import {onMount} from "svelte";
    import {REST_BASE} from "../../integration/host";
    import {BongoCatRenderer, type Model} from "./renderer";

    const base = REST_BASE + "/api/v1/client/bongocat";
    let canvas: HTMLCanvasElement;

    onMount(() => {
        const abort = new AbortController();
        const options = {signal: abort.signal, cache: "no-store" as const};
        let renderer: BongoCatRenderer;
        let modelId: number | undefined;
        let revision: number | undefined;
        let timer: number;
        let drawnModel: number | undefined;

        function ready(next: boolean) {
            const drawn = next ? modelId : undefined;
            if (drawn !== drawnModel) {
                drawnModel = drawn;
                fetch(base + "/ready?model=" + (drawn ?? ""),
                    {method: "POST"}).catch(console.error);
            }
        }

        function fail(cause: unknown) {
            console.error("BongoCat rendering failed", cause);
            ready(false);
        }

        async function load(id: number) {
            const [description, image] = await Promise.all([
                fetch(base + "/model/" + id, options), fetch(base + "/atlas/" + id, options),
            ]);
            if (description.status === 404 || image.status === 404) return false;
            if (!description.ok || !image.ok) throw new Error("BongoCat assets could not load");
            const model: Model = await description.json();
            const texture = new Image();
            const url = URL.createObjectURL(await image.blob());
            try {
                texture.src = url;
                await texture.decode();
                if (abort.signal.aborted) return false;
                renderer.setModel(model, texture);
                modelId = id;
                return true;
            } finally {
                URL.revokeObjectURL(url);
            }
        }

        async function poll() {
            try {
                const after = revision === undefined ? "" : "?after=" + revision;
                const response = await fetch(base + "/frame" + after, options);
                if (response.status === 204) {
                    timer = window.setTimeout(poll, drawnModel === undefined ? 70 : 12);
                    return;
                }
                if (!response.ok) throw new Error("BongoCat frame unavailable");
                const frame = await response.arrayBuffer();
                const header = new DataView(frame);
                const id = header.getInt32(4, true);
                if (id !== modelId && !await load(id)) {
                    if (!abort.signal.aborted) timer = window.setTimeout(poll, 50);
                    return;
                }
                if (abort.signal.aborted) return;
                const drawn = renderer.draw(frame);
                if (drawn) revision = header.getInt32(0, true);
                ready(drawn);
                timer = window.setTimeout(poll, drawn ? 8 : 50);
            } catch (cause) {
                if (abort.signal.aborted) return;
                fail(cause);
                timer = window.setTimeout(poll, 700);
            }
        }

        function start() {
            revision = modelId = undefined;
            try {
                renderer = new BongoCatRenderer(canvas);
                poll();
            } catch (cause) {
                fail(cause);
            }
        }

        const contextLost = (event: Event) => {
            event.preventDefault();
            clearTimeout(timer);
            ready(false);
        };
        canvas.addEventListener("webglcontextlost", contextLost);
        canvas.addEventListener("webglcontextrestored", start);
        start();

        return () => {
            abort.abort();
            clearTimeout(timer);
            canvas.removeEventListener("webglcontextlost", contextLost);
            canvas.removeEventListener("webglcontextrestored", start);
            renderer?.close();
        };
    });
</script>

<canvas bind:this={canvas} aria-label="BongoCat"></canvas>

<style>
    canvas { display: block; width: 100%; height: 100%; pointer-events: none; }
</style>
