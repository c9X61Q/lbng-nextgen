import {argbFromHex, Hct, hexFromArgb, SchemeTonalSpot} from "@material/material-color-utilities";

const roles = [
    "surface", "surfaceContainerLowest", "surfaceContainerLow", "surfaceContainer",
    "surfaceContainerHigh", "surfaceContainerHighest", "onSurface", "onSurfaceVariant",
    "outlineVariant", "outline", "primary", "onPrimary", "primaryContainer", "onPrimaryContainer",
    "secondaryContainer", "onSecondaryContainer", "error"
] as const;

export function materialPalette(seed: string, dark = true) {
    const scheme = new SchemeTonalSpot(Hct.fromInt(argbFromHex(seed)), dark, 0);
    return roles.map(key => `--md-${key}:${hexFromArgb(scheme[key])}`).join(";");
}

