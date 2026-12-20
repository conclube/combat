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
import java.util.List;
import java.util.function.Consumer;

/**
 * Contributes the custom pixel-art Forged Obsidian &amp; Burnished Bronze tactical battle-log
 * textures and bitmap font glyphs ({@code combat:log}) used to render the paginated Chronological
 * Combat Log inside a native Paper {@code Dialog}.
 * <p>
 * Layout fits {@code 14} crisp {@code 14px}-tall entries per page inside a compact {@code 312x251}
 * dark-slate architectural chronicle frame (split cleanly into two {@code 156x251} halves so it
 * fits natively inside Minecraft's {@code 256x256} {@code FontTexture} atlas without any vertical
 * split). Navigation controls ({@code < Prev} / {@code Next >}) sit directly inside the top header
 * bar so they never scroll out of view on page turns even on compact windows.
 */
public final class CombatLogGuiContributor implements Consumer<ResourcePack> {

    public static final Key LOG_FONT = Key.key("combat", "log");

    // 2-half Forged Obsidian chronicle backdrop (312x251 total, drawn raw on Line 0 with zero vertical seam)
    public static final String PANEL_L_GLYPH = "\uE310";          // 156x251 left half
    public static final String PANEL_R_GLYPH = "\uE311";          // 156x251 right half

    // Tactical icons & interactive chrome (palette-compatible with text.vsh sentinel r=246)
    public static final String CREST_GLYPH = "\uE314";            // 12x12 crossed-blades obsidian crest
    public static final String MERGE_GLYPH = "\uE315";            // 10x10 gilded branching merge icon
    public static final String SWORDS_GLYPH = "\uE316";           // 10x10 crossed steel swords icon
    public static final String VOTE_GLYPH = "\uE317";             // 10x10 brass-and-wax vote emblem
    public static final String MERGE_RIBBON_L_GLYPH = "\uE318";   // 144x13 left half of gilded portal banner
    public static final String MERGE_RIBBON_R_GLYPH = "\uE319";   // 144x13 right half of gilded portal banner
    public static final String BTN_ACTIVE_GLYPH = "\uE31A";       // 52x16 beveled gunmetal-brass header nav button
    public static final String BTN_DISABLED_GLYPH = "\uE31B";     // 52x16 recessed disabled header nav button

    // Continuous invisible hover/click hitbox glyphs (alpha = 1/255, discarded in text.fsh)
    public static final String HITBOX_BTN_GLYPH = "\uE31C";       // 52x16 full header nav button click zone
    public static final String ANCHOR_GLYPH = "\uE31D";           // 1x9 row edge anchor (advance = 2)

    // Sub-line vertical offsets supported for 14px entries mapped onto Minecraft's 9px Dialog line grid
    public static final int MIN_ROW_OFFSET = -4;
    public static final int MAX_ROW_OFFSET = 4;
    private static final int ROW_OFFSET_COUNT = MAX_ROW_OFFSET - MIN_ROW_OFFSET + 1; // 9 offsets (-4..+4)
    private static final int ROW_HITBOX_BASE_CHAR = 0xE370;       // 9 x (143x14) hitboxes, ascent = 7 - offset
    private static final int HEAD_BORDER_BASE_CHAR = 0xE380;      // 9 x (10x10) 4-corner gradient borders, ascent = 5 - offset

    // Exact pixel geometry inside the 27-line (314px wide, 251px tall) PlainMessage dialog canvas
    public static final int DIALOG_LINES = 27;
    public static final int ROW_WIDTH = 314;                      // x in [0..314)
    public static final int PANEL_WIDTH = 312;                    // drawn at x = 1..313 (peak 314 == ROW_WIDTH)
    public static final int PANEL_HALF_WIDTH = 156;
    public static final int PANEL_HEIGHT = 251;                   // 27 * 9 + 8 = 251px (1:1 FocusableTextWidget)
    public static final int PANEL_ASCENT = 11;                    // top = line0Y + 7 - 11 = line0Y - 4 (widget top)
    public static final int PANEL_X = 1;
    public static final int BODY_WIDTH = 308;                     // body panelX = 0..307, soft shadow = 308..311
    public static final int PANEL_CENTER_X = PANEL_X + BODY_WIDTH / 2; // 155 (exact visual center of frame)
    public static final int INTERIOR_WIDTH = 288;                 // panelX = 10..297 -> symmetric 10px side frames
    public static final int INTERIOR_LEFT_X = PANEL_X + 10;       // 11
    public static final int INTERIOR_RIGHT_X = INTERIOR_LEFT_X + INTERIOR_WIDTH; // 299

    public static final int LIST_TOP_PANEL_Y = 43;
    public static final int ENTRY_HEIGHT = 14;
    public static final int ENTRIES_PER_PAGE = 14;                // 14 * 14 = 196px (panelY = 43..239)

    public static final int CREST_WIDTH = 12;
    public static final int ICON_WIDTH = 10;
    public static final int MERGE_RIBBON_HALF_WIDTH = 144;
    public static final int ROW_HITBOX_HALF_WIDTH = 143;          // BitmapProvider advance = 144 -> 2x144 = 288px seamless
    public static final int BTN_WIDTH = 52;
    public static final int BTN_HEIGHT = 16;

    private static final Key PANEL_L_TEX = Key.key("combat", "font/log_panel_l.png");
    private static final Key PANEL_R_TEX = Key.key("combat", "font/log_panel_r.png");
    private static final Key CREST_TEX = Key.key("combat", "font/log_crest.png");
    private static final Key MERGE_TEX = Key.key("combat", "font/log_merge.png");
    private static final Key SWORDS_TEX = Key.key("combat", "font/log_swords.png");
    private static final Key VOTE_TEX = Key.key("combat", "font/log_vote.png");
    private static final Key MERGE_RIBBON_L_TEX = Key.key("combat", "font/log_merge_ribbon_l.png");
    private static final Key MERGE_RIBBON_R_TEX = Key.key("combat", "font/log_merge_ribbon_r.png");
    private static final Key BTN_ACTIVE_TEX = Key.key("combat", "font/log_btn_active.png");
    private static final Key BTN_DISABLED_TEX = Key.key("combat", "font/log_btn_disabled.png");
    private static final Key HITBOX_ROW_TEX = Key.key("combat", "font/log_hit_143x14.png");
    private static final Key HITBOX_BTN_TEX = Key.key("combat", "font/log_hit_52x16.png");
    private static final Key ANCHOR_TEX = Key.key("combat", "font/log_anchor_1.png");
    private static final Key HEAD_BORDER_TEX = Key.key("combat", "font/log_head_border.png");

    private static final BufferedImage FULL_PANEL = renderLogPanel();
    private static final byte[] PANEL_L_PNG = toPng(crop(FULL_PANEL, 0, 0, PANEL_HALF_WIDTH, PANEL_HEIGHT));
    private static final byte[] PANEL_R_PNG = toPng(crop(FULL_PANEL, PANEL_HALF_WIDTH, 0, PANEL_HALF_WIDTH, PANEL_HEIGHT));
    private static final byte[] CREST_PNG = toPng(renderCrestIcon());
    private static final byte[] MERGE_PNG = toPng(renderMergeIcon());
    private static final byte[] SWORDS_PNG = toPng(renderSwordsIcon());
    private static final byte[] VOTE_PNG = toPng(renderVoteIcon());
    private static final BufferedImage FULL_MERGE_RIBBON = renderMergeRibbon();
    private static final byte[] MERGE_RIBBON_L_PNG = toPng(crop(FULL_MERGE_RIBBON, 0, 0, MERGE_RIBBON_HALF_WIDTH, 13));
    private static final byte[] MERGE_RIBBON_R_PNG = toPng(crop(FULL_MERGE_RIBBON, MERGE_RIBBON_HALF_WIDTH, 0, MERGE_RIBBON_HALF_WIDTH, 13));
    private static final byte[] BTN_ACTIVE_PNG = toPng(renderNavButton(true));
    private static final byte[] BTN_DISABLED_PNG = toPng(renderNavButton(false));
    private static final byte[] HITBOX_ROW_PNG = toPng(renderInvisibleHitbox(ROW_HITBOX_HALF_WIDTH, ENTRY_HEIGHT));
    private static final byte[] HITBOX_BTN_PNG = toPng(renderInvisibleHitbox(BTN_WIDTH, BTN_HEIGHT));
    private static final byte[] ANCHOR_PNG = toPng(renderInvisibleHitbox(1, 9));
    private static final byte[] HEAD_BORDER_PNG = toPng(renderGradientBorder(10));

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        resourcePack.texture(Texture.texture(PANEL_L_TEX, Writable.bytes(PANEL_L_PNG)));
        resourcePack.texture(Texture.texture(PANEL_R_TEX, Writable.bytes(PANEL_R_PNG)));
        resourcePack.texture(Texture.texture(CREST_TEX, Writable.bytes(CREST_PNG)));
        resourcePack.texture(Texture.texture(MERGE_TEX, Writable.bytes(MERGE_PNG)));
        resourcePack.texture(Texture.texture(SWORDS_TEX, Writable.bytes(SWORDS_PNG)));
        resourcePack.texture(Texture.texture(VOTE_TEX, Writable.bytes(VOTE_PNG)));
        resourcePack.texture(Texture.texture(MERGE_RIBBON_L_TEX, Writable.bytes(MERGE_RIBBON_L_PNG)));
        resourcePack.texture(Texture.texture(MERGE_RIBBON_R_TEX, Writable.bytes(MERGE_RIBBON_R_PNG)));
        resourcePack.texture(Texture.texture(BTN_ACTIVE_TEX, Writable.bytes(BTN_ACTIVE_PNG)));
        resourcePack.texture(Texture.texture(BTN_DISABLED_TEX, Writable.bytes(BTN_DISABLED_PNG)));
        resourcePack.texture(Texture.texture(HITBOX_ROW_TEX, Writable.bytes(HITBOX_ROW_PNG)));
        resourcePack.texture(Texture.texture(HITBOX_BTN_TEX, Writable.bytes(HITBOX_BTN_PNG)));
        resourcePack.texture(Texture.texture(ANCHOR_TEX, Writable.bytes(ANCHOR_PNG)));
        resourcePack.texture(Texture.texture(HEAD_BORDER_TEX, Writable.bytes(HEAD_BORDER_PNG)));

        List<FontProvider> providers = new ArrayList<>();
        providers.add(bitmap(PANEL_L_TEX, PANEL_HEIGHT, PANEL_ASCENT, PANEL_L_GLYPH));
        providers.add(bitmap(PANEL_R_TEX, PANEL_HEIGHT, PANEL_ASCENT, PANEL_R_GLYPH));
        providers.add(bitmap(CREST_TEX, 12, 9, CREST_GLYPH));
        providers.add(bitmap(MERGE_TEX, 10, 8, MERGE_GLYPH));
        providers.add(bitmap(SWORDS_TEX, 10, 8, SWORDS_GLYPH));
        providers.add(bitmap(VOTE_TEX, 10, 8, VOTE_GLYPH));
        providers.add(bitmap(MERGE_RIBBON_L_TEX, 13, 7, MERGE_RIBBON_L_GLYPH));
        providers.add(bitmap(MERGE_RIBBON_R_TEX, 13, 7, MERGE_RIBBON_R_GLYPH));
        providers.add(bitmap(BTN_ACTIVE_TEX, BTN_HEIGHT, 7, BTN_ACTIVE_GLYPH));
        providers.add(bitmap(BTN_DISABLED_TEX, BTN_HEIGHT, 7, BTN_DISABLED_GLYPH));
        // Header button hitbox sits at dy=-3 relative to Line 1 (panelY=10..26 -> top = lineY + 7 - 10 = lineY - 3)
        providers.add(bitmap(HITBOX_BTN_TEX, BTN_HEIGHT, 10, HITBOX_BTN_GLYPH));
        providers.add(bitmap(ANCHOR_TEX, 9, 7, ANCHOR_GLYPH));

        // 9 exact-height 143x14 row hitboxes (ascent = 7 - offset -> top = lineY + offset, bottom = lineY + offset + 14)
        // and 9 exact-height 10x10 4-corner gradient head borders (ascent = 5 - offset -> top = lineY + offset + 2)
        for (int i = 0; i < ROW_OFFSET_COUNT; i++) {
            int offset = MIN_ROW_OFFSET + i;
            providers.add(bitmap(HITBOX_ROW_TEX, ENTRY_HEIGHT, 7 - offset, rowHitboxGlyph(offset)));
            providers.add(bitmap(HEAD_BORDER_TEX, 10, 5 - offset, headBorderGlyph(offset)));
        }

        resourcePack.font(Font.font(LOG_FONT, providers));
    }

    public static @NotNull String rowHitboxGlyph(int offset) {
        if (offset < MIN_ROW_OFFSET || offset > MAX_ROW_OFFSET) {
            throw new IllegalArgumentException("Row offset out of range [-4..+4]: " + offset);
        }
        return String.valueOf((char) (ROW_HITBOX_BASE_CHAR + (offset - MIN_ROW_OFFSET)));
    }

    public static @NotNull String headBorderGlyph(int offset) {
        if (offset < MIN_ROW_OFFSET || offset > MAX_ROW_OFFSET) {
            throw new IllegalArgumentException("Head border offset out of range [-4..+4]: " + offset);
        }
        return String.valueOf((char) (HEAD_BORDER_BASE_CHAR + (offset - MIN_ROW_OFFSET)));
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
     * Renders the 312x251 Forged Obsidian &amp; Burnished Bronze tactical battle chronicle window:
     * <ul>
     *     <li>Architectural beveled gunmetal-obsidian outer frame with chamfered corners &amp; brass rivets</li>
     *     <li>y = 4..31: imperial obsidian-crimson header bar housing {@code < Prev}, title/page, and {@code Next >}</li>
     *     <li>y = 32..42: recessed steel column-caption bar (ACTION | TIME) with bronze hairline divider</li>
     *     <li>y = 43..238: 14 crisp 14px alternating dark-slate entry slots with subtle steel left rails</li>
     *     <li>y = 239..246: slim forged-brass bottom trim rail &amp; beveled frame closing cleanly at 251px</li>
     * </ul>
     */
    public static @NotNull BufferedImage renderLogPanel() {
        BufferedImage img = new BufferedImage(PANEL_WIDTH, PANEL_HEIGHT, BufferedImage.TYPE_INT_ARGB);

        final int bodyX0 = 0;
        final int bodyX1 = BODY_WIDTH - 1; // 307
        final int bodyY0 = 0;
        final int bodyY1 = PANEL_HEIGHT - 5; // 246 (leaving 4px soft shadow on y=247..250)

        // Forged obsidian, dark slate, gunmetal, and antique burnished brass palette
        final int colShadow1 = 0x8808070C;
        final int colShadow2 = 0x5208070C;
        final int colShadow3 = 0x2E08070C;
        final int colShadow4 = 0x1C08070C; // >= 0.1 alpha so BitmapProvider keeps exact width 312

        final int colOuter = 0xFF0A090F;
        final int colFrameLight = 0xFF3E384B;
        final int colFrameMid = 0xFF282433;
        final int colFrameDark = 0xFF181520;
        final int colFrameLip = 0xFF100E16;
        final int colFrameInnerEdge = 0xFF342F40;

        final int colBrassBright = 0xFFF3CE74;
        final int colBrass = 0xFFC59642;
        final int colBrassDark = 0xFF735524;

        final int colHeaderTop = 0xFF2B1C27;
        final int colHeaderMid = 0xFF211722;
        final int colHeaderBot = 0xFF18121B;
        final int colHeaderBorder = 0xFF3D2A37;

        final int colColBar = 0xFF13111A;
        final int colColBarBot = 0xFF0E0C14;

        final int colRowEven = 0xFF181621;
        final int colRowEvenTop = 0xFF1B1825;
        final int colRowOdd = 0xFF1F1C2A;
        final int colRowOddTop = 0xFF221F2E;
        final int colRowChannel = 0xFF100E16;
        final int colRowRailEven = 0xFF2F2B3D;
        final int colRowRailOdd = 0xFF383348;

        // Pass 1: 4px layered soft drop shadow (keeps x=311 & y=250 non-transparent for exact bounds)
        for (int y = 0; y < PANEL_HEIGHT; y++) {
            for (int x = 0; x < PANEL_WIDTH; x++) {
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

        // Pass 2: Chamfered beveled dark-gunmetal iron outer casing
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

        // Pass 3: Recessed inner viewport cavity (x = 4..303, y = 4..242)
        final int innerX0 = 4;
        final int innerX1 = bodyX1 - 4; // 303
        final int innerY0 = 4;
        final int innerY1 = bodyY1 - 4; // 242

        // 1px dark inset lip around the entire interior cavity
        for (int x = innerX0 - 1; x <= innerX1 + 1; x++) {
            img.setRGB(x, innerY0 - 1, colFrameLip);
            img.setRGB(x, innerY1 + 1, colFrameInnerEdge);
        }
        for (int y = innerY0 - 1; y <= innerY1 + 1; y++) {
            img.setRGB(innerX0 - 1, y, colFrameLip);
            img.setRGB(innerX1 + 1, y, colFrameInnerEdge);
        }

        // Pass 4: Imperial Obsidian-Crimson Header & Pagination Bar (y = 4..31)
        for (int y = 4; y <= 31; y++) {
            int rowCol;
            if (y <= 11) {
                rowCol = colHeaderTop;
            } else if (y <= 24) {
                rowCol = colHeaderMid;
            } else {
                rowCol = colHeaderBot;
            }
            for (int x = innerX0; x <= innerX1; x++) {
                int c = rowCol;
                if (y > 5 && y < 30 && ((x + y) % 12 == 0)) {
                    c = blend(rowCol, colHeaderBorder, 0.28f);
                }
                img.setRGB(x, y, c);
            }
        }
        for (int x = innerX0 + 1; x <= innerX1 - 1; x++) {
            img.setRGB(x, 4, colBrassDark);
            img.setRGB(x, 5, colHeaderBorder);
            img.setRGB(x, 30, colBrassDark);
            img.setRGB(x, 31, colOuter);
        }
        for (int x = 66; x <= BODY_WIDTH - 67; x++) {
            img.setRGB(x, 4, colBrass);
            img.setRGB(x, 30, colBrass);
        }
        for (int x = 112; x <= BODY_WIDTH - 113; x++) {
            img.setRGB(x, 4, colBrassBright);
        }

        // Pass 5: Column Caption Strip (y = 32..42)
        for (int y = 32; y <= 41; y++) {
            for (int x = innerX0; x <= innerX1; x++) {
                img.setRGB(x, y, y == 32 ? colColBarBot : colColBar);
            }
        }
        for (int x = innerX0; x <= innerX1; x++) {
            boolean edgeFade = (x < innerX0 + 10 || x > innerX1 - 10);
            img.setRGB(x, 42, edgeFade ? colFrameMid : colBrassDark);
        }
        img.setRGB(innerX0 + 10, 42, colBrass);
        img.setRGB(innerX1 - 10, 42, colBrass);

        // Pass 6: 14 Alternating Dark-Slate Entry Rows (y = 43..238, 14px each)
        final int wellX0 = 10;
        final int wellX1 = 297; // exact 288px interior width
        for (int row = 0; row < ENTRIES_PER_PAGE; row++) {
            int ry0 = LIST_TOP_PANEL_Y + row * ENTRY_HEIGHT;
            int ry1 = ry0 + ENTRY_HEIGHT - 1; // ry0 + 13 = channel divider
            boolean even = (row % 2 == 0);
            int fill = even ? colRowEven : colRowOdd;
            int fillTop = even ? colRowEvenTop : colRowOddTop;
            int rail = even ? colRowRailEven : colRowRailOdd;

            for (int y = ry0; y <= ry1; y++) {
                for (int x = innerX0; x <= innerX1; x++) {
                    if (x < wellX0 || x > wellX1) {
                        img.setRGB(x, y, colColBarBot);
                    } else if (y == ry1) {
                        img.setRGB(x, y, colRowChannel);
                    } else if (x == wellX0 || x == wellX0 + 1) {
                        img.setRGB(x, y, (y == ry0 || y == ry1 - 1) ? colRowChannel : rail);
                    } else if (y == ry0) {
                        img.setRGB(x, y, fillTop);
                    } else {
                        img.setRGB(x, y, fill);
                    }
                }
            }
        }

        // Pass 7: Slim Forged-Brass Bottom Trim Bar (y = 239..242)
        for (int y = 239; y <= innerY1; y++) {
            for (int x = innerX0; x <= innerX1; x++) {
                img.setRGB(x, y, y == 239 ? colColBar : colColBarBot);
            }
        }
        for (int x = innerX0 + 10; x <= innerX1 - 10; x++) {
            img.setRGB(x, 240, colBrassDark);
        }
        for (int x = 96; x <= BODY_WIDTH - 97; x++) {
            img.setRGB(x, 240, colBrass);
        }
        drawDiamond(img, BODY_WIDTH / 2, 240, colBrass, colBrassBright);

        // Pass 8: Gilded Burnished-Brass Corner Brackets & Rivets on the outer frame
        drawCornerBracket(img, bodyX0 + 1, bodyY0 + 1, 1, 1, colBrassBright, colBrass, colBrassDark);
        drawCornerBracket(img, bodyX1 - 1, bodyY0 + 1, -1, 1, colBrassBright, colBrass, colBrassDark);
        drawCornerBracket(img, bodyX0 + 1, bodyY1 - 1, 1, -1, colBrass, colBrass, colBrassDark);
        drawCornerBracket(img, bodyX1 - 1, bodyY1 - 1, -1, -1, colBrass, colBrass, colBrassDark);

        drawRivet(img, 2, 31, colBrass, colBrassDark);
        drawRivet(img, bodyX1 - 2, 31, colBrass, colBrassDark);
        drawRivet(img, 2, 239, colBrass, colBrassDark);
        drawRivet(img, bodyX1 - 2, 239, colBrass, colBrassDark);

        return img;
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

    /**
     * Renders the 288x13 gilded dark-amber tactical banner for clickable {@code Combat zone merged #<id>} rows.
     */
    private static @NotNull BufferedImage renderMergeRibbon() {
        BufferedImage img = new BufferedImage(INTERIOR_WIDTH, 13, BufferedImage.TYPE_INT_ARGB);
        final int colAccentBright = 0xFFF5CA5C;
        final int colAccent = 0xFFD19B36;
        final int colBorderTop = 0xFF8C6929;
        final int colBorderBot = 0xFF5A4219;
        final int colFillTop = 0xFF332618;
        final int colFill = 0xFF291F14;
        final int colFillBot = 0xFF211810;

        for (int y = 0; y < 13; y++) {
            for (int x = 0; x < INTERIOR_WIDTH; x++) {
                if (x == 0) {
                    img.setRGB(x, y, (y == 0 || y == 12) ? colBorderTop : colAccentBright);
                } else if (x == 1) {
                    img.setRGB(x, y, (y == 0 || y == 12) ? colBorderTop : colAccent);
                } else if (y == 0) {
                    img.setRGB(x, y, colBorderTop);
                } else if (y == 12 || x == INTERIOR_WIDTH - 1) {
                    img.setRGB(x, y, colBorderBot);
                } else if (y == 1) {
                    img.setRGB(x, y, colFillTop);
                } else if (y == 11) {
                    img.setRGB(x, y, colFillBot);
                } else {
                    img.setRGB(x, y, colFill);
                }
            }
        }
        return img;
    }

    /**
     * Renders a 52x16 beveled gunmetal-and-brass navigation button matching the dark chronicle header.
     */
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

    private static @NotNull BufferedImage renderCrestIcon() {
        String[] art = {
            "KK........KK",
            "KSK.GGGG.KSK",
            ".KSGRRRRGKS.",
            "..KGRSSRGK..",
            "..KGRSSRGK..",
            "..KGRRRRGK..",
            "..KGRGGRGK..",
            ".KGGKRRKGGK.",
            "KGGK.KK.KGGK",
            ".KK..KG..KK.",
            ".....KK.....",
            "............"
        };
        return renderPixelArt(art, ch -> switch (ch) {
            case 'K' -> 0xFF0A090F;
            case 'S' -> 0xFFE2ECF5;
            case 'G' -> 0xFFF3CE74;
            case 'R' -> 0xFF9E2634;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderMergeIcon() {
        String[] art = {
            ".KK....KK.",
            "KGGK..KGGK",
            "KGBK..KGBK",
            ".KKGKKGKK.",
            "...KGGK...",
            "...KGBK...",
            "..KGGGGK..",
            "...KGGK...",
            "....KK....",
            ".........."
        };
        return renderPixelArt(art, ch -> switch (ch) {
            case 'K' -> 0xFF0B0A10;
            case 'G' -> 0xFFF5CA5C;
            case 'B' -> 0xFFC78F2E;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderSwordsIcon() {
        String[] art = {
            "KK......KK",
            "KSK....KSK",
            ".KSK..KSK.",
            "..KSKKSK..",
            "...KSSK...",
            "..KSKKSK..",
            ".KGK..KGK.",
            "KGGK..KGGK",
            ".KK....KK.",
            ".........."
        };
        return renderPixelArt(art, ch -> switch (ch) {
            case 'K' -> 0xFF0B0A10;
            case 'S' -> 0xFFE2ECF5;
            case 'G' -> 0xFFF3CE74;
            default -> 0x00000000;
        });
    }

    private static @NotNull BufferedImage renderVoteIcon() {
        String[] art = {
            ".KKKKKKKK.",
            "KGGGGGGGGK",
            "KSSWWWWSSK",
            "KSWWPPWWSK",
            "KSWWWRWWSK",
            "KSWWRRRWSK",
            "KSWWWRWWSK",
            "KSSWWWWSSK",
            "KGGGGGGGGK",
            ".KKKKKKKK."
        };
        return renderPixelArt(art, ch -> switch (ch) {
            case 'K' -> 0xFF0B0A10;
            case 'G' -> 0xFFD9A84C;
            case 'S' -> 0xFFC5B9A5;
            case 'W' -> 0xFFF4ECE0;
            case 'P' -> 0xFF9A8E7E;
            case 'R' -> 0xFFD93B48;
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
            throw new UncheckedIOException("Failed to encode combat log PNG", e);
        }
    }
}
