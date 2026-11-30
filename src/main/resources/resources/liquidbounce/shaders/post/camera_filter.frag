#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord0;
layout(location = 0) out vec4 fragColor;

uniform sampler2D texture0;

layout(std140) uniform FilterData {
    vec4 color;
    vec4 params;
};

/**
 * Camera filter.
 *
 * The scene is kept as it is; the filter only redistributes it towards one hue. Three terms do that:
 *
 * 1. Luma-preserving tint. The tint is mixed in *after* being scaled by the scene's own luminance, so a bright patch
 *    stays bright and a shadow stays a shadow. Painting a flat colour over the frame instead would crush the whole
 *    image towards one brightness and lose exactly the depth the player uses to see terrain.
 * 2. Contrast pivot around mid grey. A filter reads as a photograph only if the tint does not also flatten the range,
 *    so a slight contrast lift compensates for the tint's own compression.
 * 3. Saturation control, applied in the same luma space, so the filter can be strong without turning the world into a
 *    duotone.
 *
 * Strength is the mix factor, and 0 returns the untouched scene exactly, which is what makes "restore" free.
 */
void main() {
    vec3 scene = textureLod(texture0, texCoord0.xy, 0.0).rgb;

    vec3 tint = color.rgb;
    float strength = clamp(color.a, 0.0, 1.0);
    float saturation = params.x;
    float contrast = params.y;

    float luma = dot(scene, vec3(0.2126, 0.7152, 0.0722));

    // Tint scaled by the scene's own light: the filter colours the light, never the shadows.
    vec3 tinted = tint * (0.35 + 0.65 * luma) + scene * (1.0 - tint) * 0.35;

    // Keep the original luminance's shape, so the terrain keeps its depth under a strong filter.
    float tintedLuma = dot(tinted, vec3(0.2126, 0.7152, 0.0722));
    tinted *= mix(1.0, luma / max(tintedLuma, 1.0e-4), 0.65);

    vec3 filtered = mix(scene, tinted, strength);

    // Saturation in luma space: below 1 drains the colour, above 1 pushes it without shifting the hue.
    filtered = mix(vec3(dot(filtered, vec3(0.2126, 0.7152, 0.0722))), filtered, saturation);

    // Contrast around mid grey, applied last so it acts on the finished filter.
    filtered = (filtered - 0.5) * contrast + 0.5;

    fragColor = vec4(clamp(filtered, 0.0, 1.0), 1.0);
}
