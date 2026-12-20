package com.example.combat.session;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.example.combat.dummy.DummyNpc;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerTextures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.UUID;

/**
 * Represents a participant in a {@link CombatSession}, either a {@link Player} or a {@link DummyNpc}.
 */
public sealed interface Combatant permits Combatant.PlayerCombatant, Combatant.DummyCombatant {

    @NotNull UUID id();

    @NotNull String displayName();

    @Nullable Location location();

    boolean isAvailable();

    @NotNull Component headComponent();

    default boolean hasSlimArms() {
        return false;
    }

    void sendMessage(@NotNull Component message);

    void showBossBar(@NotNull BossBar bossBar);

    void hideBossBar(@NotNull BossBar bossBar);

    default boolean isPlayer() {
        return this instanceof PlayerCombatant;
    }

    default @Nullable Double distanceTo(@NotNull Combatant other) {
        Location a = location();
        Location b = other.location();
        if (a == null || b == null || a.getWorld() == null || !a.getWorld().equals(b.getWorld())) {
            return null;
        }
        return a.distance(b);
    }

    static @NotNull PlayerCombatant ofPlayer(@NotNull Player player) {
        return new PlayerCombatant(player.getUniqueId(), player.getName());
    }

    static @NotNull DummyCombatant ofDummy(@NotNull DummyNpc dummy) {
        return new DummyCombatant(dummy);
    }

    /**
     * Determines whether a skin uses the slim (3px-wide arm) player model by checking, in order:
     * <ol>
     *     <li>An explicit {@code SkinPatch} model override (if present).</li>
     *     <li>The Base64-encoded Mojang {@code textures} property JSON ({@code textures.SKIN.metadata.model},
     *     parsed with Gson so Mojang's {@code "model" : "slim"} whitespace is handled reliably).</li>
     *     <li>Paper's parsed {@link PlayerTextures.SkinModel} (if provided).</li>
     *     <li>Minecraft 26.3's {@code DefaultPlayerSkin} UUID mapping when no custom skin texture is set
     *     ({@code Math.floorMod(uuid.hashCode(), 18) < 9}).</li>
     * </ol>
     */
    static boolean detectSlimSkinModel(
        @Nullable PlayerTextures.SkinModel explicitPatchModel,
        @Nullable PlayerTextures.SkinModel parsedTexturesModel,
        @NotNull Collection<ProfileProperty> properties,
        @Nullable UUID fallbackUuid
    ) {
        if (explicitPatchModel != null) {
            return explicitPatchModel == PlayerTextures.SkinModel.SLIM;
        }
        boolean hasCustomSkin = false;
        for (ProfileProperty prop : properties) {
            if (!"textures".equals(prop.getName())) {
                continue;
            }
            try {
                String json = new String(Base64.getDecoder().decode(prop.getValue()), StandardCharsets.UTF_8);
                JsonElement parsed = JsonParser.parseString(json);
                if (!parsed.isJsonObject()) {
                    continue;
                }
                JsonObject root = parsed.getAsJsonObject();
                JsonObject textures = root.has("textures") && root.get("textures").isJsonObject()
                    ? root.getAsJsonObject("textures")
                    : null;
                JsonObject skin = textures != null && textures.has("SKIN") && textures.get("SKIN").isJsonObject()
                    ? textures.getAsJsonObject("SKIN")
                    : null;
                if (skin != null) {
                    hasCustomSkin = true;
                    JsonObject metadata = skin.has("metadata") && skin.get("metadata").isJsonObject()
                        ? skin.getAsJsonObject("metadata")
                        : null;
                    if (metadata != null && metadata.has("model") && metadata.get("model").isJsonPrimitive()) {
                        return "slim".equalsIgnoreCase(metadata.get("model").getAsString());
                    }
                }
            } catch (IllegalArgumentException | JsonParseException ignored) {
            }
        }
        if (parsedTexturesModel == PlayerTextures.SkinModel.SLIM) {
            return true;
        }
        if (hasCustomSkin) {
            return false;
        }
        return fallbackUuid != null && Math.floorMod(fallbackUuid.hashCode(), 18) < 9;
    }

    final class PlayerCombatant implements Combatant {

        private final UUID playerId;
        private final String cachedName;

        public PlayerCombatant(@NotNull UUID playerId, @NotNull String cachedName) {
            this.playerId = playerId;
            this.cachedName = cachedName;
        }

        @Override
        public @NotNull UUID id() {
            return playerId;
        }

        public @Nullable Player player() {
            return Bukkit.getPlayer(playerId);
        }

        @Override
        public @NotNull String displayName() {
            Player player = player();
            return player != null ? player.getName() : cachedName;
        }

        @Override
        public @Nullable Location location() {
            Player player = player();
            return player != null ? player.getLocation() : null;
        }

        @Override
        public boolean isAvailable() {
            Player player = player();
            return player != null && player.isOnline();
        }

        @Override
        public @NotNull Component headComponent() {
            Player player = player();
            return Component.object(
                player != null
                    ? ObjectContents.playerHead().skin(player).hat(true).build()
                    : ObjectContents.playerHead(playerId)
            ).color(NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false);
        }

        @Override
        public boolean hasSlimArms() {
            Player player = player();
            if (player == null) {
                return false;
            }
            PlayerProfile profile = player.getPlayerProfile();
            return Combatant.detectSlimSkinModel(
                null,
                profile.getTextures().getSkinModel(),
                profile.getProperties(),
                profile.getId() != null ? profile.getId() : playerId
            );
        }

        @Override
        public void sendMessage(@NotNull Component message) {
            Player player = player();
            if (player != null) {
                player.sendMessage(message);
            }
        }

        @Override
        public void showBossBar(@NotNull BossBar bossBar) {
            Player player = player();
            if (player != null) {
                player.showBossBar(bossBar);
            }
        }

        @Override
        public void hideBossBar(@NotNull BossBar bossBar) {
            Player player = player();
            if (player != null) {
                player.hideBossBar(bossBar);
            }
        }
    }

    final class DummyCombatant implements Combatant {

        private final DummyNpc dummy;

        public DummyCombatant(@NotNull DummyNpc dummy) {
            this.dummy = dummy;
        }

        public @NotNull DummyNpc dummy() {
            return dummy;
        }

        @Override
        public @NotNull UUID id() {
            return dummy.entityId();
        }

        @Override
        public @NotNull String displayName() {
            return dummy.id();
        }

        @Override
        public @Nullable Location location() {
            return dummy.location();
        }

        @Override
        public boolean isAvailable() {
            return dummy.isAlive();
        }

        @Override
        public @NotNull Component headComponent() {
            return dummy.headComponent();
        }

        @Override
        @SuppressWarnings("UnstableApiUsage")
        public boolean hasSlimArms() {
            var profile = dummy.profile();
            return Combatant.detectSlimSkinModel(
                profile.skinPatch().model(),
                null,
                profile.properties(),
                profile.uuid()
            );
        }

        @Override
        public void sendMessage(@NotNull Component message) {
            // Dummies do not receive chat messages.
        }

        @Override
        public void showBossBar(@NotNull BossBar bossBar) {
            // Dummies do not display bossbars.
        }

        @Override
        public void hideBossBar(@NotNull BossBar bossBar) {
            // Dummies do not display bossbars.
        }
    }
}
