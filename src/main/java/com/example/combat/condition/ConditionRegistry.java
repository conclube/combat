package com.example.combat.condition;

import com.example.combat.condition.ConditionArgumentType.BodyPartArgumentType;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Registry of all supported temporary {@link ConditionType}s and {@link ConditionTrack}s.
 *
 * <p>All colors use exact 4-bit-per-channel hex steps ({@code 0x11} multiples) so they render
 * identically across chat, dialogs, and the shader-positioned bottom-right Conditions HUD.</p>
 */
public final class ConditionRegistry {

    // Light red -> neon red -> dark red severity progression (wide perceptual spacing)
    public static final ConditionType<BodyPart> SORE = ConditionType.parameterized(
        "sore",
        "Sore",
        TextColor.color(0xFFBBBB),
        BodyPartArgumentType.INSTANCE
    );

    public static final ConditionType<BodyPart> BRUISED = ConditionType.parameterized(
        "bruised",
        "Bruised",
        TextColor.color(0xFF6666),
        BodyPartArgumentType.INSTANCE
    );

    public static final ConditionType<BodyPart> STRAINED = ConditionType.parameterized(
        "strained",
        "Strained",
        TextColor.color(0xFF0000),
        BodyPartArgumentType.INSTANCE
    );

    public static final ConditionType<BodyPart> INJURED = ConditionType.parameterized(
        "injured",
        "Injured",
        TextColor.color(0xAA0000),
        BodyPartArgumentType.INSTANCE
    );

    public static final ConditionType<BodyPart> DISABLED = ConditionType.parameterized(
        "disabled",
        "Disabled",
        TextColor.color(0x660000),
        BodyPartArgumentType.INSTANCE
    );

    public static final ConditionType<Void> UNCONSCIOUS = ConditionType.simple(
        "unconscious",
        "Unconscious",
        TextColor.color(0x330000)
    );

    public static final ConditionType<BodyPart> BLEEDING = ConditionType.parameterized(
        "bleeding",
        "Bleeding",
        ColorFlow.of(0x550000, 0xEE0000, 0xFF7777, 0xEE0000)
            .withPeriod(1.8)
            .withWavelength(56.0),
        BodyPartArgumentType.INSTANCE
    );

    public static final ConditionTrack BODY_INJURY_TRACK = ConditionTrack.undirected(
        "body_injury",
        SORE,
        BRUISED,
        STRAINED,
        INJURED,
        DISABLED
    );

    private static final Map<String, ConditionType<?>> BY_ID = new LinkedHashMap<>();
    private static final List<ConditionTrack> TRACKS = new ArrayList<>();

    static {
        register(SORE);
        register(BRUISED);
        register(STRAINED);
        register(INJURED);
        register(DISABLED);
        register(UNCONSCIOUS);
        register(BLEEDING);
        registerTrack(BODY_INJURY_TRACK);
    }

    private ConditionRegistry() {
    }

    /**
     * Triggers static initialization so all built-in {@link ConditionType}s and their
     * {@link ColorFlow}s are registered before resource-pack shaders are generated.
     */
    public static void ensureLoaded() {
        // Static initializer runs when this class is first referenced.
    }

    public static void register(@NotNull ConditionType<?> type) {
        BY_ID.put(type.id(), type);
    }

    public static void registerTrack(@NotNull ConditionTrack track) {
        TRACKS.add(track);
    }

    public static @Nullable ConditionType<?> findById(@NotNull String rawId) {
        return BY_ID.get(rawId.trim().toLowerCase(Locale.ROOT));
    }

    public static @NotNull Collection<ConditionType<?>> all() {
        return Collections.unmodifiableCollection(BY_ID.values());
    }

    public static @NotNull List<String> allIds() {
        return List.copyOf(BY_ID.keySet());
    }

    public static @NotNull List<ConditionTrack> tracksFor(@NotNull ConditionType<?> type) {
        List<ConditionTrack> matching = new ArrayList<>();
        for (ConditionTrack track : TRACKS) {
            if (track.contains(type)) {
                matching.add(track);
            }
        }
        return matching;
    }
}
