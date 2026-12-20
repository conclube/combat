package com.example.combat.pack;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import team.unnamed.creative.ResourcePack;
import team.unnamed.creative.base.Writable;
import team.unnamed.creative.sound.Sound;
import team.unnamed.creative.sound.SoundEntry;
import team.unnamed.creative.sound.SoundEvent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.function.Consumer;

/**
 * Contributes bespoke BG3-referenced Ogg Vorbis dice rolling, reveal, and d20 difficulty check
 * outcome sound effects (synced with the 48-frame 20 FPS polyhedral dice animations) to the
 * server resource pack.
 */
public final class DiceSoundContributor implements Consumer<ResourcePack> {

    public static final Key REVEAL_NORMAL = Key.key("combat", "dice.reveal");
    public static final Key REVEAL_ADVANTAGE = Key.key("combat", "dice.reveal_advantage");
    public static final Key REVEAL_DISADVANTAGE = Key.key("combat", "dice.reveal_disadvantage");

    public static final Key CHECK_SUCCESS = Key.key("combat", "dice.check_success");
    public static final Key CHECK_FAILURE = Key.key("combat", "dice.check_failure");
    public static final Key CHECK_CRIT_SUCCESS = Key.key("combat", "dice.check_crit_success");
    public static final Key CHECK_CRIT_FAILURE = Key.key("combat", "dice.check_crit_failure");

    private static final String[] ROLL_TAKES = {"a", "b"};

    public static @NotNull Key rollSoundKey(int sides) {
        DieType type = DieType.fromSides(sides);
        int resolved = type != null ? type.sides() : 6;
        return Key.key("combat", "dice.roll_d" + resolved);
    }

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        for (DieType type : DieType.values()) {
            int sides = type.sides();
            SoundEvent.Builder eventBuilder = SoundEvent.soundEvent()
                .key(rollSoundKey(sides))
                .subtitle("Dice rolls");

            for (String take : ROLL_TAKES) {
                String path = "dice/roll_d" + sides + "_" + take;
                Key fileKey = Key.key("combat", path);
                resourcePack.sound(Sound.sound(fileKey, Writable.bytes(loadResource("/sounds/" + path + ".ogg"))));
                eventBuilder.addSound(
                    SoundEntry.soundEntry()
                        .type(SoundEntry.Type.FILE)
                        .key(fileKey)
                        .preload(true)
                        .build()
                );
            }
            resourcePack.soundEvent(eventBuilder.build());
        }

        registerSingleSound(resourcePack, REVEAL_NORMAL, "dice/reveal", "Dice lands");
        registerSingleSound(resourcePack, REVEAL_ADVANTAGE, "dice/reveal_advantage", "Dice lands");
        registerSingleSound(resourcePack, REVEAL_DISADVANTAGE, "dice/reveal_disadvantage", "Dice lands");

        registerSingleSound(resourcePack, CHECK_SUCCESS, "dice/check_success", "Check succeeded");
        registerSingleSound(resourcePack, CHECK_FAILURE, "dice/check_failure", "Check failed");
        registerSingleSound(resourcePack, CHECK_CRIT_SUCCESS, "dice/check_crit_success", "Critical success");
        registerSingleSound(resourcePack, CHECK_CRIT_FAILURE, "dice/check_crit_failure", "Critical failure");
    }

    private static void registerSingleSound(
        @NotNull ResourcePack resourcePack,
        @NotNull Key eventKey,
        @NotNull String path,
        @NotNull String subtitle
    ) {
        Key fileKey = Key.key("combat", path);
        resourcePack.sound(Sound.sound(fileKey, Writable.bytes(loadResource("/sounds/" + path + ".ogg"))));
        resourcePack.soundEvent(
            SoundEvent.soundEvent()
                .key(eventKey)
                .subtitle(subtitle)
                .addSound(
                    SoundEntry.soundEntry()
                        .type(SoundEntry.Type.FILE)
                        .key(fileKey)
                        .preload(true)
                        .build()
                )
                .build()
        );
    }

    private static byte[] loadResource(@NotNull String classpathLocation) {
        try (InputStream in = DiceSoundContributor.class.getResourceAsStream(classpathLocation)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled dice sound resource: " + classpathLocation);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load bundled dice sound resource: " + classpathLocation, e);
        }
    }
}
