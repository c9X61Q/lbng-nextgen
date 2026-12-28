import {writable} from "svelte/store";
import {persistentDataLoaded, setItem} from "../../integration/persistent_storage";

const key = "menu.wallpaper";
export const menuWallpaper = writable(true);

persistentDataLoaded.then(() => menuWallpaper.set(localStorage.getItem(key) !== "false"));

export function toggleMenuWallpaper() {
    menuWallpaper.update(enabled => {
        const next = !enabled;
        void setItem(key, String(next));
        return next;
    });
}
