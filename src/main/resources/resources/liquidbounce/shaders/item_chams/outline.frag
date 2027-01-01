#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D capture;
uniform sampler2D depthTex;

layout(std140) uniform HandOutlineData {
    vec4 primaryColor;
    vec4 secondaryColor;
    vec4 style; // Width, glow radius, glow opacity, fill opacity
    float phase;
};

const vec2 DIRECTIONS[8] = vec2[8](
    vec2(1, 0), vec2(-1, 0), vec2(0, 1), vec2(0, -1),
    vec2(0.7071, 0.7071), vec2(-0.7071, 0.7071), vec2(0.7071, -0.7071), vec2(-0.7071, -0.7071)
);

float coverageAt(vec2 uv) {
    if (textureLod(depthTex, uv, 0.0).r > 1e-8) {
        return 1.0;
    }
    return smoothstep(0.002, 0.35, textureLod(capture, uv, 0.0).a);
}

void main() {
    vec2 uv = texCoord;
    vec2 texel = 1.0 / vec2(textureSize(capture, 0));
    float coverage = coverageAt(uv);
    float opacity = coverage * style.w;

    if (coverage < 1.0) {
        float edge = 0.0;
        float glow = 0.0;
        vec2 edgeStep = texel * style.x;
        vec2 glowStep = texel * (style.x + style.y);
        for (int i = 0; i < DIRECTIONS.length(); i++) {
            vec2 direction = DIRECTIONS[i];
            edge = max(edge, coverageAt(uv + direction * edgeStep));
            if (style.z > 0.0) {
                glow += 0.65 * coverageAt(uv + direction * glowStep * 0.5);
                glow += 0.35 * coverageAt(uv + direction * glowStep);
            }
        }
        opacity += (1.0 - coverage) * max(edge, glow * style.z / 4.0);
    }

    if (opacity <= 0.0) {
        discard;
    }

    float band = 0.5 + 0.5 * sin(dot(uv, vec2(6.0, 4.0)) - phase);
    vec4 color = mix(primaryColor, secondaryColor, band);
    fragColor = vec4(color.rgb, color.a * clamp(opacity, 0.0, 1.0));
}
