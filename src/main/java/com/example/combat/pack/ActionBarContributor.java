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
 * Contributes the custom pixel-art Forged Obsidian &amp; Burnished Brass textures and bitmap font
 * ({@code combat:actionbar}) for the 60 Hz bottom-anchored tactical Combat Action Bar:
 * <ul>
 *     <li><b>Split 2-Row Action Dock</b> ({@code 296x74}, split into two {@code 148x74} halves):
 *     Left {@code 7x2} = 14 Combat Action sockets (paginates cleanly to 20, 30, 40+ actions via
 *     left/right brass rails), ornate vertical bronze divider, and Right {@code 3x2} = 6 Tactical
 *     Utility sockets.</li>
 *     <li><b>Floating Hover Tooltip Card</b> ({@code 196x64}) rendered directly above the dock.</li>
 *     <li><b>Hand-crafted {@code 16x16} RPG Pixel-Art Action Icons</b> for every combat &amp; utility
 *     action (Punch, Skip Turn, Leave, Vote Surrender, Vote Rule, Votings, Participants, Combat Log,
 *     plus fallback Emblem icon for future abilities).</li>
 *     <li><b>Interactive Overlays &amp; Cursors</b>: {@code 24x24} hover glow frame, {@code 10x14}
 *     page chevrons, {@code 9x9} close button, {@code 7x7} live notification badge pip, and crisp
 *     {@code 12x12} ivory/gold pointer &amp; clickable hand cursors.</li>
 * </ul>
 */
public final class ActionBarContributor implements Consumer<ResourcePack> {

    public static final Key ACTIONBAR_FONT = Key.key("combat", "actionbar");

    // -------------------------------------------------------------------------
    // Shader sentinel channels decoded by assets/minecraft/shaders/core/text.vsh
    // -------------------------------------------------------------------------

    /** Bottom-anchored 60 Hz bitmap sprite sentinel: g = distFromBottom (0..255), b = (tintMode << 5) | heightId. */
    public static final int SPRITE_SENTINEL_R = 230;
    /** Bottom-anchored 60 Hz minecraft:default text & 8x8 head sentinel: g = distFromBottom (0..255), b = palette/flow. */
    public static final int TEXT_SENTINEL_R = 231;
    /** Bottom-anchored 60 Hz 1024x512 cursor sentinel base: r in [211..218] encodes xHi (2 bits) + yHi (1 bit). */
    public static final int CURSOR_SENTINEL_BASE_R = 211;
    /** Non-clickable vanilla hotbar frame, 2D/3D item sprites, and durability bar sentinel. */
    public static final int HOTBAR_SENTINEL_R = 219;

    // Hotbar slot codes for c.g in r == 219 (matches text.vsh)
    public static final int HOTBAR_SLOT_OFFHAND_LEFT = 9;
    public static final int HOTBAR_SLOT_OFFHAND_RIGHT = 10;
    public static final int HOTBAR_FRAME_MAIN = 11;
    public static final int HOTBAR_FRAME_SELECTION = 12;
    public static final int HOTBAR_FRAME_OFFHAND_LEFT = 13;
    public static final int HOTBAR_FRAME_OFFHAND_RIGHT = 14;
    public static final int HOTBAR_DURABILITY_BG_BASE = 16;   // 16..26 (slot 0..10)
    public static final int HOTBAR_DURABILITY_FILL_BASE = 32; // 32..42 (slot 0..10)

    // Height presets for r == 230 (matches text.vsh)
    public static final int HEIGHT_DOCK = 0;        // 68 px
    public static final int HEIGHT_TOOLTIP = 1;     // 64 px
    public static final int HEIGHT_SLOT_FRAME = 2;  // 22 px
    public static final int HEIGHT_ICON = 3;        // 16 px
    public static final int HEIGHT_CHEVRON = 4;     // 14 px
    public static final int HEIGHT_CLOSE = 5;       //  9 px
    public static final int HEIGHT_PIP = 6;         //  7 px

    // Tint modes for r == 230 (matches text.vsh)
    public static final int TINT_NORMAL = 0;
    public static final int TINT_DIMMED = 1;
    public static final int TINT_HOVER_LIFT = 2;
    public static final int TINT_PULSE_GOLD = 3;
    public static final int TINT_PULSE_RED = 4;
    public static final int TINT_PULSE_AQUA = 5;

    // -------------------------------------------------------------------------
    // Exact Bottom-Anchored Layout Geometry (origin = (centerX, guiScaledHeight))
    //   Vanilla Hotbar + Offhand occupies distFromBottom in [0 .. 24)
    //   Redesigned 280x68 Action Dock sits right above at distFromBottom in [29 .. 97)
    // -------------------------------------------------------------------------

    public static final int DOCK_HALF_W = 140;
    public static final int DOCK_WIDTH = 280;          // relX in [-140 .. +140)
    public static final int DOCK_HEIGHT = 68;
    public static final int DOCK_BOTTOM_MARGIN = 29;   // 5px breathing gap above vanilla offhand (24px) / 7px above hotbar (22px)
    public static final int DOCK_TOP_DIST = DOCK_BOTTOM_MARGIN + DOCK_HEIGHT; // 97 px from bottom

    public static final int SLOT_SIZE = 22;
    public static final int SLOT_GAP = 2;
    public static final int SLOT_PITCH = SLOT_SIZE + SLOT_GAP; // 24 px
    public static final int ICON_SIZE = 16;
    public static final int ICON_INSET = 3;            // (22 - 16) / 2

    public static final int COMBAT_COLS = 7;
    public static final int COMBAT_ROWS = 2;
    public static final int COMBAT_SLOTS_PER_PAGE = COMBAT_COLS * COMBAT_ROWS; // 14

    public static final int UTILITY_COLS = 3;
    public static final int UTILITY_ROWS = 2;
    public static final int UTILITY_SLOTS_PER_PAGE = UTILITY_COLS * UTILITY_ROWS; // 6

    // Horizontal slot origins relative to centerX (100% symmetric: 18px left rail + 166px combat + 8px divider + 70px utility + 18px right rail = 280px)
    public static final int COMBAT_GRID_LEFT_X = -122; // cols 0..6 -> [-122 .. +44)
    public static final int DIVIDER_LEFT_X = 44;       // 8px wide ornate divider [+44 .. +52)
    public static final int UTILITY_GRID_LEFT_X = 52;  // cols 0..2 -> [+52 .. +122)

    // Vertical slot top distances upward from guiScaledHeight (row 0 = top row, row 1 = bottom row)
    public static final int ROW0_TOP_DIST = DOCK_TOP_DIST - 16; // 81 (occupies [59 .. 81))
    public static final int ROW1_TOP_DIST = DOCK_TOP_DIST - 40; // 57 (occupies [35 .. 57))

    // Left / Right pagination rail chevron boxes (10x14), centered vertically on the 2-row socket bay [35..81)
    public static final int CHEVRON_W = 10;
    public static final int CHEVRON_H = 14;
    public static final int PREV_CHEVRON_X = -136;     // [-136 .. -126)
    public static final int NEXT_CHEVRON_X = 126;      // [+126 .. +136)
    public static final int CHEVRON_TOP_DIST = 65;     // [51 .. 65)

    // Header close button (9x9)
    public static final int CLOSE_BTN_SIZE = 9;
    public static final int CLOSE_BTN_X = 127;         // [+127 .. +136)
    public static final int CLOSE_BTN_TOP_DIST = 94;   // [85 .. 94), centered inside header band

    // Floating Hover Tooltip Card (196x64), sits 4px above dock top
    public static final int TOOLTIP_WIDTH = 196;
    public static final int TOOLTIP_HEIGHT = 64;
    public static final int TOOLTIP_TOP_DIST = DOCK_TOP_DIST + 4 + TOOLTIP_HEIGHT; // 165 ([101 .. 165))

    // Notification badge pip (7x7)
    public static final int PIP_SIZE = 7;

    // 12x12 Virtual Cursor Sprites
    public static final int CURSOR_SIZE = 12;

    // -------------------------------------------------------------------------
    // Bitmap Glyph Codepoints (combat:actionbar font, Private Use Area U+E450..U+E47F)
    // -------------------------------------------------------------------------

    public static final String DOCK_LEFT_GLYPH = "\uE450";       // 140x68 left half of dock
    public static final String DOCK_RIGHT_GLYPH = "\uE451";      // 140x68 right half of dock
    public static final String TOOLTIP_CARD_GLYPH = "\uE452";    // 196x64 floating tooltip card
    public static final String SLOT_HOVER_GLYPH = "\uE453";      // 22x22 bright hover frame overlay
    public static final String CHEVRON_PREV_GLYPH = "\uE454";    // 10x14 left page chevron
    public static final String CHEVRON_NEXT_GLYPH = "\uE455";    // 10x14 right page chevron
    public static final String CLOSE_BTN_GLYPH = "\uE456";       // 9x9 close X button
    public static final String BADGE_PIP_GLYPH = "\uE457";       // 7x7 active notification pip
    public static final String CURSOR_ARROW_GLYPH = "\uE458";    // 12x12 ivory-gold arrow pointer
    public static final String CURSOR_HAND_GLYPH = "\uE459";     // 12x12 lit clickable pointer
    public static final String ITEM_SHIELD_GLYPH = "\uE45A";     // 16x16 vanilla-style shield icon for hotbar
    public static final String WHITE_PX_GLYPH = "\uE45B";        // 2x2 white pixel stretched for durability bars

    // Hand-crafted 16x16 Action Icons (U+E460 .. U+E469)
    public static final String ICON_PUNCH_GLYPH = "\uE460";
    public static final String ICON_SKIP_GLYPH = "\uE461";
    public static final String ICON_LEAVE_GLYPH = "\uE462";
    public static final String ICON_SURRENDER_GLYPH = "\uE463";
    public static final String ICON_RULE_GLYPH = "\uE464";
    public static final String ICON_VOTINGS_GLYPH = "\uE465";
    public static final String ICON_PARTICIPANTS_GLYPH = "\uE466";
    public static final String ICON_COMBAT_LOG_GLYPH = "\uE467";
    public static final String ICON_GENERIC_GLYPH = "\uE468";
    public static final String ICON_INSPECT_GLYPH = "\uE469";

    // Palette constants (Forged Obsidian & Burnished Brass matching Participants & Condition Inspector)
    private static final int C_TRANS = 0x00000000;
    private static final int C_INK = 0xFF0A0910;
    private static final int C_OBSIDIAN_DARK = 0xFF14121E;
    private static final int C_OBSIDIAN_MID = 0xFF1C192A;
    private static final int C_OBSIDIAN_PANEL = 0xFF232034;
    private static final int C_HEADER_BG = 0xFF171423;
    private static final int C_SOCKET_BG = 0xFF100E18;
    private static final int C_SOCKET_INNER = 0xFF161322;
    private static final int C_SOCKET_RIM_TOP = 0xFF09080E;
    private static final int C_SOCKET_RIM_BOT = 0xFF332D46;
    private static final int C_SOCKET_TICK = 0xFF2A253C;
    private static final int C_BRONZE_DARK = 0xFF5A4522;
    private static final int C_BRONZE_MID = 0xFF8C6D38;
    private static final int C_GOLD = 0xFFD9AE54;
    private static final int C_GOLD_BRIGHT = 0xFFF7DC8B;
    private static final int C_IVORY = 0xFFFFF8E4;

    public static @NotNull TextColor encodeSpriteColor(int distFromBottom, int heightPreset, int tintMode) {
        int g = Math.clamp(distFromBottom, 0, 255);
        int b = ((tintMode & 7) << 5) | (heightPreset & 31);
        return TextColor.color(SPRITE_SENTINEL_R, g, b);
    }

    public static @NotNull TextColor encodeTextColor(int distFromBottom, int paletteOrFlow) {
        int g = Math.clamp(distFromBottom, 0, 255);
        int b = Math.clamp(paletteOrFlow, 0, 127);
        return TextColor.color(TEXT_SENTINEL_R, g, b);
    }

    public static @NotNull TextColor encodeCursorColor(int relX, int distFromBottom) {
        int xEnc = Math.clamp(relX + 512, 0, 1023);
        int yEnc = Math.clamp(distFromBottom, 0, 511);
        int r = CURSOR_SENTINEL_BASE_R + ((yEnc >> 8) << 2) + (xEnc >> 8);
        return TextColor.color(r, xEnc & 0xFF, yEnc & 0xFF);
    }

    public static @NotNull TextColor encodeHotbarColor(int slotOrFrameCode, int modeOrPayload) {
        return TextColor.color(
            HOTBAR_SENTINEL_R,
            Math.clamp(slotOrFrameCode, 0, 255),
            Math.clamp(modeOrPayload, 0, 255)
        );
    }

    @Override
    public void accept(@NotNull ResourcePack pack) {
        BufferedImage fullDock = renderFullDock();
        BufferedImage dockLeft = fullDock.getSubimage(0, 0, DOCK_HALF_W, DOCK_HEIGHT);
        BufferedImage dockRight = fullDock.getSubimage(DOCK_HALF_W, 0, DOCK_HALF_W, DOCK_HEIGHT);

        List<FontProvider> providers = new ArrayList<>();
        registerSprite(pack, providers, "actionbar_dock_l", DOCK_LEFT_GLYPH, dockLeft, DOCK_HEIGHT);
        registerSprite(pack, providers, "actionbar_dock_r", DOCK_RIGHT_GLYPH, dockRight, DOCK_HEIGHT);
        registerSprite(pack, providers, "actionbar_tooltip", TOOLTIP_CARD_GLYPH, renderTooltipCard(), TOOLTIP_HEIGHT);
        registerSprite(pack, providers, "actionbar_slot_hover", SLOT_HOVER_GLYPH, renderSlotHoverFrame(), SLOT_SIZE);
        registerSprite(pack, providers, "actionbar_chev_prev", CHEVRON_PREV_GLYPH, renderChevron(true), CHEVRON_H);
        registerSprite(pack, providers, "actionbar_chev_next", CHEVRON_NEXT_GLYPH, renderChevron(false), CHEVRON_H);
        registerSprite(pack, providers, "actionbar_close", CLOSE_BTN_GLYPH, renderCloseButton(), CLOSE_BTN_SIZE);
        registerSprite(pack, providers, "actionbar_pip", BADGE_PIP_GLYPH, renderBadgePip(), PIP_SIZE);
        registerSprite(pack, providers, "actionbar_cursor_arrow", CURSOR_ARROW_GLYPH, renderArrowCursor(false), CURSOR_SIZE);
        registerSprite(pack, providers, "actionbar_cursor_hand", CURSOR_HAND_GLYPH, renderArrowCursor(true), CURSOR_SIZE);
        registerSprite(pack, providers, "actionbar_item_shield", ITEM_SHIELD_GLYPH, renderShieldItemIcon(), 8);
        registerSprite(pack, providers, "actionbar_white_px", WHITE_PX_GLYPH, renderWhitePx(), 8);

        // 16x16 Hand-crafted RPG pixel-art icons
        registerSprite(pack, providers, "actionbar_icon_punch", ICON_PUNCH_GLYPH, renderPunchIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_skip", ICON_SKIP_GLYPH, renderSkipIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_leave", ICON_LEAVE_GLYPH, renderLeaveIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_surrender", ICON_SURRENDER_GLYPH, renderSurrenderIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_rule", ICON_RULE_GLYPH, renderRuleIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_votings", ICON_VOTINGS_GLYPH, renderVotingsIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_participants", ICON_PARTICIPANTS_GLYPH, renderParticipantsIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_log", ICON_COMBAT_LOG_GLYPH, renderCombatLogIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_generic", ICON_GENERIC_GLYPH, renderGenericIcon(), ICON_SIZE);
        registerSprite(pack, providers, "actionbar_icon_inspect", ICON_INSPECT_GLYPH, renderInspectIcon(), ICON_SIZE);

        pack.font(Font.font(ACTIONBAR_FONT, providers));
    }

    private void registerSprite(
        @NotNull ResourcePack pack,
        @NotNull List<FontProvider> providers,
        @NotNull String name,
        @NotNull String glyph,
        @NotNull BufferedImage image,
        int height
    ) {
        // Guarantee BitmapProvider.getActualGlyphWidth() == image.getWidth() -> advance == width + 1
        // Alpha 1/255 is non-zero to BitmapProvider yet discarded by text.fsh (alpha < 0.1).
        int rx = image.getWidth() - 1;
        int ry = image.getHeight() - 1;
        if ((image.getRGB(rx, ry) >>> 24) == 0) {
            image.setRGB(rx, ry, 0x01000000);
        }
        Key texKey = Key.key("combat", "font/" + name + ".png");
        pack.texture(Texture.texture(texKey, Writable.bytes(encodePng(image))));
        providers.add(FontProvider.bitMap()
            .file(texKey)
            .height(height)
            .ascent(7)
            .characters(List.of(glyph))
            .build());
    }

    // -------------------------------------------------------------------------
    // Pixel-Art Panel & Frame Generators
    // -------------------------------------------------------------------------

    private static @NotNull BufferedImage renderFullDock() {
        int w = DOCK_WIDTH;   // 280
        int h = DOCK_HEIGHT;  // 68
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);

        // Sleek sculpted obsidian command console with chamfered corners and tiered lower bronze pedestal
        fillRect(img, 3, 0, w - 6, h, C_INK);
        fillRect(img, 1, 1, w - 2, h - 2, C_INK);
        fillRect(img, 0, 3, w, h - 6, C_INK);
        fillRect(img, 1, 2, w - 2, h - 4, C_BRONZE_DARK);

        // Burnished gold crown & sculpted bevel rails
        fillRect(img, 3, 1, w - 6, 1, C_GOLD);
        fillRect(img, 2, 2, w - 4, 1, C_BRONZE_MID);
        fillRect(img, 1, 3, 1, h - 6, C_BRONZE_MID);
        fillRect(img, w - 2, 3, 1, h - 6, C_BRONZE_DARK);
        fillRect(img, 2, h - 2, w - 4, 1, C_BRONZE_DARK);
        fillRect(img, 3, h - 3, w - 6, 1, C_BRONZE_MID);

        // Tiered brass center-clasp feet along the bottom edge (frames the vanilla 182px hotbar directly underneath)
        int hotbarLeftDockX = DOCK_HALF_W - 91;   // 49
        int hotbarRightDockX = DOCK_HALF_W + 91;  // 231
        fillRect(img, hotbarLeftDockX, h - 2, 182, 1, C_GOLD);
        img.setRGB(hotbarLeftDockX, h - 3, C_GOLD_BRIGHT);
        img.setRGB(hotbarRightDockX - 1, h - 3, C_GOLD_BRIGHT);

        // Obsidian interior chassis
        fillRect(img, 2, 3, w - 4, h - 6, C_OBSIDIAN_MID);
        // Slim Header band (y = 2..13)
        fillRect(img, 3, 2, w - 6, 12, C_HEADER_BG);
        fillRect(img, 3, 14, w - 6, 1, C_BRONZE_DARK);
        fillRect(img, 3, 15, w - 6, 1, C_INK);

        // Recessed inner socket bay (y = 16..63)
        fillRect(img, 16, 16, w - 32, 47, C_OBSIDIAN_DARK);

        // Chamfered gold rivets
        img.setRGB(3, 2, C_GOLD_BRIGHT);
        img.setRGB(w - 4, 2, C_GOLD_BRIGHT);
        img.setRGB(3, h - 3, C_GOLD);
        img.setRGB(w - 4, h - 3, C_GOLD);

        // Side rail inlaid pagination channels (18px wide rails on left/right)
        fillRect(img, 3, 18, 12, 43, C_OBSIDIAN_PANEL);
        fillRect(img, 4, 19, 10, 41, C_OBSIDIAN_DARK);
        fillRect(img, w - 15, 18, 12, 43, C_OBSIDIAN_PANEL);
        fillRect(img, w - 14, 19, 10, 41, C_OBSIDIAN_DARK);
        img.setRGB(8, 21, C_BRONZE_MID);
        img.setRGB(9, 21, C_BRONZE_MID);
        img.setRGB(8, 57, C_BRONZE_MID);
        img.setRGB(9, 57, C_BRONZE_MID);
        img.setRGB(w - 9, 21, C_BRONZE_MID);
        img.setRGB(w - 10, 21, C_BRONZE_MID);
        img.setRGB(w - 9, 57, C_BRONZE_MID);
        img.setRGB(w - 10, 57, C_BRONZE_MID);

        // Draw all 14 Combat Action sockets (7 cols x 2 rows, 22x22 each, 2px gap)
        for (int row = 0; row < COMBAT_ROWS; row++) {
            int sy = 16 + row * SLOT_PITCH; // 16, 40
            for (int col = 0; col < COMBAT_COLS; col++) {
                int sx = (COMBAT_GRID_LEFT_X + DOCK_HALF_W) + col * SLOT_PITCH; // 18 + col*24
                drawSocket(img, sx, sy, false);
            }
        }

        // Ornate Burnished-Brass Vertical Divider between Combat & Utility (x = 184..191)
        int divX = DIVIDER_LEFT_X + DOCK_HALF_W; // 184
        fillRect(img, divX + 2, 16, 4, 46, C_INK);
        fillRect(img, divX + 3, 17, 2, 44, C_BRONZE_DARK);
        fillRect(img, divX + 3, 18, 1, 42, C_BRONZE_MID);
        // Center gold diamond rivet on divider (y = 37..40)
        img.setRGB(divX + 3, 37, C_GOLD);
        img.setRGB(divX + 4, 37, C_GOLD);
        img.setRGB(divX + 2, 38, C_GOLD);
        img.setRGB(divX + 3, 38, C_GOLD_BRIGHT);
        img.setRGB(divX + 4, 38, C_GOLD);
        img.setRGB(divX + 5, 38, C_BRONZE_MID);
        img.setRGB(divX + 3, 39, C_GOLD);
        img.setRGB(divX + 4, 39, C_BRONZE_MID);
        fillRect(img, divX + 2, 16, 4, 2, C_GOLD);
        fillRect(img, divX + 2, 60, 4, 2, C_BRONZE_MID);

        // Draw all 6 Utility sockets (3 cols x 2 rows)
        for (int row = 0; row < UTILITY_ROWS; row++) {
            int sy = 16 + row * SLOT_PITCH; // 16, 40
            for (int col = 0; col < UTILITY_COLS; col++) {
                int sx = (UTILITY_GRID_LEFT_X + DOCK_HALF_W) + col * SLOT_PITCH; // 192 + col*24
                drawSocket(img, sx, sy, true);
            }
        }

        return img;
    }

    private static void drawSocket(@NotNull BufferedImage img, int sx, int sy, boolean utilityTint) {
        int s = SLOT_SIZE; // 24
        // Outer 1px inset border
        fillRect(img, sx, sy, s, s, C_SOCKET_RIM_TOP);
        // Bottom/right bevel highlight for recessed well depth
        fillRect(img, sx + 1, sy + s - 1, s - 1, 1, utilityTint ? 0xFF2E3548 : C_SOCKET_RIM_BOT);
        fillRect(img, sx + s - 1, sy + 1, 1, s - 1, utilityTint ? 0xFF2E3548 : C_SOCKET_RIM_BOT);
        // Inner dark bevel & well
        fillRect(img, sx + 1, sy + 1, s - 2, s - 2, C_SOCKET_BG);
        fillRect(img, sx + 2, sy + 2, s - 4, s - 4, utilityTint ? 0xFF131624 : C_SOCKET_INNER);
        // Subtle 4-corner brass/slate socket brackets inside the well
        int tick = utilityTint ? 0xFF283247 : C_SOCKET_TICK;
        img.setRGB(sx + 2, sy + 2, tick);
        img.setRGB(sx + 3, sy + 2, tick);
        img.setRGB(sx + 2, sy + 3, tick);
        img.setRGB(sx + s - 3, sy + 2, tick);
        img.setRGB(sx + s - 4, sy + 2, tick);
        img.setRGB(sx + s - 3, sy + 3, tick);
        img.setRGB(sx + 2, sy + s - 3, tick);
        img.setRGB(sx + 3, sy + s - 3, tick);
        img.setRGB(sx + 2, sy + s - 4, tick);
        img.setRGB(sx + s - 3, sy + s - 3, tick);
        img.setRGB(sx + s - 4, sy + s - 3, tick);
        img.setRGB(sx + s - 3, sy + s - 4, tick);
    }

    private static @NotNull BufferedImage renderTooltipCard() {
        int w = TOOLTIP_WIDTH;
        int h = TOOLTIP_HEIGHT;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);

        // Translucent-free dark obsidian card with antique gold border
        fillRect(img, 1, 0, w - 2, h, C_INK);
        fillRect(img, 0, 1, w, h - 2, C_INK);
        fillRect(img, 1, 1, w - 2, h - 2, C_BRONZE_DARK);
        fillRect(img, 2, 1, w - 4, 1, C_GOLD);
        fillRect(img, 2, h - 2, w - 4, 1, C_BRONZE_MID);
        fillRect(img, 2, 2, w - 4, h - 4, 0xF0151320);

        // Header tint band
        fillRect(img, 3, 3, w - 6, 15, 0xF81B1829);
        // Carved golden divider line under title (y = 18)
        fillRect(img, 6, 18, w - 12, 1, C_BRONZE_MID);
        fillRect(img, 8, 19, w - 16, 1, C_INK);

        // Subtle bottom footer strip (y = 49..60)
        fillRect(img, 3, 49, w - 6, 1, 0xFF28233A);
        fillRect(img, 3, 50, w - 6, 11, 0xF8110F1B);

        // Corner gold accent pixels
        img.setRGB(2, 2, C_GOLD_BRIGHT);
        img.setRGB(w - 3, 2, C_GOLD_BRIGHT);
        img.setRGB(2, h - 3, C_GOLD);
        img.setRGB(w - 3, h - 3, C_GOLD);
        return img;
    }

    /** White-toned 24x24 hover highlight frame tinted gold/red by text.vsh (TINT_PULSE_GOLD / TINT_PULSE_RED). */
    private static @NotNull BufferedImage renderSlotHoverFrame() {
        int s = SLOT_SIZE; // 24
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        int bright = 0xFFFFFFFF;
        int mid = 0xD8E8E8E8;
        int soft = 0x40FFFFFF;
        // Outer crisp 1px border (leaving extreme 1px corner slightly softened)
        fillRect(img, 1, 0, s - 2, 1, bright);
        fillRect(img, 1, s - 1, s - 2, 1, bright);
        fillRect(img, 0, 1, 1, s - 2, bright);
        fillRect(img, s - 1, 1, 1, s - 2, bright);
        // Reinforced 2px corner brackets
        fillRect(img, 1, 1, 4, 1, mid);
        fillRect(img, 1, 1, 1, 4, mid);
        fillRect(img, s - 5, 1, 4, 1, mid);
        fillRect(img, s - 2, 1, 1, 4, mid);
        fillRect(img, 1, s - 2, 4, 1, mid);
        fillRect(img, 1, s - 5, 1, 4, mid);
        fillRect(img, s - 5, s - 2, 4, 1, mid);
        fillRect(img, s - 2, s - 5, 1, 4, mid);
        // Very subtle interior luminous wash
        fillRect(img, 2, 2, s - 4, s - 4, soft);
        return img;
    }

    private static @NotNull BufferedImage renderChevron(boolean left) {
        BufferedImage img = new BufferedImage(CHEVRON_W, CHEVRON_H, BufferedImage.TYPE_INT_ARGB);
        String[] rows = left ? new String[]{
            "..........",
            ".....KK...",
            "....KGGK..",
            "...KGIGK..",
            "..KGIGK...",
            ".KGIGK....",
            "KGIGK.....",
            "KGIGK.....",
            ".KGIGK....",
            "..KGIGK...",
            "...KGIGK..",
            "....KGGK..",
            ".....KK...",
            ".........."
        } : new String[]{
            "..........",
            "...KK.....",
            "..KGGK....",
            "..KGIGK...",
            "...KGIGK..",
            "....KGIGK.",
            ".....KGIGK",
            ".....KGIGK",
            "....KGIGK.",
            "...KGIGK..",
            "..KGIGK...",
            "..KGGK....",
            "...KK.....",
            ".........."
        };
        paintPattern(img, rows, MapOf('K', C_INK, 'G', C_GOLD, 'I', C_GOLD_BRIGHT));
        return img;
    }

    private static @NotNull BufferedImage renderCloseButton() {
        BufferedImage img = new BufferedImage(CLOSE_BTN_SIZE, CLOSE_BTN_SIZE, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            ".KKKKKKK.",
            "KBBBBBBBK",
            "KBR...RBK",
            "KB.R.R.BK",
            "KB..R..BK",
            "KB.R.R.BK",
            "KBR...RBK",
            "KBBBBBBBK",
            ".KKKKKKK."
        };
        paintPattern(img, rows, MapOf('K', C_INK, 'B', 0xFF2B2238, 'R', 0xFFE66B6B));
        return img;
    }

    private static @NotNull BufferedImage renderBadgePip() {
        BufferedImage img = new BufferedImage(PIP_SIZE, PIP_SIZE, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "..KKK..",
            ".KWWWK.",
            "KWWWWWK",
            "KWWWWWk",
            "KWWWWWK",
            ".KWWWK.",
            "..KKK.."
        };
        paintPattern(img, rows, MapOf('K', C_INK, 'k', C_INK, 'W', 0xFFFFFFFF));
        return img;
    }

    private static @NotNull BufferedImage renderArrowCursor(boolean clickableHighlight) {
        BufferedImage img = new BufferedImage(CURSOR_SIZE, CURSOR_SIZE, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "K...........",
            "KK..........",
            "KWK.........",
            "KWWK........",
            "KWGGK.......",
            "KWGGGK......",
            "KWGGGGK.....",
            "KWGGGGGk....",
            "KWGGKKKK....",
            "KWGK.K......",
            "KK.KGGK.....",
            "....KK......"
        };
        int tip = clickableHighlight ? 0xFFFFFFFF : C_IVORY;
        int body = clickableHighlight ? 0xFFFFE47A : C_GOLD_BRIGHT;
        paintPattern(img, rows, MapOf('K', C_INK, 'k', C_INK, 'W', tip, 'G', body));
        return img;
    }

    // -------------------------------------------------------------------------
    // Hand-Crafted 16x16 RPG Pixel-Art Action Icons
    // -------------------------------------------------------------------------

    /** Punch: Unmistakable clenched armored gauntlet fist with 4 sculpted fingers, tucked thumb, and gold cuff. */
    private static @NotNull BufferedImage renderPunchIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "................",
            "...KKKKKKKKKK...",
            "..KGGKGGKGGKGK..",
            "..KLLKLLKLLKLK..",
            ".KKLLKLLKLLKLK..",
            "KGLKKKKKKKKKKK..",
            "KGLLLLLLLLLLDK..",
            "KDDLLDDDDLLLLK..",
            ".KDDKKKKKLLDDK..",
            "..KDDDDDDDDDK...",
            "...KDDDDDDDK....",
            "...KBBBBBBBK....",
            "...KBGGGGGBK....",
            "....KKKKKKK.....",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD_BRIGHT,
            'L', 0xFFE6B67A, // warm illuminated leather/brass fist
            'D', 0xFFA46B3C, // deep sculpted palm & finger crease shadow
            'B', 0xFF5D3F2B  // dark wrist cuff
        ));
        return img;
    }

    /** Skip Turn: Antique brass hourglass with glowing golden sand flowing through the neck. */
    private static @NotNull BufferedImage renderSkipIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "..KKKKKKKKKKKK..",
            "..KGGGGGGGGGGK..",
            "...KBBBBBBBBK...",
            "...K.CCCCCC.K...",
            "....KCSSSSCK....",
            ".....KCSSCK.....",
            "......KSSK......",
            "......KCSK......",
            ".....KC.SCK.....",
            "....KC.SSSCK....",
            "...K.CSSSSSC.K..",
            "...KBBBBBBBBK...",
            "..KGGGGGGGGGGK..",
            "..KKKKKKKKKKKK..",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD_BRIGHT,
            'B', C_BRONZE_MID,
            'C', 0xFF9AC5D8, // glass rim highlight
            'S', 0xFFF2C94C  // glowing amber sand
        ));
        return img;
    }

    /** Leave Combat: Open emerald-lit stone archway with crisp outward arrow. */
    private static @NotNull BufferedImage renderLeaveIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "....KKKKKKKK....",
            "...KSSSSSSSSK...",
            "..KSSDDDDDDSSK..",
            "..KSD......DSK..",
            "..KSD..KK..DSK..",
            "..KSD...KEKDSK..",
            "..KSDKKKKLEK.K..",
            "..KSDKEELLLEKK..",
            "..KSDKKKKLEK.K..",
            "..KSD...KEKDSK..",
            "..KSD..KK..DSK..",
            "..KSD......DSK..",
            "..KSSDDDDDDSSK..",
            "..KKKKKKKKKKKK..",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'S', 0xFF6B7387, // stone arch highlight
            'D', 0xFF393E4F, // deep doorway interior
            'E', 0xFF38C973, // emerald exit arrow
            'L', 0xFFA2F7BE  // bright emerald highlight
        ));
        return img;
    }

    /** Vote Surrender: Draped ivory white flag waving from a crimson-trimmed staff. */
    private static @NotNull BufferedImage renderSurrenderIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "..KK............",
            "..KGKKKKKKKK....",
            "..KWWWWWLLLLKK..",
            "..KWWWWWWWWWLLK.",
            "..KWWWWWLLLLLLK.",
            "..KWWWWWWWWWWLK.",
            "..KWWLLLLLLLLKK.",
            "..KRRKKKKKKKK...",
            "..KPK...........",
            "..KPK...........",
            "..KPK...........",
            "..KPK...........",
            "..KPK...........",
            ".KGGGK..........",
            "..KKK..........."
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD_BRIGHT,
            'W', 0xFFF8F6F2, // crisp white flag
            'L', 0xFFC8C5D4, // shaded flag fold
            'R', 0xFFE04848, // crimson pennant cord
            'P', 0xFF8C5B38  // wooden flag pole
        ));
        return img;
    }

    /** Vote Combat Rule: Ornate gold-and-amethyst justice balance scales. */
    private static @NotNull BufferedImage renderRuleIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            ".......KK.......",
            "......KPPK......",
            "..KKKKKKKKKKKK..",
            "..KGGGGGGGGGGK..",
            "..KC...KG...CK..",
            ".KCK...KG...KCK.",
            ".K.K...KG...K.K.",
            "KAAAK..KG..KAAAK",
            ".KKK...KG...KKK.",
            ".......KG.......",
            ".......KG.......",
            "......KGGK......",
            "....KKGGGGKK....",
            "...KKKKKKKKKK...",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD_BRIGHT,
            'C', 0xFFBEB7C9, // silver scale chains
            'A', 0xFFD187FF, // amethyst-gold scale pans
            'P', 0xFFB85CFF  // amethyst crest gem
        ));
        return img;
    }

    /** Votings: Cyan-trimmed wax-sealed ballot scroll / parchment envelope. */
    private static @NotNull BufferedImage renderVotingsIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "................",
            ".KKKKKKKKKKKKKK.",
            ".KCCCCCCCCCCCCK.",
            ".KCPPPPPPPPPPCK.",
            ".KCKPPPPPPPPKCK.",
            ".KCPKPPPPPPKPCK.",
            ".KCPPKRKKRKPPCK.",
            ".KCPPPKRRKPPPCK.",
            ".KCPPKRKKRKPPCK.",
            ".KCPKPPPPPPKPCK.",
            ".KCPPPPPPPPPPCK.",
            ".KCCCCCCCCCCCCK.",
            ".KKKKKKKKKKKKKK.",
            "................",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'C', 0xFF4CD3F2, // aqua trim border
            'P', 0xFFEFE4CE, // warm parchment ballot
            'R', 0xFFE04848  // wax seal
        ));
        return img;
    }

    /** Participants: Clear foreground golden-crested warrior bust + background companion silhouette. */
    private static @NotNull BufferedImage renderParticipantsIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "....KKKK........",
            "...KGGGGK.......",
            "...KFFFFK..KKK..",
            "...KFFKFK.KSSSK.",
            "...KFFFFK.KSSSK.",
            "....KKKK...KKK..",
            "..KKCCCCKK.KKKK.",
            ".KCCCCCCCCKBBBBK",
            ".KCGGGGGGCKBBBBK",
            ".KCCCCCCCCKBBBBK",
            ".KCCDDDDCCKBBBBK",
            ".KCCDDDDCCKKKKK.",
            "..KKKKKKKK......",
            "................",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD_BRIGHT,
            'F', 0xFFF0C69A, // warm hero portrait face
            'C', 0xFF4F82B8, // royal steel-blue cloak/tunic
            'D', 0xFF33567D, // shaded tunic fold
            'S', 0xFFCBD4E4, // companion portrait head
            'B', 0xFF58647A  // companion shoulders
        ));
        return img;
    }

    /** Combat Log: Bound chronicle ledger book with golden feather quill. */
    private static @NotNull BufferedImage renderCombatLogIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "..........KKK...",
            "..KKKKKK.KGGGK..",
            ".KBBBBBBKGGWGGK.",
            ".KBPPPPPKGGWGK..",
            ".KBPIIPPKGGGK...",
            ".KBPPPPKGGKPK...",
            ".KBPIPPKGKPPK...",
            ".KBPPPKGKPPPK...",
            ".KBPPIKPKIPPK...",
            ".KBPPPPPPPPPK...",
            ".KBGGGGGGGGGK...",
            ".KBBBBBBBBBBK...",
            "..KKKKKKKKKK....",
            "................",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'B', 0xFF7D482A, // leather book binding
            'P', 0xFFF3E7CE, // parchment pages
            'I', 0xFF8B7662, // ledger ink lines
            'G', C_GOLD_BRIGHT,
            'W', 0xFFFFFAF0  // quill vane highlight
        ));
        return img;
    }

    /** Generic fallback RPG ability emblem (faceted radiant gold diamond) for future actions. */
    private static @NotNull BufferedImage renderGenericIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            ".......KK.......",
            "......KGGK......",
            ".....KGLWGK.....",
            "....KGLWWGGK....",
            "...KGLWWWGGGK...",
            "..KGLWWWWGGGGK..",
            ".KGLWWWWWGGGGGK.",
            ".KGGGGGGGGGGGGK.",
            "..KGGGGGGGGGGK..",
            "...KGGGGGGGGK...",
            "....KGGGGGGK....",
            ".....KGGGGK.....",
            "......KGGK......",
            ".......KK.......",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD,
            'L', C_GOLD_BRIGHT,
            'W', C_IVORY
        ));
        return img;
    }

    /** 16x16 brass magnifying lens with crystalline aqua glass for Inspect Conditions on a targeted combatant. */
    private static @NotNull BufferedImage renderInspectIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "....KKKKKK......",
            "...KGGLLGGK.....",
            "..KGLWCCCLGK....",
            "..KGWCCCCCGK....",
            "..KGCCCCACGK....",
            "..KGCCCAAAGK....",
            "..KGGGAAAGGK....",
            "...KGGGGGGK.....",
            "....KKKKGGGK....",
            "........KGGGK...",
            ".........KHHGK..",
            "..........KHHGK.",
            "...........KDDK.",
            "............KK..",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'G', C_GOLD,
            'L', C_GOLD_BRIGHT,
            'W', C_IVORY,
            'C', 0xFF7BE8FF, // bright arcane lens glass
            'A', 0xFF3A9EC4, // shaded lower glass
            'H', 0xFF7D482A, // leather grip handle
            'D', C_BRONZE_DARK
        ));
        return img;
    }

    /** 16x16 authentic vanilla-style oak & riveted iron shield icon for non-clickable hotbar display. */
    private static @NotNull BufferedImage renderShieldItemIcon() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        String[] rows = {
            "................",
            "..KKKKKKKKKKKK..",
            "..KIIIIIIIIIIK..",
            "..KIWDDDDDDWIK..",
            "..KIWLLLLLLWIK..",
            "..KIWLLLLLLWIK..",
            "..KIWDDLLDDWIK..",
            "..KIWLLLLLLWIK..",
            "..KIWLLLLLLWIK..",
            "..KIWDDLLDDWIK..",
            "..KIWLLLLLLWIK..",
            "...KIWLLLLWIK...",
            "...KIWDDDDWIK...",
            "....KIIIIIIK....",
            ".....KKKKKK.....",
            "................"
        };
        paintPattern(img, rows, MapOf(
            'K', C_INK,
            'I', 0xFFB8C0CC, // forged iron rim
            'W', 0xFF6B4C2E, // shaded oak plank edge
            'L', 0xFFA47A4B, // oak shield planks
            'D', 0xFF88633A  // oak plank seam
        ));
        return img;
    }

    /** 8x8 solid white square stretched by text.vsh for exact vanilla item durability bars (ascent=7 <= height=8). */
    private static @NotNull BufferedImage renderWhitePx() {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        fillRect(img, 0, 0, 8, 8, 0xFFFFFFFF);
        return img;
    }

    // -------------------------------------------------------------------------
    // Pixel Helpers
    // -------------------------------------------------------------------------

    private static java.util.Map<Character, Integer> MapOf(Object... kv) {
        java.util.HashMap<Character, Integer> map = new java.util.HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((Character) kv[i], (Integer) kv[i + 1]);
        }
        return map;
    }

    private static void paintPattern(
        @NotNull BufferedImage img,
        @NotNull String[] rows,
        @NotNull java.util.Map<Character, Integer> palette
    ) {
        for (int y = 0; y < rows.length && y < img.getHeight(); y++) {
            String row = rows[y];
            for (int x = 0; x < row.length() && x < img.getWidth(); x++) {
                char ch = row.charAt(x);
                Integer color = palette.get(ch);
                img.setRGB(x, y, color != null ? color : C_TRANS);
            }
        }
    }

    private static void fillRect(@NotNull BufferedImage img, int x0, int y0, int w, int h, int argb) {
        int x1 = Math.min(img.getWidth(), x0 + w);
        int y1 = Math.min(img.getHeight(), y0 + h);
        for (int y = Math.max(0, y0); y < y1; y++) {
            for (int x = Math.max(0, x0); x < x1; x++) {
                img.setRGB(x, y, argb);
            }
        }
    }

    private static byte[] encodePng(@NotNull BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to encode ActionBarContributor PNG", ex);
        }
    }
}
