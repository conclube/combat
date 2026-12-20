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
 * Contributes the custom pixel-art textures, bitmap font glyphs ({@code combat:receipt}),
 * and empty {@code container.inventory} language override used to render full-screen
 * multi-line Combat Receipt Statement GUIs inside Minecraft container titles.
 */
public final class ReceiptGuiContributor implements Consumer<ResourcePack> {

    public static final Key RECEIPT_FONT = Key.key("combat", "receipt");

    // Background & UI structural glyphs
    public static final String PANEL_GLYPH = "\uE300";          // 248x236 receipt slip
    public static final String FIST_GLYPH = "\uE301";           // 12x12 gauntleted fist emblem
    public static final String D20_GLYPH = "\uE302";            // 10x10 sapphire d20 icon
    public static final String D10_GLYPH = "\uE303";            // 10x10 amber d10 icon
    public static final String HIT_GLYPH = "\uE304";            // 10x10 emerald hit starburst
    public static final String MISS_GLYPH = "\uE305";           // 10x10 crimson miss cross
    public static final String INJURY_GLYPH = "\uE306";         // 10x10 crimson fracture icon
    public static final String SHIELD_GLYPH = "\uE307";         // 10x10 steel shield icon
    public static final String DIVIDER_DOTTED_GLYPH = "\uE308"; // 216x3 perforated rule
    public static final String DIVIDER_DOUBLE_GLYPH = "\uE309"; // 216x3 double ledger rule
    public static final String OUTCOME_CARD_GLYPH = "\uE30A";   // 216x52 dark obsidian result card
    public static final String TRACK_PIP_EMPTY_GLYPH = "\uE30B";  // 38x6 empty track segment
    public static final String TRACK_PIP_FILL_GLYPH = "\uE30C";   // 38x6 tintable filled segment
    public static final String TRACK_PIP_ACTIVE_GLYPH = "\uE30D"; // 38x6 tintable highlighted segment
    public static final String ARROW_GLYPH = "\uE30E";          // 9x7 crisp pixel right arrow

    // Exact pixel dimensions (Minecraft BitmapProvider advances by width + 1)
    public static final int PANEL_WIDTH = 248;
    public static final int PANEL_HEIGHT = 238;
    public static final int PANEL_ASCENT = 19;      // top = titleOriginY + 7 - 19 = titleOriginY - 12 (topPos - 6)
    public static final int PANEL_OFFSET_X = -44;   // left = titleOriginX - 44 (centered over 176px chest: +80 - 124)
    public static final int PANEL_CENTER_X = 80;    // horizontal screen & chest center relative to titleOriginX
    public static final int INTERIOR_WIDTH = 216;
    public static final int INTERIOR_LEFT_X = PANEL_CENTER_X - INTERIOR_WIDTH / 2;   // -28
    public static final int INTERIOR_RIGHT_X = PANEL_CENTER_X + INTERIOR_WIDTH / 2;  // +188

    public static final int FIST_WIDTH = 12;
    public static final int ICON_WIDTH = 10;
    public static final int DIVIDER_WIDTH = 216;
    public static final int OUTCOME_CARD_WIDTH = 216;
    public static final int OUTCOME_CARD_HEIGHT = 52;
    public static final int TRACK_PIP_WIDTH = 38;
    public static final int ARROW_WIDTH = 9;

    // Sentinel channel & vertical range decoded by assets/minecraft/shaders/core/text.vsh
    public static final int SHADER_SENTINEL_R = 246;
    public static final int SHADER_Y_BIAS = 16; // encoded g = dy + 16, allowing dy in [-16 .. +239]

    // Palette indices (0..23) matching RECEIPT_PALETTE[] in pack/text.vsh
    public static final int PALETTE_SPRITE = 0;         // #FFFFFF (pass-through for icons & player heads)
    public static final int PALETTE_INK_DARK = 1;       // #261D17
    public static final int PALETTE_INK_MUTED = 2;      // #6E5D50
    public static final int PALETTE_INK_DOTS = 3;       // #B8A790
    public static final int PALETTE_HEADER_GOLD = 4;    // #F5CA5C
    public static final int PALETTE_HEADER_CREAM = 5;   // #D8CEBE
    public static final int PALETTE_FOOTER_MUTED = 6;   // #B5AA9B
    public static final int PALETTE_HIT_GREEN = 7;      // #187534
    public static final int PALETTE_CRIT_GOLD = 8;      // #A86B00
    public static final int PALETTE_MISS_RED = 9;       // #B31B1B
    public static final int PALETTE_RESIST_BLUE = 10;   // #2E5D84
    public static final int PALETTE_BODY_PART = 11;     // #8C2424
    public static final int PALETTE_CARD_WHITE = 12;    // #F4ECE0
    public static final int PALETTE_CARD_MUTED = 13;    // #A89E92
    public static final int PALETTE_CARD_GOLD = 14;     // #F5CA5C
    public static final int PALETTE_CARD_GREEN = 15;    // #5EE07B
    public static final int PALETTE_CARD_BLUE = 16;     // #72B6E8
    public static final int PALETTE_CARD_RED = 17;      // #FF5C5C
    public static final int PALETTE_STAGE_SORE = 18;      // #FFBBBB
    public static final int PALETTE_STAGE_BRUISED = 19;   // #FF6666
    public static final int PALETTE_STAGE_STRAINED = 20;  // #FF0000
    public static final int PALETTE_STAGE_INJURED = 21;   // #CC1818
    public static final int PALETTE_STAGE_DISABLED = 22;  // #851212
    public static final int PALETTE_STAGE_DISABLED_PIP = 23; // #660000

    private static final Key PANEL_TEX = Key.key("combat", "font/receipt_panel.png");
    private static final Key FIST_TEX = Key.key("combat", "font/receipt_fist.png");
    private static final Key D20_TEX = Key.key("combat", "font/receipt_d20.png");
    private static final Key D10_TEX = Key.key("combat", "font/receipt_d10.png");
    private static final Key HIT_TEX = Key.key("combat", "font/receipt_hit.png");
    private static final Key MISS_TEX = Key.key("combat", "font/receipt_miss.png");
    private static final Key INJURY_TEX = Key.key("combat", "font/receipt_injury.png");
    private static final Key SHIELD_TEX = Key.key("combat", "font/receipt_shield.png");
    private static final Key DIVIDER_DOTTED_TEX = Key.key("combat", "font/receipt_divider_dotted.png");
    private static final Key DIVIDER_DOUBLE_TEX = Key.key("combat", "font/receipt_divider_double.png");
    private static final Key OUTCOME_CARD_TEX = Key.key("combat", "font/receipt_outcome_card.png");
    private static final Key TRACK_PIP_EMPTY_TEX = Key.key("combat", "font/receipt_pip_empty.png");
    private static final Key TRACK_PIP_FILL_TEX = Key.key("combat", "font/receipt_pip_fill.png");
    private static final Key TRACK_PIP_ACTIVE_TEX = Key.key("combat", "font/receipt_pip_active.png");
    private static final Key ARROW_TEX = Key.key("combat", "font/receipt_arrow.png");

    private static final String EN_US_LANG_PATH = "assets/minecraft/lang/en_us.json";
    private static final byte[] EN_US_LANG_BYTES = "{\"container.inventory\":\"\"}\n".getBytes(StandardCharsets.UTF_8);

    private static final byte[] PANEL_PNG = toPng(renderReceiptPanel());
    private static final byte[] FIST_PNG = toPng(renderFistIcon());
    private static final byte[] D20_PNG = toPng(renderD20Icon());
    private static final byte[] D10_PNG = toPng(renderD10Icon());
    private static final byte[] HIT_PNG = toPng(renderHitIcon());
    private static final byte[] MISS_PNG = toPng(renderMissIcon());
    private static final byte[] INJURY_PNG = toPng(renderInjuryIcon());
    private static final byte[] SHIELD_PNG = toPng(renderShieldIcon());
    private static final byte[] DIVIDER_DOTTED_PNG = toPng(renderDottedDivider());
    private static final byte[] DIVIDER_DOUBLE_PNG = toPng(renderDoubleDivider());
    private static final byte[] OUTCOME_CARD_PNG = toPng(renderOutcomeCard());
    private static final byte[] TRACK_PIP_EMPTY_PNG = toPng(renderTrackPipEmpty());
    private static final byte[] TRACK_PIP_FILL_PNG = toPng(renderTrackPipFill(false));
    private static final byte[] TRACK_PIP_ACTIVE_PNG = toPng(renderTrackPipFill(true));
    private static final byte[] ARROW_PNG = toPng(renderArrowIcon());

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        resourcePack.texture(Texture.texture(PANEL_TEX, Writable.bytes(PANEL_PNG)));
        resourcePack.texture(Texture.texture(FIST_TEX, Writable.bytes(FIST_PNG)));
        resourcePack.texture(Texture.texture(D20_TEX, Writable.bytes(D20_PNG)));
        resourcePack.texture(Texture.texture(D10_TEX, Writable.bytes(D10_PNG)));
        resourcePack.texture(Texture.texture(HIT_TEX, Writable.bytes(HIT_PNG)));
        resourcePack.texture(Texture.texture(MISS_TEX, Writable.bytes(MISS_PNG)));
        resourcePack.texture(Texture.texture(INJURY_TEX, Writable.bytes(INJURY_PNG)));
        resourcePack.texture(Texture.texture(SHIELD_TEX, Writable.bytes(SHIELD_PNG)));
        resourcePack.texture(Texture.texture(DIVIDER_DOTTED_TEX, Writable.bytes(DIVIDER_DOTTED_PNG)));
        resourcePack.texture(Texture.texture(DIVIDER_DOUBLE_TEX, Writable.bytes(DIVIDER_DOUBLE_PNG)));
        resourcePack.texture(Texture.texture(OUTCOME_CARD_TEX, Writable.bytes(OUTCOME_CARD_PNG)));
        resourcePack.texture(Texture.texture(TRACK_PIP_EMPTY_TEX, Writable.bytes(TRACK_PIP_EMPTY_PNG)));
        resourcePack.texture(Texture.texture(TRACK_PIP_FILL_TEX, Writable.bytes(TRACK_PIP_FILL_PNG)));
        resourcePack.texture(Texture.texture(TRACK_PIP_ACTIVE_TEX, Writable.bytes(TRACK_PIP_ACTIVE_PNG)));
        resourcePack.texture(Texture.texture(ARROW_TEX, Writable.bytes(ARROW_PNG)));

        resourcePack.font(Font.font(
            RECEIPT_FONT,
            bitmap(PANEL_TEX, PANEL_HEIGHT, PANEL_ASCENT, PANEL_GLYPH),
            bitmap(FIST_TEX, 12, 9, FIST_GLYPH),
            bitmap(D20_TEX, 10, 8, D20_GLYPH),
            bitmap(D10_TEX, 10, 8, D10_GLYPH),
            bitmap(HIT_TEX, 10, 8, HIT_GLYPH),
            bitmap(MISS_TEX, 10, 8, MISS_GLYPH),
            bitmap(INJURY_TEX, 10, 8, INJURY_GLYPH),
            bitmap(SHIELD_TEX, 10, 8, SHIELD_GLYPH),
            bitmap(DIVIDER_DOTTED_TEX, 3, 3, DIVIDER_DOTTED_GLYPH),
            bitmap(DIVIDER_DOUBLE_TEX, 3, 3, DIVIDER_DOUBLE_GLYPH),
            bitmap(OUTCOME_CARD_TEX, OUTCOME_CARD_HEIGHT, 7, OUTCOME_CARD_GLYPH),
            bitmap(TRACK_PIP_EMPTY_TEX, 6, 6, TRACK_PIP_EMPTY_GLYPH),
            bitmap(TRACK_PIP_FILL_TEX, 6, 6, TRACK_PIP_FILL_GLYPH),
            bitmap(TRACK_PIP_ACTIVE_TEX, 6, 6, TRACK_PIP_ACTIVE_GLYPH),
            bitmap(ARROW_TEX, 7, 7, ARROW_GLYPH)
        ));

        // Hide the vanilla "Inventory" label so custom full-screen container title GUIs render cleanly.
        resourcePack.unknownFile(EN_US_LANG_PATH, Writable.bytes(EN_US_LANG_BYTES));
    }

    /**
     * Encodes a vertical pixel offset {@code dy} (in {@code [-16 .. +239]} relative to the
     * container title baseline) and palette color index ({@code 0..23}) into the sentinel
     * vertex color decoded by {@code assets/minecraft/shaders/core/text.vsh}.
     */
    public static @NotNull TextColor encodeGuiColor(int dy, int paletteIndex) {
        int encodedY = Math.clamp(dy + SHADER_Y_BIAS, 0, 255);
        int encodedPalette = Math.clamp(paletteIndex, 0, 63);
        return TextColor.color(SHADER_SENTINEL_R, encodedY, encodedPalette);
    }

    /**
     * Maps a 1-based Body Injury Track stage ({@code 1..5}: Sore..Disabled) to its palette color
     * for text inside the dark Outcome Card.
     */
    public static int stageTextPalette(int stageNumber) {
        return switch (stageNumber) {
            case 1 -> PALETTE_STAGE_SORE;
            case 2 -> PALETTE_STAGE_BRUISED;
            case 3 -> PALETTE_STAGE_STRAINED;
            case 4 -> PALETTE_STAGE_INJURED;
            case 5 -> PALETTE_STAGE_DISABLED;
            default -> PALETTE_CARD_MUTED;
        };
    }

    /**
     * Maps a 1-based Body Injury Track stage ({@code 1..5}: Sore..Disabled) to its palette color
     * for the 5-segment progress bar pips.
     */
    public static int stagePipPalette(int stageNumber) {
        return switch (stageNumber) {
            case 1 -> PALETTE_STAGE_SORE;
            case 2 -> PALETTE_STAGE_BRUISED;
            case 3 -> PALETTE_STAGE_STRAINED;
            case 4 -> PALETTE_STAGE_INJURED;
            case 5 -> PALETTE_STAGE_DISABLED_PIP;
            default -> PALETTE_CARD_MUTED;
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
     * Renders the 248x236 serrated aged-parchment combat receipt panel with an ornate
     * dark obsidian-and-gold header band, perforated side tracks, and dark footer bar.
     */
    public static @NotNull BufferedImage renderReceiptPanel() {
        BufferedImage img = new BufferedImage(PANEL_WIDTH, PANEL_HEIGHT, BufferedImage.TYPE_INT_ARGB);

        final int paperLeft = 1;
        final int paperRight = 244;   // 244px wide paper body + 3px soft right drop shadow (x=245..247)
        final int toothPeriod = 8;
        final int toothDepth = 3;

        final int colOutline = 0xFF281F19;
        final int colPaperBase = 0xFFF3EADA;
        final int colPaperLight = 0xFFF7F0E4;
        final int colPaperGrain = 0xFFEDE2CE;
        final int colPaperEdge = 0xFFE2D4BC;
        final int colPaperInnerEdge = 0xFFD6C5AA;
        final int colPinHole = 0xFFD9CBB4;
        final int colPinShade = 0xFFC8B89E;
        final int colShadow1 = 0x88100C0A;
        final int colShadow2 = 0x48100C0A;
        final int colShadow3 = 0x20100C0A;

        // First pass: soft drop shadow offset by (+3, +3) so x=247 and y=235 carry visible alpha
        for (int y = 0; y < PANEL_HEIGHT; y++) {
            for (int x = 0; x < PANEL_WIDTH; x++) {
                int sx = x - 3;
                int sy = y - 3;
                if (isInsideReceiptBody(sx, sy, paperLeft, paperRight, toothPeriod, toothDepth)) {
                    img.setRGB(x, y, colShadow3);
                }
                if (isInsideReceiptBody(x - 2, y - 2, paperLeft, paperRight, toothPeriod, toothDepth)) {
                    img.setRGB(x, y, colShadow2);
                }
                if (isInsideReceiptBody(x - 1, y - 1, paperLeft, paperRight, toothPeriod, toothDepth)) {
                    img.setRGB(x, y, colShadow1);
                }
            }
        }

        // Second pass: crisp serrated paper silhouette + tactile grain
        for (int y = 0; y < PANEL_HEIGHT; y++) {
            for (int x = 0; x < PANEL_WIDTH; x++) {
                if (!isInsideReceiptBody(x, y, paperLeft, paperRight, toothPeriod, toothDepth)) {
                    continue;
                }
                boolean isBorder = !isInsideReceiptBody(x - 1, y, paperLeft, paperRight, toothPeriod, toothDepth)
                    || !isInsideReceiptBody(x + 1, y, paperLeft, paperRight, toothPeriod, toothDepth)
                    || !isInsideReceiptBody(x, y - 1, paperLeft, paperRight, toothPeriod, toothDepth)
                    || !isInsideReceiptBody(x, y + 1, paperLeft, paperRight, toothPeriod, toothDepth);

                if (isBorder) {
                    img.setRGB(x, y, colOutline);
                    continue;
                }

                int distSide = Math.min(x - paperLeft, paperRight - x);
                int pixel;
                if (distSide <= 1) {
                    pixel = colPaperInnerEdge;
                } else if (distSide <= 3) {
                    pixel = colPaperEdge;
                } else {
                    int hash = ((x * 37) ^ (y * 17) ^ ((x + y) * 13)) & 15;
                    if (y % 4 == 0 && hash < 6) {
                        pixel = colPaperGrain;
                    } else if (hash == 0) {
                        pixel = colPaperLight;
                    } else if (hash == 1) {
                        pixel = colPaperGrain;
                    } else {
                        pixel = colPaperBase;
                    }
                }
                img.setRGB(x, y, pixel);
            }
        }

        // Subtle left & right tractor-feed / ledger margin dots between header and footer
        for (int y = 42; y <= 204; y += 10) {
            drawPinDot(img, 7, y, colPinShade, colPinHole);
            drawPinDot(img, 237, y, colPinShade, colPinHole);
        }

        // Ornate Obsidian-Gold Header Band (y = 6..35, height 30px)
        drawOrnateBand(img, 6, 6, 239, 35, true);

        // Dark Obsidian Footer Band (y = 212..227, height 16px)
        drawOrnateBand(img, 6, 212, 239, 227, false);

        // Anchor leftmost pixel x=0 at vertical center with faint outline glow so left bound is exact x=0
        img.setRGB(0, 118, 0x18100C0A);

        return img;
    }

    private static boolean isInsideReceiptBody(int x, int y, int left, int right, int period, int depth) {
        if (x < left || x > right) {
            return false;
        }
        int local = (x - left) % period;
        int half = period / 2;
        int saw = local <= half ? (local * depth) / half : ((period - local) * depth) / half;
        int topEdge = saw;               // 0 .. 3
        int bottomEdge = 234 - saw;      // 231 .. 234 (3px past vanilla chest bottom at py=228)
        return y >= topEdge && y <= bottomEdge;
    }

    private static void drawPinDot(@NotNull BufferedImage img, int x, int y, int dark, int light) {
        img.setRGB(x, y, dark);
        img.setRGB(x + 1, y, light);
        img.setRGB(x, y + 1, light);
        img.setRGB(x + 1, y + 1, light);
    }

    private static void drawOrnateBand(
        @NotNull BufferedImage img,
        int x0,
        int y0,
        int x1,
        int y1,
        boolean fullGoldFrame
    ) {
        final int colOuter = 0xFF151117;
        final int colBg = 0xFF231D25;
        final int colBgTop = 0xFF2D2530;
        final int colBgBottom = 0xFF1A151C;
        final int colGold = 0xFFC79A3B;
        final int colGoldMuted = 0xFF8C6A2A;
        final int colGoldBright = 0xFFF7D674;

        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                boolean outer = x == x0 || x == x1 || y == y0 || y == y1;
                if (outer) {
                    img.setRGB(x, y, colOuter);
                } else if (y == y0 + 1) {
                    img.setRGB(x, y, colBgTop);
                } else if (y == y1 - 1) {
                    img.setRGB(x, y, colBgBottom);
                } else {
                    img.setRGB(x, y, colBg);
                }
            }
        }

        if (fullGoldFrame) {
            int gx0 = x0 + 2;
            int gy0 = y0 + 2;
            int gx1 = x1 - 2;
            int gy1 = y1 - 2;
            for (int x = gx0; x <= gx1; x++) {
                img.setRGB(x, gy0, colGold);
                img.setRGB(x, gy1, colGoldMuted);
            }
            for (int y = gy0; y <= gy1; y++) {
                img.setRGB(gx0, y, colGold);
                img.setRGB(gx1, y, colGoldMuted);
            }
            // Bright antique gold corner studs
            setCornerStud(img, gx0, gy0, colGoldBright);
            setCornerStud(img, gx1 - 1, gy0, colGoldBright);
            setCornerStud(img, gx0, gy1 - 1, colGoldBright);
            setCornerStud(img, gx1 - 1, gy1 - 1, colGoldBright);
        } else {
            for (int x = x0 + 2; x <= x1 - 2; x++) {
                img.setRGB(x, y0 + 1, colGoldMuted);
            }
        }
    }

    private static void setCornerStud(@NotNull BufferedImage img, int x, int y, int argb) {
        img.setRGB(x, y, argb);
        img.setRGB(x + 1, y, argb);
        img.setRGB(x, y + 1, argb);
        img.setRGB(x + 1, y + 1, argb);
    }

    /**
     * Renders the 216x52 dark obsidian Outcome & Body Injury Track inset card.
     */
    public static @NotNull BufferedImage renderOutcomeCard() {
        BufferedImage img = new BufferedImage(OUTCOME_CARD_WIDTH, OUTCOME_CARD_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        drawOrnateBand(img, 0, 0, OUTCOME_CARD_WIDTH - 1, OUTCOME_CARD_HEIGHT - 1, true);
        return img;
    }

    private static @NotNull BufferedImage renderDottedDivider() {
        BufferedImage img = new BufferedImage(DIVIDER_WIDTH, 3, BufferedImage.TYPE_INT_ARGB);
        final int dash = 0xFFB5A28A;
        final int emboss = 0xFFFBF5EA;
        for (int x = 0; x < DIVIDER_WIDTH; x++) {
            // Ensure x=0 and x=215 are opaque so exact bitmap glyph width is always 216
            boolean draw = x == 0 || x == DIVIDER_WIDTH - 1 || (x % 6) < 3;
            if (draw) {
                img.setRGB(x, 1, dash);
                img.setRGB(x, 2, emboss);
            }
        }
        return img;
    }

    private static @NotNull BufferedImage renderDoubleDivider() {
        BufferedImage img = new BufferedImage(DIVIDER_WIDTH, 3, BufferedImage.TYPE_INT_ARGB);
        final int dark = 0xFF6B5A4C;
        final int mid = 0xFF9C8976;
        for (int x = 0; x < DIVIDER_WIDTH; x++) {
            img.setRGB(x, 0, dark);
            img.setRGB(x, 2, mid);
        }
        return img;
    }

    private static @NotNull BufferedImage renderTrackPipEmpty() {
        BufferedImage img = new BufferedImage(TRACK_PIP_WIDTH, 6, BufferedImage.TYPE_INT_ARGB);
        final int rim = 0xFF473C4B;
        final int fill = 0xFF141016;
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < TRACK_PIP_WIDTH; x++) {
                boolean border = x == 0 || x == TRACK_PIP_WIDTH - 1 || y == 0 || y == 5;
                img.setRGB(x, y, border ? rim : fill);
            }
        }
        return img;
    }

    private static @NotNull BufferedImage renderTrackPipFill(boolean activeHighlight) {
        BufferedImage img = new BufferedImage(TRACK_PIP_WIDTH, 6, BufferedImage.TYPE_INT_ARGB);
        final int topSheen = 0xFFFFFFFF;
        final int core = 0xFFEBEBEB;
        final int bottomShade = 0xFFB8B8B8;
        final int sideBorder = activeHighlight ? 0xFFFFFFFF : 0xFFD2D2D2;
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < TRACK_PIP_WIDTH; x++) {
                if (x == 0 || x == TRACK_PIP_WIDTH - 1) {
                    img.setRGB(x, y, sideBorder);
                } else if (y == 0) {
                    img.setRGB(x, y, topSheen);
                } else if (y == 5) {
                    img.setRGB(x, y, activeHighlight ? 0xFFDADADA : bottomShade);
                } else if (activeHighlight && y == 1) {
                    img.setRGB(x, y, topSheen);
                } else {
                    img.setRGB(x, y, core);
                }
            }
        }
        return img;
    }

    private static @NotNull BufferedImage renderFistIcon() {
        return renderSprite(new String[]{
            "..OOOOOOOO..",
            ".OGYOGYOGYO.",
            "OGYGGYGGYGGO",
            "OGGGOGGOGGGO",
            "OGGGGGGGGGGO",
            "OOGGOOGGGGGO",
            ".OGGYGGGGGO.",
            ".OOGGGGGGOO.",
            "..OORRRROO..",
            "..ORGRRGRO..",
            "..OOGGGGOO..",
            "...OOOOOO..."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF141016;
            case 'Y' -> 0xFFFFEA94;
            case 'G' -> 0xFFD9A63A;
            case 'R' -> 0xFFC93434;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderD20Icon() {
        return renderSprite(new String[]{
            "....OO....",
            "..OOBBOO..",
            ".OBLBBDBO.",
            "OBLLBBBDDO",
            "OBLGGGGDDO",
            "OBBGGBBDDO",
            "OBBBGGDDDO",
            ".OBBDDDDO.",
            "..OODDOO..",
            "....OO...."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF161822;
            case 'L' -> 0xFF6BA6E8;
            case 'B' -> 0xFF3969B0;
            case 'D' -> 0xFF24437A;
            case 'G' -> 0xFFF5D06A;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderD10Icon() {
        return renderSprite(new String[]{
            "....OO....",
            "...OLLO...",
            "..OLLAAO..",
            ".OLLAADDO.",
            "OOGGGGGGOO",
            "OAAGGAADDO",
            ".OAAADDDO.",
            "..OADDDO..",
            "...ODDO...",
            "....OO...."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF211710;
            case 'L' -> 0xFFF7C96E;
            case 'A' -> 0xFFD98F2B;
            case 'D' -> 0xFF9E5A14;
            case 'G' -> 0xFFFFF2C4;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderHitIcon() {
        return renderSprite(new String[]{
            "....OO....",
            ".O..OY..O.",
            "..OOYYOO..",
            "..OYGGYO..",
            "OOYGGGGYOO",
            "OOYGGGGYOO",
            "..OYGGYO..",
            "..OOYYOO..",
            ".O..OY..O.",
            "....OO...."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF14291A;
            case 'Y' -> 0xFFF7D55E;
            case 'G' -> 0xFF2BB552;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderMissIcon() {
        return renderSprite(new String[]{
            "OO......OO",
            "OLO....OLO",
            ".OLO..OLO.",
            "..OLRRLO..",
            "...ORRO...",
            "...ORRO...",
            "..ORLLRO..",
            ".ORO..ORO.",
            "ORO....ORO",
            "OO......OO"
        }, ch -> switch (ch) {
            case 'O' -> 0xFF210B0C;
            case 'L' -> 0xFFFF5959;
            case 'R' -> 0xFFD12626;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderInjuryIcon() {
        return renderSprite(new String[]{
            ".OOO..OOO.",
            "OPLROORPRO",
            "OLRROORRDD",
            "ORRROORRDD",
            "ORRRORRRDO",
            ".ORROORDO.",
            "..ORORDO..",
            "...ORDO...",
            "....OO....",
            ".........."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF240A0C;
            case 'P' -> 0xFFFFBABA;
            case 'L' -> 0xFFFF6666;
            case 'R' -> 0xFFE01F29;
            case 'D' -> 0xFF941118;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderShieldIcon() {
        return renderSprite(new String[]{
            ".OOOOOOOO.",
            "OLLSSSSSSO",
            "OLSSSSSDDO",
            "OLSSGGSDDO",
            "OLSSGGSDDO",
            "OSSSSSDDDO",
            ".OSSSSDDDO",
            "..OSSDDDO.",
            "...ODDD...",
            "....OO...."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF151C24;
            case 'L' -> 0xFFA5C8E8;
            case 'S' -> 0xFF5D89B3;
            case 'D' -> 0xFF39597A;
            case 'G' -> 0xFFF0C965;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderArrowIcon() {
        return renderSprite(new String[]{
            "....OO...",
            "....OAO..",
            "OOOOOAAO.",
            "OAAAAAAAO",
            "OOOOOAAO.",
            "....OAO..",
            "....OO..."
        }, ch -> switch (ch) {
            case 'O' -> 0xFF281F19;
            case 'A' -> 0xFFD4A13D;
            default -> 0x00000000;
        });
    }

    @FunctionalInterface
    private interface ColorMapper {
        int map(char ch);
    }

    private static @NotNull BufferedImage renderSprite(@NotNull String[] rows, @NotNull ColorMapper mapper) {
        int h = rows.length;
        int w = rows[0].length();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            String row = rows[y];
            for (int x = 0; x < w; x++) {
                int argb = mapper.map(row.charAt(x));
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
            throw new UncheckedIOException("Failed to encode receipt GUI PNG", e);
        }
    }
}
