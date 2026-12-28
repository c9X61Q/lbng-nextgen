import {REST_BASE} from "../../integration/host";

const endpoint = REST_BASE + "/api/v1/client/hud/native";

export interface WidgetLayout {
    shown: boolean;
    x: number;
    y: number;
    scale: number;
}

export interface Widget extends WidgetLayout {
    id: string;
    label: string;
    chinese: string;
    bounds: {left: number; top: number; width: number; height: number};
}

export interface NativeHud {
    width: number;
    height: number;
    nativeRenderer: boolean;
    nativeRendererRequired: boolean;
    awaitingCompanion: boolean;
    widgets: Widget[];
}

async function request(path: string, body?: WidgetLayout | {nativeRenderer: boolean}): Promise<NativeHud> {
    const response = await fetch(endpoint + path, body ? {
        method: "PUT",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify(body),
    } : {cache: "no-store"});
    if (!response.ok) throw new Error("HUD request failed (" + response.status + ")");
    return response.json();
}

export const getNativeHud = () => request("");
export async function acknowledgeNativeHud() {
    const response = await fetch(endpoint + "/ready", {method: "POST"});
    if (!response.ok) throw new Error("Could not confirm HUD readiness (" + response.status + ")");
}

export const setNativeHud = (nativeRenderer: boolean) => request("", {nativeRenderer});
export const setWidget = (id: string, layout: WidgetLayout) => request("/" + encodeURIComponent(id), layout);
