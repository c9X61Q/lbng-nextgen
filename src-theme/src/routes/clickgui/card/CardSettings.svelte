<script lang="ts">
    import {onDestroy, onMount} from "svelte";
    import type {Module, ModuleSetting, ConfigurableSetting, InputBind, FloatSetting} from "../../../integration/types";
    import {getModuleSettings, setModuleSettings, resetModuleSettings} from "../../../integration/rest";
    import {escapeLayer} from "../../../integration/escape";
    import {listen} from "../../../integration/ws";
    import GenericSetting from "../setting/common/GenericSetting.svelte";
    import ConfigurableSettingEditor from "../setting/ConfigurableSetting.svelte";
    import BindSetting from "../setting/bind/BindSetting.svelte";
    import CardSwitch from "./CardSwitch.svelte";
    import CardSlider from "./CardSlider.svelte";
    import BongoCatImport from "../BongoCatImport.svelte";
    import SymbolIcon from "./SymbolIcon.svelte";
    import {fieldText, pagesFor} from "./material";
    import {symbolFor} from "./icons";

    let {module, zh, onclose, onbind}: {
        module: Module; zh: boolean; onclose: () => void; onbind: (name: string, bind: InputBind) => void;
    } = $props();
    let config = $state<ConfigurableSetting>();
    let page = $state(0);
    let error = $state(false);
    let confirming = $state(false);
    let resetting = $state(false);
    let editorRevision = $state(0);
    let sequence = 0;
    let writes = Promise.resolve();
    let disposed = false;
    const fields = $derived(config?.value ?? []);
    const pages = $derived(pagesFor(module.name, fields, zh));
    $effect(() => {
        if (page && page >= pages.length) page = 0;
    });
    const bindIndex = $derived(fields.findIndex(v => v.name === "Bind" && v.valueType === "BIND"));
    const layer = escapeLayer(() => confirming = false);
    $effect(() => layer.setOpen(confirming));
    const numeric = (setting: ModuleSetting) => setting.valueType === "FLOAT" || setting.valueType === "INT";

    async function load(keepEditors = false) {
        if (disposed) return;
        const request = ++sequence;
        try {
            const response = await getModuleSettings(module.name);
            if (request !== sequence) return;
            config = response;
            if (!keepEditors) editorRevision++;
            error = false;
        } catch { if (request === sequence) error = true; }
    }
    onMount(() => { void load(); });
    onDestroy(() => {
        // Changing LayoutMode can unmount the panel before the PUT response arrives.
        disposed = true;
        sequence++;
    });
    listen("moduleActivation", e => { if (e.moduleName === "ClickGUI") void writes.then(() => load()); });

    function save(index: number) {
        if (!config) return;
        const name = module.name;
        const value = $state.snapshot(fields[index]);
        // Queue individual fields. Never send unrelated cached settings back to the client.
        const update = {...config, value: [value]};
        const request = ++sequence;
        writes = writes.then(async () => {
            await setModuleSettings(name, update);
            // The server's layout event swaps the entire GUI, including this editor.
            if (name === "ClickGUI" && value.name === "LayoutMode") return;
            if (!disposed && value.valueType === "BIND") onbind(name, value.value as InputBind);
            // Preserve focus and open pickers while refreshing dependent settings.
            if (request === sequence) await load(true);
        }).catch(() => { error = true; });
    }
    async function reset() {
        resetting = true;
        try {
            await writes;
            await resetModuleSettings(module.name);
            await load();
            confirming = false;
        } catch { error = true; }
        finally { resetting = false; }
    }
</script>

<aside class="card-details">
    <header>
        <span class="medal"><SymbolIcon name={symbolFor(module.category, module.name)} size={24}/></span>
        <span class="caption">
            <strong>{module.displayName || module.name}</strong>
            <small>{module.displayName && module.displayName !== module.name ? module.name : module.category}</small>
        </span>
        <button class="icon" title={zh ? "恢复默认参数" : "Restore defaults"} onclick={() => confirming = !confirming}>
            <SymbolIcon name="reset"/>
        </button>
        <button class="icon" title={zh ? "收起参数窗" : "Collapse settings"} onclick={onclose}><SymbolIcon name="collapse"/></button>
    </header>
    {#if error}
        <button class="error" onclick={() => load()}>{zh ? "操作失败，点击重新读取" : "Update failed. Reload"}</button>
    {/if}
    {#if confirming}
        <div class="reset-confirm">
            <p>{zh ? "恢复此模块的默认参数？保留开关、按键和隐藏状态。" : "Restore parameters? Keep activation, bind and visibility."}</p>
            <button disabled={resetting} onclick={() => confirming = false}>{zh ? "取消" : "Cancel"}</button>
            <button disabled={resetting} onclick={reset}>{zh ? "恢复默认" : "Restore"}</button>
        </div>
    {:else if config}
        {#if pages.length > 1}
            <div class="page-tabs">
                {#each pages as item, i}
                    <button aria-pressed={page === i} onclick={() => page = i}>
                        {#if page === i}<SymbolIcon name="tick" size={17}/>{/if}{item.title}
                    </button>
                {/each}
            </div>
        {/if}
        {#key page}
            <div class="parameters">
                {#if module.name === "BongoCat" && page === 0}
                    <BongoCatImport {zh} onimport={() => writes.then(() => load())}/>
                {/if}
                {#each pages[page]?.indices ?? [] as i (fields[i].name + i)}
                    {@const field = fields[i]}
                    {@const label = fieldText(module.name, field, zh)}
                    <div class="parameter" title={field.description?.startsWith("liquidbounce.") ? label : field.description || label} data-setting={field.name}
                        class:number={numeric(field)} class:boolean={field.valueType === "BOOLEAN"}>
                        {#if field.valueType === "BOOLEAN"}
                            <span>{label}</span>
                            <CardSwitch {label} checked={field.value === true} onchange={() => {
                                field.value = !field.value;
                                save(i);
                            }}/>
                        {:else if numeric(field)}
                            <CardSlider setting={field as FloatSetting} {label} {zh}
                                onchange={number => {field.value = number; save(i)}}/>
                        {:else}
                            {#key editorRevision}
                                {#if module.name === "AutoMace" && field.name === "Arbitration"}
                                    <ConfigurableSettingEditor path="clickgui.AutoMace" hideExpandControl
                                        bind:setting={config.value[i]} on:change={() => save(i)}/>
                                {:else}
                                    <GenericSetting path={"clickgui." + module.name} bind:setting={config.value[i]} on:change={() => save(i)}/>
                                {/if}
                            {/key}
                        {/if}
                    </div>
                {:else}
                    <p class="empty">{zh ? "无可调参数" : "No parameters"}</p>
                {/each}
            </div>
        {/key}
        {#if bindIndex >= 0}
            <div class="card-bind">
                <SymbolIcon name="keyboard" size={20}/>
                <BindSetting label={zh ? "绑定按键" : "Key bind"} bind:setting={config.value[bindIndex]} on:change={() => save(bindIndex)}/>
            </div>
        {/if}
    {/if}
</aside>
