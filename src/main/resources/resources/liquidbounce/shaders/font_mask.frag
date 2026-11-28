#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

// The glyph atlas holds a signed distance field, not coverage: 0.5 is the outline, above it is inside the glyph, and
// it saturates 8 texels away on either side (GlyphDistanceField.SPREAD). Reading a distance rather than a coverage is
// what makes the type resolution-independent - the glyph is rasterised once and stays crisp at every size, because the
// outline is a position in the field instead of a pattern of lit texels.
//
// The edge is where the field crosses 0.5. Its width on screen comes from the derivative of the field, so a hinted
// texel-aligned stem and a diagonal both get an edge exactly one pixel wide, whatever the scale or the angle.
#define OUTLINE 0.5

void main() {
    float distance = texture(Sampler0, texCoord0).r;

    // Pixels per field unit, from the screen-space derivative: this is the whole "vector" part. A glyph drawn at five
    // times smaller than it was rasterised keeps its stems, because the field still says where the outline is.
    float width = max(fwidth(distance), 1.0 / 255.0) * 0.5;
    // A hair of dilation: a stem narrower than a pixel otherwise fades to a quarter of its colour, and at small sizes
    // letters lose their thin strokes entirely. Widening the edge by a third of a pixel keeps them while staying
    // clearly lighter than the stems around them, so the type does not turn bold.
    float alpha = smoothstep(OUTLINE - width, OUTLINE + width, distance + width * 0.35);

    // Keep the darkest and lightest parts exact, so solid interiors do not fade and empty space stays empty.
    alpha = clamp((alpha - 0.02) / 0.96, 0.0, 1.0);

#ifdef TEXT_CONTRAST
float srgbToLinear(float c) {
    return c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4);
}

float linearToSrgb(float c) {
    return c <= 0.0031308 ? c * 12.92 : 1.055 * pow(c, 1.0 / 2.4) - 0.055;
}

// Skia's mask gamma (SkMaskGamma.cpp): the coverage that, blended as usual, gives what blending in
// linear light would against a background guessed as the opposite luminance of the text, plus a
// contrast boost that fades out for bright text.
float maskGamma(float coverage, vec3 color) {
    float src = floor(dot(round(color * 255.0), vec3(54.0, 183.0, 19.0)) / 8192.0) / 7.0;
    float dst = 1.0 - src;
    float linDst = srgbToLinear(dst);

    float srca = coverage + (1.0 - coverage) * TEXT_CONTRAST * linDst * coverage;
    float blended = linearToSrgb(srgbToLinear(src) * srca + (1.0 - srca) * linDst);
    return (blended - dst) / (src - dst);
}
#endif

#ifdef TEXT_CONTRAST
    alpha = maskGamma(alpha, vertexColor.rgb);
#endif

    // The run's own alpha comes last: it fades whole text, it does not move the outline.
    vec4 color = vec4(vertexColor.rgb, alpha * vertexColor.a);
    if (color.a == 0.0) {
        discard;
    }
    fragColor = color * ColorModulator;
}
