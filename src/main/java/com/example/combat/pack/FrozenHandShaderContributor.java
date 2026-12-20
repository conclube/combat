package com.example.combat.pack;

import org.jetbrains.annotations.NotNull;
import team.unnamed.creative.ResourcePack;
import team.unnamed.creative.base.Writable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Contributes MC 26.3 core vertex shader overrides ({@code item.vsh}, {@code entity.vsh},
 * {@code glint.vsh}) and empty-model hand placeholders ({@code combat:invisible_hand[_a/_b]})
 * so camera-locked packet-only {@code ItemDisplay} held items render in exact vanilla 70-degree
 * first-person space with zero mouse sway, zero wall clipping, and flicker-free open/close swaps.
 */
public final class FrozenHandShaderContributor implements Consumer<ResourcePack> {

    private static final String ITEM_VSH_PATH = "assets/minecraft/shaders/core/item.vsh";
    private static final String ENTITY_VSH_PATH = "assets/minecraft/shaders/core/entity.vsh";
    private static final String GLINT_VSH_PATH = "assets/minecraft/shaders/core/glint.vsh";

    private static final String INVISIBLE_HAND_ITEM_PATH = "assets/combat/items/invisible_hand.json";
    private static final String INVISIBLE_HAND_A_ITEM_PATH = "assets/combat/items/invisible_hand_a.json";
    private static final String INVISIBLE_HAND_B_ITEM_PATH = "assets/combat/items/invisible_hand_b.json";

    private static final byte[] ITEM_VSH = loadResource("pack/item.vsh");
    private static final byte[] ENTITY_VSH = loadResource("pack/entity.vsh");
    private static final byte[] GLINT_VSH = loadResource("pack/glint.vsh");

    private static final byte[] INVISIBLE_HAND_INSTANT_JSON = (
        "{\n"
            + "  \"hand_animation_on_swap\": false,\n"
            + "  \"swap_animation_scale\": 0.0,\n"
            + "  \"model\": {\n"
            + "    \"type\": \"minecraft:empty\"\n"
            + "  }\n"
            + "}\n"
    ).getBytes(StandardCharsets.UTF_8);

    private static final byte[] INVISIBLE_HAND_PRIMER_JSON = (
        "{\n"
            + "  \"hand_animation_on_swap\": true,\n"
            + "  \"swap_animation_scale\": 0.0,\n"
            + "  \"model\": {\n"
            + "    \"type\": \"minecraft:empty\"\n"
            + "  }\n"
            + "}\n"
    ).getBytes(StandardCharsets.UTF_8);

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        resourcePack.unknownFile(ITEM_VSH_PATH, Writable.bytes(ITEM_VSH));
        resourcePack.unknownFile(ENTITY_VSH_PATH, Writable.bytes(ENTITY_VSH));
        resourcePack.unknownFile(GLINT_VSH_PATH, Writable.bytes(GLINT_VSH));
        resourcePack.unknownFile(INVISIBLE_HAND_ITEM_PATH, Writable.bytes(INVISIBLE_HAND_INSTANT_JSON));
        resourcePack.unknownFile(INVISIBLE_HAND_A_ITEM_PATH, Writable.bytes(INVISIBLE_HAND_PRIMER_JSON));
        resourcePack.unknownFile(INVISIBLE_HAND_B_ITEM_PATH, Writable.bytes(INVISIBLE_HAND_PRIMER_JSON));
    }

    private static byte[] loadResource(@NotNull String path) {
        try (InputStream in = FrozenHandShaderContributor.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled shader resource: " + path);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load bundled shader resource: " + path, e);
        }
    }
}
