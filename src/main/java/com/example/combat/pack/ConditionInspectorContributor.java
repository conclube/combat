package com.example.combat.pack;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.format.TextColor;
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
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * Contributes the {@code combat:inspector} bitmap font, Forged Obsidian &amp; Burnished Brass
 * pixel-art assets, and silent zero-face {@code resin_clump} blockstate for the 60 Hz live
 * click-and-drag 360-degree 3D Condition Inspector:
 * <ul>
 *     <li>{@link #STAGE_GLYPH} ({@code 168x160}): centered studio turntable stage with gilded floor ring</li>
 *     <li>{@link #TOOLTIP_CARD_GLYPH} ({@code 122x108}): docked conditions inspection card beside the stage</li>
 *     <li>{@link #WASH_GLYPH} ({@code 8x8}, {@code 0x88FFFFFF}): 3D pulsating yellow body-part hover wash</li>
 *     <li>{@link #CURSOR_ARROW_GLYPH} / {@link #CURSOR_DRAG_GLYPH} ({@code 12x12}): pointer &amp; double-arrow cursors</li>
 * </ul>
 */
public final class ConditionInspectorContributor implements Consumer<ResourcePack> {

    public static final Key INSPECTOR_FONT = Key.key("combat", "inspector");

    // Shader sentinel red channels decoded by assets/minecraft/shaders/core/text.vsh
    public static final int SKIN_WIDE_SENTINEL_R = 239;
    public static final int SKIN_SLIM_SENTINEL_R = 238;
    public static final int WASH_WIDE_SENTINEL_R = 237;
    public static final int WASH_SLIM_SENTINEL_R = 234;
    public static final int CURSOR_SENTINEL_R = 235;
    public static final int TEXT_SENTINEL_R = 233;
    public static final int UI_SPRITE_SENTINEL_R = 232;

    // UI sprite modes on r = 232
    public static final int UI_SPRITE_STAGE = 0;
    public static final int UI_SPRITE_TOOLTIP = 1;
    public static final int UI_SPRITE_FOOTER = 2;

    // 6 player cuboids (r = 239/238)
    public static final int CUBOID_HEAD = 0;
    public static final int CUBOID_TORSO = 1;
    public static final int CUBOID_RIGHT_ARM = 2;
    public static final int CUBOID_LEFT_ARM = 3;
    public static final int CUBOID_RIGHT_LEG = 4;
    public static final int CUBOID_LEFT_LEG = 5;

    // 5 visible-capable faces (+Z Front, -Z Back, +X Left, -X Right, -Y Top)
    public static final int FACE_FRONT = 0;
    public static final int FACE_BACK = 1;
    public static final int FACE_LEFT = 2;
    public static final int FACE_RIGHT = 3;
    public static final int FACE_TOP = 4;
    public static final int FACE_COUNT = 5;

    // 12 hoverable 3D body-part IDs (matching text.vsh r = 237/234)
    public static final int PART_HEAD = 0;
    public static final int PART_CHEST = 1;
    public static final int PART_BELLY = 2;
    public static final int PART_BACK = 3;
    public static final int PART_RIGHT_ARM = 4;
    public static final int PART_RIGHT_HAND = 5;
    public static final int PART_LEFT_ARM = 6;
    public static final int PART_LEFT_HAND = 7;
    public static final int PART_RIGHT_LEG = 8;
    public static final int PART_RIGHT_FOOT = 9;
    public static final int PART_LEFT_LEG = 10;
    public static final int PART_LEFT_FOOT = 11;

    // Exact screen-center-relative HUD geometry (virtual pointer surface = 256x256, center = (128, 128))
    public static final int SURFACE_SIZE = 256;
    public static final int STAGE_WIDTH = 168;
    public static final int STAGE_HEIGHT = 160;
    public static final int STAGE_REL_X = -82;  // 164px obsidian body centered at centerX (+4px drop shadow)
    public static final int STAGE_REL_Y = -94;  // shifted -14px so docked Conditions Footer clears hotbar even at 270p
    public static final int MODEL_REL_Y = -16;  // 3D model center at (centerX, centerY - 16) -> stage y = 78, logical y = 112
    public static final int TOOLTIP_WIDTH = 122;
    public static final int TOOLTIP_HEIGHT = 108;
    public static final int TOOLTIP_REL_X = 86;
    public static final int TOOLTIP_REL_Y = -68;
    public static final int FOOTER_WIDTH = 168;
    public static final int FOOTER_HEIGHT = 54;
    public static final int FOOTER_REL_X = -82;
    public static final int FOOTER_REL_Y = 63;  // docked cleanly 2px below 156px stage body (y = +63..+112)
    public static final int WASH_SIZE = 8;
    public static final int CURSOR_SIZE = 12;
    public static final int YAW_STEPS = 1024;   // 10-bit yaw (0.3515625 deg precision)

    public static final String STAGE_GLYPH = "\uE4F0";        // 168x160 (advance = 169)
    public static final String TOOLTIP_CARD_GLYPH = "\uE4F1"; // 122x108 (advance = 123)
    public static final String FOOTER_CARD_GLYPH = "\uE4F2";  // 168x54  (advance = 169)
    public static final String WASH_GLYPH = "\uE4F4";         // 8x8     (advance = 9)
    public static final String CURSOR_ARROW_GLYPH = "\uE4F5"; // 12x12   (advance = 13)
    public static final String CURSOR_DRAG_GLYPH = "\uE4F6";  // 12x12   (advance = 13)

    private static final Key STAGE_TEX = Key.key("combat", "font/inspector_stage.png");
    private static final Key TOOLTIP_TEX = Key.key("combat", "font/inspector_tooltip.png");
    private static final Key FOOTER_TEX = Key.key("combat", "font/inspector_footer.png");
    private static final Key WASH_TEX = Key.key("combat", "font/inspector_wash.png");
    private static final Key CURSOR_ARROW_TEX = Key.key("combat", "font/inspector_cursor_arrow.png");
    private static final Key CURSOR_DRAG_TEX = Key.key("combat", "font/inspector_cursor_drag.png");

    // Vanilla resin_clump multipart blockstate minus the unreachable all-false fallback cube:
    // keeps every real world resin_clump 100% identical while making the impossible defaultBlockState()
    // (all 6 faces false) 100% invisible + full 1x1x1 raycast shape + SoundType.RESIN (hitSound = EMPTY = silent!).
    private static final String RESIN_CLUMP_BLOCKSTATE_PATH = "assets/minecraft/blockstates/resin_clump.json";
    private static final byte[] RESIN_CLUMP_BLOCKSTATE_BYTES = """
        {
          "multipart": [
            { "apply": { "model": "minecraft:block/resin_clump" }, "when": { "north": "true" } },
            { "apply": { "model": "minecraft:block/resin_clump", "uvlock": true, "y": 90 }, "when": { "east": "true" } },
            { "apply": { "model": "minecraft:block/resin_clump", "uvlock": true, "y": 180 }, "when": { "south": "true" } },
            { "apply": { "model": "minecraft:block/resin_clump", "uvlock": true, "y": 270 }, "when": { "west": "true" } },
            { "apply": { "model": "minecraft:block/resin_clump", "uvlock": true, "x": 270 }, "when": { "up": "true" } },
            { "apply": { "model": "minecraft:block/resin_clump", "uvlock": true, "x": 90 }, "when": { "down": "true" } }
          ]
        }
        """.getBytes(StandardCharsets.UTF_8);

    private static final byte[] STAGE_PNG = toPng(renderStagePanel());
    private static final byte[] TOOLTIP_PNG = toPng(renderTooltipCard());
    private static final byte[] FOOTER_PNG = toPng(renderFooterPanel());
    private static final byte[] WASH_PNG = toPng(renderWashTexture());
    private static final byte[] CURSOR_ARROW_PNG = toPng(renderCursorArrow());
    private static final byte[] CURSOR_DRAG_PNG = toPng(renderCursorDoubleArrow());

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        resourcePack.texture(Texture.texture(STAGE_TEX, Writable.bytes(STAGE_PNG)));
        resourcePack.texture(Texture.texture(TOOLTIP_TEX, Writable.bytes(TOOLTIP_PNG)));
        resourcePack.texture(Texture.texture(FOOTER_TEX, Writable.bytes(FOOTER_PNG)));
        resourcePack.texture(Texture.texture(WASH_TEX, Writable.bytes(WASH_PNG)));
        resourcePack.texture(Texture.texture(CURSOR_ARROW_TEX, Writable.bytes(CURSOR_ARROW_PNG)));
        resourcePack.texture(Texture.texture(CURSOR_DRAG_TEX, Writable.bytes(CURSOR_DRAG_PNG)));

        resourcePack.font(Font.font(INSPECTOR_FONT, List.of(
            bitmapProvider(STAGE_TEX, STAGE_HEIGHT, 7, STAGE_GLYPH),
            bitmapProvider(TOOLTIP_TEX, TOOLTIP_HEIGHT, 7, TOOLTIP_CARD_GLYPH),
            bitmapProvider(FOOTER_TEX, FOOTER_HEIGHT, 7, FOOTER_CARD_GLYPH),
            bitmapProvider(WASH_TEX, WASH_SIZE, 7, WASH_GLYPH),
            bitmapProvider(CURSOR_ARROW_TEX, CURSOR_SIZE, 7, CURSOR_ARROW_GLYPH),
            bitmapProvider(CURSOR_DRAG_TEX, CURSOR_SIZE, 7, CURSOR_DRAG_GLYPH)
        )));

        resourcePack.unknownFile(RESIN_CLUMP_BLOCKSTATE_PATH, Writable.bytes(RESIN_CLUMP_BLOCKSTATE_BYTES));
    }

    private static FontProvider bitmapProvider(@NotNull Key tex, int height, int ascent, @NotNull String glyph) {
        return FontProvider.bitMap()
            .file(tex)
            .height(height)
            .ascent(ascent)
            .characters(List.of(glyph))
            .build();
    }

    /**
     * Encodes a 3D cuboid face of the 360-degree full-body skin model:
     * {@code r = 239 (wide) / 238 (slim)}, {@code g = (cuboidId << 5) | (faceId << 2) | (yaw10 >> 8)},
     * {@code b = yaw10 & 0xFF}.
     */
    public static @NotNull TextColor encodeModelFaceColor(boolean slimArms, int cuboidId, int faceId, int yaw10) {
        int y = Math.floorMod(yaw10, YAW_STEPS);
        int r = slimArms ? SKIN_SLIM_SENTINEL_R : SKIN_WIDE_SENTINEL_R;
        int g = ((cuboidId & 7) << 5) | ((faceId & 7) << 2) | ((y >> 8) & 3);
        int b = y & 0xFF;
        return TextColor.color(r, g, b);
    }

    /**
     * Encodes a 3D pulsating yellow hover-wash face for one of the 12 hoverable body parts:
     * {@code r = 237 (wide) / 234 (slim)}, {@code (g << 8) | b = (partId * 5 + faceId) * 1024 + yaw10}.
     */
    public static @NotNull TextColor encodeHoverFaceColor(boolean slimArms, int partId, int faceId, int yaw10) {
        int y = Math.floorMod(yaw10, YAW_STEPS);
        int code = ((partId * FACE_COUNT + faceId) << 10) | y;
        int r = slimArms ? WASH_SLIM_SENTINEL_R : WASH_WIDE_SENTINEL_R;
        return TextColor.color(r, (code >> 8) & 0xFF, code & 0xFF);
    }

    /**
     * Encodes a center-anchored inspector UI sprite ({@code mode 0 = Stage, 1 = Tooltip Card}).
     */
    public static @NotNull TextColor encodeUiSpriteColor(int mode, int param) {
        return TextColor.color(UI_SPRITE_SENTINEL_R, mode & 0xFF, Math.clamp(param, 0, 255));
    }

    /**
     * Encodes the 60 Hz virtual cursor pointer position ({@code cursorX, cursorY in 0..255} centered at 128).
     */
    public static @NotNull TextColor encodeCursorColor(int cursorX, int cursorY) {
        return TextColor.color(CURSOR_SENTINEL_R, Math.clamp(cursorX, 0, 255), Math.clamp(cursorY, 0, 255));
    }

    /**
     * Encodes center-anchored BossBar {@code minecraft:default} text (slot-independent):
     * {@code g = relY + 128} (relative to screen centerY), {@code b = paletteIndex (1..23) or flowId + 63 (>= 64)}.
     */
    public static @NotNull TextColor encodeCenterTextColor(int relY, int paletteOrFlow) {
        return TextColor.color(TEXT_SENTINEL_R, Math.clamp(relY + 128, 0, 255), Math.clamp(paletteOrFlow, 0, 127));
    }

    // -------------------------------------------------------------------------
    // Procedural Pixel-Art Assets (Forged Obsidian & Burnished Brass)
    // -------------------------------------------------------------------------

    private static BufferedImage renderStagePanel() {
        BufferedImage img = new BufferedImage(STAGE_WIDTH, STAGE_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        drawObsidianFrame(img, 0, 0, STAGE_WIDTH - 5, STAGE_HEIGHT - 5);

        final int ix0 = 4, ix1 = STAGE_WIDTH - 9, iy0 = 4, iy1 = STAGE_HEIGHT - 9;
        final int colBrassBright = 0xFFE6C16C;
        final int colBrass = 0xFFB88B3B;
        final int colBrassDark = 0xFF6B5024;

        // Top studio header bar (y = 4..17) for live target name & angle
        for (int y = iy0; y <= 17; y++) {
            int rowCol = y < 11 ? 0xFF1D1928 : 0xFF171421;
            for (int x = ix0; x <= ix1; x++) {
                img.setRGB(x, y, rowCol);
            }
        }
        for (int x = ix0; x <= ix1; x++) {
            img.setRGB(x, 18, colBrass);
            img.setRGB(x, 19, colBrassDark);
        }

        // Recessed 3D turntable studio chamber (y = 20..138) with radial spotlight
        final int cx = 82;
        final int spotY = 78;
        for (int y = 20; y <= 138; y++) {
            for (int x = ix0; x <= ix1; x++) {
                double dx = (x - cx) / 68.0;
                double dy = (y - spotY) / 64.0;
                double d2 = Math.min(1.0, dx * dx + dy * dy);
                double lift = (1.0 - d2) * (1.0 - d2);
                int r = (int) Math.round(18 + lift * 16);
                int g = (int) Math.round(16 + lift * 14);
                int b = (int) Math.round(26 + lift * 22);
                img.setRGB(x, y, (0xFF << 24) | (r << 16) | (g << 8) | b);
            }
        }

        // Sleek eye-level gilded turntable floor disc under the model's feet (y = 127)
        final int pedY = 127;
        for (int y = pedY - 7; y <= pedY + 7; y++) {
            for (int x = cx - 42; x <= cx + 42; x++) {
                if (x < ix0 + 1 || x > ix1 - 1 || y < 21 || y > 137) {
                    continue;
                }
                double nx = (x - cx) / 38.0;
                double ny = (y - pedY) / 5.2;
                double r2 = nx * nx + ny * ny;
                if (r2 <= 1.0) {
                    if (r2 >= 0.80) {
                        img.setRGB(x, y, y < pedY ? colBrassDark : colBrass);
                    } else if (r2 >= 0.62) {
                        img.setRGB(x, y, 0xFF14111D);
                    } else {
                        img.setRGB(x, y, 0xFF0D0B13);
                    }
                }
            }
        }
        img.setRGB(cx, pedY + 5, colBrassBright);
        img.setRGB(cx, pedY - 5, colBrass);
        img.setRGB(cx - 37, pedY, colBrass);
        img.setRGB(cx + 37, pedY, colBrass);

        // Compact bottom controls bar (y = 139..151; dynamic hint text rendered via text.vsh r = 233)
        for (int x = ix0; x <= ix1; x++) {
            img.setRGB(x, 139, colBrassDark);
        }
        for (int y = 140; y <= iy1; y++) {
            for (int x = ix0; x <= ix1; x++) {
                img.setRGB(x, y, 0xFF14111C);
            }
        }

        return img;
    }

    private static BufferedImage renderFooterPanel() {
        BufferedImage img = new BufferedImage(FOOTER_WIDTH, FOOTER_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        drawObsidianFrame(img, 0, 0, FOOTER_WIDTH - 5, FOOTER_HEIGHT - 5);

        final int ix0 = 4, ix1 = FOOTER_WIDTH - 9, iy0 = 4, iy1 = FOOTER_HEIGHT - 9;
        final int colBrass = 0xFFB88B3B;
        final int colBrassDark = 0xFF6B5024;

        // Compact header strip (y = 4..14)
        for (int y = iy0; y <= 14; y++) {
            int c = y < 9 ? 0xFF1F1B2B : 0xFF181523;
            for (int x = ix0; x <= ix1; x++) {
                img.setRGB(x, y, c);
            }
        }
        for (int x = ix0; x <= ix1; x++) {
            img.setRGB(x, 15, colBrass);
            img.setRGB(x, 16, colBrassDark);
        }
        // Dark obsidian conditions list interior (y = 17..45)
        for (int y = 17; y <= iy1; y++) {
            for (int x = ix0; x <= ix1; x++) {
                img.setRGB(x, y, 0xFF13111B);
            }
        }
        return img;
    }

    private static BufferedImage renderTooltipCard() {
        BufferedImage img = new BufferedImage(TOOLTIP_WIDTH, TOOLTIP_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        drawObsidianFrame(img, 0, 0, TOOLTIP_WIDTH - 5, TOOLTIP_HEIGHT - 5);

        final int ix0 = 4, ix1 = TOOLTIP_WIDTH - 9, iy0 = 4, iy1 = TOOLTIP_HEIGHT - 9;
        final int colBrass = 0xFFB88B3B;
        final int colBrassDark = 0xFF6B5024;

        // Header tint (y = 4..18)
        for (int y = iy0; y <= 18; y++) {
            int c = y < 11 ? 0xFF1F1B2B : 0xFF181523;
            for (int x = ix0; x <= ix1; x++) {
                img.setRGB(x, y, c);
            }
        }
        for (int x = ix0; x <= ix1; x++) {
            img.setRGB(x, 19, colBrass);
            img.setRGB(x, 20, colBrassDark);
        }
        // Dark obsidian condition list interior (y = 21..iy1)
        for (int y = 21; y <= iy1; y++) {
            for (int x = ix0; x <= ix1; x++) {
                img.setRGB(x, y, 0xFF13111B);
            }
        }
        return img;
    }

    private static void drawObsidianFrame(@NotNull BufferedImage img, int bodyX0, int bodyY0, int bodyX1, int bodyY1) {
        final int colShadow1 = 0x8808070C;
        final int colShadow2 = 0x5208070C;
        final int colShadow3 = 0x2E08070C;
        final int colShadow4 = 0x1C08070C;

        final int colOuter = 0xFF0A090F;
        final int colFrameLight = 0xFF3E384B;
        final int colFrameMid = 0xFF282433;
        final int colFrameDark = 0xFF181520;
        final int colFrameLip = 0xFF100E16;
        final int colFrameInnerEdge = 0xFF342F40;
        final int colBrassBright = 0xFFE6C16C;

        int w = img.getWidth();
        int h = img.getHeight();

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (isInsideChamfered(x - 4, y - 4, bodyX0, bodyY0, bodyX1, bodyY1)) img.setRGB(x, y, colShadow4);
                if (isInsideChamfered(x - 3, y - 3, bodyX0, bodyY0, bodyX1, bodyY1)) img.setRGB(x, y, colShadow3);
                if (isInsideChamfered(x - 2, y - 2, bodyX0, bodyY0, bodyX1, bodyY1)) img.setRGB(x, y, colShadow2);
                if (isInsideChamfered(x - 1, y - 1, bodyX0, bodyY0, bodyX1, bodyY1)) img.setRGB(x, y, colShadow1);
            }
        }

        for (int y = bodyY0; y <= bodyY1; y++) {
            for (int x = bodyX0; x <= bodyX1; x++) {
                if (!isInsideChamfered(x, y, bodyX0, bodyY0, bodyX1, bodyY1)) continue;
                boolean outerEdge = !isInsideChamfered(x - 1, y, bodyX0, bodyY0, bodyX1, bodyY1)
                    || !isInsideChamfered(x + 1, y, bodyX0, bodyY0, bodyX1, bodyY1)
                    || !isInsideChamfered(x, y - 1, bodyX0, bodyY0, bodyX1, bodyY1)
                    || !isInsideChamfered(x, y + 1, bodyX0, bodyY0, bodyX1, bodyY1);
                if (outerEdge) {
                    img.setRGB(x, y, colOuter);
                } else if (y == bodyY0 + 1 || x == bodyX0 + 1) {
                    img.setRGB(x, y, colFrameLight);
                } else if (y == bodyY1 - 1 || x == bodyX1 - 1) {
                    img.setRGB(x, y, colFrameDark);
                } else {
                    int grain = ((x * 29) ^ (y * 19)) & 7;
                    img.setRGB(x, y, grain == 0 ? colFrameInnerEdge : colFrameMid);
                }
            }
        }

        int ix0 = bodyX0 + 4, ix1 = bodyX1 - 4, iy0 = bodyY0 + 4, iy1 = bodyY1 - 4;
        for (int x = ix0 - 1; x <= ix1 + 1; x++) {
            img.setRGB(x, iy0 - 1, colFrameLip);
            img.setRGB(x, iy1 + 1, colFrameInnerEdge);
        }
        for (int y = iy0 - 1; y <= iy1 + 1; y++) {
            img.setRGB(ix0 - 1, y, colFrameLip);
            img.setRGB(ix1 + 1, y, colFrameInnerEdge);
        }

        // Corner brass rivets
        img.setRGB(bodyX0 + 2, bodyY0 + 2, colBrassBright);
        img.setRGB(bodyX1 - 2, bodyY0 + 2, colBrassBright);
        img.setRGB(bodyX0 + 2, bodyY1 - 2, colBrassBright);
        img.setRGB(bodyX1 - 2, bodyY1 - 2, colBrassBright);
    }

    private static BufferedImage renderWashTexture() {
        BufferedImage img = new BufferedImage(WASH_SIZE, WASH_SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < WASH_SIZE; y++) {
            for (int x = 0; x < WASH_SIZE; x++) {
                img.setRGB(x, y, 0x88FFFFFF);
            }
        }
        return img;
    }

    // Crisp 12x12 RPG ivory-and-gold pointer arrow (hotspot at top-left (0, 0))
    private static BufferedImage renderCursorArrow() {
        String[] rows = {
            "##..........",
            "#W#.........",
            "#WW#........",
            "#WGW#.......",
            "#WGGW#......",
            "#WGGGW#.....",
            "#WGGGGW#....",
            "#WGGGGGW#...",
            "#WGG#####...",
            "#W#G#.......",
            "##.#G#......",
            "....##......"
        };
        return renderSpriteMask(rows);
    }

    // Crisp 12x12 ivory-and-gold horizontal double-directed arrow (centered hotspot at (6, 5))
    private static BufferedImage renderCursorDoubleArrow() {
        String[] rows = {
            "............",
            "............",
            "...#....#...",
            "..#W#..#W#..",
            ".#WW####WW#.",
            "#WGGGGGGGGW#",
            ".#GG####GG#.",
            "..#G#..#G#..",
            "...#....#...",
            "............",
            "............",
            "............"
        };
        return renderSpriteMask(rows);
    }

    private static BufferedImage renderSpriteMask(String[] rows) {
        BufferedImage img = new BufferedImage(CURSOR_SIZE, CURSOR_SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < CURSOR_SIZE; y++) {
            String row = rows[y];
            for (int x = 0; x < CURSOR_SIZE; x++) {
                char c = row.charAt(x);
                int argb = switch (c) {
                    case '#' -> 0xFF0E0B14;
                    case 'W' -> 0xFFFFF8E0;
                    case 'G' -> 0xFFF2C14E;
                    default -> 0x00000000;
                };
                if (argb != 0) {
                    img.setRGB(x, y, argb);
                }
            }
        }
        return img;
    }

    private static boolean isInsideChamfered(int x, int y, int x0, int y0, int x1, int y1) {
        if (x < x0 || x > x1 || y < y0 || y > y1) return false;
        int dx = Math.min(x - x0, x1 - x);
        int dy = Math.min(y - y0, y1 - y);
        return dx + dy >= 2;
    }

    private static byte[] toPng(@NotNull BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode 3D condition inspector PNG", e);
        }
    }
}
