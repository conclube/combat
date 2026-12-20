package com.example.combat.dummy;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

@SuppressWarnings("UnstableApiUsage")
public final class DummyManager {

    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    private final JavaPlugin plugin;
    private final Map<String, DummyNpc> dummiesById = new LinkedHashMap<>();
    private final Map<UUID, DummyNpc> dummiesByEntityId = new LinkedHashMap<>();
    private @Nullable Consumer<DummyNpc> profileUpdateListener;
    private final List<Consumer<UUID>> dummyRemovalListeners = new ArrayList<>();

    public DummyManager(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void setProfileUpdateListener(@Nullable Consumer<DummyNpc> listener) {
        this.profileUpdateListener = listener;
    }

    public void addDummyRemovalListener(@NotNull Consumer<UUID> listener) {
        this.dummyRemovalListeners.add(listener);
    }

    public static boolean isValidSkinUsername(@NotNull String username) {
        return VALID_USERNAME.matcher(username).matches();
    }

    public @Nullable DummyNpc findById(@NotNull String id) {
        return dummiesById.get(normalize(id));
    }

    public @Nullable DummyNpc findByEntity(@NotNull Entity entity) {
        return dummiesByEntityId.get(entity.getUniqueId());
    }

    public @Nullable DummyNpc findByEntityId(@NotNull UUID entityId) {
        return dummiesByEntityId.get(entityId);
    }

    public boolean exists(@NotNull String id) {
        return dummiesById.containsKey(normalize(id));
    }

    public @NotNull Collection<DummyNpc> all() {
        return Collections.unmodifiableCollection(dummiesById.values());
    }

    public @NotNull List<String> allIds() {
        return dummiesById.values().stream()
            .map(DummyNpc::id)
            .toList();
    }

    public @NotNull DummyNpc create(@NotNull String id, @NotNull Player creator) {
        return create(id, creator, null);
    }

    public @NotNull DummyNpc create(@NotNull String id, @NotNull Player creator, @Nullable String skinUsername) {
        String key = normalize(id);
        if (dummiesById.containsKey(key)) {
            throw new IllegalArgumentException("A dummy with id '" + id + "' already exists.");
        }

        Location spawnLocation = creator.getLocation().clone();
        ResolvableProfile initialProfile;
        boolean needsAsyncResolve = false;

        if (skinUsername == null || skinUsername.isBlank()) {
            initialProfile = ResolvableProfile.resolvableProfile(creator.getPlayerProfile());
        } else {
            if (!isValidSkinUsername(skinUsername)) {
                throw new IllegalArgumentException("Invalid Minecraft username: '" + skinUsername + "'.");
            }
            Player online = Bukkit.getPlayerExact(skinUsername);
            if (online != null) {
                initialProfile = ResolvableProfile.resolvableProfile(online.getPlayerProfile());
            } else {
                initialProfile = ResolvableProfile.resolvableProfile().name(skinUsername).build();
                needsAsyncResolve = true;
            }
        }

        final ResolvableProfile spawnProfile = initialProfile;
        Mannequin mannequin = spawnLocation.getWorld().spawn(spawnLocation, Mannequin.class, entity -> {
            entity.setProfile(spawnProfile);
            entity.setImmovable(true);
            entity.setPersistent(false);
            entity.customName(Component.text(id, NamedTextColor.AQUA));
            entity.setCustomNameVisible(true);
            entity.setDescription(Component.text("Combat Dummy", NamedTextColor.GRAY));
        });

        DummyNpc dummy = new DummyNpc(id, mannequin, spawnProfile);
        dummiesById.put(key, dummy);
        dummiesByEntityId.put(dummy.entityId(), dummy);

        if (needsAsyncResolve) {
            spawnProfile.resolve()
                .thenAccept(resolved -> {
                    if (resolved.getProperties().isEmpty() || !plugin.isEnabled()) {
                        return;
                    }
                    ResolvableProfile resolvedProfile = ResolvableProfile.resolvableProfile(resolved);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!dummy.isAlive() || dummiesByEntityId.get(dummy.entityId()) != dummy) {
                            return;
                        }
                        dummy.updateProfile(resolvedProfile);
                        Consumer<DummyNpc> listener = profileUpdateListener;
                        if (listener != null) {
                            listener.accept(dummy);
                        }
                    });
                })
                .exceptionally(ex -> null);
        }

        return dummy;
    }

    public boolean remove(@NotNull String id) {
        DummyNpc dummy = dummiesById.remove(normalize(id));
        if (dummy == null) {
            return false;
        }
        dummiesByEntityId.remove(dummy.entityId());
        dummy.remove();
        for (Consumer<UUID> listener : dummyRemovalListeners) {
            listener.accept(dummy.entityId());
        }
        return true;
    }

    public void forgetEntity(@NotNull UUID entityId) {
        DummyNpc dummy = dummiesByEntityId.remove(entityId);
        if (dummy != null) {
            dummiesById.remove(normalize(dummy.id()));
        }
        for (Consumer<UUID> listener : dummyRemovalListeners) {
            listener.accept(entityId);
        }
    }

    public void shutdown() {
        for (DummyNpc dummy : dummiesById.values()) {
            dummy.remove();
        }
        dummiesById.clear();
        dummiesByEntityId.clear();
    }

    private static @NotNull String normalize(@NotNull String id) {
        return id.toLowerCase(Locale.ROOT);
    }
}
