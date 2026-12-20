package com.example.combat.action;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves any Bukkit {@link ItemStack} into an authentic client-atlas render descriptor for the
 * non-clickable vanilla hotbar strip beneath the Action Dock (covering all 1,657 MC 26.3 items:
 * 2D sprites from {@code minecraft:items}/{@code minecraft:blocks}, 3D isometric block cubes,
 * dynamic potion &amp; leather dye tints, player skull heads, shields, stack counts, and durability bars).
 */
public final class HotbarItemResolver {

    public static final Key ATLAS_GUI = Key.key("minecraft", "gui");
    public static final Key ATLAS_ITEMS = Key.key("minecraft", "items");
    public static final Key ATLAS_BLOCKS = Key.key("minecraft", "blocks");

    public static final Key SPRITE_HOTBAR = Key.key("minecraft", "hud/hotbar");
    public static final Key SPRITE_HOTBAR_SELECTION = Key.key("minecraft", "hud/hotbar_selection");
    public static final Key SPRITE_OFFHAND_LEFT = Key.key("minecraft", "hud/hotbar_offhand_left");
    public static final Key SPRITE_OFFHAND_RIGHT = Key.key("minecraft", "hud/hotbar_offhand_right");

    // Tint & 3D shape modes encoded into c.b of r == 219 in text.vsh
    public static final int MODE_FLAT_WHITE = 0;
    public static final int MODE_CUBE_TOP = 1;
    public static final int MODE_CUBE_LEFT = 2;
    public static final int MODE_CUBE_RIGHT = 3;
    public static final int MODE_CUBE_TOP_GRASS = 4;
    public static final int MODE_CUBE_LEFT_GRASS = 5;
    public static final int MODE_CUBE_RIGHT_GRASS = 6;
    public static final int MODE_FLAT_GRASS = 7;
    public static final int MODE_FLAT_LEAF_OAK = 8;
    public static final int MODE_FLAT_LILY_PAD = 9;
    public static final int MODE_RGB6_BASE = 16; // 16..79 -> 6-bit RGB (2 bits per channel)

    // Leaves 3D cubes with exact vanilla leaf tints (115..126: 4 leaf palettes x 3 front faces)
    //   group 0 = oak/jungle/acacia/dark_oak (#48B518), 1 = spruce (#619961), 2 = birch (#80A755), 3 = mangrove (#92C648)
    public static final int MODE_LEAF_CUBE_BASE = 115;

    // Exact MC 26.3 non-cube 3D block shape modes (80..114)
    public static final int MODE_SLAB_TOP = 80;
    public static final int MODE_SLAB_LEFT = 81;
    public static final int MODE_SLAB_RIGHT = 82;
    public static final int MODE_STAIR_UPPER_TOP = 83;
    public static final int MODE_STAIR_UPPER_LEFT = 84;
    public static final int MODE_STAIR_RISER = 85;
    public static final int MODE_STAIR_LOWER_TOP = 86;
    public static final int MODE_STAIR_LOWER_LEFT = 87;
    public static final int MODE_STAIR_LOWER_RIGHT = 88;
    public static final int MODE_CARPET_TOP = 89;
    public static final int MODE_CARPET_LEFT = 90;
    public static final int MODE_CARPET_RIGHT = 91;
    public static final int MODE_TRAPDOOR_TOP = 92;
    public static final int MODE_TRAPDOOR_LEFT = 93;
    public static final int MODE_TRAPDOOR_RIGHT = 94;
    public static final int MODE_PATH_TOP = 95;
    public static final int MODE_PATH_LEFT = 96;
    public static final int MODE_PATH_RIGHT = 97;
    public static final int MODE_BUTTON_TOP = 98;
    public static final int MODE_BUTTON_LEFT = 99;
    public static final int MODE_BUTTON_RIGHT = 100;
    public static final int MODE_FENCE_BACK_TOP = 101;
    public static final int MODE_FENCE_BACK_LEFT = 102;
    public static final int MODE_FENCE_BACK_RIGHT = 103;
    public static final int MODE_FENCE_FRONT_TOP = 104;
    public static final int MODE_FENCE_FRONT_LEFT = 105;
    public static final int MODE_FENCE_FRONT_RIGHT = 106;
    public static final int MODE_FENCE_RAIL_TOP = 107;
    public static final int MODE_FENCE_RAIL_LEFT = 108;
    public static final int MODE_WALL_WING_TOP = 109;
    public static final int MODE_WALL_WING_LEFT = 110;
    public static final int MODE_WALL_WING_RIGHT = 111;
    public static final int MODE_WALL_PILLAR_TOP = 112;
    public static final int MODE_WALL_PILLAR_LEFT = 113;
    public static final int MODE_WALL_PILLAR_RIGHT = 114;

    public enum Kind {
        FLAT_LAYERS,
        CUBE_3D,
        PLAYER_HEAD,
        SHIELD
    }

    public record SpriteLayer(@NotNull Key atlas, @NotNull Key sprite, int modeCode) {
    }

    public record HotbarItemView(
        @NotNull Kind kind,
        @NotNull List<SpriteLayer> layers,
        @Nullable Component playerHeadComponent,
        int amount,
        int durabilityBarWidth,   // 0 = no bar, 1..13 = damaged fill width
        int durabilityColorBucket, // 0..15 = HSV green->yellow->red
        @NotNull String fingerprint
    ) {
    }

    private record RawEntry(
        @NotNull String kind,
        @NotNull String a,
        @Nullable String b,
        @Nullable String c,
        @Nullable String tint
    ) {
    }

    private static final Map<String, RawEntry> MAP = loadMap();

    private HotbarItemResolver() {
    }

    public static @Nullable HotbarItemView resolve(@Nullable ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return null;
        }
        Material mat = stack.getType();
        String key = mat.getKey().getKey();
        int amount = Math.clamp(stack.getAmount(), 1, 99);

        // Compute vanilla durability bar width (1..13) & color bucket (0..15) if damaged
        int durWidth = 0;
        int durBucket = 0;
        ItemMeta meta = stack.hasItemMeta() ? stack.getItemMeta() : null;
        int maxDurability = mat.getMaxDurability();
        if (maxDurability > 0 && meta instanceof Damageable dmg && dmg.hasDamage() && dmg.getDamage() > 0) {
            int damage = Math.min(maxDurability, dmg.getDamage());
            double ratio = Math.clamp(1.0 - (damage / (double) maxDurability), 0.0, 1.0);
            durWidth = Math.clamp((int) Math.round(13.0 * ratio), 1, 13);
            durBucket = Math.clamp((int) Math.round(ratio * 15.0), 0, 15);
        }

        RawEntry raw = MAP.get(key);
        if (raw == null) {
            // Safe generic fallback if a future MC item isn't in the precomputed table
            SpriteLayer fallback = new SpriteLayer(
                mat.isBlock() ? ATLAS_BLOCKS : ATLAS_ITEMS,
                Key.key("minecraft", (mat.isBlock() ? "block/" : "item/") + key),
                MODE_FLAT_WHITE
            );
            return new HotbarItemView(
                Kind.FLAT_LAYERS,
                List.of(fallback),
                null,
                amount,
                durWidth,
                durBucket,
                key + ":" + amount + ":" + durWidth
            );
        }

        switch (raw.kind()) {
            case "P" -> {
                Component headComp = buildPlayerHeadComponent(meta);
                return new HotbarItemView(
                    Kind.PLAYER_HEAD,
                    List.of(),
                    headComp,
                    amount,
                    durWidth,
                    durBucket,
                    "P:" + headComp.hashCode() + ":" + amount
                );
            }
            case "S" -> {
                return new HotbarItemView(
                    Kind.SHIELD,
                    List.of(),
                    null,
                    amount,
                    durWidth,
                    durBucket,
                    "S:" + raw.a() + ":" + amount + ":" + durWidth
                );
            }
            case "B", "SL", "ST", "CP", "TD", "PA", "BT", "FN", "WL" -> {
                String topTex = raw.a();
                String leftTex = raw.b() != null ? raw.b() : topTex;
                String rightTex = raw.c() != null ? raw.c() : leftTex;
                Key topAtlas = atlasFor(topTex);
                Key leftAtlas = atlasFor(leftTex);
                Key rightAtlas = atlasFor(rightTex);
                Key topKey = Key.key("minecraft", topTex);
                Key leftKey = Key.key("minecraft", leftTex);
                Key rightKey = Key.key("minecraft", rightTex);

                List<SpriteLayer> faces = switch (raw.kind()) {
                    case "SL" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_SLAB_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_SLAB_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_SLAB_RIGHT)
                    );
                    case "ST" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_STAIR_UPPER_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_STAIR_UPPER_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_STAIR_RISER),
                        new SpriteLayer(topAtlas, topKey, MODE_STAIR_LOWER_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_STAIR_LOWER_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_STAIR_LOWER_RIGHT)
                    );
                    case "CP" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_CARPET_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_CARPET_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_CARPET_RIGHT)
                    );
                    case "TD" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_TRAPDOOR_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_TRAPDOOR_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_TRAPDOOR_RIGHT)
                    );
                    case "PA" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_PATH_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_PATH_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_PATH_RIGHT)
                    );
                    case "BT" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_BUTTON_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_BUTTON_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_BUTTON_RIGHT)
                    );
                    case "FN" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_FENCE_BACK_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_FENCE_BACK_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_FENCE_BACK_RIGHT),
                        new SpriteLayer(topAtlas, topKey, MODE_FENCE_RAIL_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_FENCE_RAIL_LEFT),
                        new SpriteLayer(topAtlas, topKey, MODE_FENCE_FRONT_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_FENCE_FRONT_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_FENCE_FRONT_RIGHT)
                    );
                    case "WL" -> List.of(
                        new SpriteLayer(topAtlas, topKey, MODE_WALL_WING_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_WALL_WING_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_WALL_WING_RIGHT),
                        new SpriteLayer(topAtlas, topKey, MODE_WALL_PILLAR_TOP),
                        new SpriteLayer(leftAtlas, leftKey, MODE_WALL_PILLAR_LEFT),
                        new SpriteLayer(rightAtlas, rightKey, MODE_WALL_PILLAR_RIGHT)
                    );
                    default -> {
                        int leafGroup = switch (raw.tint() != null ? raw.tint() : "") {
                            case "L" -> 0;
                            case "LS" -> 1;
                            case "LB" -> 2;
                            case "LM" -> 3;
                            default -> -1;
                        };
                        if (leafGroup >= 0) {
                            int base = MODE_LEAF_CUBE_BASE + leafGroup * 3;
                            yield List.of(
                                new SpriteLayer(topAtlas, topKey, base),
                                new SpriteLayer(leftAtlas, leftKey, base + 1),
                                new SpriteLayer(rightAtlas, rightKey, base + 2)
                            );
                        }
                        boolean grassTopOnly = "G".equals(raw.tint());
                        boolean allGrass = "F".equals(raw.tint());
                        if (grassTopOnly) {
                            // Vanilla block/grass_block.json composites biome-tinted block/grass_block_side_overlay
                            // over untinted block/grass_block_side on both visible side faces.
                            Key sideOverlay = Key.key("minecraft", "block/grass_block_side_overlay");
                            yield List.of(
                                new SpriteLayer(topAtlas, topKey, MODE_CUBE_TOP_GRASS),
                                new SpriteLayer(leftAtlas, leftKey, MODE_CUBE_LEFT),
                                new SpriteLayer(ATLAS_BLOCKS, sideOverlay, MODE_CUBE_LEFT_GRASS),
                                new SpriteLayer(rightAtlas, rightKey, MODE_CUBE_RIGHT),
                                new SpriteLayer(ATLAS_BLOCKS, sideOverlay, MODE_CUBE_RIGHT_GRASS)
                            );
                        }
                        int topMode = allGrass ? MODE_CUBE_TOP_GRASS : MODE_CUBE_TOP;
                        int leftMode = allGrass ? MODE_CUBE_LEFT_GRASS : MODE_CUBE_LEFT;
                        int rightMode = allGrass ? MODE_CUBE_RIGHT_GRASS : MODE_CUBE_RIGHT;
                        yield List.of(
                            new SpriteLayer(topAtlas, topKey, topMode),
                            new SpriteLayer(leftAtlas, leftKey, leftMode),
                            new SpriteLayer(rightAtlas, rightKey, rightMode)
                        );
                    }
                };
                return new HotbarItemView(
                    Kind.CUBE_3D,
                    faces,
                    null,
                    amount,
                    durWidth,
                    durBucket,
                    key + ":" + amount + ":" + durWidth
                );
            }
            default -> { // "I" -> 1 or 2 layered 2D sprites
                String[] layerPaths = raw.a().split(";");
                int layer0Tint = resolveLayer0TintMode(raw.tint(), meta);
                List<SpriteLayer> layers;
                if (layerPaths.length >= 2) {
                    layers = List.of(
                        new SpriteLayer(atlasFor(layerPaths[0]), Key.key("minecraft", layerPaths[0]), layer0Tint),
                        new SpriteLayer(atlasFor(layerPaths[1]), Key.key("minecraft", layerPaths[1]), MODE_FLAT_WHITE)
                    );
                } else {
                    layers = List.of(
                        new SpriteLayer(atlasFor(layerPaths[0]), Key.key("minecraft", layerPaths[0]), layer0Tint)
                    );
                }
                return new HotbarItemView(
                    Kind.FLAT_LAYERS,
                    layers,
                    null,
                    amount,
                    durWidth,
                    durBucket,
                    key + ":" + amount + ":" + durWidth + ":" + layer0Tint
                );
            }
        }
    }

    private static @NotNull Key atlasFor(@NotNull String texPath) {
        return texPath.startsWith("block/") ? ATLAS_BLOCKS : ATLAS_ITEMS;
    }

    private static int resolveLayer0TintMode(@Nullable String tint, @Nullable ItemMeta meta) {
        if ("F".equals(tint)) {
            return MODE_FLAT_GRASS;
        }
        if ("L".equals(tint)) {
            return MODE_FLAT_LEAF_OAK;
        }
        if ("LP".equals(tint)) {
            return MODE_FLAT_LILY_PAD;
        }
        if ("DYE".equals(tint)) {
            Color c = (meta instanceof LeatherArmorMeta leather) ? leather.getColor() : Color.fromRGB(0xA06540);
            return encodeRgb6(c.getRed(), c.getGreen(), c.getBlue());
        }
        if ("POTION".equals(tint)) {
            Color c = resolvePotionColor(meta);
            return encodeRgb6(c.getRed(), c.getGreen(), c.getBlue());
        }
        return MODE_FLAT_WHITE;
    }

    private static @NotNull Color resolvePotionColor(@Nullable ItemMeta meta) {
        if (meta instanceof PotionMeta pm) {
            if (pm.hasColor() && pm.getColor() != null) {
                return pm.getColor();
            }
            if (pm.hasCustomEffects()) {
                PotionEffect first = pm.getCustomEffects().getFirst();
                return first.getType().getColor();
            }
            PotionType base = pm.getBasePotionType();
            if (base != null && !base.getPotionEffects().isEmpty()) {
                return base.getPotionEffects().getFirst().getType().getColor();
            }
        }
        return Color.fromRGB(0x385DC6); // default vanilla water bottle blue
    }

    private static int encodeRgb6(int r, int g, int b) {
        int r2 = Math.clamp((r * 3 + 127) / 255, 0, 3);
        int g2 = Math.clamp((g * 3 + 127) / 255, 0, 3);
        int b2 = Math.clamp((b * 3 + 127) / 255, 0, 3);
        return MODE_RGB6_BASE + ((r2 << 4) | (g2 << 2) | b2);
    }

    private static @NotNull Component buildPlayerHeadComponent(@Nullable ItemMeta meta) {
        if (meta instanceof SkullMeta skull) {
            PlayerProfile profile = skull.getPlayerProfile();
            if (profile != null) {
                return Component.object(
                    ObjectContents.playerHead()
                        .skin(ResolvableProfile.resolvableProfile(profile))
                        .hat(true)
                        .build()
                );
            }
        }
        return Component.object(ObjectContents.playerHead("Steve"));
    }

    private static @NotNull Map<String, RawEntry> loadMap() {
        Map<String, RawEntry> map = new HashMap<>(2048);
        try (InputStream in = HotbarItemResolver.class.getResourceAsStream("/item_sprite_map.txt")) {
            if (in == null) {
                return map;
            }
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    int eq = line.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String id = line.substring(0, eq);
                    String[] parts = line.substring(eq + 1).split("\\|");
                    if (parts.length == 0) {
                        continue;
                    }
                    String kind = parts[0];
                    if ("P".equals(kind)) {
                        map.put(id, new RawEntry("P", "", null, null, null));
                    } else if ("S".equals(kind) && parts.length >= 2) {
                        map.put(id, new RawEntry("S", parts[1], null, null, null));
                    } else if ("I".equals(kind) && parts.length >= 2) {
                        map.put(id, new RawEntry("I", parts[1], null, null, parts.length >= 3 ? parts[2] : null));
                    } else if (("B".equals(kind) || "SL".equals(kind) || "ST".equals(kind)
                        || "CP".equals(kind) || "TD".equals(kind) || "PA".equals(kind)
                        || "BT".equals(kind) || "FN".equals(kind) || "WL".equals(kind)) && parts.length >= 4) {
                        map.put(id, new RawEntry(kind, parts[1], parts[2], parts[3], parts.length >= 5 ? parts[4] : null));
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return Map.copyOf(map);
    }
}
