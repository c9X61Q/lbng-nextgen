#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 colour = textureLod(Sampler0, texCoord0, 0.0) * vertexColor;
    vec4 channels = textureLod(Sampler1, gl_FragCoord.xy / vec2(textureSize(Sampler1, 0)), 0.0);
    float coverage = min(min(channels.r, channels.g), min(channels.b, channels.a));
#ifdef INVERT_MASK
    coverage = 1.0 - coverage;
#endif
    colour.a *= coverage;
    if (colour.a <= 0.000001) discard;
    fragColor = colour;
}
