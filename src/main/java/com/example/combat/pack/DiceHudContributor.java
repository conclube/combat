package com.example.combat.pack;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import team.unnamed.creative.ResourcePack;
import team.unnamed.creative.base.Writable;
import team.unnamed.creative.font.Font;
import team.unnamed.creative.font.FontProvider;
import team.unnamed.creative.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Contributes custom per-die pixel-art 3D rolling animation fonts ({@code combat:d4} through
 * {@code combat:d20}) and pre-rendered 64×64 sprite atlases to the server resource pack.
 * <p>
 * Every polyhedron shares the same 5-pass crisp pixel-art pipeline:
 * <ol>
 *     <li>1-sample-per-pixel hard convex-polyhedron raycast + hue-shifted 5-band cel shading
 *     + polygon-aware beveled face rims and sunlit corner highlights</li>
 *     <li>Crisp screen-space numeral highlight, subtle top-left contour, and 1px engraved drop shadow</li>
 *     <li>Band-relative 1px interior specular ridges between visible faces</li>
 *     <li>1px deep exterior pixel-art silhouette outline</li>
 *     <li>Bounce impact dust puffs and settling 4-point corner sparkle glint</li>
 * </ol>
 */
public final class DiceHudContributor implements Consumer<ResourcePack> {

    public static final int FRAMES_PER_OUTCOME = 48;

    private static final int TILE_SIZE = 64;
    private static final int ATLAS_COLS = 32;
    private static final int FONT_HEIGHT = 32;
    private static final int FONT_ASCENT = 24;
    private static final char FIRST_GLYPH = '\uE200';

    // Shared horizontal camera origin (each die picks its own ideal elevation camY/camZ/lookY)
    private static final double CAM_X = 0.0;

    // Top-left-front directional key light (slightly elevated so hero top faces clearly outshine front slopes)
    private static final double[] KEY_LIGHT = normalize(-0.48, 0.86, 0.17);

    private static final int COL_DUST_BRIGHT = 0xFFE3D5B8;
    private static final int COL_DUST_SOFT = 0xB8B5A288;
    private static final int COL_GLINT_CORE = 0xFFFFFFFF;

    // Invisible alpha-2 corner anchors lock Minecraft's bitmap glyph width to exact 64px
    // without horizontal jitter while being discarded (< 0.1 alpha) by core/text.fsh.
    private static final int WIDTH_ANCHOR_ARGB = 0x02000000;

    private static volatile Map<DieType, byte[]> cachedAtlases;

    public static @NotNull Key fontKey(int sides) {
        DieType type = DieType.fromSides(sides);
        return (type != null ? type : DieType.D6).fontKey();
    }

    public static @NotNull String frameGlyph(int sides, int faceValue, int frameIndex) {
        DieType type = DieType.fromSides(sides);
        int maxOutcomes = type != null ? type.sides() : 6;
        int outcome = Math.max(0, Math.min(maxOutcomes - 1, faceValue - 1));
        int frame = Math.max(0, Math.min(FRAMES_PER_OUTCOME - 1, frameIndex));
        return String.valueOf((char) (FIRST_GLYPH + outcome * FRAMES_PER_OUTCOME + frame));
    }

    public static @NotNull Map<DieType, byte[]> allAtlases() {
        Map<DieType, byte[]> atlases = cachedAtlases;
        if (atlases == null) {
            synchronized (DiceHudContributor.class) {
                atlases = cachedAtlases;
                if (atlases == null) {
                    atlases = renderAllAtlases();
                    cachedAtlases = atlases;
                }
            }
        }
        return atlases;
    }

    public static byte[] atlasPng(@NotNull DieType type) {
        return allAtlases().get(type);
    }

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        Map<DieType, byte[]> atlases = allAtlases();
        for (DieType type : DieType.values()) {
            byte[] png = atlases.get(type);
            resourcePack.texture(Texture.texture(type.atlasTextureKey(), Writable.bytes(png)));

            int totalTiles = type.sides() * FRAMES_PER_OUTCOME;
            int atlasRows = totalTiles / ATLAS_COLS;
            List<String> rows = new ArrayList<>(atlasRows);
            for (int row = 0; row < atlasRows; row++) {
                StringBuilder sb = new StringBuilder(ATLAS_COLS);
                for (int col = 0; col < ATLAS_COLS; col++) {
                    sb.append((char) (FIRST_GLYPH + row * ATLAS_COLS + col));
                }
                rows.add(sb.toString());
            }

            resourcePack.font(Font.font(
                type.fontKey(),
                FontProvider.bitMap()
                    .file(type.atlasTextureKey())
                    .height(FONT_HEIGHT)
                    .ascent(FONT_ASCENT)
                    .characters(rows)
                    .build()
            ));
        }
    }

    private static @NotNull Map<DieType, byte[]> renderAllAtlases() {
        Map<DieType, int[][][]> tilesByDie = new EnumMap<>(DieType.class);
        List<OutcomeTask> tasks = new ArrayList<>(60);
        for (DieType type : DieType.values()) {
            int[][][] tileArray = new int[type.sides() * FRAMES_PER_OUTCOME][][];
            tilesByDie.put(type, tileArray);
            DieGeometry.Polyhedron poly = DieGeometry.forType(type);
            for (int outcomeIdx = 0; outcomeIdx < type.sides(); outcomeIdx++) {
                tasks.add(new OutcomeTask(type, poly, outcomeIdx, tileArray));
            }
        }

        // Parallelize all 60 (die, outcome) animations cleanly across CPU cores
        tasks.parallelStream().forEach(DiceHudContributor::renderOutcomeSequence);

        Map<DieType, byte[]> encoded = new EnumMap<>(DieType.class);
        for (DieType type : DieType.values()) {
            int[][][] tiles = tilesByDie.get(type);
            int atlasRows = tiles.length / ATLAS_COLS;
            BufferedImage atlas = new BufferedImage(
                ATLAS_COLS * TILE_SIZE,
                atlasRows * TILE_SIZE,
                BufferedImage.TYPE_INT_ARGB
            );
            for (int tileIndex = 0; tileIndex < tiles.length; tileIndex++) {
                int ox = (tileIndex % ATLAS_COLS) * TILE_SIZE;
                int oy = (tileIndex / ATLAS_COLS) * TILE_SIZE;
                int[][] pixels = tiles[tileIndex];
                for (int y = 0; y < TILE_SIZE; y++) {
                    for (int x = 0; x < TILE_SIZE; x++) {
                        int argb = pixels[x][y];
                        if (argb != 0) {
                            atlas.setRGB(ox + x, oy + y, argb);
                        }
                    }
                }
            }
            encoded.put(type, encodePng(atlas));
        }
        return encoded;
    }

    private static void renderOutcomeSequence(@NotNull OutcomeTask task) {
        DieType type = task.type();
        DieGeometry.Polyhedron poly = task.poly();
        int outcomeIdx = task.outcomeIdx();
        int faceValue = outcomeIdx + 1;

        double[][] targetRot = DieGeometry.targetOrientationMatrix(poly, faceValue);
        double sideSign = (outcomeIdx % 2 == 0) ? -1.0 : 1.0;
        double spinBoostX = 1.0 + 0.11 * (outcomeIdx % 3);
        double spinBoostZ = 1.0 + 0.09 * ((outcomeIdx + 1) % 3);
        int baseOffset = outcomeIdx * FRAMES_PER_OUTCOME;

        for (int frame = 0; frame < FRAMES_PER_OUTCOME; frame++) {
            FrameCamera frameCam = evaluateCamera(type, frame);
            FramePose pose = evaluatePose(type, poly, frame, targetRot, sideSign, spinBoostX, spinBoostZ);
            task.tiles()[baseOffset + frame] = renderPixelArtTile(frameCam, type, poly, pose, frame, sideSign);
        }
    }

    /**
     * Smoothly glides from the wide bounce camera (frames 0..32) into the close hero showcase
     * presentation camera (frames 33..47), giving every landed die maximum pixel clarity.
     */
    private static @NotNull FrameCamera evaluateCamera(@NotNull DieType type, int frame) {
        double t;
        if (frame <= 32) {
            t = 0.0;
        } else {
            double u = (frame - 32) / (double) (FRAMES_PER_OUTCOME - 1 - 32);
            t = u * u * (3.0 - 2.0 * u);
        }
        double camY = type.camY() + (type.heroCamY() - type.camY()) * t;
        double camZ = type.camZ() + (type.heroCamZ() - type.camZ()) * t;
        double lookY = type.lookY() + (type.heroLookY() - type.lookY()) * t;
        double focal = type.focalLength() + (type.heroFocalLength() - type.focalLength()) * t;
        CameraBasis basis = CameraBasis.lookAt(CAM_X, camY, camZ, 0.0, lookY, 0.0);
        return new FrameCamera(camY, camZ, focal, basis);
    }

    private static @NotNull FramePose evaluatePose(
        @NotNull DieType type,
        @NotNull DieGeometry.Polyhedron poly,
        int frame,
        double[][] targetRot,
        double sideSign,
        double spinBoostX,
        double spinBoostZ
    ) {
        // Natural 48-frame (2.35s) physics arc synced to our BG3 tabletop audio:
        //   0..6   (0.00-0.30s): drop-in -> Bounce #1 at frame 6
        //   6..15  (0.30-0.75s): high rebound -> Bounce #2 at frame 15
        //   15..23 (0.75-1.15s): medium rebound -> Bounce #3 at frame 23
        //   23..29 (1.15-1.45s): low rolling skip -> touches table at frame 29
        //   29..34 (1.45-1.70s): on-table edge-over-edge deceleration roll (height = 0)
        //   34..40 (1.70-2.00s): weighted damped rocking settle
        //   40..47 (2.00-2.35s): smooth centering glide & hero presentation reveal
        double heightAboveFloor;
        if (frame < 6) {
            double u = frame / 6.0;
            heightAboveFloor = type.dropHeight() * (1.0 - u * u);
        } else if (frame < 15) {
            double u = (frame - 6) / 9.0;
            heightAboveFloor = type.bounce1Height() * 4.0 * u * (1.0 - u);
        } else if (frame < 23) {
            double u = (frame - 15) / 8.0;
            heightAboveFloor = type.bounce2Height() * 4.0 * u * (1.0 - u);
        } else if (frame < 29) {
            double u = (frame - 23) / 6.0;
            heightAboveFloor = type.bounce3Height() * 4.0 * u * (1.0 - u);
        } else {
            heightAboveFloor = 0.0;
        }

        double landX = sideSign * 0.20;
        double landZ = -0.06;
        double posX;
        double posZ;
        if (frame <= 38) {
            double u = frame / 38.0;
            double easeOut = 1.0 - Math.pow(1.0 - u, 2.35);
            double startX = -sideSign * 0.32;
            double startZ = 0.16;
            posX = startX + (landX - startX) * easeOut;
            posZ = startZ + (landZ - startZ) * easeOut;
        } else {
            double u = (frame - 38) / (double) (FRAMES_PER_OUTCOME - 1 - 38);
            double smooth = u * u * (3.0 - 2.0 * u);
            posX = landX * (1.0 - smooth);
            posZ = landZ * (1.0 - smooth);
        }

        double rx;
        double ry;
        double rz;
        if (frame < 34) {
            // Energetic spin decaying naturally via tabletop friction through bounce & roll phases
            double u = frame / 34.0;
            double decay = Math.pow(1.0 - u, 2.25);
            rx = (Math.PI * 4.6 * spinBoostX) * decay;
            ry = (sideSign * Math.PI * 3.15) * decay + sideSign * 0.28;
            rz = (-sideSign * Math.PI * 3.5 * spinBoostZ) * decay;
        } else if (frame < 40) {
            // Weighted damped rocking settle onto the flat bottom face
            double u = (frame - 34) / 6.0;
            double env = Math.exp(-3.2 * u) * (1.0 - u);
            rx = 0.22 * env * Math.sin(u * Math.PI * 2.5);
            rz = -sideSign * 0.17 * env * Math.cos(u * Math.PI * 2.0);
            ry = sideSign * 0.28 * (1.0 - 0.35 * u);
        } else {
            double u = (frame - 40) / (double) (FRAMES_PER_OUTCOME - 1 - 40);
            double smooth = u * u * (3.0 - 2.0 * u);
            rx = 0.0;
            rz = 0.0;
            ry = sideSign * 0.28 * 0.65 * (1.0 - smooth);
        }

        double[][] residual = eulerXYZ(rx, ry, rz);
        double[][] showcaseYaw = rotY(Math.toRadians(type.showcaseYawDeg()));
        double[][] combined = mul(showcaseYaw, mul(residual, targetRot));

        double lowestExtent = DieGeometry.lowestExtent(poly, combined);
        double centerY = lowestExtent + heightAboveFloor;

        return new FramePose(posX, centerY, posZ, heightAboveFloor, combined);
    }

    private static int[][] renderPixelArtTile(
        @NotNull FrameCamera frameCam,
        @NotNull DieType type,
        @NotNull DieGeometry.Polyhedron poly,
        @NotNull FramePose pose,
        int frame,
        double sideSign
    ) {
        CameraBasis cam = frameCam.basis();
        DieType.Palette pal = type.palette();
        DieGeometry.Face[] faces = poly.faces();
        int faceCount = faces.length;
        double focalLength = frameCam.focalLength();
        double numDotThreshold = type.numeralViewDotThreshold();

        double[][] rot = pose.rot();
        double camY = frameCam.camY();
        double camZ = frameCam.camZ();
        double[] cubePos = {pose.x(), pose.y(), pose.z()};
        double[] camRel = {CAM_X - cubePos[0], camY - cubePos[1], camZ - cubePos[2]};
        double[] localCamOrigin = mulTranspose(rot, camRel);

        double[] viewToCam = normalize(camRel[0], camRel[1], camRel[2]);
        int[] faceBands = new int[faceCount];
        double[] faceViewDots = new double[faceCount];

        for (int f = 0; f < faceCount; f++) {
            DieGeometry.Face face = faces[f];
            double wx = rot[0][0] * face.nx() + rot[0][1] * face.ny() + rot[0][2] * face.nz();
            double wy = rot[1][0] * face.nx() + rot[1][1] * face.ny() + rot[1][2] * face.nz();
            double wz = rot[2][0] * face.nx() + rot[2][1] * face.ny() + rot[2][2] * face.nz();
            faceViewDots[f] = wx * viewToCam[0] + wy * viewToCam[1] + wz * viewToCam[2];

            double ndl = Math.max(0.0, wx * KEY_LIGHT[0] + wy * KEY_LIGHT[1] + wz * KEY_LIGHT[2]);
            double light = 0.22 + 0.78 * ndl;
            if (light >= 0.82) {
                faceBands[f] = 4;
            } else if (light >= 0.64) {
                faceBands[f] = 3;
            } else if (light >= 0.46) {
                faceBands[f] = 2;
            } else if (light >= 0.32) {
                faceBands[f] = 1;
            } else {
                faceBands[f] = 0;
            }
        }

        int[][] out = new int[TILE_SIZE][TILE_SIZE];
        int[][] hitFace = new int[TILE_SIZE][TILE_SIZE];
        boolean[][] isNumeral = new boolean[TILE_SIZE][TILE_SIZE];
        for (int x = 0; x < TILE_SIZE; x++) {
            for (int y = 0; y < TILE_SIZE; y++) {
                hitFace[x][y] = -1;
            }
        }

        double invTile = 2.0 / TILE_SIZE;
        double[] hitBuf = new double[2];

        // Pass 1: Hard 1-sample convex polyhedron raycast + beveled face rims + exact dithered floor shadow
        for (int py = 0; py < TILE_SIZE; py++) {
            double ny = 1.0 - (py + 0.5) * invTile;
            for (int px = 0; px < TILE_SIZE; px++) {
                double nx = (px + 0.5) * invTile - 1.0;

                double rdx = cam.fwdX * focalLength + cam.rightX * nx + cam.upX * ny;
                double rdy = cam.fwdY * focalLength + cam.rightY * nx + cam.upY * ny;
                double rdz = cam.fwdZ * focalLength + cam.rightZ * nx + cam.upZ * ny;
                double invLen = 1.0 / Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz);
                rdx *= invLen;
                rdy *= invLen;
                rdz *= invLen;

                double ldx = rot[0][0] * rdx + rot[1][0] * rdy + rot[2][0] * rdz;
                double ldy = rot[0][1] * rdx + rot[1][1] * rdy + rot[2][1] * rdz;
                double ldz = rot[0][2] * rdx + rot[1][2] * rdy + rot[2][2] * rdz;

                if (DieGeometry.intersect(
                    localCamOrigin[0], localCamOrigin[1], localCamOrigin[2],
                    ldx, ldy, ldz,
                    poly, 0.0, hitBuf
                )) {
                    double tHit = hitBuf[0];
                    int faceIdx = (int) hitBuf[1];
                    DieGeometry.Face face = faces[faceIdx];
                    int band = faceBands[faceIdx];

                    double hx = localCamOrigin[0] + tHit * ldx;
                    double hy = localCamOrigin[1] + tHit * ldy;
                    double hz = localCamOrigin[2] + tHit * ldz;

                    double u = hx * face.ux() + hy * face.uy() + hz * face.uz();
                    double v = hx * face.vx() + hy * face.vy() + hz * face.vz();
                    double uNorm = u / face.uvHalfW();
                    double vNorm = (v - face.uvCenterV()) / face.uvHalfH();

                    boolean drawNum = faceViewDots[faceIdx] >= numDotThreshold
                        && DieFaceBitmaps.isNumeral(type, face.value(), uNorm, vNorm);

                    hitFace[px][py] = faceIdx;
                    isNumeral[px][py] = drawNum;

                    if (drawNum) {
                        out[px][py] = pal.numFill()[band];
                    } else {
                        int bevel = DieGeometry.bevelRimCode(poly, face, hx, hy, hz, rot);
                        if (bevel >= 2) {
                            out[px][py] = pal.ridge()[band];
                        } else if (bevel == 1) {
                            out[px][py] = pal.bevelLight()[band];
                        } else if (bevel < 0) {
                            out[px][py] = pal.bevelDark()[band];
                        } else {
                            out[px][py] = pal.face()[band];
                        }
                    }
                }
            }
        }

        // Pass 1.5: Clean 1px grazing-vertex silhouette spikes on obtuse-corner polyhedra (d6, d12, d20)
        // so the 4-connected pixel-art outline never forms protruding 1px "ears" at sharp vertices.
        pruneSilhouetteSpikes(type, hitFace, isNumeral, out);

        // Pass 2: Clean pixel-art engraved numeral relief — crisp 1px drop shadow directly below
        // (and subtle right-side relief only on open exteriors, never clogging narrow loops or gaps)
        boolean bottomShadowOnly = (type == DieType.D20 || type == DieType.D4);
        for (int py = 0; py < TILE_SIZE; py++) {
            for (int px = 0; px < TILE_SIZE; px++) {
                int f = hitFace[px][py];
                if (f < 0) {
                    continue;
                }
                int band = faceBands[f];
                if (isNumeral[px][py]) {
                    boolean topEdge = py == 0 || hitFace[px][py - 1] != f || !isNumeral[px][py - 1];
                    boolean leftEdge = px == 0 || hitFace[px - 1][py] != f || !isNumeral[px - 1][py];
                    if (topEdge || leftEdge) {
                        out[px][py] = pal.numHighlight()[band];
                    }
                } else {
                    boolean numAbove = py > 0 && hitFace[px][py - 1] == f && isNumeral[px][py - 1];
                    boolean numLeft = px > 0 && hitFace[px - 1][py] == f && isNumeral[px - 1][py];
                    boolean numRight = px + 1 < TILE_SIZE && hitFace[px + 1][py] == f && isNumeral[px + 1][py];
                    if (numAbove) {
                        out[px][py] = pal.numShadow()[band];
                    } else if (!bottomShadowOnly && numLeft && !numRight) {
                        // Only cast right-side shadow when NOT pinched inside a 1px gap between two strokes
                        out[px][py] = pal.numShadow()[band];
                    }
                }
            }
        }

        // Pass 3: Band-relative 1px interior specular ridges on the brighter face of each seam
        int[] dx4 = {-1, 1, 0, 0};
        int[] dy4 = {0, 0, -1, 1};
        for (int py = 0; py < TILE_SIZE; py++) {
            for (int px = 0; px < TILE_SIZE; px++) {
                int f = hitFace[px][py];
                if (f < 0 || isNumeral[px][py]) {
                    continue;
                }
                int myBand = faceBands[f];
                boolean bordersDarker = false;
                boolean bordersEqualLowerIdx = false;

                for (int d = 0; d < 4; d++) {
                    int nx = px + dx4[d];
                    int ny = py + dy4[d];
                    if (nx < 0 || nx >= TILE_SIZE || ny < 0 || ny >= TILE_SIZE) {
                        continue;
                    }
                    int nf = hitFace[nx][ny];
                    if (nf >= 0 && nf != f) {
                        if (faceBands[nf] < myBand) {
                            bordersDarker = true;
                        } else if (faceBands[nf] == myBand && nf > f) {
                            bordersEqualLowerIdx = true;
                        }
                    }
                }

                if (bordersDarker || bordersEqualLowerIdx) {
                    out[px][py] = pal.ridge()[myBand];
                }
            }
        }

        // Pass 4: Crisp 1px dark exterior pixel-art silhouette outline
        for (int py = 0; py < TILE_SIZE; py++) {
            for (int px = 0; px < TILE_SIZE; px++) {
                if (hitFace[px][py] >= 0) {
                    continue;
                }
                boolean touchesDie = (px > 0 && hitFace[px - 1][py] >= 0)
                    || (px + 1 < TILE_SIZE && hitFace[px + 1][py] >= 0)
                    || (py > 0 && hitFace[px][py - 1] >= 0)
                    || (py + 1 < TILE_SIZE && hitFace[px][py + 1] >= 0);
                if (touchesDie) {
                    out[px][py] = pal.silhouetteOutline();
                }
            }
        }

        // Pass 5: Handcrafted pixel-art VFX — bounce dust puffs & settling corner sparkle glint
        drawBounceDust(out, hitFace, frameCam, type, pose, frame, sideSign);
        drawSettleSparkle(out, frameCam, type, poly, pose, frame);

        // Invisible alpha-2 width anchors lock every tile to exact 48px width
        if ((out[0][TILE_SIZE - 1] >>> 24) == 0) {
            out[0][TILE_SIZE - 1] = WIDTH_ANCHOR_ARGB;
        }
        if ((out[TILE_SIZE - 1][TILE_SIZE - 1] >>> 24) == 0) {
            out[TILE_SIZE - 1][TILE_SIZE - 1] = WIDTH_ANCHOR_ARGB;
        }

        return out;
    }

    /**
     * Removes lone grazing-ray vertex pixels that protrude into empty space on 3+ orthogonal sides
     * (which would otherwise cause Pass 4's exterior outline to sprout 1px spikes on obtuse-corner
     * polyhedra like d20, d12, and d6). Preserves intentional acute tips on d4, d8, and d10.
     */
    private static void pruneSilhouetteSpikes(
        @NotNull DieType type,
        int[][] hitFace,
        boolean[][] isNumeral,
        int[][] out
    ) {
        int minRequiredNeighbors = switch (type) {
            case D6, D12, D20 -> 2;
            case D4, D8, D10 -> 1;
        };
        boolean[][] toRemove = new boolean[TILE_SIZE][TILE_SIZE];
        for (int iter = 0; iter < 3; iter++) {
            boolean changed = false;
            for (int py = 0; py < TILE_SIZE; py++) {
                for (int px = 0; px < TILE_SIZE; px++) {
                    if (hitFace[px][py] < 0) {
                        toRemove[px][py] = false;
                        continue;
                    }
                    int neighbors = 0;
                    if (px > 0 && hitFace[px - 1][py] >= 0) neighbors++;
                    if (px + 1 < TILE_SIZE && hitFace[px + 1][py] >= 0) neighbors++;
                    if (py > 0 && hitFace[px][py - 1] >= 0) neighbors++;
                    if (py + 1 < TILE_SIZE && hitFace[px][py + 1] >= 0) neighbors++;
                    if (neighbors < minRequiredNeighbors) {
                        toRemove[px][py] = true;
                        changed = true;
                    } else {
                        toRemove[px][py] = false;
                    }
                }
            }
            if (!changed) {
                break;
            }
            for (int py = 0; py < TILE_SIZE; py++) {
                for (int px = 0; px < TILE_SIZE; px++) {
                    if (toRemove[px][py]) {
                        hitFace[px][py] = -1;
                        isNumeral[px][py] = false;
                        out[px][py] = 0;
                    }
                }
            }
        }
    }

    private static void drawBounceDust(
        int[][] out,
        int[][] hitFace,
        @NotNull FrameCamera frameCam,
        @NotNull DieType type,
        @NotNull FramePose pose,
        int frame,
        double sideSign
    ) {
        int outline = type.palette().silhouetteOutline();
        if (frame >= 6 && frame <= 8) {
            int age = frame - 6;
            double spread = 1.15 + age * 0.42;
            double lift = 0.08 + age * 0.24;
            int col = (age == 0) ? COL_DUST_BRIGHT : COL_DUST_SOFT;
            int size = (age == 0) ? 2 : 1;

            stampWorldPixel(out, hitFace, frameCam, outline, pose.x() - spread, lift, pose.z() + 0.55, col, size);
            stampWorldPixel(out, hitFace, frameCam, outline, pose.x() + spread, lift * 0.85, pose.z() + 0.40, col, size);
            if (age <= 1) {
                stampWorldPixel(
                    out, hitFace, frameCam, outline,
                    pose.x() - sideSign * (spread * 0.65), lift + 0.14, pose.z() + 0.95,
                    COL_DUST_SOFT, 1
                );
            }
        } else if (frame == 15 || frame == 16) {
            int age = frame - 15;
            double spread = 1.12 + age * 0.34;
            double lift = 0.08 + age * 0.18;
            int col = (age == 0) ? COL_DUST_BRIGHT : COL_DUST_SOFT;
            stampWorldPixel(out, hitFace, frameCam, outline, pose.x() - spread, lift, pose.z() + 0.45, col, 1);
            stampWorldPixel(out, hitFace, frameCam, outline, pose.x() + spread, lift, pose.z() + 0.35, col, 1);
        } else if (frame == 23) {
            stampWorldPixel(out, hitFace, frameCam, outline, pose.x() - 1.08, 0.07, pose.z() + 0.42, COL_DUST_SOFT, 1);
            stampWorldPixel(out, hitFace, frameCam, outline, pose.x() + 1.08, 0.07, pose.z() + 0.34, COL_DUST_SOFT, 1);
        }
    }

    private static void drawSettleSparkle(
        int[][] out,
        @NotNull FrameCamera frameCam,
        @NotNull DieType type,
        @NotNull DieGeometry.Polyhedron poly,
        @NotNull FramePose pose,
        int frame
    ) {
        if (frame < 42 || frame > 46) {
            return;
        }
        double[] corner = findSunlitVertex(poly, pose);
        int[] screen = projectToScreen(frameCam, corner[0], corner[1], corner[2]);
        if (screen == null) {
            return;
        }
        int cx = screen[0];
        int cy = screen[1];
        int mid = type.palette().glintMid();
        int tip = type.palette().glintTip();

        switch (frame) {
            case 42, 46 -> setPixelSafe(out, cx, cy, mid);
            case 43, 45 -> {
                setPixelSafe(out, cx, cy, COL_GLINT_CORE);
                setPixelSafe(out, cx - 1, cy, mid);
                setPixelSafe(out, cx + 1, cy, mid);
                setPixelSafe(out, cx, cy - 1, mid);
                setPixelSafe(out, cx, cy + 1, mid);
                setPixelSafe(out, cx - 2, cy, tip);
                setPixelSafe(out, cx + 2, cy, tip);
                setPixelSafe(out, cx, cy - 2, tip);
                setPixelSafe(out, cx, cy + 2, tip);
            }
            case 44 -> {
                setPixelSafe(out, cx, cy, COL_GLINT_CORE);
                setPixelSafe(out, cx - 1, cy, COL_GLINT_CORE);
                setPixelSafe(out, cx + 1, cy, COL_GLINT_CORE);
                setPixelSafe(out, cx, cy - 1, COL_GLINT_CORE);
                setPixelSafe(out, cx, cy + 1, COL_GLINT_CORE);
                setPixelSafe(out, cx - 1, cy - 1, mid);
                setPixelSafe(out, cx + 1, cy - 1, mid);
                setPixelSafe(out, cx - 1, cy + 1, mid);
                setPixelSafe(out, cx + 1, cy + 1, mid);
                setPixelSafe(out, cx - 2, cy, mid);
                setPixelSafe(out, cx + 2, cy, mid);
                setPixelSafe(out, cx, cy - 2, mid);
                setPixelSafe(out, cx, cy + 2, mid);
                setPixelSafe(out, cx - 3, cy, tip);
                setPixelSafe(out, cx + 3, cy, tip);
                setPixelSafe(out, cx, cy - 3, tip);
                setPixelSafe(out, cx, cy + 3, tip);
            }
            default -> {
            }
        }
    }

    private static double[] findSunlitVertex(@NotNull DieGeometry.Polyhedron poly, @NotNull FramePose pose) {
        double[][] rot = pose.rot();
        double bestScore = -1e9;
        double bestX = pose.x();
        double bestY = pose.y();
        double bestZ = pose.z();
        for (double[] v : poly.vertices()) {
            double wx = rot[0][0] * v[0] + rot[0][1] * v[1] + rot[0][2] * v[2];
            double wy = rot[1][0] * v[0] + rot[1][1] * v[1] + rot[1][2] * v[2];
            double wz = rot[2][0] * v[0] + rot[2][1] * v[1] + rot[2][2] * v[2];
            double score = wy * 1.4 - wx * 1.1 - wz * 0.25;
            if (score > bestScore) {
                bestScore = score;
                bestX = pose.x() + wx;
                bestY = pose.y() + wy;
                bestZ = pose.z() + wz;
            }
        }
        return new double[]{bestX, bestY, bestZ};
    }

    private static void stampWorldPixel(
        int[][] out,
        int[][] hitFace,
        @NotNull FrameCamera frameCam,
        int outlineColor,
        double wx,
        double wy,
        double wz,
        int argb,
        int size
    ) {
        int[] p = projectToScreen(frameCam, wx, wy, wz);
        if (p == null) {
            return;
        }
        for (int dy = 0; dy < size; dy++) {
            for (int dx = 0; dx < size; dx++) {
                int x = p[0] + dx;
                int y = p[1] + dy;
                if (x >= 1 && x < TILE_SIZE - 1 && y >= 1 && y < TILE_SIZE - 1) {
                    if (hitFace[x][y] < 0 && out[x][y] != outlineColor) {
                        out[x][y] = argb;
                    }
                }
            }
        }
    }

    private static int[] projectToScreen(
        @NotNull FrameCamera frameCam,
        double wx,
        double wy,
        double wz
    ) {
        CameraBasis cam = frameCam.basis();
        double rx = wx - CAM_X;
        double ry = wy - frameCam.camY();
        double rz = wz - frameCam.camZ();
        double zCam = rx * cam.fwdX + ry * cam.fwdY + rz * cam.fwdZ;
        if (zCam <= 0.1) {
            return null;
        }
        double xCam = rx * cam.rightX + ry * cam.rightY + rz * cam.rightZ;
        double yCam = rx * cam.upX + ry * cam.upY + rz * cam.upZ;
        double nx = frameCam.focalLength() * (xCam / zCam);
        double ny = frameCam.focalLength() * (yCam / zCam);
        int px = (int) Math.floor((nx + 1.0) * 0.5 * TILE_SIZE);
        int py = (int) Math.floor((1.0 - ny) * 0.5 * TILE_SIZE);
        if (px < 0 || px >= TILE_SIZE || py < 0 || py >= TILE_SIZE) {
            return null;
        }
        return new int[]{px, py};
    }

    private static void setPixelSafe(int[][] out, int x, int y, int argb) {
        if (x >= 0 && x < TILE_SIZE && y >= 0 && y < TILE_SIZE) {
            out[x][y] = argb;
        }
    }

    private static double[][] rotX(double rad) {
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        return new double[][]{
            {1.0, 0.0, 0.0},
            {0.0, c, -s},
            {0.0, s, c}
        };
    }

    private static double[][] rotY(double rad) {
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        return new double[][]{
            {c, 0.0, s},
            {0.0, 1.0, 0.0},
            {-s, 0.0, c}
        };
    }

    private static double[][] rotZ(double rad) {
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        return new double[][]{
            {c, -s, 0.0},
            {s, c, 0.0},
            {0.0, 0.0, 1.0}
        };
    }

    private static double[][] eulerXYZ(double rx, double ry, double rz) {
        return mul(rotY(ry), mul(rotX(rx), rotZ(rz)));
    }

    private static double[][] mul(double[][] a, double[][] b) {
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                out[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
            }
        }
        return out;
    }

    private static double[] mulTranspose(double[][] m, double[] v) {
        return new double[]{
            m[0][0] * v[0] + m[1][0] * v[1] + m[2][0] * v[2],
            m[0][1] * v[0] + m[1][1] * v[1] + m[2][1] * v[2],
            m[0][2] * v[0] + m[1][2] * v[1] + m[2][2] * v[2]
        };
    }

    private static double[] normalize(double x, double y, double z) {
        double inv = 1.0 / Math.sqrt(x * x + y * y + z * z);
        return new double[]{x * inv, y * inv, z * inv};
    }

    private static byte[] encodePng(@NotNull BufferedImage image) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode pixel-art 3D dice atlas", e);
        }
        return out.toByteArray();
    }

    private record OutcomeTask(
        DieType type,
        DieGeometry.Polyhedron poly,
        int outcomeIdx,
        int[][][] tiles
    ) {
    }

    private record FrameCamera(double camY, double camZ, double focalLength, CameraBasis basis) {
    }

    private record FramePose(double x, double y, double z, double heightAboveFloor, double[][] rot) {
    }

    private record CameraBasis(
        double rightX, double rightY, double rightZ,
        double upX, double upY, double upZ,
        double fwdX, double fwdY, double fwdZ
    ) {
        static @NotNull CameraBasis lookAt(
            double ex, double ey, double ez,
            double tx, double ty, double tz
        ) {
            double[] fwd = normalize(tx - ex, ty - ey, tz - ez);
            double[] right = normalize(-fwd[2], 0.0, fwd[0]);
            double upX = right[1] * fwd[2] - right[2] * fwd[1];
            double upY = right[2] * fwd[0] - right[0] * fwd[2];
            double upZ = right[0] * fwd[1] - right[1] * fwd[0];
            return new CameraBasis(right[0], right[1], right[2], upX, upY, upZ, fwd[0], fwd[1], fwd[2]);
        }
    }
}
