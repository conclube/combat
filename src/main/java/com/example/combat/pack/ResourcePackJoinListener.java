package com.example.combat.pack;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.jetbrains.annotations.NotNull;

public final class ResourcePackJoinListener implements Listener {

    private final ResourcePackService packService;

    public ResourcePackJoinListener(@NotNull ResourcePackService packService) {
        this.packService = packService;
    }

    @EventHandler
    public void onPlayerJoin(@NotNull PlayerJoinEvent event) {
        packService.sendTo(event.getPlayer());
    }
}
