package com.example.combat.dummy;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Location;
import org.bukkit.entity.Mannequin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

@SuppressWarnings("UnstableApiUsage")
public final class DummyNpc {

    private final String id;
    private final UUID entityId;
    private final Mannequin entity;
    private volatile ResolvableProfile profile;

    public DummyNpc(@NotNull String id, @NotNull Mannequin entity, @NotNull ResolvableProfile profile) {
        this.id = id;
        this.entityId = entity.getUniqueId();
        this.entity = entity;
        this.profile = profile;
    }

    public @NotNull String id() {
        return id;
    }

    public @NotNull UUID entityId() {
        return entityId;
    }

    public @NotNull Mannequin entity() {
        return entity;
    }

    public @NotNull ResolvableProfile profile() {
        return profile;
    }

    public void updateProfile(@NotNull ResolvableProfile updated) {
        this.profile = updated;
        if (isAlive()) {
            entity.setProfile(updated);
        }
    }

    public boolean isAlive() {
        return entity.isValid() && !entity.isDead();
    }

    public @Nullable Location location() {
        return isAlive() ? entity.getLocation() : null;
    }

    public @NotNull Component headComponent() {
        return Component.object(
            ObjectContents.playerHead()
                .skin(profile)
                .hat(true)
                .build()
        ).color(NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false);
    }

    public boolean teleport(@NotNull Location destination) {
        if (!isAlive()) {
            return false;
        }
        return entity.teleport(destination);
    }

    public void remove() {
        if (entity.isValid()) {
            entity.remove();
        }
    }
}
