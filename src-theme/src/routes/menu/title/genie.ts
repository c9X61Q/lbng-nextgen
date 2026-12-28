import type {TransitionConfig} from "svelte/transition";

function interpolate(start: number, end: number, progress: number): number {
    return start + (end - start) * progress;
}

function smoothStep(start: number, end: number, progress: number): number {
    const t = Math.max(0, Math.min(1, (progress - start) / (end - start)));
    return t * t * (3 - 2 * t);
}

export function genie(panel: HTMLElement, anchor: HTMLElement | undefined): TransitionConfig {
    if (!anchor || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return {duration: 0};

    const source = anchor.getBoundingClientRect();
    const target = panel.getBoundingClientRect();
    const width = panel.offsetWidth;
    const height = panel.offsetHeight;
    if (!source.width || !source.height || !target.width || !target.height || !width || !height) {
        return {duration: 0};
    }

    const anchorX = source.right - Math.min(18, source.width * .08) - target.left;
    const anchorY = source.top + source.height / 2 - target.top;
    const mouthHalfHeight = Math.min(source.height * .15, target.height * .12);

    return {
        duration: 420,
        css: (open, closed) => {
            // Pull the card-side edge in first. The far edge keeps its height until it follows.
            const near = smoothStep(0, .68, closed);
            const far = smoothStep(.27, 1, closed);
            const left = interpolate(0, anchorX, near);
            const right = interpolate(target.width, anchorX + 4, far);
            const nearTop = interpolate(0, anchorY - mouthHalfHeight, near);
            const nearBottom = interpolate(target.height, anchorY + mouthHalfHeight, near);
            const farTop = interpolate(0, anchorY - mouthHalfHeight, far);
            const farBottom = interpolate(target.height, anchorY + mouthHalfHeight, far);

            const top = Math.min(nearTop, farTop);
            const frameHeight = Math.max(nearBottom, farBottom) - top;
            const scaleX = (right - left) / target.width;
            const scaleY = frameHeight / target.height;
            const toLocalY = (y: number) => (y - top) * height / frameHeight;
            const leftTop = toLocalY(nearTop);
            const rightTop = toLocalY(farTop);
            const leftBottom = toLocalY(nearBottom);
            const rightBottom = toLocalY(farBottom);
            const nearControl = width * .36;
            const farControl = width * .64;
            const outline = [
                ["M", 0, leftTop],
                ["C", nearControl, leftTop, farControl, rightTop, width, rightTop],
                ["L", width, rightBottom],
                ["C", farControl, rightBottom, nearControl, leftBottom, 0, leftBottom],
                ["Z"],
            ].map(command => command.join(" ")).join(" ");

            return "transform-origin: top left;" +
                "transform: translate(" + left / target.width * 100 + "%, " + top / target.height * 100 +
                "%) scale(" + scaleX + ", " + scaleY + ");" +
                'clip-path: path("' + outline + '");' +
                "opacity: " + smoothStep(0, .08, open) + ";";
        },
    };
}
