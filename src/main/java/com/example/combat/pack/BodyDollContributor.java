package com.example.combat.pack;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Contributes the {@code combat:doll} bitmap font for the interactive multi-angle body-part
 * targeting dialog:
 * <ul>
 *     <li>Continuous invisible clickable hitbox rectangles ({@code alpha = 1/255}, discarded in
 *     {@code core/text.fsh} so they render invisibly while providing pixel-exact hover &amp; click
 *     bounds inside {@code DialogBody.plainMessage})</li>
 *     <li>A 240-glyph {@code 2x2} hover-wash grid ({@link #zeroWidthHoverWash}) stretched and
 *     tinted pulsating yellow over the hovered body part in {@code assets/minecraft/shaders/core/text.vsh}
 *     and clipped pixel-exactly behind the vanilla tooltip box in {@code core/text.fsh}</li>
 * </ul>
 */
public final class BodyDollContributor implements Consumer<ResourcePack> {

    public static final Key DOLL_FONT = Key.key("combat", "doll");

    // Sentinel red channels decoded by assets/minecraft/shaders/core/text.vsh
    public static final int SKIN_WIDE_SENTINEL_R = 244;
    public static final int SKIN_SLIM_SENTINEL_R = 245;
    public static final int HOVER_WASH_SENTINEL_R = 242;
    public static final int CHAT_BAR_SENTINEL_R = 241;

    // Exact 1:1 hitbox widths (1px row anchor + 9, 12, 15, 18, 24, 30px body-part widths)
    private static final int[] HITBOX_WIDTHS = {1, 9, 12, 15, 18, 24, 30};
    private static final int HITBOX_BASE_CHAR = 0xE330;

    // 6px-tall hitbox widths for the top line of the 24px-tall Head (covers exact y = [lineY+3 .. lineY+9))
    private static final int[] HEAD_TOP_HITBOX_WIDTHS = {24, 30};
    private static final int HEAD_TOP_HITBOX_BASE_CHAR = 0xE340;

    // 240-glyph 2x2 grid (16x15 cells, codepoints 0xE400..0xE4EF) encoding exact tooltip content widths
    // (16..255 px) in texColor.r so core/text.fsh clips the pulsating yellow hover wash cleanly behind
    // the vanilla tooltip background & frame with zero bleed-through.
    private static final int HOVER_WASH_COLS = 16;
    private static final int HOVER_WASH_ROWS = 15;
    private static final int HOVER_WASH_MIN_TIP_W = 16;
    private static final int HOVER_WASH_MAX_TIP_W = 255;
    private static final int HOVER_WASH_BASE_CHAR = 0xE400;
    public static final int HOVER_WASH_ADVANCE = 3; // 2x2 bitmap cell -> advance = 2 + 1 = 3
    public static final int HOVER_WASH_MAX_LINES = 10;
    private static final int HOVER_BOX_PRESET_COUNT = 24;

    // 2x9 translucent black chat backdrop glyph (0x80000000, advance = 3) for 9px dialog lines
    public static final String CHAT_BAR_GLYPH = "\uE361";
    // 2x10 translucent black chat backdrop glyph (0x80000000, advance = 3) for 10px tooltip lines
    public static final String CHAT_BAR_TOOLTIP_GLYPH = "\uE362";
    public static final int CHAT_BAR_ADVANCE = 3;

    private static final Map<Integer, String> HITBOX_GLYPHS = buildGlyphMap(HITBOX_WIDTHS, HITBOX_BASE_CHAR);
    private static final Map<Integer, String> HEAD_TOP_HITBOX_GLYPHS = buildGlyphMap(HEAD_TOP_HITBOX_WIDTHS, HEAD_TOP_HITBOX_BASE_CHAR);
    private static final Map<Integer, byte[]> HITBOX_PNGS = buildHitboxPngs(HITBOX_WIDTHS, 9);
    private static final Map<Integer, byte[]> HEAD_TOP_HITBOX_PNGS = buildHitboxPngs(HEAD_TOP_HITBOX_WIDTHS, 6);
    private static final byte[] HOVER_WASH_PNG = buildHoverWashPng();
    private static final byte[] CHAT_BAR_PNG = buildChatBarPng(9);
    private static final byte[] CHAT_BAR_TOOLTIP_PNG = buildChatBarPng(10);

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        List<FontProvider> providers = new ArrayList<>();

        for (int w : HITBOX_WIDTHS) {
            Key texKey = Key.key("combat", "font/doll_hit_" + w + ".png");
            resourcePack.texture(Texture.texture(texKey, Writable.bytes(HITBOX_PNGS.get(w))));
            providers.add(FontProvider.bitMap()
                .file(texKey)
                .height(9)
                .ascent(7)
                .characters(List.of(HITBOX_GLYPHS.get(w)))
                .build());
        }

        for (int w : HEAD_TOP_HITBOX_WIDTHS) {
            Key texKey = Key.key("combat", "font/doll_hit6_" + w + ".png");
            resourcePack.texture(Texture.texture(texKey, Writable.bytes(HEAD_TOP_HITBOX_PNGS.get(w))));
            providers.add(FontProvider.bitMap()
                .file(texKey)
                .height(6)
                .ascent(4)
                .characters(List.of(HEAD_TOP_HITBOX_GLYPHS.get(w)))
                .build());
        }

        Key washKey = Key.key("combat", "font/doll_hover_wash.png");
        resourcePack.texture(Texture.texture(washKey, Writable.bytes(HOVER_WASH_PNG)));
        providers.add(FontProvider.bitMap()
            .file(washKey)
            .height(2)
            .ascent(2)
            .characters(buildHoverWashCharRows())
            .build());

        Key chatBarKey = Key.key("combat", "font/doll_chat_bar.png");
        resourcePack.texture(Texture.texture(chatBarKey, Writable.bytes(CHAT_BAR_PNG)));
        providers.add(FontProvider.bitMap()
            .file(chatBarKey)
            .height(9)
            .ascent(8)
            .characters(List.of(CHAT_BAR_GLYPH))
            .build());

        Key chatBarTooltipKey = Key.key("combat", "font/doll_chat_bar_tooltip.png");
        resourcePack.texture(Texture.texture(chatBarTooltipKey, Writable.bytes(CHAT_BAR_TOOLTIP_PNG)));
        providers.add(FontProvider.bitMap()
            .file(chatBarTooltipKey)
            .height(10)
            .ascent(8)
            .characters(List.of(CHAT_BAR_TOOLTIP_GLYPH))
            .build());

        resourcePack.font(Font.font(DOLL_FONT, providers));
    }

    public static @NotNull String hitboxGlyph(int width) {
        String glyph = HITBOX_GLYPHS.get(width);
        if (glyph == null) {
            throw new IllegalArgumentException("Unsupported doll hitbox width: " + width);
        }
        return glyph;
    }

    public static @NotNull String headTopHitboxGlyph(int width) {
        String glyph = HEAD_TOP_HITBOX_GLYPHS.get(width);
        if (glyph == null) {
            throw new IllegalArgumentException("Unsupported head-top hitbox width: " + width);
        }
        return glyph;
    }

    public static @NotNull String rowAnchorGlyph() {
        return hitboxGlyph(1);
    }

    /**
     * Encodes a body-part skin slice for {@code assets/minecraft/shaders/core/text.vsh}:
     * <ul>
     *     <li>{@code r}: {@code 244} (wide Steve) or {@code 245} (slim Alex)</li>
     *     <li>{@code g}: {@code (shadeMode << 6) | uvId} ({@code shadeMode in 0..3}, {@code uvId in 0..44})</li>
     *     <li>{@code b}: {@code sizePreset} ({@code 0..19})</li>
     * </ul>
     */
    public static @NotNull TextColor encodeSkinSliceColor(
        boolean slimArms,
        int uvId,
        int sizePreset,
        int shadeMode
    ) {
        int r = slimArms ? SKIN_SLIM_SENTINEL_R : SKIN_WIDE_SENTINEL_R;
        int g = ((shadeMode & 3) << 6) | (uvId & 63);
        int b = sizePreset & 0xFF;
        return TextColor.color(r, g, b);
    }

    /**
     * Returns the {@code 2x2} hover-wash glyph encoding {@code tooltipWidthPx} ({@code 16..255}) in
     * {@code texColor.r} so {@code core/text.fsh} clips the wash cleanly behind the tooltip box.
     */
    public static @NotNull String hoverWashGlyph(int tooltipWidthPx) {
        int clamped = Math.clamp(tooltipWidthPx, HOVER_WASH_MIN_TIP_W, HOVER_WASH_MAX_TIP_W);
        return String.valueOf((char) (HOVER_WASH_BASE_CHAR + (clamped - HOVER_WASH_MIN_TIP_W)));
    }

    /**
     * Encodes the screen-anchored position, exact skin box preset, and tooltip line count of a
     * hovered body part's borderless yellow highlight wash:
     * <ul>
     *     <li>{@code r}: {@code 242}</li>
     *     <li>{@code g}: {@code boxLeftRelX + 128} (pixel X relative to {@code dollCenterX})</li>
     *     <li>{@code b}: {@code (lineCount - 1) * 24 + boxPreset} ({@code lineCount in 1..10},
     *     {@code boxPreset in 0..23})</li>
     * </ul>
     */
    public static @NotNull TextColor encodeHoverWashColor(
        int boxLeftRelX,
        int hoverYSlot,
        int hoverSizeId,
        int tooltipLineCount
    ) {
        int g = Math.clamp(boxLeftRelX + 128, 0, 255);
        int preset = hoverBoxPreset(hoverYSlot, hoverSizeId);
        int lineSlot = Math.clamp(tooltipLineCount, 1, HOVER_WASH_MAX_LINES) - 1;
        int b = lineSlot * HOVER_BOX_PRESET_COUNT + preset;
        return TextColor.color(HOVER_WASH_SENTINEL_R, g, b);
    }

    /**
     * Builds the zero-net-advance pulsating yellow hover wash component to prepend to Line 0 of a
     * body-part {@code HoverEvent.showText} tooltip. Both {@code tooltipWidthPx} and
     * {@code tooltipLineCount} are passed to {@code core/text.vsh} / {@code core/text.fsh} so
     * fragments falling inside the vanilla tooltip box are discarded pixel-exactly.
     */
    public static @NotNull Component zeroWidthHoverWash(
        int boxLeftRelX,
        int hoverYSlot,
        int hoverSizeId,
        int tooltipWidthPx,
        int tooltipLineCount
    ) {
        Component wash = Component.text(
                hoverWashGlyph(tooltipWidthPx),
                encodeHoverWashColor(boxLeftRelX, hoverYSlot, hoverSizeId, tooltipLineCount)
            )
            .font(DOLL_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
        return wash.append(TurnQueueHudContributor.space(-HOVER_WASH_ADVANCE));
    }

    private static int hoverBoxPreset(int hoverYSlot, int hoverSizeId) {
        return switch (hoverYSlot) {
            case 0 -> {
                if (hoverSizeId < 0 || hoverSizeId > 1) {
                    throw new IllegalArgumentException("Invalid Head hoverSizeId: " + hoverSizeId);
                }
                yield hoverSizeId; // 0..1
            }
            case 1 -> {
                if (hoverSizeId < 2 || hoverSizeId > 9) {
                    throw new IllegalArgumentException("Invalid Upper hoverSizeId: " + hoverSizeId);
                }
                yield hoverSizeId; // 2..9
            }
            case 2 -> {
                if (hoverSizeId < 2 || hoverSizeId > 3) {
                    throw new IllegalArgumentException("Invalid Belly hoverSizeId: " + hoverSizeId);
                }
                yield 10 + (hoverSizeId - 2); // 10..11
            }
            case 3 -> {
                if (hoverSizeId < 10 || hoverSizeId > 13) {
                    throw new IllegalArgumentException("Invalid Hand hoverSizeId: " + hoverSizeId);
                }
                yield 12 + (hoverSizeId - 10); // 12..15
            }
            case 4 -> {
                if (hoverSizeId < 6 || hoverSizeId > 9) {
                    throw new IllegalArgumentException("Invalid Leg hoverSizeId: " + hoverSizeId);
                }
                yield 16 + (hoverSizeId - 6); // 16..19
            }
            case 5 -> {
                if (hoverSizeId < 10 || hoverSizeId > 13) {
                    throw new IllegalArgumentException("Invalid Foot hoverSizeId: " + hoverSizeId);
                }
                yield 20 + (hoverSizeId - 10); // 20..23
            }
            default -> throw new IllegalArgumentException("Invalid hoverYSlot: " + hoverYSlot);
        };
    }

    /**
     * Encodes the exact horizontal width ({@code 1..511} px) of a vanilla-style translucent black
     * chat-preview backdrop bar decoded by {@code assets/minecraft/shaders/core/text.vsh}.
     */
    public static @NotNull TextColor encodeChatBarWidthColor(int widthPx) {
        int clamped = Math.clamp(widthPx, 2, 511);
        int g = (clamped >> 8) & 1;
        int b = clamped & 0xFF;
        return TextColor.color(CHAT_BAR_SENTINEL_R, g, b);
    }

    private static Map<Integer, String> buildGlyphMap(int[] widths, int baseChar) {
        Map<Integer, String> map = new LinkedHashMap<>();
        for (int i = 0; i < widths.length; i++) {
            map.put(widths[i], String.valueOf((char) (baseChar + i)));
        }
        return map;
    }

    private static Map<Integer, byte[]> buildHitboxPngs(int[] widths, int height) {
        Map<Integer, byte[]> map = new LinkedHashMap<>();
        for (int w : widths) {
            BufferedImage img = new BufferedImage(w, height, BufferedImage.TYPE_INT_ARGB);
            // Alpha = 1/255: registers full WxH active hitbox bounds in Font.PreparedTextBuilder
            // while text.fsh discards alpha < 0.1 so it renders 100% invisibly.
            int invisibleHitPixel = 0x01FFFFFF;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < w; x++) {
                    img.setRGB(x, y, invisibleHitPixel);
                }
            }
            map.put(w, toPng(img));
        }
        return map;
    }

    private static List<String> buildHoverWashCharRows() {
        List<String> rows = new ArrayList<>(HOVER_WASH_ROWS);
        for (int row = 0; row < HOVER_WASH_ROWS; row++) {
            StringBuilder sb = new StringBuilder(HOVER_WASH_COLS);
            for (int col = 0; col < HOVER_WASH_COLS; col++) {
                int idx = row * HOVER_WASH_COLS + col;
                sb.append((char) (HOVER_WASH_BASE_CHAR + idx));
            }
            rows.add(sb.toString());
        }
        return rows;
    }

    private static byte[] buildHoverWashPng() {
        // 32x30 PNG: 16x15 grid of 2x2 cells encoding tipW = 16..255 in the red channel while keeping
        // peak translucent alpha = 0x88 (136/255; text.vsh pulses 0.68..1.0 -> 0.36..0.53), zero outline.
        BufferedImage img = new BufferedImage(HOVER_WASH_COLS * 2, HOVER_WASH_ROWS * 2, BufferedImage.TYPE_INT_ARGB);
        for (int row = 0; row < HOVER_WASH_ROWS; row++) {
            for (int col = 0; col < HOVER_WASH_COLS; col++) {
                int tipW = HOVER_WASH_MIN_TIP_W + row * HOVER_WASH_COLS + col;
                int argb = (0x88 << 24) | (tipW << 16) | (0xFF << 8) | 0xFE;
                int x0 = col * 2;
                int y0 = row * 2;
                img.setRGB(x0, y0, argb);
                img.setRGB(x0 + 1, y0, argb);
                img.setRGB(x0, y0 + 1, argb);
                img.setRGB(x0 + 1, y0 + 1, argb);
            }
        }
        return toPng(img);
    }

    private static byte[] buildChatBarPng(int height) {
        BufferedImage img = new BufferedImage(2, height, BufferedImage.TYPE_INT_ARGB);
        // Exact vanilla Minecraft chat background (ARGB.black(0.5F) = 0x80000000)
        int chatBg = 0x80000000;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < 2; x++) {
                img.setRGB(x, y, chatBg);
            }
        }
        return toPng(img);
    }

    private static byte[] toPng(@NotNull BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode body doll PNG", e);
        }
    }
}
