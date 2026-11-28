#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D texture0;
void main() {
    vec2 texelSize = vec2(1.0) / textureSize(texture0, 0).xy;

    vec4 result = texture(texture0, texCoord) * 0.227027;
    result += texture(texture0, texCoord + vec2(texelSize.x, 0.0 * 1.384615)) * 0.316216;
    result += texture(texture0, texCoord - vec2(texelSize.x, 0.0 * 1.384615)) * 0.316216;
    result += texture(texture0, texCoord + vec2(texelSize.x, 0.0 * 3.230769)) * 0.070270;
    result += texture(texture0, texCoord - vec2(texelSize.x, 0.0 * 3.230769)) * 0.070270;

    fragColor = vec4(result.rgb, 1.0);
}
