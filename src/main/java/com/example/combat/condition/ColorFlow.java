package com.example.combat.condition;

import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Defines a smooth spatial + temporal color animation cycling sequentially through two or more
 * colors ({@code c[0] -> c[1] -> ... -> c[n-1] -> c[0]}).
 *
 * <p>Any {@link ConditionType} configured with a {@code ColorFlow} automatically gets a
 * shader-compiled flowing animation in both the bottom-right Conditions HUD and inline chat/dialogs.</p>
 */
public final class ColorFlow {

    /** Default smooth duration per sequential color transition (seconds). */
    public static final double DEFAULT_SECONDS_PER_COLOR = 1.3;
    /** Default horizontal GUI-pixel span per color transition step. */
    public static final double DEFAULT_PIXELS_PER_COLOR = 38.0;

    private final List<TextColor> colors;
    private final double periodSeconds;
    private final double wavelengthPixels;

    private ColorFlow(@NotNull List<TextColor> colors, double periodSeconds, double wavelengthPixels) {
        if (colors.size() < 2) {
            throw new IllegalArgumentException("ColorFlow requires at least 2 colors, got " + colors.size());
        }
        if (!Double.isFinite(periodSeconds) || periodSeconds <= 0.0) {
            throw new IllegalArgumentException("periodSeconds must be positive: " + periodSeconds);
        }
        if (!Double.isFinite(wavelengthPixels) || wavelengthPixels <= 0.0) {
            throw new IllegalArgumentException("wavelengthPixels must be positive: " + wavelengthPixels);
        }
        this.colors = List.copyOf(colors);
        this.periodSeconds = periodSeconds;
        this.wavelengthPixels = wavelengthPixels;
    }

    /**
     * Creates a sequential color cycle with natural default pacing ({@code 1.3s} and {@code 38px}
     * per color step).
     */
    public static @NotNull ColorFlow of(@NotNull TextColor... colors) {
        List<TextColor> list = List.of(colors);
        return new ColorFlow(
            list,
            DEFAULT_SECONDS_PER_COLOR * list.size(),
            DEFAULT_PIXELS_PER_COLOR * list.size()
        );
    }

    /**
     * Creates a sequential color cycle from RGB hex values (e.g. {@code ColorFlow.of(0x9E0A0A, 0xFF4747)}
     * or {@code ColorFlow.of(0xFF2200, 0xFF9900, 0xFFEE33)}).
     */
    public static @NotNull ColorFlow of(int... rgbHexColors) {
        List<TextColor> list = toColors(rgbHexColors);
        return new ColorFlow(
            list,
            DEFAULT_SECONDS_PER_COLOR * list.size(),
            DEFAULT_PIXELS_PER_COLOR * list.size()
        );
    }

    /**
     * Creates a sequential color cycle with custom full-cycle duration (in seconds) and horizontal
     * spatial wavelength (in GUI pixels).
     */
    public static @NotNull ColorFlow custom(
        double periodSeconds,
        double wavelengthPixels,
        @NotNull TextColor... colors
    ) {
        return new ColorFlow(List.of(colors), periodSeconds, wavelengthPixels);
    }

    /**
     * Creates a sequential color cycle from RGB hex values with custom cycle duration and wavelength.
     */
    public static @NotNull ColorFlow custom(
        double periodSeconds,
        double wavelengthPixels,
        int... rgbHexColors
    ) {
        return new ColorFlow(toColors(rgbHexColors), periodSeconds, wavelengthPixels);
    }

    public @NotNull ColorFlow withPeriod(double periodSeconds) {
        return new ColorFlow(colors, periodSeconds, wavelengthPixels);
    }

    public @NotNull ColorFlow withWavelength(double wavelengthPixels) {
        return new ColorFlow(colors, periodSeconds, wavelengthPixels);
    }

    public @NotNull List<TextColor> colors() {
        return colors;
    }

    /**
     * Fallback static color (first color in the cycle) used for console output or non-shader contexts.
     */
    public @NotNull TextColor primaryColor() {
        return colors.getFirst();
    }

    public double periodSeconds() {
        return periodSeconds;
    }

    public double wavelengthPixels() {
        return wavelengthPixels;
    }

    /**
     * Exact integer number of full cycles per 20-minute {@code GameTime} wraparound (1200 seconds),
     * preventing any animation seam when {@code GameTime} resets from {@code 1.0} to {@code 0.0}.
     */
    public int cyclesPerGameTimeWrap() {
        return Math.max(1, (int) Math.round(1200.0 / periodSeconds));
    }

    private static @NotNull List<TextColor> toColors(int... rgbHexColors) {
        List<TextColor> list = new ArrayList<>(rgbHexColors.length);
        for (int rgb : rgbHexColors) {
            list.add(TextColor.color(rgb));
        }
        return list;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof ColorFlow other
            && Double.compare(periodSeconds, other.periodSeconds) == 0
            && Double.compare(wavelengthPixels, other.wavelengthPixels) == 0
            && colors.equals(other.colors);
    }

    @Override
    public int hashCode() {
        return Objects.hash(colors, periodSeconds, wavelengthPixels);
    }
}
