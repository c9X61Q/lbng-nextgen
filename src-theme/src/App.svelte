<script lang="ts">
    import Router, {location} from "svelte-spa-router";
    import {onMount} from "svelte";
    import {insertPersistentData} from "./integration/persistent_storage";
    import TabbedClickGui from "./routes/clickgui/TabbedClickGui.svelte";
    import Hud from "./routes/hud/Hud.svelte";
    import Title from "./routes/menu/title/Title.svelte";
    import AltManager from "./routes/menu/altmanager/AltManager.svelte";
    import ProxyManager from "./routes/menu/proxymanager/ProxyManager.svelte";
    import Menu from "./routes/menu/common/Menu.svelte";
    import MenuContent from "./routes/menu/common/MenuContent.svelte";
    import {menuWallpaper} from "./routes/menu/menu_wallpaper";
    import Music from "./routes/music/Music.svelte";
    import PetHud from "./routes/bongocat/PetHud.svelte";
    import {startAppearance} from "./theme/appearance";
    import AppearanceDialog from "./theme/AppearanceDialog.svelte";
    import Companion from "./routes/companion/Companion.svelte";

    const menuRoutes = {
        "/title": Title,
        "/altmanager": AltManager,
        "/proxymanager": ProxyManager,
    };

    const routes = {
        "/clickgui": TabbedClickGui,
        "/hud": Hud,
        "/music": Music,
        "/bongocat-hud": PetHud,
        "/companion": Companion,
    };

    onMount(() => {
        if (new URLSearchParams(window.location.search).has("lb_code") && $location === "/companion") {
            const url = new URL(window.location.href);
            url.searchParams.delete("lb_code");
            window.history.replaceState(window.history.state, "", url);
        }
        startAppearance();
        insertPersistentData().catch(console.error);
    });
</script>

<main>
    {#if $location in menuRoutes}
        <div class="menu" class:wallpaper={$menuWallpaper}></div>
        <Menu>
            <MenuContent><Router routes={menuRoutes}/></MenuContent>
        </Menu>
    {:else}
        <Router {routes}/>
    {/if}
</main>
{#if $location !== "/hud" && $location !== "/bongocat-hud"}
    <AppearanceDialog/>
{/if}

<style>
    .menu {
        position: fixed;
        inset: 0;
        pointer-events: none;
    }

    .wallpaper {
        background: #181a1b url("/backgrounds/background.png") center / cover;
    }
</style>
