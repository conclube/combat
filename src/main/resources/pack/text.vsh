#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#elif defined(IS_GUI) && !defined(IS_GRAYSCALE)
layout(location = 0) out vec2 hoverRelTip;
layout(location = 1) flat out float hoverTipH;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

#if defined(IS_GUI)
const vec3 RECEIPT_PALETTE[24] = vec3[24](
    vec3(255.0, 255.0, 255.0) / 255.0, // 0: sprite pass-through white
    vec3(38.0, 29.0, 23.0) / 255.0,    // 1: primary dark espresso ink
    vec3(110.0, 93.0, 80.0) / 255.0,   // 2: muted warm sepia ink
    vec3(184.0, 167.0, 144.0) / 255.0, // 3: dotted receipt leader
    vec3(245.0, 202.0, 92.0) / 255.0,  // 4: header antique gold
    vec3(216.0, 206.0, 190.0) / 255.0, // 5: header warm cream
    vec3(181.0, 170.0, 155.0) / 255.0, // 6: footer muted cream
    vec3(24.0, 117.0, 52.0) / 255.0,   // 7: hit forest green
    vec3(168.0, 107.0, 0.0) / 255.0,   // 8: critical amber gold
    vec3(179.0, 27.0, 27.0) / 255.0,   // 9: miss / injury crimson
    vec3(46.0, 93.0, 132.0) / 255.0,   // 10: resisted steel blue
    vec3(140.0, 36.0, 36.0) / 255.0,   // 11: body part burgundy
    vec3(244.0, 236.0, 224.0) / 255.0, // 12: dark-card warm white
    vec3(168.0, 158.0, 146.0) / 255.0, // 13: dark-card muted taupe
    vec3(245.0, 202.0, 92.0) / 255.0,  // 14: dark-card bright gold
    vec3(94.0, 224.0, 123.0) / 255.0,  // 15: dark-card emerald
    vec3(114.0, 182.0, 232.0) / 255.0, // 16: dark-card sky blue
    vec3(255.0, 92.0, 92.0) / 255.0,   // 17: dark-card bright red
    vec3(255.0, 187.0, 187.0) / 255.0, // 18: Sore (#FFBBBB)
    vec3(255.0, 102.0, 102.0) / 255.0, // 19: Bruised (#FF6666)
    vec3(255.0, 0.0, 0.0) / 255.0,     // 20: Strained (#FF0000)
    vec3(204.0, 24.0, 24.0) / 255.0,   // 21: Injured (vivid dark red on obsidian card)
    vec3(133.0, 18.0, 18.0) / 255.0,   // 22: Disabled text (deep crimson on obsidian card)
    vec3(102.0, 0.0, 0.0) / 255.0      // 23: Disabled pip (#660000)
);

// Shared vertical anchor for the 3D Condition Inspector (Stage + 3D Model + Hover Wash + Conditions Footer):
// docks cleanly 1px below the top Turn Queue BossBar (y = 26..232) so ActionBarGui's top BossBar + 3D Stage
// form one single unbroken 1:1 top band (eliminating mid-screen Y-sensitivity spikes across all resolutions).
float combat_inspect_center_y(float guiScaledHeight) {
    return 120.0;
}

#if !defined(IS_GRAYSCALE)
// 45 canonical 1:1 64x64 player skin base-layer UV rects (u0, v0, u1, v1 in skin pixels).
// Limb entries 17..44 store the full 12px limb height; top 9px = Arm/Leg, bottom 3px = Hand/Foot.
const vec4 DOLL_SKIN_UV[45] = vec4[45](
    vec4( 8.0,  8.0, 16.0, 16.0), //  0: Head Front (8x8)
    vec4(24.0,  8.0, 32.0, 16.0), //  1: Head Back (8x8)
    vec4(16.0,  8.0, 24.0, 16.0), //  2: Head Left (8x8)
    vec4( 0.0,  8.0,  8.0, 16.0), //  3: Head Right (8x8)
    vec4(16.0,  8.0, 18.0, 16.0), //  4: Head Left Front-Edge (2x8)
    vec4(22.0,  8.0, 24.0, 16.0), //  5: Head Left Back-Edge (2x8)
    vec4( 6.0,  8.0,  8.0, 16.0), //  6: Head Right Front-Edge (2x8)
    vec4( 0.0,  8.0,  2.0, 16.0), //  7: Head Right Back-Edge (2x8)
    vec4(20.0, 20.0, 28.0, 26.0), //  8: Chest Front (8x6)
    vec4(28.0, 20.0, 30.0, 26.0), //  9: Chest Left Front-Edge (2x6)
    vec4(18.0, 20.0, 20.0, 26.0), // 10: Chest Right Front-Edge (2x6)
    vec4(20.0, 26.0, 28.0, 32.0), // 11: Belly Front (8x6)
    vec4(28.0, 26.0, 30.0, 32.0), // 12: Belly Left Front-Edge (2x6)
    vec4(18.0, 26.0, 20.0, 32.0), // 13: Belly Right Front-Edge (2x6)
    vec4(32.0, 20.0, 40.0, 32.0), // 14: Back Rear (8x12)
    vec4(30.0, 20.0, 32.0, 32.0), // 15: Back Left Back-Edge (2x12)
    vec4(16.0, 20.0, 18.0, 32.0), // 16: Back Right Back-Edge (2x12)
    vec4(44.0, 20.0, 48.0, 32.0), // 17: Right Arm/Hand Front (4x12, slim 44..47)
    vec4(44.0, 20.0, 47.0, 32.0), // 18: Right Arm/Hand Front Far (3x12)
    vec4(52.0, 20.0, 56.0, 32.0), // 19: Right Arm/Hand Back (4x12, slim 51..54)
    vec4(53.0, 20.0, 56.0, 32.0), // 20: Right Arm/Hand Back Far (3x12, slim 51..54)
    vec4(40.0, 20.0, 44.0, 32.0), // 21: Right Arm/Hand Outer Full (4x12)
    vec4(42.0, 20.0, 44.0, 32.0), // 22: Right Arm/Hand Outer Front-Edge (2x12)
    vec4(40.0, 20.0, 42.0, 32.0), // 23: Right Arm/Hand Outer Back-Edge (2x12)
    vec4(36.0, 52.0, 40.0, 64.0), // 24: Left Arm/Hand Front (4x12, slim 36..39)
    vec4(37.0, 52.0, 40.0, 64.0), // 25: Left Arm/Hand Front Far (3x12, slim 36..39)
    vec4(44.0, 52.0, 48.0, 64.0), // 26: Left Arm/Hand Back (4x12, slim 43..46)
    vec4(44.0, 52.0, 47.0, 64.0), // 27: Left Arm/Hand Back Far (3x12, slim 43..46)
    vec4(40.0, 52.0, 44.0, 64.0), // 28: Left Arm/Hand Outer Full (4x12, slim 39..43)
    vec4(40.0, 52.0, 42.0, 64.0), // 29: Left Arm/Hand Outer Front-Edge (2x12, slim 39..41)
    vec4(42.0, 52.0, 44.0, 64.0), // 30: Left Arm/Hand Outer Back-Edge (2x12, slim 41..43)
    vec4( 4.0, 20.0,  8.0, 32.0), // 31: Right Leg/Foot Front (4x12)
    vec4( 4.0, 20.0,  7.0, 32.0), // 32: Right Leg/Foot Front Far (3x12)
    vec4(12.0, 20.0, 16.0, 32.0), // 33: Right Leg/Foot Back (4x12)
    vec4(13.0, 20.0, 16.0, 32.0), // 34: Right Leg/Foot Back Far (3x12)
    vec4( 0.0, 20.0,  4.0, 32.0), // 35: Right Leg/Foot Outer Full (4x12)
    vec4( 2.0, 20.0,  4.0, 32.0), // 36: Right Leg/Foot Outer Front-Edge (2x12)
    vec4( 0.0, 20.0,  2.0, 32.0), // 37: Right Leg/Foot Outer Back-Edge (2x12)
    vec4(20.0, 52.0, 24.0, 64.0), // 38: Left Leg/Foot Front (4x12)
    vec4(21.0, 52.0, 24.0, 64.0), // 39: Left Leg/Foot Front Far (3x12)
    vec4(28.0, 52.0, 32.0, 64.0), // 40: Left Leg/Foot Back (4x12)
    vec4(28.0, 52.0, 31.0, 64.0), // 41: Left Leg/Foot Back Far (3x12)
    vec4(24.0, 52.0, 28.0, 64.0), // 42: Left Leg/Foot Outer Full (4x12)
    vec4(24.0, 52.0, 26.0, 64.0), // 43: Left Leg/Foot Outer Front-Edge (2x12)
    vec4(26.0, 52.0, 28.0, 64.0)  // 44: Left Leg/Foot Outer Back-Edge (2x12)
);

// 20 exact 1:1 (3x3 GUI px per skin px) quad sizes + vertical nudges: (targetW, targetH, dy)
const vec3 DOLL_SKIN_SIZE[20] = vec3[20](
    vec3(24.0, 24.0, 4.0), //  0: Head 8x8 -> 24x24 (21..45)
    vec3( 6.0, 24.0, 4.0), //  1: Head 2x8 ->  6x24 (21..45)
    vec3(24.0, 18.0, 1.0), //  2: Chest 8x6 -> 24x18 (45..63)
    vec3( 6.0, 18.0, 1.0), //  3: Chest 2x6 ->  6x18 (45..63)
    vec3(24.0, 18.0, 1.0), //  4: Belly 8x6 -> 24x18 (63..81)
    vec3( 6.0, 18.0, 1.0), //  5: Belly 2x6 ->  6x18 (63..81)
    vec3(24.0, 36.0, 1.0), //  6: Back 8x12 -> 24x36 (45..81)
    vec3( 6.0, 36.0, 1.0), //  7: Back 2x12 ->  6x36 (45..81)
    vec3(12.0, 27.0, 1.0), //  8: Arm 4x9 -> 12x27 (45..72)
    vec3( 9.0, 27.0, 1.0), //  9: Arm 3x9 ->  9x27 (45..72)
    vec3( 6.0, 27.0, 1.0), // 10: Arm 2x9 ->  6x27 (45..72)
    vec3(12.0,  9.0, 1.0), // 11: Hand 4x3 -> 12x9 (72..81)
    vec3( 9.0,  9.0, 1.0), // 12: Hand 3x3 ->  9x9 (72..81)
    vec3( 6.0,  9.0, 1.0), // 13: Hand 2x3 ->  6x9 (72..81)
    vec3(12.0, 27.0, 1.0), // 14: Leg 4x9 -> 12x27 (81..108)
    vec3( 9.0, 27.0, 1.0), // 15: Leg 3x9 ->  9x27 (81..108)
    vec3( 6.0, 27.0, 1.0), // 16: Leg 2x9 ->  6x27 (81..108)
    vec3(12.0,  9.0, 1.0), // 17: Foot 4x3 -> 12x9 (108..117)
    vec3( 9.0,  9.0, 1.0), // 18: Foot 3x3 ->  9x9 (108..117)
    vec3( 6.0,  9.0, 1.0)  // 19: Foot 2x3 ->  6x9 (108..117)
);

// 24 exact (yOffset, width, height) skin boxes for the borderless yellow hover wash
// (matches BodyDollContributor.hoverBoxPreset(hoverYSlot, hoverSizeId))
const vec3 DOLL_HOVER_BOXES[24] = vec3[24](
    vec3( 21.0, 24.0, 24.0), //  0: Head 24x24
    vec3( 21.0, 30.0, 24.0), //  1: Head 30x24
    vec3( 45.0, 24.0, 18.0), //  2: Chest 24x18
    vec3( 45.0, 30.0, 18.0), //  3: Chest 30x18
    vec3( 45.0, 24.0, 36.0), //  4: Back 24x36
    vec3( 45.0, 30.0, 36.0), //  5: Back 30x36
    vec3( 45.0, 12.0, 27.0), //  6: Arm 12x27
    vec3( 45.0,  9.0, 27.0), //  7: Arm  9x27
    vec3( 45.0, 18.0, 27.0), //  8: Arm 18x27
    vec3( 45.0, 15.0, 27.0), //  9: Arm 15x27
    vec3( 63.0, 24.0, 18.0), // 10: Belly 24x18
    vec3( 63.0, 30.0, 18.0), // 11: Belly 30x18
    vec3( 72.0, 12.0,  9.0), // 12: Hand 12x9
    vec3( 72.0,  9.0,  9.0), // 13: Hand  9x9
    vec3( 72.0, 18.0,  9.0), // 14: Hand 18x9
    vec3( 72.0, 15.0,  9.0), // 15: Hand 15x9
    vec3( 81.0, 12.0, 27.0), // 16: Leg 12x27
    vec3( 81.0,  9.0, 27.0), // 17: Leg  9x27
    vec3( 81.0, 18.0, 27.0), // 18: Leg 18x27
    vec3( 81.0, 15.0, 27.0), // 19: Leg 15x27
    vec3(108.0, 12.0,  9.0), // 20: Foot 12x9
    vec3(108.0,  9.0,  9.0), // 21: Foot  9x9
    vec3(108.0, 18.0,  9.0), // 22: Foot 18x9
    vec3(108.0, 15.0,  9.0)  // 23: Foot 15x9
);

// Exact Minecraft models/block/block.json GUI orthographic projection: rotation [30, 225, 0], scale 0.625
vec2 projBlock225(vec3 b, float ox, float oy) {
    vec3 d = b - vec3(0.5);
    return vec2(
        ox + 8.0 + (-d.x - d.z) * 7.0710678,
        oy + 8.0 - d.y * 8.660254 + (d.x - d.z) * 3.5355339
    );
}

// Exact Minecraft models/block/stairs.json GUI orthographic projection: rotation [30, 135, 0], scale 0.625
vec2 projBlock135(vec3 b, float ox, float oy) {
    vec3 d = b - vec3(0.5);
    return vec2(
        ox + 8.0 + (-d.x + d.z) * 7.0710678,
        oy + 8.0 - d.y * 8.660254 + (-d.x - d.z) * 3.5355339
    );
}

// Projects one axis-aligned box face (0=top +Y, 1=left +X, 2=right -Z) under block.json [30, 225, 0]
vec2 projBoxFace225(vec3 bMin, vec3 bMax, int face, bool isRight, bool isBottom, float ox, float oy) {
    vec3 p;
    if (face == 0) {
        // Top (+Y): matches vanilla MC cube up-face UV orientation (u along +X -> '/' diagonal!)
        p = vec3(isRight ? bMax.x : bMin.x, bMax.y, isBottom ? bMax.z : bMin.z);
    } else if (face == 1) {
        // Left visible face (+X / East)
        p = vec3(bMax.x, isBottom ? bMin.y : bMax.y, isRight ? bMin.z : bMax.z);
    } else {
        // Right visible face (-Z / North)
        p = vec3(isRight ? bMin.x : bMax.x, isBottom ? bMin.y : bMax.y, bMin.z);
    }
    return projBlock225(p, ox, oy);
}
#endif

// @@COLOR_FLOWS@@
#endif

void main() {
    vec3 pos = Position;
    vec4 color = Color;
    vec2 uv = UV0;
#if defined(IS_GUI) && !defined(IS_GRAYSCALE)
    hoverRelTip = vec2(0.0);
    hoverTipH = 0.0;
#endif

#if defined(IS_GUI)
    ivec4 c = ivec4(round(Color * 255.0));
#if !defined(IS_GRAYSCALE)
    // Active turn head (#FEFEFD): scale 8x8 player_head quad to 16x16 (expanding right and down to avoid top-edge clipping)
    if (c == ivec4(254, 254, 253, 255)) {
        bool isRight = fract(UV0.x * 2.0) > 0.375;
        bool isBottom = UV0.y > 0.1875;
        if (isRight) {
            pos.x += 8.0;
        }
        if (isBottom) {
            pos.y += 8.0;
        }
        color = vec4(1.0);
    }
    // Queued turn heads (#FEFEFC): vertically center 8x8 head against the 16x16 active head (+4px Y)
    else if (c == ivec4(254, 254, 252, 255)) {
        pos.y += 4.0;
        color = vec4(1.0);
    }
    // Interactive Body-Part Doll 1:1 skin slices (r = 244 wide Steve, r = 245 slim Alex):
    //   g = (shadeMode << 6) | uvId (0..44), b = sizePreset (0..19)
    //   Every skin pixel renders as an exact 3x3 (1:1 square) GUI pixel block for both base & 2nd layer.
    else if (c.a == 255 && (c.r == 244 || c.r == 245)) {
        int uvId = c.g & 63;
        int shadeMode = (c.g >> 6) & 3;
        int sizeId = c.b;
        if (uvId < 45 && sizeId < 20) {
            bool isSlim = (c.r == 245);
            bool isOverlay = UV0.x > 0.5;
            bool isRight = fract(UV0.x * 2.0) > 0.375;
            bool isBottom = UV0.y > 0.1875;

            vec3 sz = DOLL_SKIN_SIZE[sizeId];
            if (isRight) {
                pos.x += (sz.x - 8.0);
            }
            if (isBottom) {
                pos.y += (sz.y - 8.0);
            }
            pos.y += sz.z;

            vec4 rect = DOLL_SKIN_UV[uvId];
            // Crop 12px limb UV vertically into top 9px (Arm/Leg) or bottom 3px (Hand/Foot)
            if (uvId >= 17) {
                if (sizeId == 8 || sizeId == 9 || sizeId == 10 || sizeId == 14 || sizeId == 15 || sizeId == 16) {
                    rect.w = rect.y + 9.0;
                } else {
                    rect.y = rect.y + 9.0;
                }
            }
            if (isSlim) {
                if (uvId == 17 || uvId == 24) {
                    rect.z -= 1.0;
                } else if (uvId == 19 || uvId == 26) {
                    rect.x -= 1.0;
                    rect.z -= 2.0;
                } else if (uvId == 20) {
                    rect.x -= 2.0;
                    rect.z -= 2.0;
                } else if (uvId == 25 || uvId == 27 || uvId == 28 || uvId == 29 || uvId == 30) {
                    rect.x -= 1.0;
                    rect.z -= 1.0;
                }
            }
            if (isOverlay) {
                if (uvId <= 7) {
                    rect += vec4(32.0, 0.0, 32.0, 0.0);
                } else if (uvId <= 23 || (uvId >= 31 && uvId <= 37)) {
                    rect += vec4(0.0, 16.0, 0.0, 16.0);
                } else if (uvId <= 30) {
                    rect += vec4(16.0, 0.0, 16.0, 0.0);
                } else {
                    rect += vec4(-16.0, 0.0, -16.0, 0.0);
                }
            }

            uv = vec2(isRight ? rect.z : rect.x, isBottom ? rect.w : rect.y) / 64.0;

            float shade = (shadeMode == 1) ? 0.68 : ((shadeMode == 2) ? 0.88 : 1.0);
            color = vec4(shade, shade, shade, 1.0);
        }
    }
    // True 3D Isometric Full-Body Skin renderer for Participants 4x4 Grid (r = 243 wide Steve, r = 240 slim Alex):
    //   g = faceId (0..12 in strict back-to-front painter's order), b = dy + 32 (vertical pixel shift)
    //   Projects all 13 visible 3D cuboid faces (Head, Torso, Arms, Legs) + inflated 2nd-layer overlays
    //   using an orthographic isometric camera (yaw=32 deg, pitch=22 deg, scale=1.25 -> ~20x42 GUI px).
    else if (c.a == 255 && (c.r == 243 || c.r == 240)) {
        int faceId = c.g;
        if (faceId < 13) {
            bool isSlim = (c.r == 240);
            bool isOverlay = UV0.x > 0.5;
            bool isRight = fract(UV0.x * 2.0) > 0.375;
            bool isBottom = UV0.y > 0.1875;

            float originX = pos.x - (isRight ? 8.0 : 0.0);
            float originY = pos.y - (isBottom ? 8.0 : 0.0) + (float(c.b) - 32.0);
            float aw = isSlim ? 3.0 : 4.0;
            float inf = isOverlay ? ((faceId >= 10) ? 0.45 : 0.25) : 0.0;

            vec3 p00 = vec3(0.0);
            vec3 p10 = vec3(0.0);
            vec3 p01 = vec3(0.0);
            vec4 rect = vec4(0.0);
            float shade = 1.0;

            if (faceId == 0) { // Right Arm Front (+Z)
                p00 = vec3(-4.0 - aw - inf, 8.0 - inf, 2.0 + inf);
                p10 = vec3(-4.0 + inf,      8.0 - inf, 2.0 + inf);
                p01 = vec3(-4.0 - aw - inf, 20.0 + inf, 2.0 + inf);
                rect = vec4(44.0, 20.0, 44.0 + aw, 32.0) + (isOverlay ? vec4(0.0, 16.0, 0.0, 16.0) : vec4(0.0));
                shade = 0.84;
            } else if (faceId == 1) { // Right Arm Top (-Y)
                p00 = vec3(-4.0 - aw - inf, 8.0 - inf, -2.0 - inf);
                p10 = vec3(-4.0 + inf,      8.0 - inf, -2.0 - inf);
                p01 = vec3(-4.0 - aw - inf, 8.0 - inf,  2.0 + inf);
                rect = vec4(44.0, 16.0, 44.0 + aw, 20.0) + (isOverlay ? vec4(0.0, 16.0, 0.0, 16.0) : vec4(0.0));
                shade = 0.94;
            } else if (faceId == 2) { // Right Leg Front (+Z)
                p00 = vec3(-4.0 - inf, 20.0 - inf, 2.0 + inf);
                p10 = vec3( 0.0 + inf, 20.0 - inf, 2.0 + inf);
                p01 = vec3(-4.0 - inf, 32.0 + inf, 2.0 + inf);
                rect = vec4(4.0, 20.0, 8.0, 32.0) + (isOverlay ? vec4(0.0, 16.0, 0.0, 16.0) : vec4(0.0));
                shade = 0.86;
            } else if (faceId == 3) { // Left Leg Front (+Z)
                p00 = vec3(0.0 - inf, 20.0 - inf, 2.0 + inf);
                p10 = vec3(4.0 + inf, 20.0 - inf, 2.0 + inf);
                p01 = vec3(0.0 - inf, 32.0 + inf, 2.0 + inf);
                rect = vec4(20.0, 52.0, 24.0, 64.0) + (isOverlay ? vec4(-16.0, 0.0, -16.0, 0.0) : vec4(0.0));
                shade = 0.92;
            } else if (faceId == 4) { // Left Leg Left-Outer (+X)
                p00 = vec3(4.0 + inf, 20.0 - inf,  2.0 + inf);
                p10 = vec3(4.0 + inf, 20.0 - inf, -2.0 - inf);
                p01 = vec3(4.0 + inf, 32.0 + inf,  2.0 + inf);
                rect = vec4(24.0, 52.0, 28.0, 64.0) + (isOverlay ? vec4(-16.0, 0.0, -16.0, 0.0) : vec4(0.0));
                shade = 0.68;
            } else if (faceId == 5) { // Torso Front (+Z)
                p00 = vec3(-4.0 - inf,  8.0 - inf, 2.0 + inf);
                p10 = vec3( 4.0 + inf,  8.0 - inf, 2.0 + inf);
                p01 = vec3(-4.0 - inf, 20.0 + inf, 2.0 + inf);
                rect = vec4(20.0, 20.0, 28.0, 32.0) + (isOverlay ? vec4(0.0, 16.0, 0.0, 16.0) : vec4(0.0));
                shade = 0.94;
            } else if (faceId == 6) { // Torso Top (-Y)
                p00 = vec3(-4.0 - inf, 8.0 - inf, -2.0 - inf);
                p10 = vec3( 4.0 + inf, 8.0 - inf, -2.0 - inf);
                p01 = vec3(-4.0 - inf, 8.0 - inf,  2.0 + inf);
                rect = vec4(20.0, 16.0, 28.0, 20.0) + (isOverlay ? vec4(0.0, 16.0, 0.0, 16.0) : vec4(0.0));
                shade = 1.0;
            } else if (faceId == 7) { // Left Arm Front (+Z)
                p00 = vec3(4.0 - inf,      8.0 - inf, 2.0 + inf);
                p10 = vec3(4.0 + aw + inf, 8.0 - inf, 2.0 + inf);
                p01 = vec3(4.0 - inf,     20.0 + inf, 2.0 + inf);
                rect = vec4(36.0, 52.0, 36.0 + aw, 64.0) + (isOverlay ? vec4(16.0, 0.0, 16.0, 0.0) : vec4(0.0));
                shade = 0.94;
            } else if (faceId == 8) { // Left Arm Left-Outer (+X)
                p00 = vec3(4.0 + aw + inf,  8.0 - inf,  2.0 + inf);
                p10 = vec3(4.0 + aw + inf,  8.0 - inf, -2.0 - inf);
                p01 = vec3(4.0 + aw + inf, 20.0 + inf,  2.0 + inf);
                float uStart = isSlim ? 39.0 : 40.0;
                rect = vec4(uStart, 52.0, uStart + 4.0, 64.0) + (isOverlay ? vec4(16.0, 0.0, 16.0, 0.0) : vec4(0.0));
                shade = 0.68;
            } else if (faceId == 9) { // Left Arm Top (-Y)
                p00 = vec3(4.0 - inf,      8.0 - inf, -2.0 - inf);
                p10 = vec3(4.0 + aw + inf, 8.0 - inf, -2.0 - inf);
                p01 = vec3(4.0 - inf,      8.0 - inf,  2.0 + inf);
                rect = vec4(36.0, 48.0, 36.0 + aw, 52.0) + (isOverlay ? vec4(16.0, 0.0, 16.0, 0.0) : vec4(0.0));
                shade = 1.0;
            } else if (faceId == 10) { // Head Front (+Z)
                p00 = vec3(-4.0 - inf, 0.0 - inf, 4.0 + inf);
                p10 = vec3( 4.0 + inf, 0.0 - inf, 4.0 + inf);
                p01 = vec3(-4.0 - inf, 8.0 + inf, 4.0 + inf);
                rect = vec4(8.0, 8.0, 16.0, 16.0) + (isOverlay ? vec4(32.0, 0.0, 32.0, 0.0) : vec4(0.0));
                shade = 0.95;
            } else if (faceId == 11) { // Head Left-Outer (+X)
                p00 = vec3(4.0 + inf, 0.0 - inf,  4.0 + inf);
                p10 = vec3(4.0 + inf, 0.0 - inf, -4.0 - inf);
                p01 = vec3(4.0 + inf, 8.0 + inf,  4.0 + inf);
                rect = vec4(16.0, 8.0, 24.0, 16.0) + (isOverlay ? vec4(32.0, 0.0, 32.0, 0.0) : vec4(0.0));
                shade = 0.70;
            } else { // faceId == 12: Head Top (-Y)
                p00 = vec3(-4.0 - inf, 0.0 - inf, -4.0 - inf);
                p10 = vec3( 4.0 + inf, 0.0 - inf, -4.0 - inf);
                p01 = vec3(-4.0 - inf, 0.0 - inf,  4.0 + inf);
                rect = vec4(8.0, 0.0, 16.0, 8.0) + (isOverlay ? vec4(32.0, 0.0, 32.0, 0.0) : vec4(0.0));
                shade = 1.0;
            }

            vec3 p = p00 + (isRight ? (p10 - p00) : vec3(0.0)) + (isBottom ? (p01 - p00) : vec3(0.0));
            float x1 = p.x * 0.84805 - p.z * 0.52992;
            float z1 = p.x * 0.52992 + p.z * 0.84805;
            pos.x = originX + x1 * 1.25 + 10.0;
            pos.y = originY + (p.y * 0.92718 + z1 * 0.37461) * 1.25 + 3.0;
            uv = vec2(isRight ? rect.z : rect.x, isBottom ? rect.w : rect.y) / 64.0;
            color = vec4(shade, shade, shade, 1.0);
        }
    }
    // Borderless pure yellow hover wash snapped from HoverEvent tooltip directly onto hovered body part:
    //   r = 242, g = boxLeftRelX + 128, b = (lineCount - 1) * 24 + boxPreset (preset 0..23, lines 1..10)
    // Captures exact tooltip content origin (tipX, tipY) from incoming 2x2 glyph Position before moving pos.xy
    // so text.fsh clips any fragment overlapping the vanilla tooltip background/frame pixel-exactly.
    else if (c.a == 255 && c.r == 242 && c.b < 240) {
        int presetId = c.b % 24;
        int lineCount = (c.b / 24) + 1;
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledWidth = ceil(ScreenSize.x / guiScale);
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);
        float dollCenterX = floor(guiScaledWidth * 0.5);
        // SimpleDialogScreen HeaderAndFooterLayout: header=33, footer=33, preferred=63,
        // FocusableTextWidget height = 15 * 9 + 8 = 143, textY = contentsY + 4
        float dollLine0Y = min(63.0, guiScaledHeight - 176.0) + 4.0;
        vec3 box = DOLL_HOVER_BOXES[presetId];
        float fx = dollCenterX + float(c.g - 128);
        float fy = dollLine0Y + box.x;
        // FontTexture (256x256) nudges u0/v0 by +0.01px and u1/v1 by -0.01px, so fract(UV0*256)
        // identifies left/top (~0.01) vs right/bottom (~0.99) independently of gl_VertexIndex.
        bool isRight = fract(UV0.x * 256.0) > 0.5;
        bool isBottom = fract(UV0.y * 256.0) > 0.5;
        // 2x2 glyph (height=2, ascent=2 -> left=0, right=2, top=7-2=5, bottom=7)
        float tipX = Position.x - (isRight ? 2.0 : 0.0);
        float tipY = Position.y - (isBottom ? 7.0 : 5.0);
        pos.x = fx + (isRight ? box.y : 0.0);
        pos.y = fy + (isBottom ? box.z : 0.0);
        hoverRelTip = pos.xy - vec2(tipX, tipY);
        hoverTipH = float(lineCount * 10 - 2);
        float pulse = 0.5 - 0.5 * cos(fract(GameTime * 750.0) * 6.2831853);
        vec3 baseYellow = vec3(1.0, 0.94, 0.12);
        vec3 brightYellow = vec3(1.0, 0.99, 0.48);
        color = vec4(mix(baseYellow, brightYellow, pulse), mix(0.68, 1.0, pulse));
    }
    // Authentic translucent black Minecraft chat-preview backdrop bar:
    //   r = 241, a = 255, width = ((c.g & 1) << 8) | c.b (2..511 px)
    else if (c.a == 255 && c.r == 241) {
        float barW = float(((c.g & 1) << 8) | c.b);
        bool isRight = fract(UV0.x * 256.0) > 0.5;
        if (isRight) {
            pos.x += (barW - 2.0);
        }
        color = vec4(1.0);
    }
    // 60 Hz HUD 360-degree 3D Eye-Level Condition Inspector Player Model (r = 239 wide, r = 238 slim):
    //   g = (cuboidId << 5) | (faceId << 2) | (yaw10 >> 8), b = yaw10 & 0xFF (10-bit yaw = 0.35 deg precision)
    //   Server emits cuboids in exact back-to-front order and only visible faces; centered at (centerX, centerY - 2).
    else if (c.a == 255 && (c.r == 239 || c.r == 238)) {
        int cuboidId = (c.g >> 5) & 7;
        int faceId = (c.g >> 2) & 7;
        int yaw10 = ((c.g & 3) << 8) | c.b;
        if (cuboidId < 6 && faceId < 5) {
            bool isSlim = (c.r == 238);
            bool isOverlay = UV0.x > 0.5;
            bool isRight = fract(UV0.x * 2.0) > 0.375;
            bool isBottom = UV0.y > 0.1875;

            float yaw = (float(yaw10) / 1024.0) * 6.2831853;
            float cy = cos(yaw);
            float sy = sin(yaw);
            float aw = isSlim ? 3.0 : 4.0;
            float inf = isOverlay ? ((cuboidId == 0) ? 0.45 : 0.25) : 0.0;

            float xMin, xMax, yMin, yMax, zHalf;
            float xOff, yOff, ox, oy;
            float bw, bh, bd;
            if (cuboidId == 0) { // Head (8x8x8)
                xMin = -4.0; xMax = 4.0; yMin = 0.0; yMax = 8.0; zHalf = 4.0;
                xOff = 0.0; yOff = 0.0; ox = 32.0; oy = 0.0;
                bw = 8.0; bh = 8.0; bd = 8.0;
            } else if (cuboidId == 1) { // Torso (8x12x4)
                xMin = -4.0; xMax = 4.0; yMin = 8.0; yMax = 20.0; zHalf = 2.0;
                xOff = 16.0; yOff = 16.0; ox = 0.0; oy = 16.0;
                bw = 8.0; bh = 12.0; bd = 4.0;
            } else if (cuboidId == 2) { // Right Arm (aw x 12 x 4)
                xMin = -4.0 - aw; xMax = -4.0; yMin = 8.0; yMax = 20.0; zHalf = 2.0;
                xOff = 40.0; yOff = 16.0; ox = 0.0; oy = 16.0;
                bw = aw; bh = 12.0; bd = 4.0;
            } else if (cuboidId == 3) { // Left Arm (aw x 12 x 4)
                xMin = 4.0; xMax = 4.0 + aw; yMin = 8.0; yMax = 20.0; zHalf = 2.0;
                xOff = 32.0; yOff = 48.0; ox = 16.0; oy = 0.0;
                bw = aw; bh = 12.0; bd = 4.0;
            } else if (cuboidId == 4) { // Right Leg (4x12x4)
                xMin = -4.0; xMax = 0.0; yMin = 20.0; yMax = 32.0; zHalf = 2.0;
                xOff = 0.0; yOff = 16.0; ox = 0.0; oy = 16.0;
                bw = 4.0; bh = 12.0; bd = 4.0;
            } else { // Left Leg (4x12x4)
                xMin = 0.0; xMax = 4.0; yMin = 20.0; yMax = 32.0; zHalf = 2.0;
                xOff = 16.0; yOff = 48.0; ox = -16.0; oy = 0.0;
                bw = 4.0; bh = 12.0; bd = 4.0;
            }

            xMin -= inf; xMax += inf;
            yMin -= inf; yMax += inf;
            float zMin = -zHalf - inf;
            float zMax =  zHalf + inf;

            float u0 = xOff;
            float u1 = xOff + bd;
            float u2 = xOff + bd + bw;
            float u3 = xOff + bd + bw + bd;
            float u4 = xOff + bd + bw + bd + bw;
            float v0 = yOff;
            float v1 = yOff + bd;
            float v2 = yOff + bd + bh;

            vec3 n, p00, p10, p01;
            vec4 rect;
            if (faceId == 0) { // Front (+Z)
                n = vec3(0.0, 0.0, 1.0);
                p00 = vec3(xMin, yMin, zMax); p10 = vec3(xMax, yMin, zMax); p01 = vec3(xMin, yMax, zMax);
                rect = vec4(u1, v1, u2, v2);
            } else if (faceId == 1) { // Back (-Z)
                n = vec3(0.0, 0.0, -1.0);
                p00 = vec3(xMax, yMin, zMin); p10 = vec3(xMin, yMin, zMin); p01 = vec3(xMax, yMax, zMin);
                rect = vec4(u3, v1, u4, v2);
            } else if (faceId == 2) { // Left (+X)
                n = vec3(1.0, 0.0, 0.0);
                p00 = vec3(xMax, yMin, zMax); p10 = vec3(xMax, yMin, zMin); p01 = vec3(xMax, yMax, zMax);
                rect = vec4(u2, v1, u3, v2);
            } else if (faceId == 3) { // Right (-X)
                n = vec3(-1.0, 0.0, 0.0);
                p00 = vec3(xMin, yMin, zMin); p10 = vec3(xMin, yMin, zMax); p01 = vec3(xMin, yMax, zMin);
                rect = vec4(u0, v1, u1, v2);
            } else { // Top (-Y)
                n = vec3(0.0, -1.0, 0.0);
                p00 = vec3(xMin, yMin, zMin); p10 = vec3(xMax, yMin, zMin); p01 = vec3(xMin, yMin, zMax);
                rect = vec4(u1, v0, u2, v1);
            }
            if (isOverlay) {
                rect += vec4(ox, oy, ox, oy);
            }

            float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
            float centerX = floor(ceil(ScreenSize.x / guiScale) * 0.5);
            float centerY = combat_inspect_center_y(ceil(ScreenSize.y / guiScale));

            vec3 p = p00 + (isRight ? (p10 - p00) : vec3(0.0)) + (isBottom ? (p01 - p00) : vec3(0.0));
            float rx = p.x * cy - p.z * sy;
            float rz = p.x * sy + p.z * cy;
            pos.x = centerX + rx * 3.0;
            pos.y = (centerY - 16.0) + (p.y - 16.0) * 3.0;
            uv = vec2(isRight ? rect.z : rect.x, isBottom ? rect.w : rect.y) / 64.0;

            vec3 rn = vec3(n.x * cy - n.z * sy, n.y, n.x * sy + n.z * cy);
            float ndotl = max(0.0, dot(rn, normalize(vec3(0.32, -0.45, 0.83))));
            float shade = 0.60 + 0.40 * ndotl;
            color = vec4(shade, shade, shade, 1.0);
        }
    }
    // 60 Hz HUD 3D Pulsating Yellow Body-Part Hover Wash (r = 237 wide, r = 234 slim):
    //   (g << 8) | b = ((partId * 5 + faceId) << 10) | yaw10 (12 body parts x 5 faces x 10-bit yaw)
    else if (c.a == 255 && (c.r == 237 || c.r == 234)) {
        int code = (c.g << 8) | c.b;
        int yaw10 = code & 1023;
        int pf = code >> 10;
        int partId = pf / 5;
        int faceId = pf % 5;
        if (partId < 12 && faceId < 5) {
            bool isSlim = (c.r == 234);
            bool isRight = fract(UV0.x * 256.0) > 0.5;
            bool isBottom = fract(UV0.y * 256.0) > 0.5;
            float aw = isSlim ? 3.0 : 4.0;
            float inf = (partId == 0) ? 0.55 : 0.35;

            float xMin, xMax, yMin, yMax, zHalf;
            if (partId == 0)      { xMin = -4.0; xMax = 4.0; yMin = 0.0;  yMax = 8.0;  zHalf = 4.0; } // Head
            else if (partId == 1) { xMin = -4.0; xMax = 4.0; yMin = 8.0;  yMax = 14.0; zHalf = 2.0; } // Chest
            else if (partId == 2) { xMin = -4.0; xMax = 4.0; yMin = 14.0; yMax = 20.0; zHalf = 2.0; } // Belly
            else if (partId == 3) { xMin = -4.0; xMax = 4.0; yMin = 8.0;  yMax = 20.0; zHalf = 2.0; } // Back
            else if (partId == 4) { xMin = -4.0 - aw; xMax = -4.0; yMin = 8.0;  yMax = 17.0; zHalf = 2.0; } // Right Arm
            else if (partId == 5) { xMin = -4.0 - aw; xMax = -4.0; yMin = 17.0; yMax = 20.0; zHalf = 2.0; } // Right Hand
            else if (partId == 6) { xMin = 4.0; xMax = 4.0 + aw;   yMin = 8.0;  yMax = 17.0; zHalf = 2.0; } // Left Arm
            else if (partId == 7) { xMin = 4.0; xMax = 4.0 + aw;   yMin = 17.0; yMax = 20.0; zHalf = 2.0; } // Left Hand
            else if (partId == 8) { xMin = -4.0; xMax = 0.0; yMin = 20.0; yMax = 29.0; zHalf = 2.0; } // Right Leg
            else if (partId == 9) { xMin = -4.0; xMax = 0.0; yMin = 29.0; yMax = 32.0; zHalf = 2.0; } // Right Foot
            else if (partId == 10){ xMin = 0.0;  xMax = 4.0; yMin = 20.0; yMax = 29.0; zHalf = 2.0; } // Left Leg
            else                  { xMin = 0.0;  xMax = 4.0; yMin = 29.0; yMax = 32.0; zHalf = 2.0; } // Left Foot

            xMin -= inf; xMax += inf;
            float zMin = -zHalf - inf;
            float zMax =  zHalf + inf;
            if (partId == 0) { yMin -= inf; yMax += inf; }

            vec3 p00, p10, p01;
            if (faceId == 0)      { p00 = vec3(xMin, yMin, zMax); p10 = vec3(xMax, yMin, zMax); p01 = vec3(xMin, yMax, zMax); }
            else if (faceId == 1) { p00 = vec3(xMax, yMin, zMin); p10 = vec3(xMin, yMin, zMin); p01 = vec3(xMax, yMax, zMin); }
            else if (faceId == 2) { p00 = vec3(xMax, yMin, zMax); p10 = vec3(xMax, yMin, zMin); p01 = vec3(xMax, yMax, zMax); }
            else if (faceId == 3) { p00 = vec3(xMin, yMin, zMin); p10 = vec3(xMin, yMin, zMax); p01 = vec3(xMin, yMax, zMin); }
            else                  { p00 = vec3(xMin, yMin, zMin); p10 = vec3(xMax, yMin, zMin); p01 = vec3(xMin, yMin, zMax); }

            float yaw = (float(yaw10) / 1024.0) * 6.2831853;
            float cy = cos(yaw);
            float sy = sin(yaw);
            float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
            float centerX = floor(ceil(ScreenSize.x / guiScale) * 0.5);
            float centerY = combat_inspect_center_y(ceil(ScreenSize.y / guiScale));

            vec3 p = p00 + (isRight ? (p10 - p00) : vec3(0.0)) + (isBottom ? (p01 - p00) : vec3(0.0));
            float rx = p.x * cy - p.z * sy;
            float rz = p.x * sy + p.z * cy;
            pos.x = centerX + rx * 3.0;
            pos.y = (centerY - 16.0) + (p.y - 16.0) * 3.0;

            float pulse = 0.5 - 0.5 * cos(fract(GameTime * 750.0) * 6.2831853);
            vec3 baseYellow = vec3(1.0, 0.94, 0.12);
            vec3 brightYellow = vec3(1.0, 0.99, 0.48);
            color = vec4(mix(baseYellow, brightYellow, pulse), mix(0.68, 1.0, pulse));
        }
    }
    // 60 Hz Virtual Cursor Pointer (12x12 sprite): r = 235, g = cursorX (0..255), b = cursorY (0..255)
    else if (c.a == 255 && c.r == 235 && pos.y >= 1.0 && pos.y <= 110.0) {
        bool isRight = fract(UV0.x * 256.0) > 0.5;
        bool isBottom = fract(UV0.y * 256.0) > 0.5;
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float centerX = floor(ceil(ScreenSize.x / guiScale) * 0.5);
        float centerY = combat_inspect_center_y(ceil(ScreenSize.y / guiScale));
        pos.x = centerX + float(c.g - 128) + (isRight ? 12.0 : 0.0);
        pos.y = centerY + float(c.b - 128) + (isBottom ? 12.0 : 0.0);
        color = vec4(1.0);
    }
    // Center-anchored 3D Condition Inspector UI Sprites: r = 232, g = mode (0=Stage 168x160, 1=Tooltip 122x108, 2=Footer 168x54)
    else if (c.a == 255 && c.r == 232) {
        bool isRight = fract(UV0.x * 256.0) > 0.5;
        bool isBottom = fract(UV0.y * 256.0) > 0.5;
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float centerX = floor(ceil(ScreenSize.x / guiScale) * 0.5);
        float centerY = combat_inspect_center_y(ceil(ScreenSize.y / guiScale));
        if (c.g == 0) {
            pos.x = (centerX - 82.0) + (isRight ? 168.0 : 0.0);
            pos.y = (centerY - 94.0) + (isBottom ? 160.0 : 0.0);
        } else if (c.g == 1) {
            pos.x = (centerX + 86.0) + (isRight ? 122.0 : 0.0);
            pos.y = (centerY - 68.0) + (isBottom ? 108.0 : 0.0);
        } else if (c.g == 2) {
            pos.x = (centerX - 82.0) + (isRight ? 168.0 : 0.0);
            pos.y = (centerY + 63.0) + (isBottom ? 54.0 : 0.0);
        }
        color = vec4(1.0);
    }
    // Bottom-anchored 60 Hz Action Bar Bitmap Sprites (slot-independent, exact 1:1 height):
    //   r == 230, a == 255, g = distFromBottom (top = guiScaledHeight - g), b = (tintMode << 5) | heightPreset
    else if (c.a == 255 && c.r == 230 && (c.b & 31) <= 6 && pos.y >= 1.0 && pos.y <= 170.0) {
        int heightId = c.b & 31;
        int tintMode = (c.b >> 5) & 7;
        float spriteH = 16.0;
        if (heightId == 0) spriteH = 68.0;
        else if (heightId == 1) spriteH = 64.0;
        else if (heightId == 2) spriteH = 22.0;
        else if (heightId == 3) spriteH = 16.0;
        else if (heightId == 4) spriteH = 14.0;
        else if (heightId == 5) spriteH = 9.0;
        else if (heightId == 6) spriteH = 7.0;

        bool isBottom = fract(UV0.y * 256.0) > 0.5;
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);
        float lift = (tintMode == 2) ? -1.0 : 0.0;
        pos.y = (guiScaledHeight - float(c.g)) + lift + (isBottom ? spriteH : 0.0);

        float pulse = 0.5 - 0.5 * cos(fract(GameTime * 750.0) * 6.2831853);
        if (tintMode == 1) {
            color = vec4(0.42, 0.42, 0.47, 0.82);
        } else if (tintMode == 3) {
            color = vec4(mix(vec3(1.0, 0.86, 0.34), vec3(1.0, 0.98, 0.74), pulse), 1.0);
        } else if (tintMode == 4) {
            color = vec4(mix(vec3(0.92, 0.28, 0.28), vec3(1.0, 0.48, 0.44), pulse), 1.0);
        } else if (tintMode == 5) {
            color = vec4(mix(vec3(0.32, 0.90, 1.0), vec3(0.76, 1.0, 1.0), pulse), 1.0);
        } else {
            color = vec4(1.0);
        }
    }
    // Non-clickable Vanilla Hotbar + Offhand + Real 2D/3D Isometric Items & Durability Bars (r == 219):
    //   Every quad is emitted at relX = 0 on our zero-net-width BossBar, so (pos.x - centerX) > 1.0 and
    //   (pos.y - slotBaseY) > 1.0 identify corners cleanly across all atlases (gui, items, blocks, player_head, font).
    else if (c.a == 255 && c.r == 219 && pos.y >= 1.0 && pos.y <= 95.0) {
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledWidth = ceil(ScreenSize.x / guiScale);
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);
        float centerX = floor(guiScaledWidth * 0.5);
        float slotBaseY = 3.0 + 19.0 * max(0.0, floor((pos.y + 4.0) / 19.0));
        bool isRight = (pos.x - centerX) > 1.0;
        bool isBottom = (pos.y - slotBaseY) > 1.0;

        if (c.g == 11) {
            // Vanilla hud/hotbar (182x22)
            pos.x = (centerX - 91.0) + (isRight ? 182.0 : 0.0);
            pos.y = (guiScaledHeight - 22.0) + (isBottom ? 22.0 : 0.0);
            color = vec4(1.0);
        } else if (c.g == 12) {
            // Vanilla hud/hotbar_selection (24x23) for heldSlot = c.b (0..8)
            pos.x = (centerX - 92.0 + float(c.b) * 20.0) + (isRight ? 24.0 : 0.0);
            pos.y = (guiScaledHeight - 23.0) + (isBottom ? 23.0 : 0.0);
            color = vec4(1.0);
        } else if (c.g == 13) {
            // Vanilla hud/hotbar_offhand_left (29x24)
            pos.x = (centerX - 120.0) + (isRight ? 29.0 : 0.0);
            pos.y = (guiScaledHeight - 23.0) + (isBottom ? 24.0 : 0.0);
            color = vec4(1.0);
        } else if (c.g == 14) {
            // Vanilla hud/hotbar_offhand_right (29x24)
            pos.x = (centerX + 91.0) + (isRight ? 29.0 : 0.0);
            pos.y = (guiScaledHeight - 23.0) + (isBottom ? 24.0 : 0.0);
            color = vec4(1.0);
        } else if (c.g <= 10) {
            // 16x16 hotbar item (0..8 = hotbar slots, 9 = offhand left, 10 = offhand right)
            float ox = (c.g <= 8)
                ? (centerX - 88.0 + float(c.g) * 20.0)
                : ((c.g == 9) ? (centerX - 117.0) : (centerX + 101.0));
            float oy = guiScaledHeight - 19.0;
            // Exact MC 26.3 Lighting.Entry.ITEMS_3D + light.glsl diffuse multipliers:
            //   TOP (+Y) = 1.0000, LEFT (+X / -Z on stairs) = 0.6505, RIGHT (-Z / -X on stairs) = 0.4000
            const float SHADE_TOP = 1.0;
            const float SHADE_LEFT = 0.6505;
            const float SHADE_RIGHT = 0.4000;
            vec3 grassTint = vec3(0.4863, 0.7412, 0.4196); // GrassColor(0.5, 1.0) = #7CBD6B
            vec3 oakLeafTint = vec3(0.2824, 0.7098, 0.0941); // oak_leaves.json = #48B518
            vec2 locUV = vec2(isRight ? 1.0 : 0.0, isBottom ? 1.0 : 0.0);

            if (c.b >= 1 && c.b <= 6) {
                // Full 1x1x1 Cube under exact vanilla block.json [30, 225, 0], scale 0.625
                int face = ((c.b <= 3) ? c.b : (c.b - 3)) - 1;
                bool tinted = (c.b >= 4);
                float shade = (face == 0) ? SHADE_TOP : ((face == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(vec3(0.0), vec3(1.0), face, isRight, isBottom, ox, oy);
                color = vec4((tinted ? grassTint : vec3(1.0)) * shade, 1.0);
            } else if (c.b >= 80 && c.b <= 82) {
                // Half Slab (y in [0..0.5]) with bottom-half side UV crop
                int face = c.b - 80;
                float shade = (face == 0) ? SHADE_TOP : ((face == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(vec3(0.0), vec3(1.0, 0.5, 1.0), face, isRight, isBottom, ox, oy);
                color = vec4(shade, shade, shade, 1.0);
                if (face != 0) {
                    hoverRelTip = locUV;
                    hoverTipH = -1.0; // bottom half v in [0.5..1.0]
                }
            } else if (c.b >= 83 && c.b <= 88) {
                // Stepped Stairs under exact vanilla stairs.json [30, 135, 0], scale 0.625
                vec3 p;
                float shade = SHADE_TOP;
                hoverRelTip = locUV;
                if (c.b == 83) { // Upper step top (x in [0.5..1], y = 1, z in [0..1])
                    p = vec3(isRight ? 1.0 : 0.5, 1.0, isBottom ? 1.0 : 0.0);
                    shade = SHADE_TOP;
                    hoverTipH = -4.0;
                } else if (c.b == 84) { // Upper step left side (x in [0.5..1], y in [0.5..1], z = 0)
                    p = vec3(isRight ? 0.5 : 1.0, isBottom ? 0.5 : 1.0, 0.0);
                    shade = SHADE_LEFT;
                    hoverTipH = -3.0;
                } else if (c.b == 85) { // Step riser (x = 0.5, y in [0.5..1], z in [0..1])
                    p = vec3(0.5, isBottom ? 0.5 : 1.0, isRight ? 1.0 : 0.0);
                    shade = SHADE_RIGHT;
                    hoverTipH = -2.0;
                } else if (c.b == 86) { // Lower step top (x in [0..0.5], y = 0.5, z in [0..1])
                    p = vec3(isRight ? 0.5 : 0.0, 0.5, isBottom ? 1.0 : 0.0);
                    shade = SHADE_TOP;
                    hoverTipH = -5.0;
                } else if (c.b == 87) { // Lower left side (x in [0..1], y in [0..0.5], z = 0)
                    p = vec3(isRight ? 0.0 : 1.0, isBottom ? 0.0 : 0.5, 0.0);
                    shade = SHADE_LEFT;
                    hoverTipH = -1.0;
                } else { // Lower front-right face (x = 0, y in [0..0.5], z in [0..1])
                    p = vec3(0.0, isBottom ? 0.0 : 0.5, isRight ? 1.0 : 0.0);
                    shade = SHADE_RIGHT;
                    hoverTipH = -1.0;
                }
                pos.xy = projBlock135(p, ox, oy);
                color = vec4(shade, shade, shade, 1.0);
            } else if (c.b >= 89 && c.b <= 97) {
                // Carpet (2/16), Trapdoor (3/16), or Dirt Path / Farmland (15/16)
                int shapeIdx = (c.b - 89) / 3; // 0=carpet, 1=trapdoor, 2=path
                int face = (c.b - 89) % 3;
                float yTop = (shapeIdx == 0) ? 0.125 : ((shapeIdx == 1) ? 0.1875 : 0.9375);
                float shade = (face == 0) ? SHADE_TOP : ((face == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(vec3(0.0), vec3(1.0, yTop, 1.0), face, isRight, isBottom, ox, oy);
                color = vec4(shade, shade, shade, 1.0);
                if (face != 0) {
                    hoverRelTip = locUV;
                    hoverTipH = (shapeIdx == 0) ? -6.0 : ((shapeIdx == 1) ? -7.0 : -8.0);
                }
            } else if (c.b >= 98 && c.b <= 100) {
                // Button prism
                int face = c.b - 98;
                float shade = (face == 0) ? SHADE_TOP : ((face == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(vec3(0.3125, 0.375, 0.375), vec3(0.6875, 0.5625, 0.625), face, isRight, isBottom, ox, oy);
                color = vec4(shade, shade, shade, 1.0);
            } else if (c.b >= 101 && c.b <= 108) {
                // 3D Fence (back post, connecting rail, front post)
                vec3 bMin, bMax;
                int face;
                if (c.b <= 103) {
                    bMin = vec3(0.375, 0.0, 0.75); bMax = vec3(0.625, 1.0, 1.0);
                    face = c.b - 101;
                } else if (c.b <= 106) {
                    bMin = vec3(0.375, 0.0, 0.0); bMax = vec3(0.625, 1.0, 0.25);
                    face = c.b - 104;
                } else {
                    bMin = vec3(0.4375, 0.375, 0.25); bMax = vec3(0.5625, 0.75, 0.75);
                    face = c.b - 107;
                }
                float shade = (face == 0) ? SHADE_TOP : ((face == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(bMin, bMax, face, isRight, isBottom, ox, oy);
                color = vec4(shade, shade, shade, 1.0);
                hoverRelTip = locUV;
                hoverTipH = -9.0;
            } else if (c.b >= 109 && c.b <= 114) {
                // 3D Wall (lower wing + taller center pillar)
                vec3 bMin, bMax;
                int face;
                if (c.b <= 111) {
                    bMin = vec3(0.3125, 0.0, 0.0); bMax = vec3(0.6875, 0.8125, 1.0);
                    face = c.b - 109;
                } else {
                    bMin = vec3(0.25, 0.0, 0.25); bMax = vec3(0.75, 1.0, 0.75);
                    face = c.b - 112;
                }
                float shade = (face == 0) ? SHADE_TOP : ((face == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(bMin, bMax, face, isRight, isBottom, ox, oy);
                color = vec4(shade, shade, shade, 1.0);
            } else if (c.b >= 115 && c.b <= 126) {
                // 3D Leaf Cubes with exact vanilla constant leaf tint (backface-culled 3 front faces, matching Fancy leaves)
                int leafGroup = (c.b - 115) / 3;
                int f = (c.b - 115) % 3;
                vec3 leafRgb = oakLeafTint;
                if (leafGroup == 1)      leafRgb = vec3(0.3804, 0.6000, 0.3804); // spruce #619961
                else if (leafGroup == 2) leafRgb = vec3(0.5020, 0.6549, 0.3333); // birch #80A755
                else if (leafGroup == 3) leafRgb = vec3(0.5725, 0.7765, 0.2824); // mangrove #92C648
                float shade = (f == 0) ? SHADE_TOP : ((f == 1) ? SHADE_LEFT : SHADE_RIGHT);
                pos.xy = projBoxFace225(vec3(0.0), vec3(1.0), f, isRight, isBottom, ox, oy);
                color = vec4(leafRgb * shade, 1.0);
            } else {
                // Flat 16x16 2D item / player head / shield
                pos.x = ox + (isRight ? 16.0 : 0.0);
                pos.y = oy + (isBottom ? 16.0 : 0.0);
                if (c.b == 7) {
                    color = vec4(grassTint, 1.0);
                } else if (c.b == 8) {
                    color = vec4(oakLeafTint, 1.0);
                } else if (c.b == 9) {
                    color = vec4(0.1255, 0.5020, 0.1882, 1.0); // lily_pad #208030
                } else if (c.b >= 16 && c.b <= 79) {
                    int rgb6 = c.b - 16;
                    float r2 = float((rgb6 >> 4) & 3) / 3.0;
                    float g2 = float((rgb6 >> 2) & 3) / 3.0;
                    float b2 = float(rgb6 & 3) / 3.0;
                    color = vec4(r2, g2, b2, 1.0);
                } else {
                    color = vec4(1.0);
                }
            }
        } else if (c.g >= 16 && c.g <= 26) {
            // Durability black background bar (13x2) at (ox + 2, oy + 13)
            int slot = c.g - 16;
            float ox = (slot <= 8)
                ? (centerX - 88.0 + float(slot) * 20.0)
                : ((slot == 9) ? (centerX - 117.0) : (centerX + 101.0));
            pos.x = (ox + 2.0) + (isRight ? 13.0 : 0.0);
            pos.y = (guiScaledHeight - 6.0) + (isBottom ? 2.0 : 0.0);
            color = vec4(0.0, 0.0, 0.0, 1.0);
        } else if (c.g >= 32 && c.g <= 42) {
            // Durability fill bar (width x 1) at (ox + 2, oy + 13) with vanilla green->yellow->red gradient
            int slot = c.g - 32;
            float ox = (slot <= 8)
                ? (centerX - 88.0 + float(slot) * 20.0)
                : ((slot == 9) ? (centerX - 117.0) : (centerX + 101.0));
            float barW = float((c.b >> 4) & 15);
            float ratio = float(c.b & 15) / 15.0;
            pos.x = (ox + 2.0) + (isRight ? barW : 0.0);
            pos.y = (guiScaledHeight - 6.0) + (isBottom ? 1.0 : 0.0);
            color = vec4(min(1.0, 2.0 * (1.0 - ratio)), min(1.0, 2.0 * ratio), 0.0, 1.0);
        }
    }
    // Full-screen 60 Hz Virtual Cursor Pointer (12x12 sprite, smooth 3-band 1:1 bottom / wide bridge / 1:1 top+inspector):
    //   r in 211..218 (clear of all vanilla CommonColors/EditBox colors): xHi = (r - 211) & 3, yHi = ((r - 211) >> 2) & 1
    //   relX = ((xHi << 8) | g) - 512 in [-512..+511] relative to centerX
    //   u = (yHi << 8) | b in [0..480]:
    //     [0..98]    -> exact 1:1 bottom-anchored GUI px: guiScaledHeight - u (Vanilla Hotbar & Action Dock)
    //     (98..314)  -> single wide 216u linear bridge (~1.0x uniform Y sensitivity at 480p-540p, zero speed spikes)
    //     [314..480] -> exact 1:1 top-anchored GUI px: 480 - u (Turn Queue BossBar + entire 3D Stage, chamber & 12 body parts)
    else if (c.a == 255 && c.r >= 211 && c.r <= 218 && pos.y >= 1.0 && pos.y <= 110.0) {
        int hi = c.r - 211;
        int xHi = hi & 3;
        int yHi = (hi >> 2) & 1;
        float relX = float((xHi << 8) | c.g) - 512.0;
        float distFromBottom = float((yHi << 8) | c.b);
        bool isRight = fract(UV0.x * 256.0) > 0.5;
        bool isBottom = fract(UV0.y * 256.0) > 0.5;
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledWidth = ceil(ScreenSize.x / guiScale);
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);
        float centerX = floor(guiScaledWidth * 0.5);
        float tipX = clamp(centerX + relX, 0.0, guiScaledWidth - 1.0);
        float tipY;
        if (distFromBottom <= 98.0) {
            tipY = guiScaledHeight - distFromBottom;
        } else if (distFromBottom < 314.0) {
            float z1Top = max(166.0, guiScaledHeight - 98.0);
            float frac = (distFromBottom - 98.0) / 216.0;
            tipY = mix(z1Top, 166.0, frac);
        } else {
            tipY = 480.0 - distFromBottom;
        }
        tipY = clamp(tipY, 0.0, guiScaledHeight - 1.0);
        pos.x = tipX + (isRight ? 12.0 : 0.0);
        pos.y = tipY + (isBottom ? 12.0 : 0.0);
        color = vec4(1.0);
    }
#endif

    // Uniformly scale normal minecraft:default timer text & drop shadow to an exact integer screen-pixel size
    // around the 16x16 active head's center, placed 1px below the 1px border (Y=20).
    // Combatant count N (1..200) is encoded in the blue channel as (255 - N).
    if (c.a == 255 && c.b >= 55 && c.b <= 254) {
        bool isTimerMain    = (c.r == 253 && c.g == 254);
        bool isTimerShadow  = (c.r == 62  && c.g == 63);
        bool isLowMain      = (c.r == 253 && c.g == 85);
        bool isLowShadow    = (c.r == 62  && c.g == 21);

        if (isTimerMain || isTimerShadow || isLowMain || isLowShadow) {
            float combatantCount = float(255 - c.b);
            float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
            // Pick largest exact integer physical pixel size per font pixel (~0.5x on even scales, 2/3 on scale 3)
            float targetPx = max(1.0, floor((guiScale + 1.0) * 0.5));
            float textScale = targetPx / guiScale;

            float guiScaledWidth = ceil(ScreenSize.x / guiScale);
            // Total head row width: 16px active head + (N - 1) * (3px gap + 8px queued head)
            float nameWidth = 16.0 + (combatantCount - 1.0) * 11.0;
            float anchorX = floor(guiScaledWidth * 0.5) - floor(nameWidth * 0.5) + 8.0;

            pos.x = anchorX + (pos.x - anchorX) * textScale;
            pos.y = 20.0 + (pos.y - 3.0) * textScale;

            if (isTimerMain) {
                color = vec4(1.0);
            } else if (isTimerShadow) {
                color = vec4(63.0 / 255.0, 63.0 / 255.0, 63.0 / 255.0, 1.0);
            } else if (isLowMain) {
                color = vec4(1.0, 85.0 / 255.0, 85.0 / 255.0, 1.0);
            } else {
                color = vec4(63.0 / 255.0, 21.0 / 255.0, 21.0 / 255.0, 1.0);
            }
        }
    }

    // Bottom-right Conditions HUD:
    //   r == 252 (main glyph) or r == 61 (drop shadow), a == 255, inside BossBar top region (y in [1..95]).
    //   g = (rowFromBottom << 4) | r4,  b = (g4 << 4) | b4
    //   Each line ends at centerX on the CPU (zero net BossBar width), so shifting by
    //   (guiScaledWidth - 6) - centerX right-aligns every line flush to the bottom-right corner.
    if (c.a == 255 && (c.r == 252 || c.r == 61) && pos.y >= 1.0 && pos.y <= 95.0) {
        int row = c.g >> 4;
        int r4  = c.g & 15;
        int g4  = c.b >> 4;
        int b4  = c.b & 15;
        vec3 decodedRgb = vec3(float(r4), float(g4), float(b4)) / 15.0;
        color = (c.r == 252) ? vec4(decodedRgb, 1.0) : vec4(decodedRgb * 0.25, 1.0);

        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledWidth = ceil(ScreenSize.x / guiScale);
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);

        float slotBaseY = 3.0 + 19.0 * max(0.0, floor((pos.y + 5.0) / 19.0));
        float centerX = floor(guiScaledWidth * 0.5);

        pos.x = (guiScaledWidth - 6.0) + (pos.x - centerX);
        pos.y = (guiScaledHeight - 14.0 - float(row) * 10.0) + (pos.y - slotBaseY);
    }

    // Animated bottom-right Conditions HUD (sequential ColorFlow cycles):
    //   r == 249 (main glyph) or r == 60 (drop shadow), a == 255, inside BossBar top region (y in [1..95]).
    //   g = rowFromBottom (0..15), b = flowId (1..63)
    if (c.a == 255 && (c.r == 249 || c.r == 60) && c.g <= 15 && c.b >= 1 && c.b <= 63 && pos.y >= 1.0 && pos.y <= 95.0) {
        int row = c.g;
        int flowId = c.b;

        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledWidth = ceil(ScreenSize.x / guiScale);
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);

        float slotBaseY = 3.0 + 19.0 * max(0.0, floor((pos.y + 5.0) / 19.0));
        float centerX = floor(guiScaledWidth * 0.5);

        pos.x = (guiScaledWidth - 6.0) + (pos.x - centerX);
        pos.y = (guiScaledHeight - 14.0 - float(row) * 10.0) + (pos.y - slotBaseY);

        vec3 flowRgb = evaluateColorFlow(flowId, pos.x);
        color = (c.r == 249) ? vec4(flowRgb, 1.0) : vec4(flowRgb * 0.25, 1.0);
    }

    // Full-screen Multi-Line GUI Title layout (Combat Receipt Statement):
    //   r == 246, a == 255, g = dy + 16 (dy in [-16 .. +239] relative to container title baseline)
    //   b == 0 -> pass-through white (for multi-color icons & player heads)
    //   b in 1..23 -> exact 24-bit RGB from RECEIPT_PALETTE[b]
    //   b >= 64 -> animated ColorFlow (flowId = b - 63)
    if (c.a == 255 && c.r == 246 && c.b <= 127) {
        pos.y += float(c.g) - 16.0;
        if (c.b == 0) {
            color = vec4(1.0);
        } else if (c.b < 24) {
            color = vec4(RECEIPT_PALETTE[c.b], 1.0);
        } else if (c.b >= 64) {
            color = vec4(evaluateColorFlow(c.b - 63, pos.x), 1.0);
        }
    }

    // Center-anchored BossBar minecraft:default text for 60 Hz 3D Condition Inspector (slot-independent):
    //   r == 233, a == 255, g = relY + 128 (relative to combat_inspect_center_y), b = RECEIPT_PALETTE (1..23) or ColorFlow (>= 64)
    if (c.a == 255 && c.r == 233 && c.b <= 127 && pos.y >= 1.0 && pos.y <= 95.0) {
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float centerY = combat_inspect_center_y(ceil(ScreenSize.y / guiScale));
        float slotBaseY = 3.0 + 19.0 * max(0.0, floor((pos.y + 5.0) / 19.0));
        pos.y = (centerY + float(c.g - 128)) + (pos.y - slotBaseY);
        if (c.b == 0) {
            color = vec4(1.0);
        } else if (c.b < 24) {
            color = vec4(RECEIPT_PALETTE[c.b], 1.0);
        } else if (c.b >= 64) {
            color = vec4(evaluateColorFlow(c.b - 63, pos.x), 1.0);
        }
    }

    // Bottom-anchored BossBar minecraft:default text & 8x8 heads for 60 Hz Action Bar (slot-independent):
    //   r == 231, a == 255, g = distFromBottom (top = guiScaledHeight - g), b = RECEIPT_PALETTE (0..23) or ColorFlow (>= 64)
    if (c.a == 255 && c.r == 231 && c.b <= 127 && pos.y >= 1.0 && pos.y <= 95.0) {
        float guiScale = max(1.0, round(0.5 * ProjMat[0][0] * ScreenSize.x));
        float guiScaledHeight = ceil(ScreenSize.y / guiScale);
        float slotBaseY = 3.0 + 19.0 * max(0.0, floor((pos.y + 5.0) / 19.0));
        pos.y = (guiScaledHeight - float(c.g)) + (pos.y - slotBaseY);
        if (c.b == 0) {
            color = vec4(1.0);
        } else if (c.b < 24) {
            color = vec4(RECEIPT_PALETTE[c.b], 1.0);
        } else if (c.b >= 64) {
            color = vec4(evaluateColorFlow(c.b - 63, pos.x), 1.0);
        }
    }

    // Inline ColorFlow animations in chat & dialogs:
    //   main = (236, 8, flowId * 4), vanilla auto-shadow = (59, 2, flowId)
    if (c.r == 236 && c.g == 8 && c.b >= 4 && (c.b & 3) == 0) {
        int flowId = c.b >> 2;
        color = vec4(evaluateColorFlow(flowId, pos.x), color.a);
    } else if (c.r == 59 && c.g == 2 && c.b >= 1 && c.b <= 63) {
        int flowId = c.b;
        color = vec4(evaluateColorFlow(flowId, pos.x) * 0.25, color.a);
    }
#endif

    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
    vertexColor = color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = color;
#endif
    texCoord0 = uv;
}
