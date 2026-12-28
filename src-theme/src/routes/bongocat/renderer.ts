type Layer = {
    u0: number; v0: number; u1: number; v1: number;
    canvasX: number; canvasY: number; canvasWidth: number; canvasHeight: number;
};

type Mesh = {uv: number[]; triangles: number[]; masks: number[]; inverted: boolean; prop: boolean};

export type Model = {
    width: number; height: number; originX: number; originY: number; pixelsPerUnit: number;
    background: Layer | null; keys: Layer[]; meshes: Mesh[];
};

const vertex = `
attribute vec2 position, texCoord;
uniform vec2 scale, offset;
varying vec2 uv;
void main() {
    uv = texCoord;
    gl_Position = vec4(position * scale + offset, 0.0, 1.0);
}
`;

const fragment = `
precision mediump float;
uniform sampler2D atlas, masks;
uniform vec2 targetSize;
uniform float opacity;
uniform int mode;
varying vec2 uv;
void main() {
    vec4 color = texture2D(atlas, uv);
    if (mode == 1) { gl_FragColor = vec4(color.a); return; }
    float alpha = color.a * opacity;
    if (mode >= 2) {
        vec4 m = texture2D(masks, gl_FragCoord.xy / targetSize);
        float covered = m.r * m.g * m.b * m.a;
        alpha *= mode == 3 ? 1.0 - covered : covered;
    }
    gl_FragColor = vec4(color.rgb * alpha, alpha);
}
`;

function compile(gl: WebGLRenderingContext, kind: number, source: string) {
    const shader = gl.createShader(kind)!;
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    if (gl.getShaderParameter(shader, gl.COMPILE_STATUS)) return shader;
    const message = gl.getShaderInfoLog(shader);
    gl.deleteShader(shader);
    throw new Error(message || "BongoCat shader failed");
}

export class BongoCatRenderer {
    private gl: WebGLRenderingContext;
    private program: WebGLProgram;
    private positions: WebGLBuffer;
    private coordinates: WebGLBuffer;
    private elements: WebGLBuffer;
    private layers: WebGLBuffer;
    private atlas: WebGLTexture;
    private mask: WebGLTexture;
    private maskTarget: WebGLFramebuffer;
    private position: number;
    private uv: number;
    private uniform: Record<string, WebGLUniformLocation | null>;
    private offsets: {vertex: number; index: number}[] = [];
    private model?: Model;
    private maskSize = [0, 0];

    constructor(private canvas: HTMLCanvasElement) {
        const gl = canvas.getContext("webgl", {alpha: true, antialias: true, premultipliedAlpha: true});
        if (!gl) throw new Error("WebGL is unavailable");
        this.gl = gl;
        const vs = compile(gl, gl.VERTEX_SHADER, vertex);
        const fs = compile(gl, gl.FRAGMENT_SHADER, fragment);
        this.program = gl.createProgram()!;
        gl.attachShader(this.program, vs);
        gl.attachShader(this.program, fs);
        gl.linkProgram(this.program);
        gl.deleteShader(vs);
        gl.deleteShader(fs);
        if (!gl.getProgramParameter(this.program, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(this.program) || "WebGL link error");
        gl.useProgram(this.program);
        this.position = gl.getAttribLocation(this.program, "position");
        this.uv = gl.getAttribLocation(this.program, "texCoord");
        this.uniform = Object.fromEntries(["atlas", "masks", "targetSize", "scale", "offset", "opacity", "mode"]
            .map(name => [name, gl.getUniformLocation(this.program, name)]));
        gl.enableVertexAttribArray(this.position);
        gl.enableVertexAttribArray(this.uv);
        gl.uniform1i(this.uniform.atlas, 0);
        gl.uniform1i(this.uniform.masks, 1);
        gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
        this.positions = gl.createBuffer()!;
        this.coordinates = gl.createBuffer()!;
        this.elements = gl.createBuffer()!;
        this.layers = gl.createBuffer()!;
        this.atlas = this.texture(gl.TEXTURE0, gl.LINEAR);
        this.mask = this.texture(gl.TEXTURE1, gl.NEAREST);
        this.maskTarget = gl.createFramebuffer()!;
        gl.bindFramebuffer(gl.FRAMEBUFFER, this.maskTarget);
        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, this.mask, 0);
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    }

    private texture(unit: number, filter: number) {
        const gl = this.gl;
        const texture = gl.createTexture()!;
        gl.activeTexture(unit);
        gl.bindTexture(gl.TEXTURE_2D, texture);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, filter);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, filter);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        return texture;
    }

    setModel(model: Model, atlas: HTMLImageElement) {
        const gl = this.gl;
        const limit = gl.getParameter(gl.MAX_TEXTURE_SIZE);
        if (atlas.width > limit || atlas.height > limit) throw new Error("BongoCat atlas exceeds the GPU texture limit");
        this.model = model;
        this.offsets = [];
        const uv = new Float32Array(model.meshes.reduce((size, mesh) => size + mesh.uv.length, 0));
        const indices = new Uint16Array(model.meshes.reduce((size, mesh) => size + mesh.triangles.length, 0));
        let vertexAt = 0;
        let indexAt = 0;
        for (const mesh of model.meshes) {
            if (mesh.masks.length > 4) throw new Error("Too many clipping sources in BongoCat model");
            this.offsets.push({vertex: vertexAt * 4, index: indexAt * 2});
            uv.set(mesh.uv, vertexAt);
            indices.set(mesh.triangles, indexAt);
            vertexAt += mesh.uv.length;
            indexAt += mesh.triangles.length;
        }
        gl.activeTexture(gl.TEXTURE0);
        gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, atlas);
        gl.bindBuffer(gl.ARRAY_BUFFER, this.coordinates);
        gl.bufferData(gl.ARRAY_BUFFER, uv, gl.STATIC_DRAW);
        gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.elements);
        gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, indices, gl.STATIC_DRAW);
    }

    draw(bytes: ArrayBuffer): boolean {
        const model = this.model!;
        const gl = this.gl;
        const rect = this.canvas.getBoundingClientRect();
        const width = Math.round(rect.width * window.devicePixelRatio);
        const height = Math.round(rect.height * window.devicePixelRatio);
        if (!width || !height || gl.isContextLost()) return false;
        if (this.canvas.width !== width) this.canvas.width = width;
        if (this.canvas.height !== height) this.canvas.height = height;
        gl.activeTexture(gl.TEXTURE1);
        if (this.maskSize[0] !== width || this.maskSize[1] !== height) {
            this.maskSize = [width, height];
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, width, height, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
        }

        const header = new Int32Array(bytes, 0, 6);
        const mirror = (header[2] & 1) !== 0;
        const scene = (header[2] & 2) !== 0;
        const count = model.meshes.length;
        const order = new Int32Array(bytes, 24, count);
        const opacity = new Float32Array(bytes, 24 + count * 4, count);
        const factor = Math.min(width / model.width, height / model.height);
        this.canvas.style.opacity = String(new DataView(bytes).getFloat32(12, true));
        gl.viewport(0, 0, width, height);
        gl.uniform2f(this.uniform.targetSize, width, height);
        gl.uniform2f(this.uniform.scale, (mirror ? -1 : 1) * 2 * factor * model.pixelsPerUnit / width,
            2 * factor * model.pixelsPerUnit / height);
        gl.uniform2f(this.uniform.offset, (2 * model.originX - model.width) * factor / width,
            (model.height - 2 * model.originY) * factor / height);
        gl.bindBuffer(gl.ARRAY_BUFFER, this.positions);
        gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(bytes, 24 + count * 8), gl.DYNAMIC_DRAW);
        gl.clearColor(0, 0, 0, 0);
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.enable(gl.BLEND);
        if (scene && model.background) this.drawLayer(model.background, model);

        let previousMask = "";
        for (const index of order) {
            const mesh = model.meshes[index];
            if (opacity[index] <= 0 || (!scene && mesh.prop)) continue;
            if (mesh.masks.length) {
                const key = mesh.masks.join(",");
                if (key !== previousMask) this.drawMasks(mesh.masks);
                previousMask = key;
            }
            gl.uniform1f(this.uniform.opacity, opacity[index]);
            gl.uniform1i(this.uniform.mode, mesh.masks.length ? (mesh.inverted ? 3 : 2) : 0);
            this.drawMesh(index);
        }
        if (scene) {
            for (const index of [header[4], header[5]]) {
                const layer = model.keys[index];
                if (layer) this.drawLayer(layer, model);
            }
        }
        return true;
    }

    private drawMesh(index: number) {
        const gl = this.gl;
        const offset = this.offsets[index];
        gl.bindBuffer(gl.ARRAY_BUFFER, this.positions);
        gl.vertexAttribPointer(this.position, 2, gl.FLOAT, false, 0, offset.vertex);
        gl.bindBuffer(gl.ARRAY_BUFFER, this.coordinates);
        gl.vertexAttribPointer(this.uv, 2, gl.FLOAT, false, 0, offset.vertex);
        gl.drawElements(gl.TRIANGLES, this.model!.meshes[index].triangles.length, gl.UNSIGNED_SHORT, offset.index);
    }

    private drawMasks(masks: number[]) {
        const gl = this.gl;
        gl.bindTexture(gl.TEXTURE_2D, null);
        gl.bindFramebuffer(gl.FRAMEBUFFER, this.maskTarget);
        gl.disable(gl.BLEND);
        const clear = (index: number) => index < masks.length ? 0 : 1;
        gl.clearColor(clear(0), clear(1), clear(2), clear(3));
        gl.clear(gl.COLOR_BUFFER_BIT);
        gl.uniform1i(this.uniform.mode, 1);
        masks.forEach((index, channel) => {
            gl.colorMask(channel === 0, channel === 1, channel === 2, channel === 3);
            this.drawMesh(index);
        });
        gl.colorMask(true, true, true, true);
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        gl.bindTexture(gl.TEXTURE_2D, this.mask);
        gl.enable(gl.BLEND);
    }

    private drawLayer(layer: Layer, model: Model) {
        const gl = this.gl;
        const x = (layer.canvasX - model.originX) / model.pixelsPerUnit;
        const y = (model.originY - layer.canvasY) / model.pixelsPerUnit;
        const right = x + layer.canvasWidth / model.pixelsPerUnit;
        const bottom = y - layer.canvasHeight / model.pixelsPerUnit;
        gl.bindBuffer(gl.ARRAY_BUFFER, this.layers);
        gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([
            x, y, layer.u0, layer.v0, x, bottom, layer.u0, layer.v1,
            right, y, layer.u1, layer.v0, right, bottom, layer.u1, layer.v1,
        ]), gl.STREAM_DRAW);
        gl.vertexAttribPointer(this.position, 2, gl.FLOAT, false, 16, 0);
        gl.vertexAttribPointer(this.uv, 2, gl.FLOAT, false, 16, 8);
        gl.uniform1f(this.uniform.opacity, 1);
        gl.uniform1i(this.uniform.mode, 0);
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }

    close() {
        const gl = this.gl;
        [this.positions, this.coordinates, this.elements, this.layers].forEach(buffer => gl.deleteBuffer(buffer));
        gl.deleteTexture(this.atlas);
        gl.deleteTexture(this.mask);
        gl.deleteFramebuffer(this.maskTarget);
        gl.deleteProgram(this.program);
    }
}
