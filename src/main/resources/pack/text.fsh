#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#elif defined(IS_GUI) && !defined(IS_GRAYSCALE)
layout(location = 0) in vec2 hoverRelTip;
layout(location = 1) flat in float hoverTipH;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#if defined(IS_GUI) && !defined(IS_GRAYSCALE)
const vec3 BORDER_PALETTE[17] = vec3[17](
    vec3(85.0, 255.0, 85.0) / 255.0,   // 0: light green
    vec3(85.0, 165.0, 255.0) / 255.0,  // 1: light blue
    vec3(85.0, 255.0, 255.0) / 255.0,  // 2: light cyan
    vec3(255.0, 255.0, 85.0) / 255.0,  // 3: yellow
    vec3(255.0, 170.0, 0.0) / 255.0,   // 4: orange
    vec3(255.0, 85.0, 85.0) / 255.0,   // 5: light red
    vec3(170.0, 85.0, 255.0) / 255.0,  // 6: light purple
    vec3(255.0, 85.0, 255.0) / 255.0,  // 7: pink
    vec3(139.0, 90.0, 43.0) / 255.0,   // 8: brown
    vec3(255.0, 255.0, 255.0) / 255.0, // 9: white
    vec3(0.0, 170.0, 0.0) / 255.0,     // 10: dark green
    vec3(0.0, 0.0, 170.0) / 255.0,     // 11: dark blue
    vec3(0.0, 170.0, 170.0) / 255.0,   // 12: dark cyan
    vec3(128.0, 128.0, 128.0) / 255.0, // 13: gray
    vec3(17.0, 17.0, 17.0) / 255.0,    // 14: black
    vec3(170.0, 0.0, 0.0) / 255.0,     // 15: dark red
    vec3(123.0, 0.0, 170.0) / 255.0    // 16: dark purple
);
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)

    #ifdef OIT_ACCUMULATE
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif

    return color;
}

void main() {
    vec2 sampleUV = texCoord0;
    #if defined(IS_GUI) && !defined(IS_GRAYSCALE)
    if (hoverTipH < -0.5) {
        // Affine Jacobian sub-tile UV crop for 3D hotbar slabs, stairs, carpets, trapdoors, paths & fences
        vec2 cMin = vec2(0.0);
        vec2 cMax = vec2(1.0);
        if (hoverTipH > -1.5)      { cMin = vec2(0.0, 0.5);    cMax = vec2(1.0, 1.0); } // -1: bottom half (slab/stairs lower)
        else if (hoverTipH > -2.5) { cMin = vec2(0.0, 0.0);    cMax = vec2(1.0, 0.5); } // -2: top half (stairs riser)
        else if (hoverTipH > -3.5) { cMin = vec2(0.0, 0.0);    cMax = vec2(0.5, 0.5); } // -3: top-left quarter (stairs upper side)
        else if (hoverTipH > -4.5) { cMin = vec2(0.5, 0.0);    cMax = vec2(1.0, 1.0); } // -4: x-upper half (stairs upper top)
        else if (hoverTipH > -5.5) { cMin = vec2(0.0, 0.0);    cMax = vec2(0.5, 1.0); } // -5: x-lower half (stairs lower top)
        else if (hoverTipH > -6.5) { cMin = vec2(0.0, 0.875);  cMax = vec2(1.0, 1.0); } // -6: bottom 2/16 (carpet)
        else if (hoverTipH > -7.5) { cMin = vec2(0.0, 0.8125); cMax = vec2(1.0, 1.0); } // -7: bottom 3/16 (trapdoor)
        else if (hoverTipH > -8.5) { cMin = vec2(0.0, 0.0625); cMax = vec2(1.0, 1.0); } // -8: bottom 15/16 (dirt path)
        else                       { cMin = vec2(0.375, 0.0);  cMax = vec2(0.625, 1.0); } // -9: center strip (fence)

        vec2 dUvDx = dFdx(texCoord0);
        vec2 dUvDy = dFdy(texCoord0);
        vec2 dLocDx = dFdx(hoverRelTip);
        vec2 dLocDy = dFdy(hoverRelTip);
        float det = dLocDx.x * dLocDy.y - dLocDx.y * dLocDy.x;
        if (abs(det) > 1e-8) {
            vec2 spanU = ( dUvDx * dLocDy.y - dUvDy * dLocDx.y) / det;
            vec2 spanV = (-dUvDx * dLocDy.x + dUvDy * dLocDx.x) / det;
            vec2 uv0 = texCoord0 - hoverRelTip.x * spanU - hoverRelTip.y * spanV;
            vec2 t = clamp(mix(cMin, cMax, clamp(hoverRelTip, 0.0, 1.0)), cMin + vec2(0.001), cMax - vec2(0.001));
            sampleUV = uv0 + t.x * spanU + t.y * spanV;
        }
    }
    #endif

    #ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, sampleUV).rrrr;
    #else
    vec4 texColor = texture(Sampler0, sampleUV);
    #endif

    vec4 color = texColor * vertexColor * ColorModulator;

    #if defined(IS_GUI) && !defined(IS_GRAYSCALE)
    if (hoverTipH > 0.5) {
        // Clip pulsating yellow body-part hover wash cleanly outside the exact notched vanilla
        // tooltip background & frame: [-4 .. tipW + 4) x [-4 .. tipH + 4) minus 4 outer 1x1 corners.
        float tipW = round(texColor.r * 255.0);
        bool inOuter = (hoverRelTip.x >= -4.0 && hoverRelTip.x < tipW + 4.0
            && hoverRelTip.y >= -4.0 && hoverRelTip.y < hoverTipH + 4.0);
        bool inCorner = (hoverRelTip.x < -3.0 || hoverRelTip.x >= tipW + 3.0)
            && (hoverRelTip.y < -3.0 || hoverRelTip.y >= hoverTipH + 3.0);
        if (inOuter && !inCorner) {
            discard;
        }
        color = vec4(1.0, 1.0, 1.0, texColor.a) * vertexColor * ColorModulator;
    } else {
        ivec4 vc = ivec4(round(vertexColor * 255.0));
        ivec4 tc = ivec4(round(texColor * 255.0));
        if (vc.a == 255 && (vc.r == 250 || vc.r == 251) && tc.a == 255 && tc.b == 254) {
            int code = ((vc.r - 250) << 16) | (vc.g << 8) | vc.b;
            if (code >= 0 && code < 83521) {
                int idxBR = code % 17;
                code /= 17;
                int idxBL = code % 17;
                code /= 17;
                int idxTR = code % 17;
                int idxTL = code / 17;

                vec3 topColor = mix(BORDER_PALETTE[idxTL], BORDER_PALETTE[idxTR], texColor.r);
                vec3 bottomColor = mix(BORDER_PALETTE[idxBL], BORDER_PALETTE[idxBR], texColor.r);
                color = vec4(mix(topColor, bottomColor, texColor.g), texColor.a) * ColorModulator;
            }
        }
    }
    #endif

    if (color.a < 0.1) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
