package com.example.combat.pack;

import com.example.combat.condition.ColorFlowRegistry;
import com.example.combat.condition.ConditionRegistry;
import com.example.combat.session.BorderColorPalette;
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
import team.unnamed.creative.font.SpaceFontProvider;
import team.unnamed.creative.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Contributes the custom HUD assets for the combat turn-queue bossbar:
 * <ul>
 *     <li>{@code combat:space} — binary pixel-spacing font ({@code +-1..+-128px})</li>
 *     <li>{@code combat:border} — hollow 1-pixel border frames for the 16x16 active head (18x18)
 *     and 8x8 queued heads (10x10), carrying a diagonal grayscale gradient ramp</li>
 *     <li>{@code assets/minecraft/shaders/core/text.vsh} &amp; {@code text.fsh} — scales the active
 *     head to 16x16, vertically centers queued 8x8 heads, colors border frames with each combatant's
 *     unique two-color gradient, and scales the vanilla countdown text cleanly beneath the active head</li>
 * </ul>
 */
public final class TurnQueueHudContributor implements Consumer<ResourcePack> {

    public static final Key SPACE_FONT = Key.key("combat", "space");
    public static final Key BORDER_FONT = Key.key("combat", "border");
    public static final Key DEFAULT_FONT = Key.key("minecraft", "default");

    public static final String ACTIVE_BORDER_GLYPH = "\uE100";
    public static final String QUEUED_BORDER_GLYPH = "\uE101";

    // Sentinel colors recognized by assets/minecraft/shaders/core/text.vsh on GUI_TEXT head quads
    public static final TextColor ACTIVE_HEAD_COLOR = TextColor.color(0xFEFEFD);
    public static final TextColor QUEUED_HEAD_COLOR = TextColor.color(0xFEFEFC);

    private static final Key ACTIVE_BORDER_TEXTURE = Key.key("combat", "font/border_active.png");
    private static final Key QUEUED_BORDER_TEXTURE = Key.key("combat", "font/border_queued.png");

    // BossBar #1 textY=3 -> top = textY + 7 - ascent = 10 - ascent
    // Active head Y=[2, 18] -> 1px border needs Y=[1, 19] -> height=18, ascent=9
    private static final int ACTIVE_BORDER_SIZE = 18;
    private static final int ACTIVE_BORDER_ASCENT = 9;
    // Queued head Y=[6, 14] -> 1px border needs Y=[5, 15] -> height=10, ascent=5
    private static final int QUEUED_BORDER_SIZE = 10;
    private static final int QUEUED_BORDER_ASCENT = 5;

    // Powers of two encoded in Private Use Area code points for exact arbitrary pixel shifts
    private static final int[] SPACE_BITS = {128, 64, 32, 16, 8, 4, 2, 1};
    private static final char[] POSITIVE_CHARS = {'\uE008', '\uE007', '\uE006', '\uE005', '\uE004', '\uE003', '\uE002', '\uE001'};
    private static final char[] NEGATIVE_CHARS = {'\uE018', '\uE017', '\uE016', '\uE015', '\uE014', '\uE013', '\uE012', '\uE011'};

    private static final String TEXT_VERTEX_SHADER_PATH = "assets/minecraft/shaders/core/text.vsh";
    private static final String TEXT_FRAGMENT_SHADER_PATH = "assets/minecraft/shaders/core/text.fsh";
    private static final String COLOR_FLOWS_PLACEHOLDER = "// @@COLOR_FLOWS@@";
    private static final String TEXT_VERTEX_SHADER_TEMPLATE = new String(loadResource("pack/text.vsh"), StandardCharsets.UTF_8);
    private static final byte[] TEXT_FRAGMENT_SHADER_BYTES = loadResource("pack/text.fsh");
    private static final byte[] ACTIVE_BORDER_PNG = renderGradientBorderPng(ACTIVE_BORDER_SIZE);
    private static final byte[] QUEUED_BORDER_PNG = renderGradientBorderPng(QUEUED_BORDER_SIZE);

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        SpaceFontProvider.Builder spaceBuilder = FontProvider.space();
        for (int i = 0; i < SPACE_BITS.length; i++) {
            spaceBuilder.advance(POSITIVE_CHARS[i], SPACE_BITS[i]);
            spaceBuilder.advance(NEGATIVE_CHARS[i], -SPACE_BITS[i]);
        }
        resourcePack.font(Font.font(SPACE_FONT, spaceBuilder.build()));

        resourcePack.texture(Texture.texture(ACTIVE_BORDER_TEXTURE, Writable.bytes(ACTIVE_BORDER_PNG)));
        resourcePack.texture(Texture.texture(QUEUED_BORDER_TEXTURE, Writable.bytes(QUEUED_BORDER_PNG)));
        resourcePack.font(Font.font(
            BORDER_FONT,
            FontProvider.bitMap()
                .file(ACTIVE_BORDER_TEXTURE)
                .height(ACTIVE_BORDER_SIZE)
                .ascent(ACTIVE_BORDER_ASCENT)
                .characters(List.of(ACTIVE_BORDER_GLYPH))
                .build(),
            FontProvider.bitMap()
                .file(QUEUED_BORDER_TEXTURE)
                .height(QUEUED_BORDER_SIZE)
                .ascent(QUEUED_BORDER_ASCENT)
                .characters(List.of(QUEUED_BORDER_GLYPH))
                .build()
        ));

        ConditionRegistry.ensureLoaded();
        String compiledTextVsh = TEXT_VERTEX_SHADER_TEMPLATE.replace(
            COLOR_FLOWS_PLACEHOLDER,
            ColorFlowRegistry.generateGlsl()
        );
        resourcePack.unknownFile(TEXT_VERTEX_SHADER_PATH, Writable.bytes(compiledTextVsh.getBytes(StandardCharsets.UTF_8)));
        resourcePack.unknownFile(TEXT_FRAGMENT_SHADER_PATH, Writable.bytes(TEXT_FRAGMENT_SHADER_BYTES));
    }

    /**
     * Encodes a combatant's 4-corner border gradient (four indices in 0..16, base-17 packed into 17 bits)
     * into a sentinel vertex color decoded by {@code core/text.fsh}.
     */
    public static @NotNull TextColor borderGradientColor(@NotNull BorderColorPalette.BorderGradient gradient) {
        int code = ((gradient.topLeft().index() * 17 + gradient.topRight().index()) * 17
            + gradient.bottomLeft().index()) * 17
            + gradient.bottomRight().index();
        int r = 250 + (code >> 16);
        int g = (code >> 8) & 0xFF;
        int b = code & 0xFF;
        return TextColor.color(r, g, b);
    }

    public static @NotNull TextColor timerTextColor(int combatantCount, boolean lowTime) {
        int b = encodeCombatantCount(combatantCount);
        return lowTime
            ? TextColor.color(253, 85, b)
            : TextColor.color(253, 254, b);
    }

    public static @NotNull ShadowColor timerShadowColor(int combatantCount, boolean lowTime) {
        int b = encodeCombatantCount(combatantCount);
        int argb = lowTime
            ? (0xFF << 24) | (62 << 16) | (21 << 8) | b
            : (0xFF << 24) | (62 << 16) | (63 << 8) | b;
        return ShadowColor.shadowColor(argb);
    }

    /**
     * Encodes a bottom-right Conditions HUD line's row index ({@code 0..15}, counting upward from
     * the bottom edge) and 4-bit-per-channel RGB color into a sentinel vertex color decoded by
     * {@code core/text.vsh}.
     */
    public static @NotNull TextColor conditionHudTextColor(int rowFromBottom, @NotNull TextColor displayColor) {
        int packed = packConditionRowAndColor(rowFromBottom, displayColor);
        return TextColor.color(252, (packed >> 8) & 0xFF, packed & 0xFF);
    }

    public static @NotNull ShadowColor conditionHudShadowColor(int rowFromBottom, @NotNull TextColor displayColor) {
        int packed = packConditionRowAndColor(rowFromBottom, displayColor);
        int argb = (0xFF << 24) | (61 << 16) | packed;
        return ShadowColor.shadowColor(argb);
    }

    /**
     * Encodes an animated bottom-right Conditions HUD line's row index ({@code 0..15}) and
     * registered {@link ColorFlow} ID ({@code 1..63}) using sentinel red channels {@code 249}
     * (main) and {@code 60} (shadow), decoded by {@code core/text.vsh}.
     */
    public static @NotNull TextColor conditionHudFlowTextColor(int rowFromBottom, int flowId) {
        int row = Math.clamp(rowFromBottom, 0, 15);
        int id = Math.clamp(flowId, 1, ColorFlowRegistry.MAX_FLOWS);
        return TextColor.color(249, row, id);
    }

    public static @NotNull ShadowColor conditionHudFlowShadowColor(int rowFromBottom, int flowId) {
        int row = Math.clamp(rowFromBottom, 0, 15);
        int id = Math.clamp(flowId, 1, ColorFlowRegistry.MAX_FLOWS);
        int argb = (0xFF << 24) | (60 << 16) | (row << 8) | id;
        return ShadowColor.shadowColor(argb);
    }

    /**
     * Encodes a registered {@link ColorFlow} ID ({@code 1..63}) for inline chat &amp; dialog text.
     * Every channel is divisible by 4 ({@code (236, 8, flowId * 4)}) so vanilla's auto-shadow
     * computes exact {@code (59, 2, flowId)} without rounding ambiguity.
     */
    public static @NotNull TextColor inlineColorFlowTextColor(int flowId) {
        int id = Math.clamp(flowId, 1, ColorFlowRegistry.MAX_FLOWS);
        return TextColor.color(236, 8, id * 4);
    }

    private static int packConditionRowAndColor(int rowFromBottom, @NotNull TextColor displayColor) {
        int row = Math.clamp(rowFromBottom, 0, 15);
        int r4 = (displayColor.red() * 15 + 127) / 255;
        int g4 = (displayColor.green() * 15 + 127) / 255;
        int b4 = (displayColor.blue() * 15 + 127) / 255;
        int g = (row << 4) | r4;
        int b = (g4 << 4) | b4;
        return (g << 8) | b;
    }

    /**
     * Exact advance width in vanilla {@code minecraft:default} for timer characters (digits 0-9, h, m, s = 6px; space = 4px).
     */
    public static int measureDefaultTimerWidth(@NotNull String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            width += text.charAt(i) == ' ' ? 4 : 6;
        }
        return width;
    }

    /**
     * Exact advance width in vanilla {@code minecraft:default} (non-bold, non-italic ASCII bitmap font).
     */
    public static int measureDefaultTextWidth(@NotNull String text) {
        return measureDefaultTextWidth(text, false);
    }

    /**
     * Exact advance width in vanilla {@code minecraft:default} ASCII bitmap font, accounting
     * for Minecraft's {@code +1px} bold offset on non-space glyphs.
     */
    public static int measureDefaultTextWidth(@NotNull String text, boolean bold) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            width += defaultCharWidth(ch) + (bold && ch != ' ' ? 1 : 0);
        }
        return width;
    }

    /**
     * Exact advance width rendered inside a vanilla {@code HoverEvent.ShowText} tooltip in
     * {@code minecraft:default}, where bold {@code EmptyGlyph} spaces also receive the {@code +1px}
     * bold offset ({@code GlyphInfo.simple(advance).getAdvance(bold)}).
     */
    public static int measureTooltipTextWidth(@NotNull String text, boolean bold) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            width += defaultCharWidth(ch) + (bold ? 1 : 0);
        }
        return width;
    }

    private static int defaultCharWidth(char ch) {
        return switch (ch) {
            case '!', '\'', ',', '.', ':', ';', 'i', '|' -> 2;
            case '`', 'l', '\u2022' -> 3;
            case ' ', '"', '(', ')', '*', 'I', '[', ']', 't', '{', '}' -> 4;
            case '<', '>', 'f', 'k' -> 5;
            case '@', '~' -> 7;
            default -> 6;
        };
    }

    /**
     * Builds a zero-height space component advancing the cursor by an exact pixel offset
     * (positive moves right, negative moves left).
     */
    public static @NotNull Component space(int pixels) {
        if (pixels == 0) {
            return Component.empty();
        }
        StringBuilder glyphs = new StringBuilder();
        int remaining = Math.abs(pixels);
        char[] table = pixels > 0 ? POSITIVE_CHARS : NEGATIVE_CHARS;

        for (int i = 0; i < SPACE_BITS.length; i++) {
            int step = SPACE_BITS[i];
            while (remaining >= step) {
                glyphs.append(table[i]);
                remaining -= step;
            }
        }

        return Component.text(glyphs.toString())
            .font(SPACE_FONT)
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }

    /**
     * Renders a hollow {@code size x size} 1-pixel border ring where:
     * <ul>
     *     <li>R = horizontal coordinate {@code u = x / (size - 1)} (0..255)</li>
     *     <li>G = vertical coordinate {@code v = y / (size - 1)} (0..255)</li>
     *     <li>B = sentinel tag {@code 254} to identify border pixels in {@code core/text.fsh}</li>
     * </ul>
     */
    private static byte[] renderGradientBorderPng(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        double maxCoord = size - 1;

        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean onBorder = x == 0 || x == size - 1 || y == 0 || y == size - 1;
                if (!onBorder) {
                    continue;
                }
                int u = (int) Math.round((x / maxCoord) * 255.0);
                int v = (int) Math.round((y / maxCoord) * 255.0);
                int argb = (0xFF << 24) | (u << 16) | (v << 8) | 254;
                image.setRGB(x, y, argb);
            }
        }

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate " + size + "x" + size + " border PNG", e);
        }
    }

    private static int encodeCombatantCount(int combatantCount) {
        int clamped = Math.clamp(combatantCount, 1, 200);
        return 255 - clamped;
    }

    private static byte[] loadResource(@NotNull String path) {
        try (InputStream stream = Objects.requireNonNull(
            TurnQueueHudContributor.class.getClassLoader().getResourceAsStream(path),
            "Missing " + path + " resource"
        )) {
            return stream.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read " + path, e);
        }
    }
}
