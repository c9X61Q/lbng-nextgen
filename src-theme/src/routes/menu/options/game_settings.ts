import {REST_BASE} from "../../../integration/host";

const url = REST_BASE + "/api/v1/client/game-settings";

export type SettingValue = string | number | boolean;

export interface SettingRange {
    min: number;
    max: number;
    step: number;
    suffix: string;
}

export interface SettingRow {
    id: string;
    label: string;
    kind: "toggle" | "range" | "select" | "action" | "info";
    value?: SettingValue;
    range?: SettingRange;
    choices: {value: string; label: string}[];
    detail?: string;
}

export interface SettingGroup {
    label: string;
    rows: SettingRow[];
}

export interface SettingsPage {
    id: string;
    label: string;
    groups: SettingGroup[];
}

export interface GameSettingsState {
    category: string;
    language: string;
    pages: SettingsPage[];
}

async function request(path: string, method: string, body?: object) {
    const response = await fetch(url + path, {
        method,
        headers: body ? {"Content-Type": "application/json"} : undefined,
        body: body ? JSON.stringify(body) : undefined,
    });
    if (!response.ok) throw new Error("Game settings request failed (" + response.status + ")");
    return response;
}

export async function loadGameSettings(): Promise<GameSettingsState> {
    return (await request("", "GET")).json();
}

export async function changeGameSetting(category: string, id: string, value: SettingValue): Promise<GameSettingsState> {
    return (await request("", "PUT", {category, id, value})).json();
}

export async function openGameSetting(category: string, id: string) {
    await request("/open", "POST", {category, id});
}

export async function closeGameSettings() {
    await request("", "DELETE");
}
