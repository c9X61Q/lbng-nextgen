#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D texture0;

void main() {
    vec3 scene = texture(texture0, texCoord).rgb;
    // The flat interface floats over a frosted, gently dimmed scene; the cool cast is the environment light the
    // whole window shares, not a colour painted on any single panel.
    fragColor = vec4(scene * vec3(0.80, 0.83, 0.88), 1.0);
}
