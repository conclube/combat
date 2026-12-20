package com.example.combat.action;

import com.example.combat.pack.ActionBarContributor;
import com.example.combat.pack.InvisibleBossBarContributor;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Always-on passive Combat Action Dock HUD rendered via a private packet-only invisible BossBar
 * directly above the player's real vanilla hotbar for the entire duration of combat.
 *
 * <p>Uses direct {@link ClientboundBossEventPacket} packets so interactive camera menus
 * ({@link ActionBarGui} and {@link ConditionInspectorGui}) can atomically hide and restore the
 * passive bar inside the exact same {@code ClientboundBundlePacket} as their own BossBar layers —
 * eliminating any blank-frame flicker when opening or closing a menu.</p>
 */
public final class CombatActionHud implements Listener {

    private static final int SURVIVAL_BASE_MARGIN = 42;
    private static final int SURVIVAL_EXTENDED_MARGIN = 52;

    private final CombatActionMenu combatActionMenu;
    private final ActionBarGui actionBarGui;
    private final ConditionInspectorGui conditionInspectorGui;
    private final Map<UUID, UUID> activeBarIds = new HashMap<>();
    private final Map<UUID, String> lastRenderKeys = new HashMap<>();
    private final BukkitTask syncTask;

    public CombatActionHud(
        @NotNull JavaPlugin plugin,
        @NotNull CombatActionMenu combatActionMenu,
        @NotNull ActionBarGui actionBarGui,
        @NotNull ConditionInspectorGui conditionInspectorGui
    ) {
        this.combatActionMenu = combatActionMenu;
        this.actionBarGui = actionBarGui;
        this.conditionInspectorGui = conditionInspectorGui;
        this.syncTask = Bukkit.getScheduler().runTaskTimer(plugin, this::syncAll, 5L, 5L);
    }

    /**
     * Atomically hands off hiding the passive Action Dock to an opening camera menu's
     * {@code ClientboundBundlePacket} (main thread only), preventing any blank frame between the
     * passive bar disappearing and the interactive bar appearing.
     */
    public @Nullable Packet<? super ClientGamePacketListener> takeAtomicHidePacket(@NotNull Player player) {
        UUID playerId = player.getUniqueId();
        lastRenderKeys.remove(playerId);
        UUID barId = activeBarIds.remove(playerId);
        if (barId == null) {
            return null;
        }
        return ClientboundBossEventPacket.createRemovePacket(barId);
    }

    /**
     * Atomically hands off showing the passive Action Dock to a closing camera menu's
     * {@code ClientboundBundlePacket} (main thread only), preventing any blank frame between the
     * interactive menu closing and the non-clickable passive bar reappearing.
     */
    public @Nullable Packet<? super ClientGamePacketListener> takeAtomicShowPacket(@NotNull Player player) {
        UUID playerId = player.getUniqueId();
        if (!player.isOnline()
            || player.isDead()
            || !combatActionMenu.isInCombat(playerId)
            || isSuppressed(player)) {
            return null;
        }
        ActionBarGui.ActionBarSnapshot snapshot = combatActionMenu.buildPassiveSnapshot(player);
        if (snapshot == null) {
            return null;
        }
        int bottomMargin = computeBottomMargin(player);
        String renderKey = snapshot.stateKey() + "|" + bottomMargin;
        Component title = ActionBarGui.buildPassiveDockBar(snapshot, bottomMargin);

        UUID existingId = activeBarIds.get(playerId);
        if (existingId != null) {
            if (renderKey.equals(lastRenderKeys.get(playerId))) {
                return null;
            }
            lastRenderKeys.put(playerId, renderKey);
            return ClientboundBossEventPacket.createUpdateNamePacket(createBossEvent(existingId, title));
        }

        UUID barId = UUID.randomUUID();
        activeBarIds.put(playerId, barId);
        lastRenderKeys.put(playerId, renderKey);
        return ClientboundBossEventPacket.createAddPacket(createBossEvent(barId, title));
    }

    /**
     * Immediately syncs this player's passive Action Dock and re-attaches it behind any newly shown
     * {@code TurnQueueBossBar} so the turn queue stays in slot 0.
     */
    public void syncAndReorderAfterTurnQueue(@NotNull Player player) {
        syncPlayer(player);
        UUID playerId = player.getUniqueId();
        UUID barId = activeBarIds.get(playerId);
        if (barId == null || !player.isOnline()) {
            return;
        }
        ActionBarGui.ActionBarSnapshot snapshot = combatActionMenu.buildPassiveSnapshot(player);
        if (snapshot == null) {
            return;
        }
        int bottomMargin = computeBottomMargin(player);
        Component title = ActionBarGui.buildPassiveDockBar(snapshot, bottomMargin);
        sendPacket(player, ClientboundBossEventPacket.createRemovePacket(barId));
        sendPacket(player, ClientboundBossEventPacket.createAddPacket(createBossEvent(barId, title)));
    }

    public void syncPlayer(@NotNull Player player) {
        UUID playerId = player.getUniqueId();
        boolean inCombat = player.isOnline() && !player.isDead() && combatActionMenu.isInCombat(playerId);

        if (!inCombat || isSuppressed(player)) {
            hide(player);
            return;
        }

        ActionBarGui.ActionBarSnapshot snapshot = combatActionMenu.buildPassiveSnapshot(player);
        if (snapshot == null) {
            hide(player);
            return;
        }

        int bottomMargin = computeBottomMargin(player);
        String renderKey = snapshot.stateKey() + "|" + bottomMargin;
        UUID barId = activeBarIds.get(playerId);
        if (barId == null) {
            barId = UUID.randomUUID();
            Component title = ActionBarGui.buildPassiveDockBar(snapshot, bottomMargin);
            activeBarIds.put(playerId, barId);
            lastRenderKeys.put(playerId, renderKey);
            sendPacket(player, ClientboundBossEventPacket.createAddPacket(createBossEvent(barId, title)));
            return;
        }

        if (!renderKey.equals(lastRenderKeys.get(playerId))) {
            Component title = ActionBarGui.buildPassiveDockBar(snapshot, bottomMargin);
            lastRenderKeys.put(playerId, renderKey);
            sendPacket(player, ClientboundBossEventPacket.createUpdateNamePacket(createBossEvent(barId, title)));
        }
    }

    public void hide(@NotNull Player player) {
        UUID playerId = player.getUniqueId();
        lastRenderKeys.remove(playerId);
        UUID barId = activeBarIds.remove(playerId);
        if (barId != null && player.isOnline()) {
            sendPacket(player, ClientboundBossEventPacket.createRemovePacket(barId));
        }
    }

    public void shutdown() {
        syncTask.cancel();
        for (Map.Entry<UUID, UUID> entry : activeBarIds.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && player.isOnline()) {
                sendPacket(player, ClientboundBossEventPacket.createRemovePacket(entry.getValue()));
            }
        }
        activeBarIds.clear();
        lastRenderKeys.clear();
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        activeBarIds.remove(playerId);
        lastRenderKeys.remove(playerId);
    }

    private void syncAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            syncPlayer(player);
        }
        for (UUID id : List.copyOf(activeBarIds.keySet())) {
            if (Bukkit.getPlayer(id) == null) {
                activeBarIds.remove(id);
                lastRenderKeys.remove(id);
            }
        }
    }

    private static @NotNull BossEvent createBossEvent(@NotNull UUID id, @NotNull Component title) {
        BossEvent event = new BossEvent(
            id,
            PaperAdventure.asVanilla(title),
            toNmsColor(InvisibleBossBarContributor.INVISIBLE_COLOR),
            toNmsOverlay(InvisibleBossBarContributor.INVISIBLE_OVERLAY)
        ) {};
        event.setProgress(0.0F);
        return event;
    }

    private static @NotNull BossEvent.BossBarColor toNmsColor(@NotNull net.kyori.adventure.bossbar.BossBar.Color color) {
        return switch (color) {
            case PINK -> BossEvent.BossBarColor.PINK;
            case BLUE -> BossEvent.BossBarColor.BLUE;
            case RED -> BossEvent.BossBarColor.RED;
            case GREEN -> BossEvent.BossBarColor.GREEN;
            case YELLOW -> BossEvent.BossBarColor.YELLOW;
            case PURPLE -> BossEvent.BossBarColor.PURPLE;
            case WHITE -> BossEvent.BossBarColor.WHITE;
        };
    }

    private static @NotNull BossEvent.BossBarOverlay toNmsOverlay(@NotNull net.kyori.adventure.bossbar.BossBar.Overlay overlay) {
        return switch (overlay) {
            case PROGRESS -> BossEvent.BossBarOverlay.PROGRESS;
            case NOTCHED_6 -> BossEvent.BossBarOverlay.NOTCHED_6;
            case NOTCHED_10 -> BossEvent.BossBarOverlay.NOTCHED_10;
            case NOTCHED_12 -> BossEvent.BossBarOverlay.NOTCHED_12;
            case NOTCHED_20 -> BossEvent.BossBarOverlay.NOTCHED_20;
        };
    }

    private static void sendPacket(@NotNull Player player, @NotNull Packet<? super ClientGamePacketListener> packet) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        handle.connection.send(packet);
    }

    private boolean isSuppressed(@NotNull Player player) {
        UUID id = player.getUniqueId();
        if (actionBarGui.isOpen(id) || conditionInspectorGui.isOpen(id)) {
            return true;
        }
        InventoryType topType = player.getOpenInventory().getTopInventory().getType();
        return topType != InventoryType.CRAFTING;
    }

    private static int computeBottomMargin(@NotNull Player player) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return ActionBarContributor.DOCK_BOTTOM_MARGIN;
        }
        AttributeInstance armorAttr = player.getAttribute(Attribute.ARMOR);
        double armor = armorAttr != null ? armorAttr.getValue() : 0.0;
        boolean hasExtraRow = armor > 0.0
            || player.getAbsorptionAmount() > 0.0
            || player.getRemainingAir() < player.getMaximumAir()
            || player.getVehicle() instanceof LivingEntity;
        return hasExtraRow ? SURVIVAL_EXTENDED_MARGIN : SURVIVAL_BASE_MARGIN;
    }
}
