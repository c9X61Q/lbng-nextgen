import "@simonwep/pickr/dist/themes/classic.min.css";
import "./pickr.scss";
import Pickr from "@simonwep/pickr";
import {intToHex, rgbaToInt} from "../../../integration/util";

export function createInlineColorPicker(element: HTMLElement, value: number, onChange: (color: number) => void) {
    const hex = intToHex(value);
    let ready = false;
    const picker = Pickr.create({
        el: element,
        theme: "classic",
        inline: true,
        showAlways: true,
        default: hex,
        components: {preview: false, hue: true, opacity: true},
    });
    picker.on("init", () => {
        picker.setColor(hex, true);
        ready = true;
    });
    picker.on("change", (color: Pickr.HSVaColor) => {
        if (!ready) return;
        const [r, g, b, a] = color.toRGBA();
        onChange(rgbaToInt([Math.round(r), Math.round(g), Math.round(b), Math.round(a * 255)]));
    });
    return picker;
}
