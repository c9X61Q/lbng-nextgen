#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 page = texture(Sampler0, texCoord0);
    if (page.a == 0.0) discard;
#ifdef BROWSER_BGRA
    page.rgb = page.bgr;
#endif
    // WebView output is premultiplied. Keep empty space and faint shadows sharp.
    float frost = smoothstep(0.32, 0.64, page.a) * (1.0 - page.a);
    if (frost > 0.0) {
        vec3 scene = texture(Sampler1, gl_FragCoord.xy / ScreenSize).rgb;
        page += vec4(scene, 1.0) * frost;
    }
    fragColor = page * vertexColor;
}
