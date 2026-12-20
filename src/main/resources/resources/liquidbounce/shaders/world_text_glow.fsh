#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D texture0;
layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    // The vanilla outline averages RGB over a five-pixel neighbourhood. Thin letters
    // occupy only a fraction of it, so recover the tint and keep the edge as coverage.
    vec4 edge = texture(texture0, texCoord);
    float peak = max(max(edge.r, edge.g), edge.b);
    float strength = smoothstep(0.0, 0.42, peak);
    fragColor = vec4(edge.rgb / max(peak, 0.001), 0.48 * strength * edge.a);
}
