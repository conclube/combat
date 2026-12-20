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
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Contributes the custom pixel-art Forged Obsidian &amp; Burnished Bronze textures and bitmap font
 * glyphs ({@code combat:participants}) for the paginated {@code 4x4} (16-cell) Participants tactical
 * grid ({@code 404x251}, two {@code 202x251} halves) with pinned top-header navigation, recessed 3D
 * isometric portrait stages, golden highlight frame for yourself, {@code 10x10} 4-corner gradient
 * head borders, and pixel-exact {@code 92x48} clickable card hitboxes.
 */
public final class ParticipantsGuiContributor implements Consumer<ResourcePack> {

    public static final Key PARTICIPANTS_FONT = Key.key("combat", "participants");

    // Shader sentinel channels decoded by assets/minecraft/shaders/core/text.vsh for 13-face 3D isometric skins
    public static final int ISO_WIDE_SENTINEL_R = 243;
    public static final int ISO_SLIM_SENTINEL_R = 240;
    public static final int ISO_FACE_COUNT = 13;
    public static final int ISO_Y_BIAS = 32;

    // 4x4 Grid backdrop (404x251 -> two 202x251 halves)
    public static final String GRID_PANEL_L_GLYPH = "\uE390";      // 202x251 left half
    public static final String GRID_PANEL_R_GLYPH = "\uE391";      // 202x251 right half
    public static final String ROSTER_CREST_GLYPH = "\uE393";      // 12x12 twin-helms tactical roster emblem
    public static final String SELF_CARD_GLYPH = "\uE394";         // 92x48 gilded highlight frame for Cell 0 (You)
    public static final String BTN_ACTIVE_GLYPH = "\uE395";        // 52x16 beveled gunmetal-brass header nav button
    public static final String BTN_DISABLED_GLYPH = "\uE396";      // 52x16 recessed disabled header nav button
    public static final String HITBOX_BTN_GLYPH = "\uE397";        // 52x16 header nav button hitbox (ascent = 10)
    public static final String ANCHOR_GLYPH = "\uE398";            // 1x9 row edge anchor (advance = 2)

    // 3 exact row offsets for 4 grid rows (row 0: -3, row 1: +3, row 2: 0, row 3: -3)
    public static final String CELL_HITBOX_NEG3_GLYPH = "\uE39A";  // 92x48, ascent = 10 -> top = lineY - 3
    public static final String CELL_HITBOX_ZERO_GLYPH = "\uE39B";  // 92x48, ascent =  7 -> top = lineY
    public static final String CELL_HITBOX_POS3_GLYPH = "\uE39C";  // 92x48, ascent =  4 -> top = lineY + 3

    // 3 exact 10x10 4-corner gradient head border ascents (Grid head tops: dy = +3, 0, -3)
    public static final String HEAD_BORDER_DY_NEG3_GLYPH = "\uE3A0"; // ascent = 10 (top = lineY - 3)
    public static final String HEAD_BORDER_DY_ZERO_GLYPH = "\uE3A1"; // ascent =  7 (top = lineY)
    public static final String HEAD_BORDER_DY_POS3_GLYPH = "\uE3A3"; // ascent =  4 (top = lineY + 3)

    // Exact 4x4 Grid geometry (27 lines = 251px tall, 406px monotonic row width)
    public static final int GRID_DIALOG_LINES = 27;
    public static final int GRID_ROW_WIDTH = 406;                    // x in [0..406)
    public static final int GRID_PANEL_WIDTH = 404;                  // drawn at x = 1..405 (peak 406 == GRID_ROW_WIDTH)
    public static final int GRID_PANEL_HALF_WIDTH = 202;
    public static final int GRID_PANEL_HEIGHT = 251;                 // 27 * 9 + 8 = 251px
    public static final int GRID_BODY_WIDTH = 400;                   // body panelX = 0..399, soft shadow = 400..403
    public static final int GRID_PANEL_X = 1;
    public static final int GRID_CENTER_X = GRID_PANEL_X + GRID_BODY_WIDTH / 2; // 201
    public static final int GRID_INTERIOR_LEFT_X = GRID_PANEL_X + 10; // 11 (symmetric 10px side frames -> 380px interior)
    public static final int GRID_INTERIOR_RIGHT_X = GRID_INTERIOR_LEFT_X + 380; // 391

    public static final int GRID_COLS = 4;
    public static final int GRID_ROWS = 4;
    public static final int CELLS_PER_PAGE = GRID_COLS * GRID_ROWS;  // 16
    public static final int CELL_WIDTH = 92;                         // 4*92 + 3*4 = 380px exact!
    public static final int CELL_HEIGHT = 48;                        // 4*48 + 3*3 = 201px (panelY = 37..238)
    public static final int CELL_GAP_X = 4;
    public static final int CELL_GAP_Y = 3;
    public static final int GRID_TOP_PANEL_Y = 37;

    public static final int BTN_WIDTH = 52;
    public static final int BTN_HEIGHT = 16;
    public static final int CREST_WIDTH = 12;

    private static final int PANEL_ASCENT = 11;                      // top = line0Y + 7 - 11 = line0Y - 4 (widget top)

    private static final Key GRID_PANEL_L_TEX = Key.key("combat", "font/part_grid_l.png");
    private static final Key GRID_PANEL_R_TEX = Key.key("combat", "font/part_grid_r.png");
    private static final Key ROSTER_CREST_TEX = Key.key("combat", "font/part_crest.png");
    private static final Key SELF_CARD_TEX = Key.key("combat", "font/part_self_card.png");
    private static final Key BTN_ACTIVE_TEX = Key.key("combat", "font/part_btn_active.png");
    private static final Key BTN_DISABLED_TEX = Key.key("combat", "font/part_btn_disabled.png");
    private static final Key HITBOX_BTN_TEX = Key.key("combat", "font/part_hit_52x16.png");
    private static final Key HITBOX_CELL_TEX = Key.key("combat", "font/part_hit_92x48.png");
    private static final Key ANCHOR_TEX = Key.key("combat", "font/part_anchor_1.png");
    private static final Key HEAD_BORDER_TEX = Key.key("combat", "font/part_head_border.png");

    private static final BufferedImage FULL_GRID_PANEL = renderGridPanel();
    private static final byte[] GRID_PANEL_L_PNG = toPng(crop(FULL_GRID_PANEL, 0, 0, GRID_PANEL_HALF_WIDTH, GRID_PANEL_HEIGHT));
    private static final byte[] GRID_PANEL_R_PNG = toPng(crop(FULL_GRID_PANEL, GRID_PANEL_HALF_WIDTH, 0, GRID_PANEL_HALF_WIDTH, GRID_PANEL_HEIGHT));
    private static final byte[] ROSTER_CREST_PNG = toPng(renderRosterCrest());
    private static final byte[] SELF_CARD_PNG = toPng(renderSelfCardHighlight());
    private static final byte[] BTN_ACTIVE_PNG = toPng(renderNavButton(true));
    private static final byte[] BTN_DISABLED_PNG = toPng(renderNavButton(false));
    private static final byte[] HITBOX_BTN_PNG = toPng(renderInvisibleHitbox(BTN_WIDTH, BTN_HEIGHT));
    private static final byte[] HITBOX_CELL_PNG = toPng(renderInvisibleHitbox(CELL_WIDTH, CELL_HEIGHT));
    private static final byte[] ANCHOR_PNG = toPng(renderInvisibleHitbox(1, 9));
    private static final byte[] HEAD_BORDER_PNG = toPng(renderGradientBorder(10));

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        resourcePack.texture(Texture.texture(GRID_PANEL_L_TEX, Writable.bytes(GRID_PANEL_L_PNG)));
        resourcePack.texture(Texture.texture(GRID_PANEL_R_TEX, Writable.bytes(GRID_PANEL_R_PNG)));
        resourcePack.texture(Texture.texture(ROSTER_CREST_TEX, Writable.bytes(ROSTER_CREST_PNG)));
        resourcePack.texture(Texture.texture(SELF_CARD_TEX, Writable.bytes(SELF_CARD_PNG)));
        resourcePack.texture(Texture.texture(BTN_ACTIVE_TEX, Writable.bytes(BTN_ACTIVE_PNG)));
        resourcePack.texture(Texture.texture(BTN_DISABLED_TEX, Writable.bytes(BTN_DISABLED_PNG)));
        resourcePack.texture(Texture.texture(HITBOX_BTN_TEX, Writable.bytes(HITBOX_BTN_PNG)));
        resourcePack.texture(Texture.texture(HITBOX_CELL_TEX, Writable.bytes(HITBOX_CELL_PNG)));
        resourcePack.texture(Texture.texture(ANCHOR_TEX, Writable.bytes(ANCHOR_PNG)));
        resourcePack.texture(Texture.texture(HEAD_BORDER_TEX, Writable.bytes(HEAD_BORDER_PNG)));

        List<FontProvider> providers = new ArrayList<>();
        providers.add(bitmap(GRID_PANEL_L_TEX, GRID_PANEL_HEIGHT, PANEL_ASCENT, GRID_PANEL_L_GLYPH));
        providers.add(bitmap(GRID_PANEL_R_TEX, GRID_PANEL_HEIGHT, PANEL_ASCENT, GRID_PANEL_R_GLYPH));
        providers.add(bitmap(ROSTER_CREST_TEX, 12, 9, ROSTER_CREST_GLYPH));
        providers.add(bitmap(SELF_CARD_TEX, CELL_HEIGHT, 7, SELF_CARD_GLYPH));
        providers.add(bitmap(BTN_ACTIVE_TEX, BTN_HEIGHT, 7, BTN_ACTIVE_GLYPH));
        providers.add(bitmap(BTN_DISABLED_TEX, BTN_HEIGHT, 7, BTN_DISABLED_GLYPH));
        providers.add(bitmap(HITBOX_BTN_TEX, BTN_HEIGHT, 10, HITBOX_BTN_GLYPH));
        providers.add(bitmap(ANCHOR_TEX, 9, 7, ANCHOR_GLYPH));

        providers.add(bitmap(HITBOX_CELL_TEX, CELL_HEIGHT, 10, CELL_HITBOX_NEG3_GLYPH));
        providers.add(bitmap(HITBOX_CELL_TEX, CELL_HEIGHT, 7, CELL_HITBOX_ZERO_GLYPH));
        providers.add(bitmap(HITBOX_CELL_TEX, CELL_HEIGHT, 4, CELL_HITBOX_POS3_GLYPH));

        providers.add(bitmap(HEAD_BORDER_TEX, 10, 10, HEAD_BORDER_DY_NEG3_GLYPH));
        providers.add(bitmap(HEAD_BORDER_TEX, 10, 7, HEAD_BORDER_DY_ZERO_GLYPH));
        providers.add(bitmap(HEAD_BORDER_TEX, 10, 4, HEAD_BORDER_DY_POS3_GLYPH));

        resourcePack.font(Font.font(PARTICIPANTS_FONT, providers));
    }

    /**
     * Encodes one of the 13 3D isometric skin cuboid faces for {@code assets/minecraft/shaders/core/text.vsh}.
     */
    public static @NotNull TextColor encodeIsoFaceColor(boolean slimArms, int faceId, int dy) {
        int r = slimArms ? ISO_SLIM_SENTINEL_R : ISO_WIDE_SENTINEL_R;
        int g = Math.clamp(faceId, 0, ISO_FACE_COUNT - 1);
        int b = Math.clamp(dy + ISO_Y_BIAS, 0, 255);
        return TextColor.color(r, g, b);
    }

    public static @NotNull String cellHitboxGlyph(int offset) {
        return switch (offset) {
            case -3 -> CELL_HITBOX_NEG3_GLYPH;
            case 0 -> CELL_HITBOX_ZERO_GLYPH;
            case 3 -> CELL_HITBOX_POS3_GLYPH;
            default -> throw new IllegalArgumentException("Unsupported grid cell offset: " + offset);
        };
    }

    public static @NotNull String headBorderGlyphForDy(int dy) {
        return switch (dy) {
            case -3 -> HEAD_BORDER_DY_NEG3_GLYPH;
            case 0 -> HEAD_BORDER_DY_ZERO_GLYPH;
            case 3 -> HEAD_BORDER_DY_POS3_GLYPH;
            default -> throw new IllegalArgumentException("Unsupported head border dy: " + dy);
        };
    }

    private static @NotNull FontProvider bitmap(@NotNull Key file, int height, int ascent, @NotNull String glyph) {
        return FontProvider.bitMap()
            .file(file)
            .height(height)
            .ascent(ascent)
            .characters(List.of(glyph))
            .build();
    }

    /**
     * Renders the 404x251 Forged Obsidian &amp; Burnished Bronze 4x4 Participants Grid backdrop.
     */
    public static @NotNull BufferedImage renderGridPanel() {
        BufferedImage img = new BufferedImage(GRID_PANEL_WIDTH, GRID_PANEL_HEIGHT, BufferedImage.TYPE_INT_ARGB);

        final int bodyX0 = 0;
        final int bodyX1 = GRID_BODY_WIDTH - 1; // 399
        final int bodyY0 = 0;
        final int bodyY1 = GRID_PANEL_HEIGHT - 5; // 246 (4px soft shadow on 247..250)

        drawObsidianShell(img, bodyX0, bodyY0, bodyX1, bodyY1);

        final int innerX0 = 4;
        final int innerX1 = bodyX1 - 4; // 395
        final int innerY0 = 4;
        final int innerY1 = bodyY1 - 4; // 242

        // Imperial header bar (y = 4..31)
        drawImperialHeader(img, innerX0, innerX1, 4, 31, GRID_BODY_WIDTH);

        // Dark recessed grid field (y = 32..238)
        final int colWellBg = 0xFF100E16;
        final int colWellTop = 0xFF0C0A11;
        for (int y = 32; y <= innerY1; y++) {
            for (int x = innerX0; x <= innerX1; x++) {
                img.setRGB(x, y, y == 32 ? colWellTop : colWellBg);
            }
        }

        // 16 recessed 92x48 tactical portrait cards (4x4 grid)
        final int colCardOuter = 0xFF0A090F;
        final int colCardFrameTop = 0xFF342F42;
        final int colCardFrameBot = 0xFF1D1A26;
        final int colCardFillTop = 0xFF201D2B;
        final int colCardFill = 0xFF1A1724;
        final int colCardFillBot = 0xFF15131E;
        final int colStageBg = 0xFF12101A;
        final int colStageBorder = 0xFF292536;
        final int colShadowFloor = 0xFF0B0A10;

        for (int row = 0; row < GRID_ROWS; row++) {
            int cy0 = GRID_TOP_PANEL_Y + row * (CELL_HEIGHT + CELL_GAP_Y);
            for (int col = 0; col < GRID_COLS; col++) {
                int cx0 = 10 + col * (CELL_WIDTH + CELL_GAP_X); // panelX = 10..389
                int cx1 = cx0 + CELL_WIDTH - 1;
                int cy1 = cy0 + CELL_HEIGHT - 1;

                for (int y = cy0; y <= cy1; y++) {
                    for (int x = cx0; x <= cx1; x++) {
                        if (x == cx0 || x == cx1 || y == cy0 || y == cy1) {
                            img.setRGB(x, y, colCardOuter);
                        } else if (y == cy0 + 1 || x == cx0 + 1) {
                            img.setRGB(x, y, colCardFrameTop);
                        } else if (y == cy1 - 1 || x == cx1 - 1) {
                            img.setRGB(x, y, colCardFrameBot);
                        } else if (y == cy0 + 2) {
                            img.setRGB(x, y, colCardFillTop);
                        } else if (y == cy1 - 2) {
                            img.setRGB(x, y, colCardFillBot);
                        } else {
                            img.setRGB(x, y, colCardFill);
                        }
                    }
                }

                // Recessed left 3D isometric preview stage (local x = 3..26, y = 3..44)
                int sx0 = cx0 + 3;
                int sx1 = cx0 + 26;
                int sy0 = cy0 + 3;
                int sy1 = cy1 - 3;
                for (int y = sy0; y <= sy1; y++) {
                    for (int x = sx0; x <= sx1; x++) {
                        boolean isStageEdge = (x == sx0 || x == sx1 || y == sy0 || y == sy1);
                        img.setRGB(x, y, isStageEdge ? colStageBorder : colStageBg);
                    }
                }
                // Subtle dark isometric floor shadow ellipse near the character's feet
                int fcx = cx0 + 14;
                int fcy = cy1 - 6;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -8; dx <= 8; dx++) {
                        if ((dx * dx) / 64.0 + (dy * dy) / 5.0 <= 1.0) {
                            img.setRGB(fcx + dx, fcy + dy, colShadowFloor);
                        }
                    }
                }
            }
        }

        // Slim forged-brass bottom trim bar (y = 239..242)
        drawBottomTrim(img, innerX0, innerX1, 239, innerY1, GRID_BODY_WIDTH);

        // Corner brackets & frame rivets
        drawFrameOrnaments(img, bodyX0, bodyY0, bodyX1, bodyY1, 31, 239);

        return img;
    }

    /**
     * Renders the 92x48 gilded highlight border overlay drawn over Cell 0 (Yourself) on Page 1.
     */
    private static @NotNull BufferedImage renderSelfCardHighlight() {
        BufferedImage img = new BufferedImage(CELL_WIDTH, CELL_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final int colGoldBright = 0xFFF3CE74;
        final int colGold = 0xFFC59642;
        final int colGoldDark = 0xFF7A5B26;
        final int colOuter = 0xFF0A090F;

        for (int y = 0; y < CELL_HEIGHT; y++) {
            for (int x = 0; x < CELL_WIDTH; x++) {
                if (x == 0 || x == CELL_WIDTH - 1 || y == 0 || y == CELL_HEIGHT - 1) {
                    img.setRGB(x, y, colOuter);
                } else if (y == 1 || x == 1) {
                    img.setRGB(x, y, colGold);
                } else if (y == CELL_HEIGHT - 2 || x == CELL_WIDTH - 2) {
                    img.setRGB(x, y, colGoldDark);
                }
            }
        }
        img.setRGB(1, 1, colGoldBright);
        img.setRGB(2, 1, colGoldBright);
        img.setRGB(1, 2, colGoldBright);
        img.setRGB(CELL_WIDTH - 2, 1, colGoldBright);
        img.setRGB(CELL_WIDTH - 3, 1, colGoldBright);
        img.setRGB(CELL_WIDTH - 2, 2, colGoldBright);
        return img;
    }

    private static void drawObsidianShell(
        @NotNull BufferedImage img,
        int bodyX0,
        int bodyY0,
        int bodyX1,
        int bodyY1
    ) {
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

        int w = img.getWidth();
        int h = img.getHeight();

        // 4px soft ambient drop shadow
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (isInsideChamferedRect(x - 4, y - 4, bodyX0, bodyY0, bodyX1, bodyY1)) {
                    img.setRGB(x, y, colShadow4);
                }
                if (isInsideChamferedRect(x - 3, y - 3, bodyX0, bodyY0, bodyX1, bodyY1)) {
                    img.setRGB(x, y, colShadow3);
                }
                if (isInsideChamferedRect(x - 2, y - 2, bodyX0, bodyY0, bodyX1, bodyY1)) {
                    img.setRGB(x, y, colShadow2);
                }
                if (isInsideChamferedRect(x - 1, y - 1, bodyX0, bodyY0, bodyX1, bodyY1)) {
                    img.setRGB(x, y, colShadow1);
                }
            }
        }

        // Beveled dark-gunmetal iron frame
        for (int y = bodyY0; y <= bodyY1; y++) {
            for (int x = bodyX0; x <= bodyX1; x++) {
                if (!isInsideChamferedRect(x, y, bodyX0, bodyY0, bodyX1, bodyY1)) {
                    continue;
                }
                boolean isOuterEdge = !isInsideChamferedRect(x - 1, y, bodyX0, bodyY0, bodyX1, bodyY1)
                    || !isInsideChamferedRect(x + 1, y, bodyX0, bodyY0, bodyX1, bodyY1)
                    || !isInsideChamferedRect(x, y - 1, bodyX0, bodyY0, bodyX1, bodyY1)
                    || !isInsideChamferedRect(x, y + 1, bodyX0, bodyY0, bodyX1, bodyY1);

                if (isOuterEdge) {
                    img.setRGB(x, y, colOuter);
                } else if (y == bodyY0 + 1 || x == bodyX0 + 1) {
                    img.setRGB(x, y, colFrameLight);
                } else if (y == bodyY1 - 1 || x == bodyX1 - 1) {
                    img.setRGB(x, y, colFrameDark);
                } else if (y == bodyY0 + 2 || y == bodyY1 - 2 || x == bodyX0 + 2 || x == bodyX1 - 2) {
                    img.setRGB(x, y, colFrameMid);
                } else {
                    int grain = ((x * 29) ^ (y * 19)) & 7;
                    img.setRGB(x, y, grain == 0 ? colFrameInnerEdge : colFrameMid);
                }
            }
        }

        int innerX0 = bodyX0 + 4;
        int innerX1 = bodyX1 - 4;
        int innerY0 = bodyY0 + 4;
        int innerY1 = bodyY1 - 4;
        for (int x = innerX0 - 1; x <= innerX1 + 1; x++) {
            img.setRGB(x, innerY0 - 1, colFrameLip);
            img.setRGB(x, innerY1 + 1, colFrameInnerEdge);
        }
        for (int y = innerY0 - 1; y <= innerY1 + 1; y++) {
            img.setRGB(innerX0 - 1, y, colFrameLip);
            img.setRGB(innerX1 + 1, y, colFrameInnerEdge);
        }
    }

    private static void drawImperialHeader(
        @NotNull BufferedImage img,
        int innerX0,
        int innerX1,
        int y0,
        int y1,
        int bodyW
    ) {
        final int colHeaderTop = 0xFF2B1C27;
        final int colHeaderMid = 0xFF211722;
        final int colHeaderBot = 0xFF18121B;
        final int colHeaderBorder = 0xFF3D2A37;
        final int colBrassBright = 0xFFF3CE74;
        final int colBrass = 0xFFC59642;
        final int colBrassDark = 0xFF735524;
        final int colOuter = 0xFF0A090F;

        for (int y = y0; y <= y1; y++) {
            int rowCol = y <= y0 + 7 ? colHeaderTop : (y <= y1 - 7 ? colHeaderMid : colHeaderBot);
            for (int x = innerX0; x <= innerX1; x++) {
                int c = rowCol;
                if (y > y0 + 1 && y < y1 - 1 && ((x + y) % 12 == 0)) {
                    c = blend(rowCol, colHeaderBorder, 0.28f);
                }
                img.setRGB(x, y, c);
            }
        }
        for (int x = innerX0 + 1; x <= innerX1 - 1; x++) {
            img.setRGB(x, y0, colBrassDark);
            img.setRGB(x, y0 + 1, colHeaderBorder);
            img.setRGB(x, y1 - 1, colBrassDark);
            img.setRGB(x, y1, colOuter);
        }
        for (int x = 66; x <= bodyW - 67; x++) {
            img.setRGB(x, y0, colBrass);
            img.setRGB(x, y1 - 1, colBrass);
        }
        for (int x = 136; x <= bodyW - 137; x++) {
            img.setRGB(x, y0, colBrassBright);
        }
    }

    private static void drawBottomTrim(
        @NotNull BufferedImage img,
        int innerX0,
        int innerX1,
        int y0,
        int y1,
        int bodyW
    ) {
        final int colBrassBright = 0xFFF3CE74;
        final int colBrass = 0xFFC59642;
        final int colBrassDark = 0xFF735524;
        for (int y = y0; y <= y1; y++) {
            for (int x = innerX0; x <= innerX1; x++) {
                img.setRGB(x, y, y == y0 ? 0xFF13111A : 0xFF0E0C14);
            }
        }
        for (int x = innerX0 + 10; x <= innerX1 - 10; x++) {
            img.setRGB(x, y0 + 1, colBrassDark);
        }
        for (int x = 120; x <= bodyW - 121; x++) {
            img.setRGB(x, y0 + 1, colBrass);
        }
        drawDiamond(img, bodyW / 2, y0 + 1, colBrass, colBrassBright);
    }

    private static void drawFrameOrnaments(
        @NotNull BufferedImage img,
        int bodyX0,
        int bodyY0,
        int bodyX1,
        int bodyY1,
        int topRivetY,
        int botRivetY
    ) {
        final int colBrassBright = 0xFFF3CE74;
        final int colBrass = 0xFFC59642;
        final int colBrassDark = 0xFF735524;

        drawCornerBracket(img, bodyX0 + 1, bodyY0 + 1, 1, 1, colBrassBright, colBrass, colBrassDark);
        drawCornerBracket(img, bodyX1 - 1, bodyY0 + 1, -1, 1, colBrassBright, colBrass, colBrassDark);
        drawCornerBracket(img, bodyX0 + 1, bodyY1 - 1, 1, -1, colBrass, colBrass, colBrassDark);
        drawCornerBracket(img, bodyX1 - 1, bodyY1 - 1, -1, -1, colBrass, colBrass, colBrassDark);

        drawRivet(img, 2, topRivetY, colBrass, colBrassDark);
        drawRivet(img, bodyX1 - 2, topRivetY, colBrass, colBrassDark);
        drawRivet(img, 2, botRivetY, colBrass, colBrassDark);
        drawRivet(img, bodyX1 - 2, botRivetY, colBrass, colBrassDark);
    }

    private static boolean isInsideChamferedRect(int x, int y, int x0, int y0, int x1, int y1) {
        if (x < x0 || x > x1 || y < y0 || y > y1) {
            return false;
        }
        int dx = Math.min(x - x0, x1 - x);
        int dy = Math.min(y - y0, y1 - y);
        return (dx + dy) >= 2;
    }

    private static void drawCornerBracket(
        @NotNull BufferedImage img,
        int cx,
        int cy,
        int dirX,
        int dirY,
        int bright,
        int mid,
        int dark
    ) {
        setIfInBounds(img, cx + dirX, cy + dirY, bright);
        setIfInBounds(img, cx + dirX * 2, cy, mid);
        setIfInBounds(img, cx, cy + dirY * 2, mid);
        for (int i = 3; i <= 8; i++) {
            int col = i <= 4 ? bright : (i <= 6 ? mid : dark);
            setIfInBounds(img, cx + dirX * i, cy, col);
            setIfInBounds(img, cx, cy + dirY * i, col);
        }
    }

    private static void drawDiamond(@NotNull BufferedImage img, int cx, int cy, int col, int core) {
        setIfInBounds(img, cx, cy, core);
        setIfInBounds(img, cx - 1, cy, col);
        setIfInBounds(img, cx + 1, cy, col);
        setIfInBounds(img, cx, cy - 1, col);
        setIfInBounds(img, cx, cy + 1, col);
    }

    private static void drawRivet(@NotNull BufferedImage img, int x, int y, int light, int dark) {
        setIfInBounds(img, x, y, light);
        setIfInBounds(img, x, y + 1, dark);
    }

    private static void setIfInBounds(@NotNull BufferedImage img, int x, int y, int argb) {
        if (x >= 0 && x < img.getWidth() && y >= 0 && y < img.getHeight()) {
            img.setRGB(x, y, argb);
        }
    }

    private static int blend(int c1, int c2, float t) {
        int a1 = (c1 >>> 24) & 0xFF;
        int r1 = (c1 >>> 16) & 0xFF;
        int g1 = (c1 >>> 8) & 0xFF;
        int b1 = c1 & 0xFF;
        int r2 = (c2 >>> 16) & 0xFF;
        int g2 = (c2 >>> 8) & 0xFF;
        int b2 = c2 & 0xFF;
        int r = Math.round(r1 + (r2 - r1) * t);
        int g = Math.round(g1 + (g2 - g1) * t);
        int b = Math.round(b1 + (b2 - b1) * t);
        return (a1 << 24) | (r << 16) | (g << 8) | b;
    }

    private static @NotNull BufferedImage renderNavButton(boolean active) {
        BufferedImage img = new BufferedImage(BTN_WIDTH, BTN_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        int colOuter = 0xFF0A090F;
        int colFrame = active ? 0xFFC59642 : 0xFF3A3446;
        int colFrameDark = active ? 0xFF735524 : 0xFF24202D;
        int colFillTop = active ? 0xFF3A2D45 : 0xFF1F1A28;
        int colFill = active ? 0xFF2A2134 : 0xFF181421;
        int colFillBot = active ? 0xFF1F1827 : 0xFF13101A;
        int colCorner = active ? 0xFFF3CE74 : 0xFF4B445A;

        for (int y = 0; y < BTN_HEIGHT; y++) {
            for (int x = 0; x < BTN_WIDTH; x++) {
                if (x == 0 || x == BTN_WIDTH - 1 || y == 0 || y == BTN_HEIGHT - 1) {
                    img.setRGB(x, y, colOuter);
                } else if (y == 1 || x == 1) {
                    img.setRGB(x, y, colFrame);
                } else if (y == BTN_HEIGHT - 2 || x == BTN_WIDTH - 2) {
                    img.setRGB(x, y, colFrameDark);
                } else if (y == 2) {
                    img.setRGB(x, y, colFillTop);
                } else if (y == BTN_HEIGHT - 3) {
                    img.setRGB(x, y, colFillBot);
                } else {
                    img.setRGB(x, y, colFill);
                }
            }
        }
        img.setRGB(1, 1, colCorner);
        img.setRGB(BTN_WIDTH - 2, 1, colCorner);
        return img;
    }

    private static @NotNull BufferedImage renderInvisibleHitbox(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int pixel = 0x01FFFFFF;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                img.setRGB(x, y, pixel);
            }
        }
        return img;
    }

    private static @NotNull BufferedImage renderGradientBorder(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        double maxCoord = size - 1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (x != 0 && x != size - 1 && y != 0 && y != size - 1) {
                    continue;
                }
                int u = (int) Math.round((x / maxCoord) * 255.0);
                int v = (int) Math.round((y / maxCoord) * 255.0);
                image.setRGB(x, y, (0xFF << 24) | (u << 16) | (v << 8) | 254);
            }
        }
        return image;
    }

    /**
     * Renders a 12x12 steel-and-brass combat roster helm emblem for the Participants header.
     */
    private static @NotNull BufferedImage renderRosterCrest() {
        String[] art = {
            "...KKKKKK...",
            "..KGGGGGGK..",
            ".KGSSSSSSGK.",
            "KGSSKKKKSSGK",
            "KGSSKGGKSSGK",
            "KGSSKGGKSSGK",
            "KGSSKSSKSSGK",
            ".KGSSSSSSGK.",
            ".KGGKSSKGGK.",
            "..KKGKKGKK..",
            "...KKKKKK...",
            "............"
        };
        return renderPixelArt(art, ch -> switch (ch) {
            case 'K' -> 0xFF0A090F;
            case 'S' -> 0xFFD9E4F0;
            case 'G' -> 0xFFF3CE74;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage crop(@NotNull BufferedImage src, int x, int y, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                out.setRGB(dx, dy, src.getRGB(x + dx, y + dy));
            }
        }
        return out;
    }

    private static @NotNull BufferedImage renderPixelArt(@NotNull String[] rows, @NotNull java.util.function.IntUnaryOperator palette) {
        int h = rows.length;
        int w = rows[0].length();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            String row = rows[y];
            for (int x = 0; x < w; x++) {
                int argb = palette.applyAsInt(row.charAt(x));
                if (argb != 0) {
                    img.setRGB(x, y, argb);
                }
            }
        }
        return img;
    }

    private static byte[] toPng(@NotNull BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode participants GUI PNG", e);
        }
    }
}
