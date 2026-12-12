#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D texture0;

void main() {
    vec3 scene = texture(texture0, texCoord).rgb;
    // A 40% black overlay leaves 60% of the blurred scene visible behind the flat interface.
    fragColor = vec4(scene * 0.60, 1.0);
}
