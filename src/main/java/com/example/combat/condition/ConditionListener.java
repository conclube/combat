package com.example.combat.condition;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps players' bottom-right Conditions HUD synchronized across joins and disconnects.
 */
public final class ConditionListener implements Listener {

    private final ConditionManager conditionManager;

    public ConditionListener(@NotNull ConditionManager conditionManager) {
        this.conditionManager = conditionManager;
    }

    @EventHandler
    public void onPlayerJoin(@NotNull PlayerJoinEvent event) {
        conditionManager.syncPlayerHud(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(@NotNull PlayerQuitEvent event) {
        conditionManager.handlePlayerQuit(event.getPlayer());
    }
}
