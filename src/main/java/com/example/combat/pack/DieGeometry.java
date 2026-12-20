package com.example.combat.pack;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Exact 3D convex polyhedron geometry and half-space ray intersection for all six
 * standard RPG dice (d4, d6, d8, d10, d12, d20).
 */
public final class DieGeometry {

    private static final double PHI = (1.0 + Math.sqrt(5.0)) * 0.5;

    private static final Polyhedron D4_POLY = buildD4();
    private static final Polyhedron D6_POLY = buildD6();
    private static final Polyhedron D8_POLY = buildD8();
    private static final Polyhedron D10_POLY = buildD10();
    private static final Polyhedron D12_POLY = buildD12();
    private static final Polyhedron D20_POLY = buildD20();

    private DieGeometry() {
    }

    public static @NotNull Polyhedron forType(@NotNull DieType type) {
        return switch (type) {
            case D4 -> D4_POLY;
            case D6 -> D6_POLY;
            case D8 -> D8_POLY;
            case D10 -> D10_POLY;
            case D12 -> D12_POLY;
            case D20 -> D20_POLY;
        };
    }

    /**
     * Exact ray–convex-polyhedron intersection via half-space clipping.
     *
     * @param inflation outward plane offset (0.0 for the die itself, > 0 for shadow penumbra)
     * @param outHit    output array {@code [tEnter, hitFaceIndex]} when returning {@code true}
     */
    public static boolean intersect(
        double ox, double oy, double oz,
        double dx, double dy, double dz,
        @NotNull Polyhedron poly,
        double inflation,
        double[] outHit
    ) {
        double tEnter = -1e9;
        double tExit = 1e9;
        int hitFace = -1;

        Face[] faces = poly.faces();
        for (int i = 0; i < faces.length; i++) {
            Face f = faces[i];
            double denom = dx * f.nx + dy * f.ny + dz * f.nz;
            double num = (f.planeDist + inflation) - (ox * f.nx + oy * f.ny + oz * f.nz);
            if (Math.abs(denom) < 1e-8) {
                if (num < 0.0) {
                    return false;
                }
            } else {
                double t = num / denom;
                if (denom < 0.0) {
                    if (t > tEnter) {
                        tEnter = t;
                        hitFace = i;
                    }
                } else {
                    if (t < tExit) {
                        tExit = t;
                    }
                }
                if (tEnter > tExit) {
                    return false;
                }
            }
        }

        if (tExit <= 0.0) {
            return false;
        }
        double t = tEnter > 0.0 ? tEnter : tExit;
        if (t <= 0.0 || hitFace < 0) {
            return false;
        }
        outHit[0] = t;
        outHit[1] = hitFace;
        return true;
    }

    /**
     * Computes the exact lowest Y extent below the origin after applying rotation {@code rot},
     * so the die sits flush on the floor plane {@code y = 0} at every tumble angle.
     */
    public static double lowestExtent(@NotNull Polyhedron poly, double[][] rot) {
        double maxDrop = 0.0;
        double r10 = rot[1][0];
        double r11 = rot[1][1];
        double r12 = rot[1][2];
        for (double[] v : poly.vertices()) {
            double wy = r10 * v[0] + r11 * v[1] + r12 * v[2];
            if (-wy > maxDrop) {
                maxDrop = -wy;
            }
        }
        return maxDrop;
    }

    /**
     * Computes the exact proper 3D rotation ({@code det = +1}) that places the face with
     * {@code faceValue} into the polyhedron's canonical upright hero pose while resting its
     * physical base face flat on the floor.
     */
    public static double[][] targetOrientationMatrix(@NotNull Polyhedron poly, int faceValue) {
        Face target = null;
        for (Face f : poly.faces()) {
            if (f.value == faceValue) {
                target = f;
                break;
            }
        }
        if (target == null) {
            target = poly.faces()[0];
        }
        // Right-handed basis [u | -v | n] has det = +1 because u = n x v => u . ((-v) x n) = 1
        double[][] faceBasis = basisMatrix(
            target.ux, target.uy, target.uz,
            -target.vx, -target.vy, -target.vz,
            target.nx, target.ny, target.nz
        );
        return mulTransposeRight(poly.heroBasis(), faceBasis);
    }

    /**
     * Checks whether a local hit point {@code (hx, hy, hz)} on {@code face} lies within the
     * face's beveled inner polygon rim or chamfered corner, returning:
     * <ul>
     *     <li>{@code 2} for a sunlit jewel corner highlight</li>
     *     <li>{@code 1} for sunlit inner bevel</li>
     *     <li>{@code -1} for shaded inner bevel</li>
     *     <li>{@code 0} for interior face surface</li>
     * </ul>
     */
    public static int bevelRimCode(
        @NotNull Polyhedron poly,
        @NotNull Face face,
        double hx, double hy, double hz,
        double[][] rot
    ) {
        double minDist = 1e9;
        double secondDist = 1e9;
        EdgeNeighbor closest = null;
        for (EdgeNeighbor nb : face.neighbors) {
            double planeGap = nb.planeDist - (hx * nb.nx + hy * nb.ny + hz * nb.nz);
            double edgeDist = planeGap * nb.invSinDihedral;
            if (edgeDist < minDist) {
                secondDist = minDist;
                minDist = edgeDist;
                closest = nb;
            } else if (edgeDist < secondDist) {
                secondDist = edgeDist;
            }
        }
        if (closest == null || minDist > poly.rimWidth()) {
            return 0;
        }
        // Transform the outward in-plane edge direction to world space and test against top-left rim light
        double wx = rot[0][0] * closest.ex + rot[0][1] * closest.ey + rot[0][2] * closest.ez;
        double wy = rot[1][0] * closest.ex + rot[1][1] * closest.ey + rot[1][2] * closest.ez;
        double wz = rot[2][0] * closest.ex + rot[2][1] * closest.ey + rot[2][2] * closest.ez;
        double rimDot = wx * (-0.70) + wy * 0.55 + wz * (-0.45);
        if (rimDot >= 0.0) {
            // Sunlit polygon corners catch an extra specular pixel gleam at 64x64
            return secondDist <= poly.rimWidth() * 1.45 ? 2 : 1;
        }
        return -1;
    }

    // -------------------------------------------------------------------------
    // Exact Polyhedron Builders
    // -------------------------------------------------------------------------

    /**
     * d4 (regular tetrahedron): rests flat on base triangle, presenting the rolled face as the
     * hero front-upward equilateral triangle facing the player.
     */
    private static @NotNull Polyhedron buildD4() {
        double r = 0.68;
        double s6 = Math.sqrt(6.0);
        double s2 = Math.sqrt(2.0);
        double[][] verts = {
            {0.0, 3.0 * r, 0.0},                 // V0: top apex
            {-s6 * r, -r, s2 * r},               // V1: front-left base
            {s6 * r, -r, s2 * r},                // V2: front-right base
            {0.0, -r, -2.0 * s2 * r}             // V3: back base
        };

        // 4 faces: (apexVertex, baseLeftVertex, baseRightVertex) in CCW outward order
        int[][] faceVerts = {
            {0, 1, 2}, // Face 0 (hero front): value 1
            {0, 2, 3}, // Face 1 (back-right): value 2
            {0, 3, 1}, // Face 2 (back-left): value 3
            {1, 3, 2}  // Face 3 (bottom): value 4
        };
        int[] values = {1, 2, 3, 4};

        double faceInradius = s2 * r;
        // Uniform isotropic glyphScale centered optically at the equilateral triangle's incenter
        double glyphScale = 0.64 * faceInradius;
        double glyphCenterV = 0.0;

        RawFace[] raw = new RawFace[4];
        for (int i = 0; i < 4; i++) {
            double[] apex = verts[faceVerts[i][0]];
            double[] b1 = verts[faceVerts[i][1]];
            double[] b2 = verts[faceVerts[i][2]];
            double[] n = triangleNormal(apex, b1, b2);
            double[] centroid = {
                (apex[0] + b1[0] + b2[0]) / 3.0,
                (apex[1] + b1[1] + b2[1]) / 3.0,
                (apex[2] + b1[2] + b2[2]) / 3.0
            };
            double[] vAxis = normalize(centroid[0] - apex[0], centroid[1] - apex[1], centroid[2] - apex[2]);
            double[] uAxis = normalize(cross(n, vAxis));
            raw[i] = new RawFace(values[i], n, r, uAxis, vAxis, glyphScale, glyphScale, glyphCenterV, faceVerts[i]);
        }

        // Canonical hero basis = Face 0 (front-upward triangle, with base Face 3 flat on y = -r)
        RawFace hero = raw[0];
        double[][] heroBasis = basisMatrix(
            hero.u[0], hero.u[1], hero.u[2],
            -hero.v[0], -hero.v[1], -hero.v[2],
            hero.n[0], hero.n[1], hero.n[2]
        );
        return finalizePolyhedron(raw, verts, heroBasis, 0.13);
    }

    /**
     * d6 (cube): opposite faces sum to 7 (1-6, 2-5, 3-4); winning face rests flat on +Y.
     */
    private static @NotNull Polyhedron buildD6() {
        double h = 1.06;
        double[][] verts = {
            {-h, -h, -h}, {h, -h, -h}, {h, h, -h}, {-h, h, -h},
            {-h, -h, h}, {h, -h, h}, {h, h, h}, {-h, h, h}
        };

        // Matches v3 d6 face layout and UV proportions exactly
        double[][] normals = {
            {0.0, 1.0, 0.0},   // 1 (+Y)
            {0.0, 0.0, 1.0},   // 2 (+Z)
            {1.0, 0.0, 0.0},   // 3 (+X)
            {-1.0, 0.0, 0.0},  // 4 (-X)
            {0.0, 0.0, -1.0},  // 5 (-Z)
            {0.0, -1.0, 0.0}   // 6 (-Y)
        };
        double[][] vAxes = {
            {0.0, 0.0, 1.0},   // 1
            {0.0, -1.0, 0.0},  // 2
            {0.0, -1.0, 0.0},  // 3
            {0.0, -1.0, 0.0},  // 4
            {0.0, -1.0, 0.0},  // 5
            {0.0, 0.0, -1.0}   // 6
        };
        int[][] faceVerts = {
            {3, 2, 6, 7},
            {4, 5, 6, 7},
            {1, 2, 6, 5},
            {0, 3, 7, 4},
            {0, 1, 2, 3},
            {0, 1, 5, 4}
        };

        double glyphScale = 0.80 * h;
        RawFace[] raw = new RawFace[6];
        for (int i = 0; i < 6; i++) {
            double[] n = normals[i];
            double[] v = vAxes[i];
            double[] u = normalize(cross(n, v));
            raw[i] = new RawFace(i + 1, n, h, u, v, glyphScale, glyphScale, 0.0, faceVerts[i]);
        }

        return finalizePolyhedron(raw, verts, flatTopHeroBasis(), 0.14);
    }

    /**
     * d8 (regular octahedron): opposite faces sum to 9; winning equilateral triangle sits flat on +Y.
     */
    private static @NotNull Polyhedron buildD8() {
        double r = 1.90;
        double d = r / Math.sqrt(3.0);
        double[][] verts = {
            {r, 0.0, 0.0},   // 0: +X
            {-r, 0.0, 0.0},  // 1: -X
            {0.0, r, 0.0},   // 2: +Y
            {0.0, -r, 0.0},  // 3: -Y
            {0.0, 0.0, r},   // 4: +Z
            {0.0, 0.0, -r}   // 5: -Z
        };

        // 8 octants paired so opposite faces sum to 9: (1,8), (2,7), (3,6), (4,5)
        int[][] octantFaces = {
            {2, 0, 4, 1}, // (+,+,+) -> 1
            {3, 1, 5, 8}, // (-,-,-) -> 8
            {2, 4, 1, 2}, // (-,+,+) -> 2
            {3, 5, 0, 7}, // (+,-,-) -> 7
            {2, 1, 5, 3}, // (-,+,-) -> 3
            {3, 0, 4, 6}, // (+,-,+) -> 6
            {2, 5, 0, 4}, // (+,+,-) -> 4
            {3, 4, 1, 5}  // (-,-,+) -> 5
        };

        double faceInradius = d / Math.sqrt(2.0);
        double glyphScale = 0.62 * faceInradius;
        double glyphCenterV = 0.0;

        RawFace[] raw = new RawFace[8];
        for (int i = 0; i < 8; i++) {
            int iApex = octantFaces[i][0];
            int iB = octantFaces[i][1];
            int iC = octantFaces[i][2];
            int value = octantFaces[i][3];
            double[] apex = verts[iApex];
            double[] vb = verts[iB];
            double[] vc = verts[iC];
            double[] centroid = {
                (apex[0] + vb[0] + vc[0]) / 3.0,
                (apex[1] + vb[1] + vc[1]) / 3.0,
                (apex[2] + vb[2] + vc[2]) / 3.0
            };
            double[] n = normalize(centroid[0], centroid[1], centroid[2]);
            double[] vAxis = normalize(centroid[0] - apex[0], centroid[1] - apex[1], centroid[2] - apex[2]);
            double[] uAxis = normalize(cross(n, vAxis));
            raw[i] = new RawFace(value, n, d, uAxis, vAxis, glyphScale, glyphScale, glyphCenterV, new int[]{iApex, iB, iC});
        }

        return finalizePolyhedron(raw, verts, flatTopHeroBasis(), 0.12);
    }

    /**
     * d10 (pentagonal trapezohedron): 10 congruent planar kites, opposite kites sum to 11;
     * winning kite sits flat on +Y with its polar point toward -Z and wide belly toward +Z.
     */
    private static @NotNull Polyhedron buildD10() {
        double re = 1.62;
        double capH = 1.62;
        double cos36 = Math.cos(Math.toRadians(36.0));
        double beltH = capH * (1.0 - cos36) / (1.0 + cos36);

        double[][] verts = new double[12][3];
        verts[0] = new double[]{0.0, capH, 0.0};   // North pole
        verts[1] = new double[]{0.0, -capH, 0.0};  // South pole
        for (int k = 0; k < 5; k++) {
            double theta = 2.0 * Math.PI * k / 5.0;
            double phi = theta + Math.PI / 5.0;
            verts[2 + k] = new double[]{re * Math.cos(theta), beltH, re * Math.sin(theta)};
            verts[7 + k] = new double[]{re * Math.cos(phi), -beltH, re * Math.sin(phi)};
        }

        double tanAlpha = (re * cos36) / (capH - beltH);
        double alpha = Math.atan(tanAlpha);
        double cosA = Math.cos(alpha);
        double sinA = Math.sin(alpha);
        double d = capH * sinA;

        // Standard d10 distribution: odd faces around north pole, even faces around south pole,
        // with antipodal kites summing to 11 (1-10, 3-8, 5-6, 7-4, 9-2).
        int[] upperValues = {1, 7, 3, 9, 5};
        int[] lowerValues = {10, 4, 8, 2, 6};

        double singleScale = 0.50;
        double twoDigitScale = 0.42;
        double kiteCenterV = 0.25;

        RawFace[] raw = new RawFace[10];
        for (int k = 0; k < 5; k++) {
            double phi = 2.0 * Math.PI * k / 5.0 + Math.PI / 5.0;
            double[] nUp = {cosA * Math.cos(phi), sinA, cosA * Math.sin(phi)};
            double[] vUp = {sinA * Math.cos(phi), -cosA, sinA * Math.sin(phi)};
            double[] uUp = normalize(cross(nUp, vUp));
            int[] upVerts = {0, 2 + k, 7 + k, 2 + ((k + 1) % 5)};
            double upScale = upperValues[k] >= 10 ? twoDigitScale : singleScale;
            raw[k] = new RawFace(upperValues[k], nUp, d, uUp, vUp, upScale, upScale, kiteCenterV, upVerts);

            // Exact antipodal lower kite (normal = -nUp)
            double oppAngle = phi + Math.PI;
            double[] nLow = {cosA * Math.cos(oppAngle), -sinA, cosA * Math.sin(oppAngle)};
            double[] vLow = {sinA * Math.cos(oppAngle), cosA, sinA * Math.sin(oppAngle)};
            double[] uLow = normalize(cross(nLow, vLow));
            int oppU = (k + 3) % 5;
            int oppL1 = (k + 2) % 5;
            int oppL2 = (k + 3) % 5;
            int[] lowVerts = {1, 7 + oppL1, 2 + oppU, 7 + oppL2};
            double lowScale = lowerValues[k] >= 10 ? twoDigitScale : singleScale;
            raw[5 + k] = new RawFace(lowerValues[k], nLow, d, uLow, vLow, lowScale, lowScale, kiteCenterV, lowVerts);
        }

        return finalizePolyhedron(raw, verts, flatTopHeroBasis(), 0.12);
    }

    /**
     * d12 (regular dodecahedron): 12 regular pentagons, opposite faces sum to 13;
     * winning pentagon sits flat on +Y with vertex pointing up (-Z) and flat edge at bottom (+Z).
     */
    private static @NotNull Polyhedron buildD12() {
        double d = 1.15;
        double invPhi = 1.0 / PHI;
        double circumOverInradius = (Math.sqrt(3.0) * Math.sqrt(1.0 + PHI * PHI)) / (1.0 + PHI);
        double vertScale = (circumOverInradius * d) / Math.sqrt(3.0);

        List<double[]> vertList = new ArrayList<>(20);
        for (int sx : new int[]{-1, 1}) {
            for (int sy : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    vertList.add(new double[]{sx * vertScale, sy * vertScale, sz * vertScale});
                }
            }
        }
        for (int s1 : new int[]{-1, 1}) {
            for (int s2 : new int[]{-1, 1}) {
                // Exact dual vertices of icosahedron normals {(0,±1,±PHI), (±1,±PHI,0), (±PHI,0,±1)}
                vertList.add(new double[]{0.0, s1 * PHI * vertScale, s2 * invPhi * vertScale});
                vertList.add(new double[]{s1 * PHI * vertScale, s2 * invPhi * vertScale, 0.0});
                vertList.add(new double[]{s2 * invPhi * vertScale, 0.0, s1 * PHI * vertScale});
            }
        }
        double[][] verts = vertList.toArray(new double[0][]);

        // 12 icosahedron-vertex directions paired as antipodal normals: (n, -n) -> (k, 13-k)
        double[][] halfNormals = {
            normalize(0.0, 1.0, PHI),
            normalize(0.0, -1.0, PHI),
            normalize(1.0, PHI, 0.0),
            normalize(-1.0, PHI, 0.0),
            normalize(PHI, 0.0, 1.0),
            normalize(PHI, 0.0, -1.0)
        };
        double[][] allNormals = new double[12][];
        int[] values = new int[12];
        for (int p = 0; p < 6; p++) {
            allNormals[p * 2] = halfNormals[p];
            values[p * 2] = p + 1;
            allNormals[p * 2 + 1] = new double[]{-halfNormals[p][0], -halfNormals[p][1], -halfNormals[p][2]};
            values[p * 2 + 1] = 12 - p;
        }

        double singleScale = 0.49;
        double twoDigitScale = 0.41;
        double pentCenterV = 0.0;

        RawFace[] raw = new RawFace[12];
        for (int i = 0; i < 12; i++) {
            double[] n = allNormals[i];
            // Find the 5 vertices lying on this pentagon plane (dot(v, n) ≈ d)
            int[] pentVerts = findFaceVertices(verts, n, d, 5);
            // Pick canonical neighbor direction perpendicular to one flat edge as +v (flat bottom edge)
            double[] bestNeighbor = null;
            double bestScore = -1e9;
            for (int j = 0; j < 12; j++) {
                if (j == i) continue;
                double dp = dot(n, allNormals[j]);
                if (dp > 0.35 && dp < 0.60) {
                    // Deterministic choice among the 5 neighbors
                    double score = allNormals[j][1] * 3.1 + allNormals[j][2] * 1.7 + allNormals[j][0] * 0.9;
                    if (score > bestScore) {
                        bestScore = score;
                        bestNeighbor = allNormals[j];
                    }
                }
            }
            double proj = dot(bestNeighbor, n);
            double[] vAxis = normalize(
                bestNeighbor[0] - proj * n[0],
                bestNeighbor[1] - proj * n[1],
                bestNeighbor[2] - proj * n[2]
            );
            double[] uAxis = normalize(cross(n, vAxis));
            double scale = values[i] >= 10 ? twoDigitScale : singleScale;
            raw[i] = new RawFace(values[i], n, d, uAxis, vAxis, scale, scale, pentCenterV, pentVerts);
        }

        return finalizePolyhedron(raw, verts, flatTopHeroBasis(), 0.11);
    }

    /**
     * d20 (regular icosahedron): 20 equilateral triangles, opposite faces sum to 21;
     * winning triangle sits flat and level on +Y (apex at -Z, flat base at +Z) so 2-digit
     * numbers 10..20 align squarely with the horizontal pixel grid.
     */
    private static @NotNull Polyhedron buildD20() {
        double d = 1.38;
        double circumOverInradius = (Math.sqrt(3.0) * Math.sqrt(1.0 + PHI * PHI)) / (1.0 + PHI);
        double vertScale = (circumOverInradius * d) / Math.sqrt(1.0 + PHI * PHI);

        List<double[]> vertList = new ArrayList<>(12);
        for (int s1 : new int[]{-1, 1}) {
            for (int s2 : new int[]{-1, 1}) {
                vertList.add(new double[]{0.0, s1 * vertScale, s2 * PHI * vertScale});
                vertList.add(new double[]{s1 * vertScale, s2 * PHI * vertScale, 0.0});
                vertList.add(new double[]{s2 * PHI * vertScale, 0.0, s1 * vertScale});
            }
        }
        double[][] verts = vertList.toArray(new double[0][]);

        // 10 pairs of exact antipodal icosahedron face normals (dual dodecahedron directions) -> (k, 21-k)
        double invPhi = 1.0 / PHI;
        double[][] halfNormals = {
            normalize(1.0, 1.0, 1.0),
            normalize(1.0, 1.0, -1.0),
            normalize(1.0, -1.0, 1.0),
            normalize(-1.0, 1.0, 1.0),
            normalize(0.0, PHI, invPhi),
            normalize(0.0, -PHI, invPhi),
            normalize(PHI, invPhi, 0.0),
            normalize(-PHI, invPhi, 0.0),
            normalize(invPhi, 0.0, PHI),
            normalize(invPhi, 0.0, -PHI)
        };

        // Distribute high/low numbers well around the icosahedron while keeping opposites = 21
        int[] pairTopValues = {20, 14, 8, 12, 18, 4, 16, 6, 10, 2};

        double edgeLen = (circumOverInradius * d) / 0.9510565162951535;
        double faceInradius = edgeLen / (2.0 * Math.sqrt(3.0));

        RawFace[] raw = new RawFace[20];
        for (int p = 0; p < 10; p++) {
            int valA = pairTopValues[p];
            int valB = 21 - valA;
            double[] nA = halfNormals[p];
            double[] nB = {-nA[0], -nA[1], -nA[2]};
            raw[p * 2] = buildIcoFace(verts, nA, d, valA, faceInradius);
            raw[p * 2 + 1] = buildIcoFace(verts, nB, d, valB, faceInradius);
        }

        return finalizePolyhedron(raw, verts, flatTopHeroBasis(), 0.09);
    }

    private static @NotNull RawFace buildIcoFace(
        double[][] verts,
        double[] n,
        double d,
        int value,
        double faceInradius
    ) {
        int[] triVerts = findFaceVertices(verts, n, d, 3);
        double[] apex = verts[triVerts[0]];
        double[] centroid = {
            (verts[triVerts[0]][0] + verts[triVerts[1]][0] + verts[triVerts[2]][0]) / 3.0,
            (verts[triVerts[0]][1] + verts[triVerts[1]][1] + verts[triVerts[2]][1]) / 3.0,
            (verts[triVerts[0]][2] + verts[triVerts[1]][2] + verts[triVerts[2]][2]) / 3.0
        };
        double[] vAxis = normalize(centroid[0] - apex[0], centroid[1] - apex[1], centroid[2] - apex[2]);
        double[] uAxis = normalize(cross(n, vAxis));

        // Isotropic glyph scale centered cleanly inside the equilateral triangle
        boolean twoDigit = value >= 10;
        double glyphScale = (twoDigit ? 0.66 : 0.74) * faceInradius;
        double glyphCenterV = (twoDigit ? 0.08 : 0.01) * faceInradius;
        return new RawFace(value, n, d, uAxis, vAxis, glyphScale, glyphScale, glyphCenterV, triVerts);
    }

    // -------------------------------------------------------------------------
    // Neighbor Graph & Basis Helpers
    // -------------------------------------------------------------------------

    private static @NotNull Polyhedron finalizePolyhedron(
        RawFace[] raw,
        double[][] vertices,
        double[][] heroBasis,
        double rimWidth
    ) {
        Face[] faces = new Face[raw.length];
        for (int i = 0; i < raw.length; i++) {
            RawFace rf = raw[i];
            List<EdgeNeighbor> neighbors = new ArrayList<>();
            for (int j = 0; j < raw.length; j++) {
                if (j == i) continue;
                if (sharedVertexCount(rf.vertIndices, raw[j].vertIndices) >= 2) {
                    RawFace other = raw[j];
                    double cosAngle = dot(rf.n, other.n);
                    double sinAngle = Math.sqrt(Math.max(1e-6, 1.0 - cosAngle * cosAngle));
                    double[] outDir = normalize(
                        other.n[0] - cosAngle * rf.n[0],
                        other.n[1] - cosAngle * rf.n[1],
                        other.n[2] - cosAngle * rf.n[2]
                    );
                    neighbors.add(new EdgeNeighbor(
                        other.n[0], other.n[1], other.n[2],
                        other.d,
                        1.0 / sinAngle,
                        outDir[0], outDir[1], outDir[2]
                    ));
                }
            }
            faces[i] = new Face(
                rf.value,
                rf.n[0], rf.n[1], rf.n[2],
                rf.d,
                rf.u[0], rf.u[1], rf.u[2],
                rf.v[0], rf.v[1], rf.v[2],
                rf.uvHalfW, rf.uvHalfH, rf.uvCenterV,
                neighbors.toArray(new EdgeNeighbor[0])
            );
        }
        return new Polyhedron(faces, vertices, heroBasis, rimWidth);
    }

    private static int[] findFaceVertices(double[][] verts, double[] n, double d, int expectedCount) {
        Integer[] indices = new Integer[verts.length];
        for (int i = 0; i < verts.length; i++) {
            indices[i] = i;
        }
        Arrays.sort(indices, Comparator.comparingDouble(idx -> Math.abs(dot(verts[idx], n) - d)));
        int[] picked = new int[expectedCount];
        for (int i = 0; i < expectedCount; i++) {
            picked[i] = indices[i];
        }
        return picked;
    }

    private static int sharedVertexCount(int[] a, int[] b) {
        int count = 0;
        for (int va : a) {
            for (int vb : b) {
                if (va == vb) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    /**
     * Canonical basis for a flat top face: u = +X (right), -v = -Z (up), n = +Y (outward up).
     */
    private static double[][] flatTopHeroBasis() {
        return basisMatrix(
            1.0, 0.0, 0.0,
            0.0, 0.0, -1.0,
            0.0, 1.0, 0.0
        );
    }

    private static double[][] basisMatrix(
        double c0x, double c0y, double c0z,
        double c1x, double c1y, double c1z,
        double c2x, double c2y, double c2z
    ) {
        return new double[][]{
            {c0x, c1x, c2x},
            {c0y, c1y, c2y},
            {c0z, c1z, c2z}
        };
    }

    private static double[][] mulTransposeRight(double[][] a, double[][] b) {
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                out[i][j] = a[i][0] * b[j][0] + a[i][1] * b[j][1] + a[i][2] * b[j][2];
            }
        }
        return out;
    }

    private static double[] triangleNormal(double[] a, double[] b, double[] c) {
        double[] ab = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        double[] ac = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
        double[] n = normalize(cross(ab, ac));
        if (dot(n, a) < 0.0) {
            return new double[]{-n[0], -n[1], -n[2]};
        }
        return n;
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{
            a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0]
        };
    }

    private static double[] normalize(double[] v) {
        return normalize(v[0], v[1], v[2]);
    }

    private static double[] normalize(double x, double y, double z) {
        double inv = 1.0 / Math.sqrt(x * x + y * y + z * z);
        return new double[]{x * inv, y * inv, z * inv};
    }

    private record RawFace(
        int value,
        double[] n,
        double d,
        double[] u,
        double[] v,
        double uvHalfW,
        double uvHalfH,
        double uvCenterV,
        int[] vertIndices
    ) {
    }

    public record EdgeNeighbor(
        double nx, double ny, double nz,
        double planeDist,
        double invSinDihedral,
        double ex, double ey, double ez
    ) {
    }

    public record Face(
        int value,
        double nx, double ny, double nz,
        double planeDist,
        double ux, double uy, double uz,
        double vx, double vy, double vz,
        double uvHalfW, double uvHalfH, double uvCenterV,
        EdgeNeighbor[] neighbors
    ) {
    }

    public record Polyhedron(
        Face[] faces,
        double[][] vertices,
        double[][] heroBasis,
        double rimWidth
    ) {
    }
}
