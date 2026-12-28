import {REST_BASE} from "../../integration/host";

export const base = REST_BASE + "/api/v1/client/music";
export const modes = {SEQUENTIAL: "顺序播放", REPEAT_ALL: "列表循环", REPEAT_ONE: "单曲循环", SHUFFLE: "随机播放"};
export type Track = {id: number; title: string; artists: string[]; durationMillis: number; album: string};
export type Playlist = {id: number; name: string; tracks: Track[]; mode: string};
export type CloudList = {id: number; name: string; trackCount: number};
export type Library = {track?: Track; queue: Track[]; lists: Playlist[]; lyrics: {time: number; text: string; translation?: string}[]};
export type PlayerState = {
    revision: number; position: number; duration: number; volume: number; status: string; error?: string;
    index: number; mode: keyof typeof modes; line: number; offset: number; sung?: number; library?: Library;
};

export async function request<T>(path: string, body?: object, signal?: AbortSignal): Promise<T> {
    const response = await fetch(base + path, {
        method: body ? "POST" : "GET", signal, cache: "no-store",
        headers: body ? {"Content-Type": "application/json"} : undefined,
        body: body ? JSON.stringify(body) : undefined,
    });
    if (!response.ok) {
        const error = await response.json().catch(() => ({}));
        throw new Error(error.reason ?? "播放器连接失败");
    }
    return response.status === 204 ? undefined as T : response.json();
}

export function openMusic() {
    return request("/open", {}).catch(console.error);
}

export function time(ms: number) {
    const seconds = Math.max(0, Math.floor(ms / 1000));
    return [Math.floor(seconds / 60), seconds % 60].map(v => String(v).padStart(2, "0")).join(":");
}
