package com.example.combat.session;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import com.example.combat.dummy.DummyManager;
import com.example.combat.dummy.DummyNpc;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class CombatListener implements Listener {

    private final CombatManager combatManager;
    private final DummyManager dummyManager;

    public CombatListener(@NotNull CombatManager combatManager, @NotNull DummyManager dummyManager) {
        this.combatManager = combatManager;
        this.dummyManager = dummyManager;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPrePlayerAttack(@NotNull PrePlayerAttackEntityEvent event) {
        if (!event.willAttack()) {
            return;
        }

        Combatant target = resolveTarget(event.getAttacked());
        if (target == null) {
            return;
        }

        Player attacker = event.getPlayer();
        if (attacker.getUniqueId().equals(target.id())) {
            return;
        }

        event.setCancelled(true);
        handleCombatHit(attacker, target);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityDamageByEntity(@NotNull EntityDamageByEntityEvent event) {
        Combatant target = resolveTarget(event.getEntity());
        if (target == null) {
            return;
        }

        Player attacker = resolveAttackingPlayer(event);
        if (attacker == null || attacker.getUniqueId().equals(target.id())) {
            return;
        }

        event.setCancelled(true);
        handleCombatHit(attacker, target);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDummyDamage(@NotNull EntityDamageEvent event) {
        if (dummyManager.findByEntity(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityRemove(@NotNull EntityRemoveEvent event) {
        if (event.getCause() == EntityRemoveEvent.Cause.UNLOAD) {
            return;
        }
        DummyNpc dummy = dummyManager.findByEntity(event.getEntity());
        if (dummy != null) {
            dummyManager.forgetEntity(dummy.entityId());
            combatManager.handleEntityRemoved(dummy.entityId(), dummy.id());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerMove(@NotNull PlayerMoveEvent event) {
        Player player = event.getPlayer();
        CombatSession session = combatManager.sessionOf(player.getUniqueId());
        if (session == null || session.rules().freeMovement()) {
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (session.isCurrentTurn(player.getUniqueId())) {
            if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
                combatManager.updateActiveTurnMovementHighlight(session, player, to);
            }
            return;
        }

        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) {
            return;
        }

        // Keep head rotation free and allow falling to the ground, but lock X/Z and upward movement
        event.setTo(new Location(
            from.getWorld(),
            from.getX(),
            Math.min(from.getY(), to.getY()),
            from.getZ(),
            to.getYaw(),
            to.getPitch()
        ));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerJump(@NotNull PlayerJumpEvent event) {
        Player player = event.getPlayer();
        CombatSession session = combatManager.sessionOf(player.getUniqueId());
        if (session != null && !session.rules().freeMovement() && !session.isCurrentTurn(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerTeleport(@NotNull PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        CombatSession session = combatManager.sessionOf(player.getUniqueId());
        if (session == null || session.rules().freeMovement()) {
            return;
        }

        if (session.isCurrentTurn(player.getUniqueId())) {
            Location to = event.getTo();
            if (to != null) {
                combatManager.updateActiveTurnMovementHighlight(session, player, to);
            }
            return;
        }

        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
            || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerQuit(@NotNull PlayerQuitEvent event) {
        combatManager.handleQuit(event.getPlayer());
    }

    private void handleCombatHit(@NotNull Player attacker, @NotNull Combatant target) {
        CombatSession attackerSession = combatManager.sessionOf(attacker.getUniqueId());
        if (attackerSession != null) {
            if (!attackerSession.contains(target.id())) {
                attacker.sendActionBar(Component.text("You are already in combat.", NamedTextColor.RED));
            }
            return;
        }

        if (combatManager.isInCombat(target.id())) {
            attacker.sendActionBar(Component.text(target.displayName() + " is already in combat.", NamedTextColor.RED));
            return;
        }

        combatManager.promptCombat(attacker, target);
    }

    private @Nullable Combatant resolveTarget(@NotNull Entity entity) {
        if (entity instanceof Player player) {
            return Combatant.ofPlayer(player);
        }
        DummyNpc dummy = dummyManager.findByEntity(entity);
        if (dummy != null) {
            return Combatant.ofDummy(dummy);
        }
        return null;
    }

    private static @Nullable Player resolveAttackingPlayer(@NotNull EntityDamageByEntityEvent event) {
        Entity causing = event.getDamageSource().getCausingEntity();
        if (causing instanceof Player player) {
            return player;
        }
        if (event.getDamager() instanceof Player player) {
            return player;
        }
        return null;
    }
}
