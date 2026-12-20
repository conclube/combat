#version 330
#extension GL_ARB_separate_shader_objects : require

#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)
#include <minecraft:light.glsl>
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler1;
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler2;
#endif

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;

#ifdef PER_FACE_LIGHTING
layout(location = 2) out vec4 vertexPerFaceColorBack;
layout(location = 3) out vec4 vertexPerFaceColorFront;
#else
layout(location = 2) out vec4 vertexColor;
#endif

#ifndef EMISSIVE
layout(location = 4) out vec4 lightMapColor;
#endif

#ifndef NO_OVERLAY
layout(location = 5) out vec4 overlayColor;
#endif

layout(location = 6) out vec2 texCoord0;
#ifdef GLINT
layout(location = 7) out vec2 texCoordGlint;
#endif

// Exact first-person bare-arm view-space matrix from MC 26.3's
// FirstPersonHandsAndItemsRenderer.renderPlayerArm() + AvatarRenderer.renderHand()
// + PlayerModel right_arm (PartPose.offset(-5, 2, 0), zRot = +0.1 rad).
// Left arm satisfies exact X-mirror symmetry: M_LEFT = diag(-1,1,1) * M_RIGHT * diag(-1,1,1).
const mat3 COMBAT_ARM_R = mat3(
    -0.33280304, -0.68272503, -0.65048341,
     0.36866374,  0.54070636, -0.75612411,
     0.86794538, -0.49145005,  0.07174724
);
const vec3 COMBAT_ARM_T = vec3(0.50395549, -0.81856561, -0.66329378);

// Identical frozen-hand transform as item.vsh for special-model items (shields, tridents,
// banners, chests, beds, skulls/player heads) rendered through core/entity.
vec4 combat_hand_clip_pos(vec3 pos) {
    vec4 viewPos = ModelViewMat * vec4(pos, 1.0);
    if (ProjMat[3][3] == 0.0 && abs(ProjMat[0][0]) > 0.001) {
        float vz = -viewPos.z;
        float dist = length(viewPos.xyz);
        if (vz > 0.0001 && vz < 0.0075 && dist < 0.0085) {
            vec3 handView = viewPos.xyz * 500.0;
            float aspect = abs(ProjMat[1][1] / ProjMat[0][0]);
            float fHand = 1.4281480067; // 1.0 / tan(radians(70.0) * 0.5)
            float signY = ProjMat[1][1] < 0.0 ? -1.0 : 1.0;
            vec4 clip = vec4(
                handView.x * (fHand / aspect),
                handView.y * (signY * fHand),
                ProjMat[2][2] * handView.z + ProjMat[3][2],
                -handView.z
            );
            float ndcNear = (ProjMat[2][2] * -0.05 + ProjMat[3][2]) / 0.05;
            clip.z = mix(clip.z, ndcNear * clip.w, 0.75);
            return clip;
        }
    }
    return ProjMat * viewPos;
}

// Morphs a packet-only PLAYER_HEAD ItemDisplay placed in the disjoint ultra-near pinhole band
// (vz in [0.0125, 0.0205], |viewPos.xy| < 0.0002) into the player's exact first-person bare arm
// (+ optional outer sleeve) using the player's live 64x64 skin texture and vanilla world lighting.
bool combat_eval_bare_arm(
    vec3 pos,
    vec3 nrm,
    out vec4 outClip,
    out vec3 outWorldPos,
    out vec3 outWorldNormal,
    out vec2 outUv
) {
    outClip = vec4(0.0);
    outWorldPos = pos;
    outWorldNormal = nrm;
    outUv = vec2(0.0);

    if (ProjMat[3][3] != 0.0 || abs(ProjMat[0][0]) <= 0.001) {
        return false;
    }
    vec3 viewPos = (ModelViewMat * vec4(pos, 1.0)).xyz;
    float vz = -viewPos.z;
    if (vz <= 0.0125 || vz >= 0.0205 || abs(viewPos.x) >= 0.0002 || abs(viewPos.y) >= 0.0002) {
        return false;
    }
    if (dot(nrm, nrm) < 1e-6) {
        return false;
    }

    int code = clamp(int(floor((vz - 0.0125) / 0.001)), 0, 7);
    bool isRightArm = (code & 1) != 0;
    bool isSlim     = (code & 2) != 0;
    bool showSleeve = (code & 4) != 0;
    float tzArm = 0.013 + float(code) * 0.001;

    // Recover SkullModel local cube coordinates (head half-extent 0.25, hat half-extent 0.265625)
    vec3 pLocal = (viewPos - vec3(0.0, 0.0, -tzArm)) / 0.0002;
    bool isSleeve = max(abs(pLocal.x), max(abs(pLocal.y), abs(pLocal.z))) > 0.2578125;
    if (isSleeve && !showSleeve) {
        outClip = vec4(2.0, 2.0, 2.0, 1.0);
        outWorldPos = pos;
        outWorldNormal = nrm;
        outUv = vec2(0.0);
        return true;
    }

    // Exact cube corner (0=min, 1=max) and face normal in ModelPart.Cube space (undoing player_head rotX(PI))
    float cx = pLocal.x > 0.0 ? 1.0 : 0.0;
    float cy = pLocal.y < 0.0 ? 1.0 : 0.0;
    float cz = pLocal.z < 0.0 ? 1.0 : 0.0;

    mat3 viewRot = mat3(ModelViewMat);
    vec3 nView = normalize(viewRot * nrm);
    vec3 nModel = vec3(nView.x, -nView.y, -nView.z);

    // PlayerModel arm/sleeve cube bounds in model pixels
    float w = isSlim ? 3.0 : 4.0;
    float h = 12.0;
    float d = 4.0;
    float grow = isSleeve ? 0.25 : 0.0;
    float minX = isRightArm ? (isSlim ? -2.0 : -3.0) : -1.0;

    vec3 pCube = vec3(
        mix(minX - grow, minX + w + grow, cx),
        mix(-2.0 - grow, 10.0 + grow, cy),
        mix(-2.0 - grow,  2.0 + grow, cz)
    ) / 16.0;

    // Exact 64x64 skin UV matching ModelPart.Cube + PlayerModel arm/sleeve boxes
    float ox = isRightArm ? 40.0 : (isSleeve ? 48.0 : 32.0);
    float oy = isRightArm ? (isSleeve ? 32.0 : 16.0) : 48.0;
    float u0  = ox;
    float u1  = ox + d;
    float u2  = ox + d + w;
    float u22 = ox + d + 2.0 * w;
    float u3  = ox + 2.0 * d + w;
    float u4  = ox + 2.0 * d + 2.0 * w;
    float v0  = oy;
    float v1  = oy + d;
    float v2  = oy + d + h;

    vec2 uvPx;
    if (nModel.y < -0.5) {
        uvPx = vec2(mix(u1, u2, cx), mix(v1, v0, cz));      // DOWN
    } else if (nModel.y > 0.5) {
        uvPx = vec2(mix(u2, u22, cx), mix(v1, v0, cz));     // UP
    } else if (nModel.x < -0.5) {
        uvPx = vec2(mix(u1, u0, cz), mix(v1, v2, cy));      // WEST
    } else if (nModel.x > 0.5) {
        uvPx = vec2(mix(u2, u3, cz), mix(v1, v2, cy));      // EAST
    } else if (nModel.z < -0.5) {
        uvPx = vec2(mix(u1, u2, cx), mix(v1, v2, cy));      // NORTH
    } else {
        uvPx = vec2(mix(u4, u3, cx), mix(v1, v2, cy));      // SOUTH
    }
    outUv = uvPx / 64.0;

    // Exact FirstPersonHandsAndItemsRenderer.renderPlayerArm() view-space transform
    float armSign = isRightArm ? 1.0 : -1.0;
    vec3 handView = COMBAT_ARM_R * vec3(pCube.x * armSign, pCube.y, pCube.z) + COMBAT_ARM_T;
    handView.x *= armSign;

    vec3 armViewNormal = COMBAT_ARM_R * vec3(nModel.x * armSign, nModel.y, nModel.z);
    armViewNormal.x *= armSign;

    mat3 camRot = transpose(viewRot);
    outWorldPos = camRot * handView;
    outWorldNormal = normalize(camRot * armViewNormal);

    float aspect = abs(ProjMat[1][1] / ProjMat[0][0]);
    float fHand = 1.4281480067; // 1.0 / tan(radians(70.0) * 0.5)
    float signY = ProjMat[1][1] < 0.0 ? -1.0 : 1.0;
    vec4 clip = vec4(
        handView.x * (fHand / aspect),
        handView.y * (signY * fHand),
        ProjMat[2][2] * handView.z + ProjMat[3][2],
        -handView.z
    );
    float ndcNear = (ProjMat[2][2] * -0.05 + ProjMat[3][2]) / 0.05;
    clip.z = mix(clip.z, ndcNear * clip.w, 0.75);
    outClip = clip;
    return true;
}

void main() {
    vec3 finalPos = Position;
    vec3 finalNormal = Normal;
    vec2 finalUv = UV0;
    vec4 armClip;
    vec3 armPos;
    vec3 armNormal;
    vec2 armUv;
    if (combat_eval_bare_arm(Position, Normal, armClip, armPos, armNormal, armUv)) {
        gl_Position = armClip;
        finalPos = armPos;
        finalNormal = armNormal;
        finalUv = armUv;
    } else {
        gl_Position = combat_hand_clip_pos(Position);
    }

    sphericalVertexDistance = fog_spherical_distance(finalPos);
    cylindricalVertexDistance = fog_cylindrical_distance(finalPos);

#ifdef PER_FACE_LIGHTING
    vec2 light = minecraft_compute_light(Light0_Direction, Light1_Direction, finalNormal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-light, Color);
    vertexPerFaceColorFront = minecraft_mix_light_separate(light, Color);
#elif defined(NO_CARDINAL_LIGHTING)
    vertexColor = Color;
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, finalNormal, Color);
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
    lightMapColor = sample_lightmap(Sampler2, UV2);
#endif

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
    overlayColor = texelFetch(Sampler1, UV1, 0);
#endif

    texCoord0 = finalUv;

#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(finalUv, 0.0, 1.0)).xy;
#endif

#ifdef GLINT
    texCoordGlint = (TextureMat * vec4(finalUv, 0.0, 1.0)).xy;
#endif
}
