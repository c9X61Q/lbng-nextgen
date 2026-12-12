#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>

layout(location = 0) in vec2 vUv;
layout(location = 1) in vec4 vColor;
layout(location = 2) flat in ivec2 vSize;
layout(location = 3) flat in ivec2 vParameters;
layout(location = 4) in float vStrokeWidth;

uniform sampler2D Sampler0;

layout(location = 0) out vec4 fragColor;

float sdRoundBox(vec2 p, vec2 halfSize, float radius) {
    float r = min(radius, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + vec2(r);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

/** Outward normal of the rounded box at p. Only meaningful inside the bezel, where the surface turns away. */
vec2 roundBoxNormal(vec2 p, vec2 halfSize, float radius) {
    float r = min(radius, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + vec2(r);
    if (q.x > 0.0 || q.y > 0.0) {
        return sign(p) * normalize(max(q, vec2(1e-5)));
    }
    // Inside the straight part of an edge the nearest side is the one whose distance is least negative.
    return q.x > q.y ? vec2(sign(p.x), 0.0) : vec2(0.0, sign(p.y));
}

void main() {
    vec2 size = max(vec2(vSize), vec2(1.0));
    vec2 halfSize = size * 0.5;
    vec2 p = (vUv - vec2(0.5)) * size;
    float radius = max(float(vParameters.x), 0.0);

    float d = sdRoundBox(p, halfSize, radius);
    float aa = max(fwidth(d), 1e-4);
    float mask = 1.0 - smoothstep(-aa, 0.0, d);
    if (mask <= 0.001) {
        discard;
    }

    float density = clamp(vStrokeWidth, 0.0, 1.0);
    vec3 tint = vColor.rgb;
    float topLight = 1.0 - vUv.y;
    vec2 screenUv = gl_FragCoord.xy / ScreenSize;

#ifdef WORLD_FROSTED_GLASS
    // A steady matte veil: bleed a little of the terrain's hue through the blur and keep bright skies readable.
    vec3 scene = texture(Sampler0, screenUv).rgb;
    float luminance = dot(scene, vec3(0.2126, 0.7152, 0.0722));
    vec3 softened = mix(vec3(luminance), scene, 0.57);
    float bodyStrength = clamp(float(vParameters.y) / 100.0, 0.0, 1.0);
    vec3 color = mix(softened * mix(0.65, 0.47, density), tint, bodyStrength);
    color += vec3(0.018 * topLight);
#else
    float bodyStrength = clamp(float(vParameters.y) / 100.0, 0.0, 1.0);

    // Refraction.
    //
    // The bezel is the band where the pane's surface turns away from the viewer. Its width scales with the element
    // (8% of the short side, hard capped) so it never reaches the type on small controls, and it stays in single
    // digits of pixels on a card. Inside it the sampling offset follows the reference's (1 - t)^N Snell profile and,
    // importantly, is measured in *pixels*: the reference displaces by at most a couple of times the bezel width.
    // Anything larger drags content from a whole card away into the pane, which reads as a mirrored smear rather
    // than as thickness.
    float inward = max(-d, 0.0);
    float shortSide = min(size.x, size.y);
    float bezel = clamp(min(min(radius - 1.0, shortSide * 0.08), min(shortSide * 0.5 - 1.0, 10.0)), 1.0, 14.0);
    float t = clamp(inward / bezel, 0.0, 1.0);
    float profile = pow(1.0 - t, 4.0);

    vec2 normal = roundBoxNormal(p, halfSize, radius);
    float amount = bezel * 1.35 * profile;
    vec2 bend = normal * amount / ScreenSize;

    vec3 scene = texture(Sampler0, screenUv).rgb;
    if (profile > 0.001) {
        // Chromatic dispersion: a few percent of the bend per channel, red furthest out. Wider spread reads as a
        // rainbow fringe, which is the giveaway of a fake glass filter.
        vec2 rbend = bend * 1.03;
        vec2 gbend = bend * 0.97;
        scene = vec3(
            texture(Sampler0, screenUv + rbend).r,
            texture(Sampler0, screenUv + bend).g,
            texture(Sampler0, screenUv + gbend).b
        );
    }

    float luma = dot(scene, vec3(0.2126, 0.7152, 0.0722));

    // 1. Transmission. The blurred world comes through, attenuated; multiplying keeps the material clear.
    vec3 transmission = scene * (0.78 - 0.26 * density + 0.07 * topLight);

    // 2. Body. A light, neutral milkiness - never a dark fill. The reference dark surface is white at 6-10% alpha.
    float milk = density * (0.11 + 0.08 * (1.0 - luma));
    milk = max(milk, bodyStrength);
    vec3 body = mix(transmission, tint * (0.26 + 0.18 * topLight), milk);

    // 3. Curvature. One broad, soft light from above and slightly to the left.
    float curve = 1.0 - 0.08 * pow((vUv.x - 0.30) * 1.5, 2.0);
    body *= curve * (0.98 + 0.05 * topLight);

    // 4. Reflections. A wide specular pool on the upper curve and a much weaker bounce at the bottom.
    float envLight = 0.6 + 0.4 * luma;
    float pool = exp(-vUv.y * vUv.y * 9.0) * 0.06 * envLight;
    float bounce = exp(-(1.0 - vUv.y) * (1.0 - vUv.y) * 26.0) * 0.018 * envLight;

    // 5. Specular rim. Light only on the side facing the key light (upper left in a y-down space), strength following
    //    dot(normal, light) so it never becomes a uniform white outline, gathered in a narrow band with a smooth
    //    falloff. Kept low: a hot rim is what makes a pane look like acrylic.
    float environment = 0.30 + 0.70 * smoothstep(0.05, 0.90, luma);
    vec2 lightDirection = normalize(vec2(-0.6, -0.8));
    float facing = max(dot(normal, lightDirection), 0.0);
    float specBand = bezel * 1.8;
    float edge = 1.0 - clamp(inward / specBand, 0.0, 1.0);
    float coeff = facing * edge * edge * environment;
    float specular = coeff * 0.30 * (0.45 + 0.55 * density);

    vec3 color = body + vec3(pool + bounce + specular);
#endif

    float alpha = vColor.a * mask * ColorModulator.a;
    if (alpha <= 0.001) {
        discard;
    }

    fragColor = vec4(max(color, vec3(0.0)) * ColorModulator.rgb, alpha);
}
