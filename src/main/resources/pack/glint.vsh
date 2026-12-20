#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec2 texCoord0;

// Bit-for-bit identical frozen-hand clip position so CompareOp.EQUAL glint passes align cleanly.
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

void main() {
    gl_Position = combat_hand_clip_pos(Position);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
}
