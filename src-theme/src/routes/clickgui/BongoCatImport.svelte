<script lang="ts">
    import {REST_BASE} from "../../integration/host";

    let {zh = navigator.language.startsWith("zh"), onimport}: {
        zh?: boolean; onimport: () => Promise<void>;
    } = $props();
    let importing = $state(false);
    let status = $state("");

    async function importModel(source: "zip" | "folder") {
        importing = true;
        status = "";
        try {
            const response = await fetch(REST_BASE + "/api/v1/client/bongocat/import?source=" + source, {method: "POST"});
            const result: {name?: string; reason?: string} | null = await response.json().catch(() => null);
            if (!response.ok || !result) throw new Error(result?.reason ?? response.statusText);
            if (!result.name) return;
            await onimport();
            status = zh ? "已导入 " + result.name : "Imported " + result.name;
        } catch (error) {
            const detail = error instanceof Error ? error.message : String(error);
            status = (zh ? "导入失败。" : "Import failed. ") + detail;
        } finally {
            importing = false;
        }
    }
</script>

<div class="model-import">
    <span>{zh ? "导入模型" : "Import model"}</span>
    <div class="actions">
        <button disabled={importing} onclick={() => importModel("zip")}>ZIP</button>
        <button disabled={importing} onclick={() => importModel("folder")}>{zh ? "文件夹" : "Folder"}</button>
    </div>
    {#if importing || status}
        <small role="status">{importing ? (zh ? "正在导入…" : "Importing…") : status}</small>
    {/if}
</div>

<style>
    .model-import { display: grid; gap: 5px; padding: 8px 0; font-size: 12px; color: var(--clickgui-text-color); }
    .actions { display: flex; gap: 6px; }
    button {
        flex: 1; padding: 6px 9px; border: 1px solid var(--clickgui-input-border-color);
        border-radius: 100px; background: var(--clickgui-input-background-color);
        color: inherit; cursor: pointer; font: inherit;
    }
    button:disabled { opacity: .55; cursor: wait; }
    small { overflow-wrap: anywhere; }
</style>
