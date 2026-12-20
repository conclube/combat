package com.example.combat.pack;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supported tabletop RPG polyhedral dice with signature hue-shifted 5-band pixel-art palettes
 * and dual-phase camera framing (action bounce camera -> smooth hero showcase zoom on settle).
 */
public enum DieType {

    D4(
        4,
        Key.key("combat", "d4"),
        Key.key("combat", "font/d4_3d.png"),
        new Palette(
            // Fiery crimson-orange (deep rust-maroon -> burnt vermilion -> bright flame-orange -> sunlit amber-peach)
            new int[]{0xFF5E1612, 0xFF8C2416, 0xFFC23C1B, 0xFFE86123, 0xFFFF923B},
            new int[]{0xFF802218, 0xFFB3361C, 0xFFE35724, 0xFFFF8638, 0xFFFFC978},
            new int[]{0xFF420D0B, 0xFF691810, 0xFF962914, 0xFFBF421A, 0xFFD96423},
            new int[]{0xFF8C2819, 0xFFC2431E, 0xFFF06F2B, 0xFFFFA854, 0xFFFFE4A8},
            new int[]{0xFFA89684, 0xFFC4B39D, 0xFFE0D1B8, 0xFFF5E9D0, 0xFFFFF5E0},
            new int[]{0xFFC2B19E, 0xFFDBCCB5, 0xFFF2E6CE, 0xFFFFF7E3, 0xFFFFFFFF},
            new int[]{0xFF2B0908, 0xFF3A0E0A, 0xFF4D140D, 0xFF631C11, 0xFF782414},
            new int[]{0xFF4F130E, 0xFF701D12, 0xFF942B16, 0xFFB83E1B, 0xFFD15622},
            0xFF210808,
            0xFFFFE6A8,
            0xFFE86123
        ),
        // Bounce cam -> Hero reveal cam
        6.8, 4.5, 1.30, 2.42,
        5.5, 5.2, 0.94, 3.05,
        -24.0,
        0.34,
        0.42, 0.30, 0.15, 0.05,
        1.12f
    ),

    D6(
        6,
        Key.key("combat", "d6"),
        Key.key("combat", "font/d6_3d.png"),
        new Palette(
            // Sunlit golden amber (deep mahogany-bronze -> rich amber -> goldenrod -> sunlit butter-gold)
            new int[]{0xFF6B3412, 0xFF914D15, 0xFFBD7419, 0xFFE3A426, 0xFFF7C942},
            new int[]{0xFF8C4A17, 0xFFB56A1B, 0xFFD99426, 0xFFF7C640, 0xFFFFEE9C},
            new int[]{0xFF52240B, 0xFF733910, 0xFF995514, 0xFFC27F1B, 0xFFD99A26},
            new int[]{0xFF8F4E18, 0xFFBF7720, 0xFFE8AE35, 0xFFFFDF73, 0xFFFFF6BA},
            new int[]{0xFFA89378, 0xFFC4B090, 0xFFDECBA8, 0xFFF2E2BF, 0xFFFAF0D2},
            new int[]{0xFFC2AE90, 0xFFDBCAAC, 0xFFF0E1C2, 0xFFFFF5D9, 0xFFFFFDF0},
            new int[]{0xFF2B1208, 0xFF38190A, 0xFF47210C, 0xFF592B0F, 0xFF6B3612},
            new int[]{0xFF4D230D, 0xFF693310, 0xFF8A4915, 0xFFAD6519, 0xFFC47D1D},
            0xFF22100A,
            0xFFFFF2A6,
            0xFFD99E26
        ),
        7.0, 4.3, 1.32, 2.58,
        7.7, 3.1, 1.06, 3.60,
        -18.0,
        0.32,
        0.47, 0.34, 0.17, 0.06,
        1.00f
    ),

    D8(
        8,
        Key.key("combat", "d8"),
        Key.key("combat", "font/d8_3d.png"),
        new Palette(
            // Jewel cyan-turquoise (deep abyssal teal -> ocean cerulean -> rich turquoise -> bright ice-aqua)
            new int[]{0xFF0E384D, 0xFF135B73, 0xFF1A879C, 0xFF2CBAC7, 0xFF68E8E6},
            new int[]{0xFF164F66, 0xFF1C788F, 0xFF29A9B8, 0xFF54DBD9, 0xFFB0FFFF},
            new int[]{0xFF082738, 0xFF0D4459, 0xFF136A7D, 0xFF1E94A3, 0xFF3AB8BE},
            new int[]{0xFF195C73, 0xFF248DA3, 0xFF45C5CE, 0xFF8AF5F0, 0xFFD9FFFF},
            new int[]{0xFF7D9BA3, 0xFF9EBBC2, 0xFFC2DEDE, 0xFFE3F7F7, 0xFFF5FFFF},
            new int[]{0xFF95B4BC, 0xFFB6D4DB, 0xFFD9F0F0, 0xFFF2FFFF, 0xFFFFFFFF},
            new int[]{0xFF061C29, 0xFF092738, 0xFF0D354A, 0xFF12465E, 0xFF175873},
            new int[]{0xFF0B2F42, 0xFF104961, 0xFF166B82, 0xFF1E8FA3, 0xFF2AA8B5},
            0xFF071924,
            0xFFC4FFFF,
            0xFF2CBAC7
        ),
        7.5, 3.2, 1.20, 2.52,
        8.1, 2.5, 1.10, 3.25,
        0.0,
        0.40,
        0.46, 0.32, 0.16, 0.05,
        1.05f
    ),

    D10(
        10,
        Key.key("combat", "d10"),
        Key.key("combat", "font/d10_3d.png"),
        new Palette(
            // Emerald jade (deep pine-teal -> forest moss -> rich emerald -> bright leaf-jade -> mint-lime)
            new int[]{0xFF0E4026, 0xFF166636, 0xFF219647, 0xFF3BC45D, 0xFF7BE880},
            new int[]{0xFF165933, 0xFF218747, 0xFF34B85B, 0xFF66DE77, 0xFFBCFFB5},
            new int[]{0xFF092E1B, 0xFF0F4D29, 0xFF177536, 0xFF289E4A, 0xFF4CC460},
            new int[]{0xFF1B6638, 0xFF2B994F, 0xFF4ECF6A, 0xFF94F294, 0xFFD9FFD4},
            new int[]{0xFF8AA38D, 0xFFA8C2A6, 0xFFC9E0C5, 0xFFE6F5E0, 0xFFF5FFF0},
            new int[]{0xFFA2BDA4, 0xFFBFD9BD, 0xFFDDF2DA, 0xFFF2FFF0, 0xFFFFFFFF},
            new int[]{0xFF072114, 0xFF0B2E1B, 0xFF104024, 0xFF15542E, 0xFF1C6938},
            new int[]{0xFF0C3620, 0xFF13522D, 0xFF1B753C, 0xFF26994B, 0xFF36B357},
            0xFF071C11,
            0xFFC9FFC2,
            0xFF3BC45D
        ),
        7.0, 4.3, 1.32, 2.74,
        8.0, 2.6, 1.09, 3.45,
        0.0,
        0.44,
        0.56, 0.36, 0.18, 0.06,
        0.96f
    ),

    D12(
        12,
        Key.key("combat", "d12"),
        Key.key("combat", "font/d12_3d.png"),
        new Palette(
            // Royal amethyst (deep midnight indigo -> royal violet -> rich amethyst -> vibrant orchid -> sunlit lilac)
            new int[]{0xFF2C134A, 0xFF481F75, 0xFF6D32A8, 0xFF9451D1, 0xFFC486F5},
            new int[]{0xFF411D6B, 0xFF632D9C, 0xFF8B4AC9, 0xFFB678EB, 0xFFE5C4FF},
            new int[]{0xFF1E0B36, 0xFF351559, 0xFF542385, 0xFF7539AD, 0xFF9C5CD1},
            new int[]{0xFF4D227A, 0xFF773AB5, 0xFFA666E0, 0xFFD3A3FF, 0xFFF0DBFF},
            new int[]{0xFF9285A1, 0xFFB0A1BF, 0xFFCEBEDB, 0xFFEBE0F7, 0xFFFAF2FF},
            new int[]{0xFFAA9CBA, 0xFFC7B8D6, 0xFFE2D4F0, 0xFFF5EBFF, 0xFFFFFFFF},
            new int[]{0xFF18082B, 0xFF240E3D, 0xFF321554, 0xFF421E6B, 0xFF532882},
            new int[]{0xFF2B1147, 0xFF421C6B, 0xFF5F2B94, 0xFF7B3EB8, 0xFF9654CF},
            0xFF140724,
            0xFFECD1FF,
            0xFF9451D1
        ),
        7.4, 3.4, 1.22, 2.74,
        8.2, 2.2, 1.15, 3.80,
        0.0,
        0.36,
        0.56, 0.36, 0.18, 0.06,
        0.90f
    ),

    D20(
        20,
        Key.key("combat", "d20"),
        Key.key("combat", "font/d20_3d.png"),
        new Palette(
            // Moonlit runic steel-silver (deep midnight slate -> forged steel -> cool blue-silver -> crisp sky-steel)
            new int[]{0xFF202B40, 0xFF344666, 0xFF4E688F, 0xFF6785B0, 0xFF82A2C9},
            new int[]{0xFF30405E, 0xFF4A628A, 0xFF6B89B5, 0xFF8AAAD4, 0xFFBBD7F7},
            new int[]{0xFF151D2E, 0xFF25334D, 0xFF3B5173, 0xFF516C94, 0xFF6B88B0},
            new int[]{0xFF394D6E, 0xFF5A77A3, 0xFF83A5D1, 0xFFAECDF2, 0xFFE3F1FF},
            new int[]{0xFF70839E, 0xFF889DB8, 0xFFA6BCD6, 0xFFC7DAF0, 0xFFFFFFFF},
            new int[]{0xFF8297B3, 0xFF9EB3CF, 0xFFBDD1EB, 0xFFDCEBF8, 0xFFFFFFFF},
            new int[]{0xFF0D1321, 0xFF131D30, 0xFF1B2840, 0xFF20314D, 0xFF1E304D},
            new int[]{0xFF1A2438, 0xFF293954, 0xFF3D5378, 0xFF4D688F, 0xFF5B79A3},
            0xFF0B101C,
            0xFFE3F2FF,
            0xFF7FA6D9
        ),
        7.8, 2.5, 1.24, 2.74,
        8.5, 1.5, 1.38, 3.40,
        0.0,
        0.46,
        0.34, 0.24, 0.12, 0.05,
        0.86f
    );

    private final int sides;
    private final Key fontKey;
    private final Key atlasTextureKey;
    private final Palette palette;
    private final double camY;
    private final double camZ;
    private final double lookY;
    private final double focalLength;
    private final double heroCamY;
    private final double heroCamZ;
    private final double heroLookY;
    private final double heroFocalLength;
    private final double showcaseYawDeg;
    private final double numeralViewDotThreshold;
    private final double dropHeight;
    private final double bounce1Height;
    private final double bounce2Height;
    private final double bounce3Height;
    private final float audioPitch;

    DieType(
        int sides,
        @NotNull Key fontKey,
        @NotNull Key atlasTextureKey,
        @NotNull Palette palette,
        double camY,
        double camZ,
        double lookY,
        double focalLength,
        double heroCamY,
        double heroCamZ,
        double heroLookY,
        double heroFocalLength,
        double showcaseYawDeg,
        double numeralViewDotThreshold,
        double dropHeight,
        double bounce1Height,
        double bounce2Height,
        double bounce3Height,
        float audioPitch
    ) {
        this.sides = sides;
        this.fontKey = fontKey;
        this.atlasTextureKey = atlasTextureKey;
        this.palette = palette;
        this.camY = camY;
        this.camZ = camZ;
        this.lookY = lookY;
        this.focalLength = focalLength;
        this.heroCamY = heroCamY;
        this.heroCamZ = heroCamZ;
        this.heroLookY = heroLookY;
        this.heroFocalLength = heroFocalLength;
        this.showcaseYawDeg = showcaseYawDeg;
        this.numeralViewDotThreshold = numeralViewDotThreshold;
        this.dropHeight = dropHeight;
        this.bounce1Height = bounce1Height;
        this.bounce2Height = bounce2Height;
        this.bounce3Height = bounce3Height;
        this.audioPitch = audioPitch;
    }

    public int sides() {
        return sides;
    }

    public @NotNull Key fontKey() {
        return fontKey;
    }

    public @NotNull Key atlasTextureKey() {
        return atlasTextureKey;
    }

    public @NotNull Palette palette() {
        return palette;
    }

    public double camY() {
        return camY;
    }

    public double camZ() {
        return camZ;
    }

    public double lookY() {
        return lookY;
    }

    public double focalLength() {
        return focalLength;
    }

    public double heroCamY() {
        return heroCamY;
    }

    public double heroCamZ() {
        return heroCamZ;
    }

    public double heroLookY() {
        return heroLookY;
    }

    public double heroFocalLength() {
        return heroFocalLength;
    }

    public double showcaseYawDeg() {
        return showcaseYawDeg;
    }

    public double numeralViewDotThreshold() {
        return numeralViewDotThreshold;
    }

    public double dropHeight() {
        return dropHeight;
    }

    public double bounce1Height() {
        return bounce1Height;
    }

    public double bounce2Height() {
        return bounce2Height;
    }

    public double bounce3Height() {
        return bounce3Height;
    }

    public float audioPitch() {
        return audioPitch;
    }

    public static @Nullable DieType fromSides(int sides) {
        for (DieType type : values()) {
            if (type.sides == sides) {
                return type;
            }
        }
        return null;
    }

    public record Palette(
        int[] face,
        int[] bevelLight,
        int[] bevelDark,
        int[] ridge,
        int[] numFill,
        int[] numHighlight,
        int[] numShadow,
        int[] numContour,
        int silhouetteOutline,
        int glintMid,
        int glintTip
    ) {
    }
}
