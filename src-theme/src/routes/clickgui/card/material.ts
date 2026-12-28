import type {ModuleSetting} from "../../../integration/types";
import {convertToSpacedString} from "../../../theme/theme_config";

const labels: Record<string, string> = {
    Combat: "战斗", Player: "玩家", Movement: "移动", Render: "渲染", World: "世界",
    Misc: "杂项", Exploit: "利用", Fun: "娱乐", More: "更多", Settings: "设置"
};
export function categoryText(name: string, zh: boolean) {
    return (zh && labels[name]) || name;
}

export function fieldText(module: string, field: ModuleSetting, zh: boolean) {
    if (!zh) return convertToSpacedString(field.name);
    if (module === "AutoMace") {
        if (field.name === "Range") return "触发距离";
        if (field.name === "TargetRange") return "寻敌范围";
        if (field.name === "AutoSwap") return "自动切换武器";
    }
    return field.displayName || field.name;
}

const macePages = [
    ["Range", "TargetRange", "SilentRotation", "AutoMove", "AutoSwap", "PlayersOnly"],
    ["SpearChase", "ElytraChase", "AirPearlStrike", "PearlBoost", "HighAltitude", "Inventory"],
    ["ShieldSmash", "WindBurstChain", "WindChargeClutch"]
];

// Keep indices into the original tree so nested editors always update the actual setting.
export function pagesFor(module: string, values: ModuleSetting[], zh: boolean) {
    const general = values.map((_, i) => i).filter(i => !["Bind", "Enabled"].includes(values[i].name));
    if (module === "AutoMace") {
        const groups = macePages.map(names => names.map(name => values.findIndex(v => v.name === name)).filter(i => i >= 0));
        const used = new Set(groups.flat());
        groups[2].push(...general.filter(i => !used.has(i)));
        return groups.map((indices, i) => ({indices, title: (zh ? ["基础", "追击", "连招"] : ["Basic", "Chase", "Combo"])[i]}));
    }
    const grouped = (i: number) => ["CONFIGURABLE", "TOGGLEABLE", "CHOICE"].includes(values[i].valueType);
    return [
        {title: zh ? "基础" : "General", indices: general.filter(i => !grouped(i) && values[i].name !== "Hidden")},
        {title: zh ? "高级" : "Advanced", indices: general.filter(grouped)},
        {title: zh ? "显示" : "Display", indices: general.filter(i => values[i].name === "Hidden")}
    ].filter(p => p.indices.length);
}
