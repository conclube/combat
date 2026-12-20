package com.example.combat.action;

import com.example.combat.session.CombatManager;
import com.example.combat.session.CombatSession;
import com.example.combat.session.Combatant;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Free-look combat crosshair targeting controller:
 * <ul>
 *     <li>While a player is in an active {@link CombatSession} with no menu open (free to look around),
 *     raytraces directly along their crosshair every tick ({@link FluidCollisionMode#NEVER}, ignoring
 *     fluids and passable foliage while stopping on solid blocks and intervening living entities).</li>
 *     <li>When the crosshair directly hits another combatant (player or dummy NPC) in the same combat
 *     session, applies a <b>viewer-private packet-only glowing outline</b> ({@code FLAG_GLOWING}) so
 *     only that viewer sees the highlight without mutating server-side entity state.</li>
 *     <li>Temporarily boosts the viewer's client-only {@link Attributes#ENTITY_INTERACTION_RANGE} to
 *     {@code 64.0} strictly while hovering a valid combatant (never modifying server-side reach), so
 *     Right-Clicking the glowing target works cleanly at any line-of-sight range — even empty-handed —
 *     without accidentally using held items or placing blocks.</li>
 *     <li>Right-Clicking the glowing target opens a target-scoped {@link ActionBarGui} showing only the
 *     actions the viewer can currently perform that directly involve that hovered combatant.</li>
 * </ul>
 */
public final class CombatTargetHoverController implements Listener {

    private static final String NETTY_HANDLER_NAME = "combat_target_hover";
    private static final String ACTION_BAR_HANDLER_NAME = "combat_action_bar";
    private static final String INSPECTOR_HANDLER_NAME = "combat_condition_inspector";

    private static final int SHARED_FLAGS_ID = 0;
    private static final byte FLAG_GLOWING = 1 << 6;
    private static final double MAX_HOVER_RANGE = 64.0;
    private static final float EYE_CATCHER_SIZE = 1.5F;
    private static final long USE_SUPPRESS_NANOS = Duration.ofMillis(150).toNanos();
    private static final long CLOSE_REOPEN_COOLDOWN_NANOS = Duration.ofMillis(160).toNanos();
    private static final long OPEN_DEBOUNCE_NANOS = Duration.ofMillis(150).toNanos();

    private final JavaPlugin plugin;
    private final CombatManager combatManager;
    private final CombatActionMenu combatActionMenu;
    private final ActionBarGui actionBarGui;
    private final ConditionInspectorGui conditionInspectorGui;
    private final Map<UUID, HoverState> states = new ConcurrentHashMap<>();
    private final BukkitTask tickTask;

    public CombatTargetHoverController(
        @NotNull JavaPlugin plugin,
        @NotNull CombatManager combatManager,
        @NotNull CombatActionMenu combatActionMenu,
        @NotNull ActionBarGui actionBarGui,
        @NotNull ConditionInspectorGui conditionInspectorGui
    ) {
        this.plugin = plugin;
        this.combatManager = combatManager;
        this.combatActionMenu = combatActionMenu;
        this.actionBarGui = actionBarGui;
        this.conditionInspectorGui = conditionInspectorGui;
        this.tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickAll, 1L, 1L);
    }

    /**
     * Immediately clears hover glow, sky-catcher, and boosted reach when a camera menu opens for
     * {@code viewer}, and arms a brief close-reopen cooldown when a menu closes so a closing
     * Right-Click never bounces the menu back open.
     */
    public void onMenuStateChanged(@NotNull Player viewer) {
        HoverState state = states.get(viewer.getUniqueId());
        if (state == null) {
            return;
        }
        if (actionBarGui.isOpen(viewer.getUniqueId()) || conditionInspectorGui.isOpen(viewer.getUniqueId())) {
            clearHoverMainThread(viewer, state, true);
        } else {
            long until = System.nanoTime() + CLOSE_REOPEN_COOLDOWN_NANOS;
            if (until > state.suppressUseUntilNanos) {
                state.suppressUseUntilNanos = until;
            }
        }
    }

    public void shutdown() {
        tickTask.cancel();
        for (Map.Entry<UUID, HoverState> entry : List.copyOf(states.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            HoverState state = entry.getValue();
            if (player != null && player.isOnline()) {
                clearHoverMainThread(player, state, true);
                detachHandler(state);
            }
        }
        states.clear();
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        HoverState state = states.remove(event.getPlayer().getUniqueId());
        if (state != null) {
            detachHandler(state);
        }
    }

    @EventHandler
    public void onWorldChange(@NotNull PlayerChangedWorldEvent event) {
        HoverState state = states.get(event.getPlayer().getUniqueId());
        if (state != null) {
            clearHoverMainThread(event.getPlayer(), state, true);
        }
    }

    // -------------------------------------------------------------------------
    // 20 Hz Free-Look Crosshair Raytrace & Glow Sync
    // -------------------------------------------------------------------------

    private void tickAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID playerId = player.getUniqueId();
            CombatSession session = combatManager.sessionOf(playerId);
            boolean inCombat = !player.isDead()
                && session != null
                && combatManager.isSessionActive(session)
                && session.contains(playerId);

            if (!inCombat) {
                HoverState existing = states.remove(playerId);
                if (existing != null) {
                    clearHoverMainThread(player, existing, true);
                    detachHandler(existing);
                }
                continue;
            }

            HoverState state = ensureStateAttached(player);
            if (state == null) {
                continue;
            }

            // Refresh valid session combatant entity IDs for this tick
            Map<Integer, EntityTarget> sessionTargets = collectSessionTargets(player, session);
            Map<Integer, UUID> idMap = new HashMap<>(sessionTargets.size());
            for (Map.Entry<Integer, EntityTarget> e : sessionTargets.entrySet()) {
                idMap.put(e.getKey(), e.getValue().combatant().id());
            }
            state.sessionTargetIds = idMap;

            if (!isFreeLookingInCombat(player, state, false)) {
                clearHoverMainThread(player, state, true);
                continue;
            }

            EntityTarget hit = raytraceHoveredCombatant(player, sessionTargets);
            int newEntityId = hit != null ? hit.entity().getEntityId() : -1;
            int oldEntityId = state.hoveredEntityId;

            if (newEntityId == oldEntityId) {
                // Keep cached real sharedFlags fresh in case entity metadata changed quietly
                if (hit != null) {
                    state.hoveredRealSharedFlags = readSharedFlags(((CraftEntity) hit.entity()).getHandle());
                }
            } else {
                applyHoverTransitionMainThread(player, state, hit);
            }

            syncSkyCatcherMainThread(player, state);
        }

        // Prune any disconnected entries
        states.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
    }

    private boolean isFreeLookingInCombat(
        @NotNull Player viewer,
        @NotNull HoverState state,
        boolean respectPendingOpen
    ) {
        UUID viewerId = viewer.getUniqueId();
        if (!viewer.isOnline() || viewer.isDead() || viewer.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        if (respectPendingOpen && System.nanoTime() < state.suppressUseUntilNanos) {
            return false;
        }
        if (actionBarGui.isOpen(viewerId) || conditionInspectorGui.isOpen(viewerId)) {
            return false;
        }
        if (state.dialogOpen) {
            return false;
        }
        if (viewer.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            return false;
        }
        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        if (handle.getCamera() != handle) {
            return false;
        }
        Channel channel = state.channel;
        if (!channel.isActive()) {
            return false;
        }
        return channel.pipeline().get(ACTION_BAR_HANDLER_NAME) == null
            && channel.pipeline().get(INSPECTOR_HANDLER_NAME) == null;
    }

    private static @NotNull Map<Integer, EntityTarget> collectSessionTargets(
        @NotNull Player viewer,
        @NotNull CombatSession session
    ) {
        UUID viewerId = viewer.getUniqueId();
        World viewerWorld = viewer.getWorld();
        Map<Integer, EntityTarget> targets = new HashMap<>();

        for (Combatant participant : session.participants()) {
            if (participant.id().equals(viewerId) || !participant.isAvailable()) {
                continue;
            }
            Entity entity = resolveCombatantEntity(participant);
            if (entity == null || !entity.isValid() || entity.isDead()) {
                continue;
            }
            if (!viewerWorld.equals(entity.getWorld())) {
                continue;
            }
            if (entity instanceof Player otherPlayer) {
                if (otherPlayer.getGameMode() == GameMode.SPECTATOR || !viewer.canSee(otherPlayer)) {
                    continue;
                }
            }
            if (entity instanceof LivingEntity living && living.isInvisible()) {
                continue;
            }
            targets.put(entity.getEntityId(), new EntityTarget(participant, entity));
        }
        return targets;
    }

    private static @Nullable EntityTarget raytraceHoveredCombatant(
        @NotNull Player viewer,
        @NotNull Map<Integer, EntityTarget> sessionTargets
    ) {
        if (sessionTargets.isEmpty()) {
            return null;
        }
        Location eye = viewer.getEyeLocation();
        World world = eye.getWorld();
        if (world == null) {
            return null;
        }
        Vector dir = eye.getDirection();
        UUID viewerId = viewer.getUniqueId();

        // Direct crosshair raytrace ignoring fluids (water/lava) & passable foliage,
        // while stopping on solid blocks and any closer living entity blocking line of sight.
        RayTraceResult hit = world.rayTrace(
            eye,
            dir,
            MAX_HOVER_RANGE,
            FluidCollisionMode.NEVER,
            true,
            0.0,
            entity -> isRaytraceableEntity(viewer, viewerId, entity)
        );
        if (hit == null || hit.getHitEntity() == null) {
            return null;
        }
        return sessionTargets.get(hit.getHitEntity().getEntityId());
    }

    private static boolean isRaytraceableEntity(
        @NotNull Player viewer,
        @NotNull UUID viewerId,
        @NotNull Entity entity
    ) {
        if (entity.getUniqueId().equals(viewerId) || entity.isDead()) {
            return false;
        }
        if (!(entity instanceof LivingEntity living) || living.isInvisible()) {
            return false;
        }
        if (entity instanceof Player other) {
            return other.getGameMode() != GameMode.SPECTATOR && viewer.canSee(other);
        }
        return true;
    }

    private static @Nullable Entity resolveCombatantEntity(@NotNull Combatant combatant) {
        if (combatant instanceof Combatant.PlayerCombatant pc) {
            return pc.player();
        }
        if (combatant instanceof Combatant.DummyCombatant dc) {
            return dc.dummy().isAlive() ? dc.dummy().entity() : null;
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Packet-Only Glow & Client-Only Entity Reach Sync
    // -------------------------------------------------------------------------

    private void applyHoverTransitionMainThread(
        @NotNull Player viewer,
        @NotNull HoverState state,
        @Nullable EntityTarget newTarget
    ) {
        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        int oldEntityId = state.hoveredEntityId;
        Entity oldEntity = state.hoveredEntity;
        byte oldRestoreFlags = (oldEntity != null && oldEntity.isValid())
            ? readSharedFlags(((CraftEntity) oldEntity).getHandle())
            : state.hoveredRealSharedFlags;

        int newEntityId = newTarget != null ? newTarget.entity().getEntityId() : -1;
        UUID newCombatantId = newTarget != null ? newTarget.combatant().id() : null;
        byte newRealFlags = newTarget != null
            ? readSharedFlags(((CraftEntity) newTarget.entity()).getHandle())
            : 0;
        AttributeInstance realReachCopy = copyRealEntityReachAttribute(handle);
        boolean wasBoosted = state.reachBoosted;
        boolean shouldBoost = (newEntityId != -1) && !state.skyCatcherActive;

        state.hoveredEntityId = newEntityId;
        state.hoveredCombatantId = newCombatantId;
        state.hoveredEntity = newTarget != null ? newTarget.entity() : null;
        state.hoveredRealSharedFlags = newRealFlags;
        state.cachedRealReachAttribute = realReachCopy;
        state.reachBoosted = shouldBoost;

        Channel channel = state.channel;
        if (!channel.isActive()) {
            return;
        }

        channel.eventLoop().execute(() -> {
            if (!channel.isActive()) {
                return;
            }
            if (oldEntityId != -1) {
                sendRaw(channel, buildSharedFlagsPacket(oldEntityId, oldRestoreFlags));
            }
            if (newEntityId != -1) {
                sendRaw(channel, buildSharedFlagsPacket(newEntityId, (byte) (newRealFlags | FLAG_GLOWING)));
            }
            if (shouldBoost && !wasBoosted) {
                sendRaw(channel, new ClientboundUpdateAttributesPacket(
                    state.viewerEntityId,
                    List.of(createBoostedEntityReachAttribute())
                ));
            } else if (!shouldBoost && wasBoosted) {
                sendRaw(channel, new ClientboundUpdateAttributesPacket(
                    state.viewerEntityId,
                    List.of(realReachCopy)
                ));
            }
        });
    }

    /**
     * Maintains a compact viewer-private {@code Interaction} box ({@code 1.5 x 1.5 x 1.5}, {@code response = false})
     * wrapping the player's own eye whenever both hands are empty in free-look combat. Because
     * {@code bb.contains(eye)} holds at distance {@code 0.0} in all 360° directions, empty-handed
     * Right-Clicks in open air or toward distant terrain ({@code > 4.5m}) are never occluded by hills/walls
     * and never lag behind fast camera turns; clicking it runs a live crosshair raytrace to decide between
     * target-scoped and general Action Bar.
     */
    private void syncSkyCatcherMainThread(
        @NotNull Player viewer,
        @NotNull HoverState state
    ) {
        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        boolean bothHandsEmpty = handle.getMainHandItem().isEmpty() && handle.getOffhandItem().isEmpty();
        boolean wantSkyCatcher = bothHandsEmpty && !state.dialogOpen;

        if (!wantSkyCatcher) {
            if (!state.skyCatcherActive) {
                return;
            }
            int removeId = state.skyCatcherEntityId;
            state.skyCatcherActive = false;
            state.skyCatcherEntityId = -1;
            state.skyCatcherEntity = null;
            boolean needBoost = (state.hoveredEntityId != -1) && !state.reachBoosted;
            if (needBoost) {
                state.reachBoosted = true;
                state.cachedRealReachAttribute = copyRealEntityReachAttribute(handle);
            }
            Channel channel = state.channel;
            if (!channel.isActive()) {
                return;
            }
            channel.eventLoop().execute(() -> {
                if (!channel.isActive()) {
                    return;
                }
                if (removeId != -1) {
                    sendRaw(channel, new ClientboundRemoveEntitiesPacket(removeId));
                }
                if (needBoost) {
                    sendRaw(channel, new ClientboundUpdateAttributesPacket(
                        state.viewerEntityId,
                        List.of(createBoostedEntityReachAttribute())
                    ));
                }
            });
            return;
        }

        Location eye = viewer.getEyeLocation();
        double cx = eye.getX();
        double cy = eye.getY() - (EYE_CATCHER_SIZE * 0.5);
        double cz = eye.getZ();

        if (!state.skyCatcherActive || state.skyCatcherEntity == null) {
            Interaction catcher = new Interaction(EntityTypes.INTERACTION, handle.level());
            catcher.setWidth(EYE_CATCHER_SIZE);
            catcher.setHeight(EYE_CATCHER_SIZE);
            catcher.setResponse(false);
            catcher.refreshDimensions();
            catcher.setSilent(true);
            catcher.setNoGravity(true);
            catcher.setPos(cx, cy, cz);

            int catcherId = catcher.getId();
            var metadata = catcher.getEntityData().getNonDefaultValues();
            boolean dropBoost = state.reachBoosted;
            AttributeInstance realReachCopy = dropBoost ? copyRealEntityReachAttribute(handle) : null;

            state.skyCatcherEntity = catcher;
            state.skyCatcherEntityId = catcherId;
            state.skyCatcherActive = true;
            if (dropBoost) {
                state.reachBoosted = false;
                state.cachedRealReachAttribute = realReachCopy;
            }

            Channel channel = state.channel;
            if (!channel.isActive()) {
                return;
            }
            channel.eventLoop().execute(() -> {
                if (!channel.isActive()) {
                    return;
                }
                List<Packet<? super ClientGamePacketListener>> spawn = new ArrayList<>();
                spawn.add(new ClientboundAddEntityPacket(
                    catcherId,
                    catcher.getUUID(),
                    cx, cy, cz,
                    0.0F, 0.0F,
                    catcher.getType(),
                    0,
                    Vec3.ZERO,
                    0.0
                ));
                if (metadata != null && !metadata.isEmpty()) {
                    spawn.add(new ClientboundSetEntityDataPacket(catcherId, metadata));
                }
                if (dropBoost && realReachCopy != null) {
                    spawn.add(new ClientboundUpdateAttributesPacket(
                        state.viewerEntityId,
                        List.of(realReachCopy)
                    ));
                }
                sendRaw(channel, new ClientboundBundlePacket(spawn));
            });
            return;
        }

        Interaction catcher = state.skyCatcherEntity;
        if (Math.abs(catcher.getX() - cx) > 0.15
            || Math.abs(catcher.getY() - cy) > 0.15
            || Math.abs(catcher.getZ() - cz) > 0.15) {
            catcher.setPos(cx, cy, cz);
            Packet<? super ClientGamePacketListener> syncPacket = ClientboundEntityPositionSyncPacket.of(catcher);
            Channel channel = state.channel;
            if (channel.isActive()) {
                channel.eventLoop().execute(() -> {
                    if (channel.isActive() && state.skyCatcherActive) {
                        sendRaw(channel, syncPacket);
                    }
                });
            }
        }
    }

    private void clearHoverMainThread(@NotNull Player viewer, @NotNull HoverState state, boolean sendRestore) {
        int oldEntityId = state.hoveredEntityId;
        int oldSkyCatcherId = state.skyCatcherActive ? state.skyCatcherEntityId : -1;
        boolean wasBoosted = state.reachBoosted;
        if (oldEntityId == -1 && oldSkyCatcherId == -1 && !wasBoosted) {
            return;
        }

        Entity oldEntity = state.hoveredEntity;
        byte restoreFlags = (oldEntity != null && oldEntity.isValid())
            ? readSharedFlags(((CraftEntity) oldEntity).getHandle())
            : state.hoveredRealSharedFlags;
        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        AttributeInstance realReachCopy = copyRealEntityReachAttribute(handle);

        state.hoveredEntityId = -1;
        state.hoveredCombatantId = null;
        state.hoveredEntity = null;
        state.skyCatcherActive = false;
        state.skyCatcherEntityId = -1;
        state.skyCatcherEntity = null;
        state.reachBoosted = false;
        state.cachedRealReachAttribute = realReachCopy;

        if (!sendRestore || !state.channel.isActive()) {
            return;
        }

        Channel channel = state.channel;
        channel.eventLoop().execute(() -> {
            if (!channel.isActive()) {
                return;
            }
            if (oldEntityId != -1) {
                sendRaw(channel, buildSharedFlagsPacket(oldEntityId, restoreFlags));
            }
            if (oldSkyCatcherId != -1) {
                sendRaw(channel, new ClientboundRemoveEntitiesPacket(oldSkyCatcherId));
            }
            if (wasBoosted) {
                sendRaw(channel, new ClientboundUpdateAttributesPacket(
                    state.viewerEntityId,
                    List.of(realReachCopy)
                ));
            }
        });
    }

    private static void clearHoverOnEventLoop(@NotNull HoverState state, @NotNull ChannelHandlerContext ctx) {
        int oldEntityId = state.hoveredEntityId;
        int oldSkyCatcherId = state.skyCatcherActive ? state.skyCatcherEntityId : -1;
        byte restoreFlags = state.hoveredRealSharedFlags;
        boolean wasBoosted = state.reachBoosted;
        AttributeInstance realReach = state.cachedRealReachAttribute;

        state.hoveredEntityId = -1;
        state.hoveredCombatantId = null;
        state.hoveredEntity = null;
        state.skyCatcherActive = false;
        state.skyCatcherEntityId = -1;
        state.skyCatcherEntity = null;
        state.reachBoosted = false;

        if (!ctx.channel().isActive()) {
            return;
        }
        if (oldEntityId != -1) {
            ctx.writeAndFlush(buildSharedFlagsPacket(oldEntityId, restoreFlags));
        }
        if (oldSkyCatcherId != -1) {
            ctx.writeAndFlush(new ClientboundRemoveEntitiesPacket(oldSkyCatcherId));
        }
        if (wasBoosted && realReach != null) {
            ctx.writeAndFlush(new ClientboundUpdateAttributesPacket(state.viewerEntityId, List.of(realReach)));
        }
    }

    // -------------------------------------------------------------------------
    // Netty Pipeline Lifecycle
    // -------------------------------------------------------------------------

    private @Nullable HoverState ensureStateAttached(@NotNull Player viewer) {
        UUID viewerId = viewer.getUniqueId();
        HoverState existing = states.get(viewerId);
        if (existing != null && existing.channel.isActive()) {
            return existing;
        }

        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        Channel channel = handle.connection.connection.channel;
        if (channel == null || !channel.isActive()) {
            return null;
        }

        Location loc = viewer.getLocation();
        HoverState created = new HoverState(
            viewer,
            handle.getId(),
            channel,
            loc.getYaw(),
            loc.getPitch(),
            copyRealEntityReachAttribute(handle)
        );
        states.put(viewerId, created);

        channel.eventLoop().execute(() -> {
            if (!channel.isActive() || states.get(viewerId) != created) {
                return;
            }
            if (channel.pipeline().get(NETTY_HANDLER_NAME) != null) {
                channel.pipeline().remove(NETTY_HANDLER_NAME);
            }
            String anchor = "packet_handler";
            if (channel.pipeline().get(ACTION_BAR_HANDLER_NAME) != null) {
                anchor = ACTION_BAR_HANDLER_NAME;
            } else if (channel.pipeline().get(INSPECTOR_HANDLER_NAME) != null) {
                anchor = INSPECTOR_HANDLER_NAME;
            }
            channel.pipeline().addBefore(anchor, NETTY_HANDLER_NAME, new HoverPacketHandler(created));
        });

        return created;
    }

    private static void detachHandler(@NotNull HoverState state) {
        Channel channel = state.channel;
        if (!channel.isActive()) {
            return;
        }
        channel.eventLoop().execute(() -> {
            if (channel.isActive() && channel.pipeline().get(NETTY_HANDLER_NAME) != null) {
                channel.pipeline().remove(NETTY_HANDLER_NAME);
            }
        });
    }

    private static void sendRaw(@NotNull Channel channel, @NotNull Packet<?> packet) {
        if (!channel.isActive()) {
            return;
        }
        ChannelHandlerContext ctx = channel.pipeline().context(NETTY_HANDLER_NAME);
        if (ctx != null) {
            ctx.writeAndFlush(packet);
        } else {
            channel.writeAndFlush(packet);
        }
    }

    // -------------------------------------------------------------------------
    // Netty Packet Handler (Glow Preservation + Right-Click Target Menu)
    // -------------------------------------------------------------------------

    private final class HoverPacketHandler extends ChannelDuplexHandler {

        private final HoverState state;

        HoverPacketHandler(@NotNull HoverState state) {
            this.state = state;
        }

        private boolean isCameraMenuActive(@NotNull ChannelHandlerContext ctx) {
            return actionBarGui.isOpen(state.viewerId)
                || conditionInspectorGui.isOpen(state.viewerId)
                || ctx.pipeline().get(ACTION_BAR_HANDLER_NAME) != null
                || ctx.pipeline().get(INSPECTOR_HANDLER_NAME) != null;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (!(msg instanceof Packet<?> packet)) {
                super.channelRead(ctx, msg);
                return;
            }
            if (isCameraMenuActive(ctx)) {
                // Any Right-Click while a camera menu is active closes that menu; arm cooldown immediately
                // so a trailing OFF_HAND packet never bounces the Action Bar back open.
                if (packet instanceof ServerboundInteractPacket
                    || packet instanceof ServerboundUseItemPacket
                    || packet instanceof ServerboundUseItemOnPacket) {
                    long until = System.nanoTime() + CLOSE_REOPEN_COOLDOWN_NANOS;
                    if (until > state.suppressUseUntilNanos) {
                        state.suppressUseUntilNanos = until;
                    }
                }
                super.channelRead(ctx, msg);
                return;
            }

            // Swallow harmless left-clicks aimed at our packet-only empty-hand eye catcher
            if (packet instanceof ServerboundAttackPacket attack) {
                state.dialogOpen = false;
                if (state.skyCatcherActive && attack.entityId() == state.skyCatcherEntityId) {
                    return;
                }
                super.channelRead(ctx, msg);
                return;
            }

            // Any gameplay action proves no Paper Dialog is open (covers ESC-dismissed dialogs)
            if (packet instanceof ServerboundPlayerActionPacket
                || packet instanceof ServerboundPunchPacket
                || packet instanceof ServerboundSetCarriedItemPacket) {
                state.dialogOpen = false;
                super.channelRead(ctx, msg);
                return;
            }

            // Detect free-look return after a player dismisses a Paper Dialog via ESC
            if (packet instanceof ServerboundMovePlayerPacket move && move.hasRotation()) {
                float yaw = move.getYRot(state.lastObservedYaw);
                float pitch = move.getXRot(state.lastObservedPitch);
                if (state.dialogOpen
                    && (Math.abs(yaw - state.lastObservedYaw) > 0.01F || Math.abs(pitch - state.lastObservedPitch) > 0.01F)) {
                    state.dialogOpen = false;
                }
                state.lastObservedYaw = yaw;
                state.lastObservedPitch = pitch;
                super.channelRead(ctx, msg);
                return;
            }

            if (packet instanceof ServerboundPlayerInputPacket input) {
                if (state.dialogOpen) {
                    var in = input.input();
                    if (in.forward() || in.backward() || in.left() || in.right() || in.jump() || in.shift() || in.sprint()) {
                        state.dialogOpen = false;
                    }
                }
                super.channelRead(ctx, msg);
                return;
            }

            long now = System.nanoTime();

            // Swallow duplicate OFF_HAND interact / same-frame item use immediately after triggering target menu
            if (now < state.suppressUseUntilNanos) {
                if (packet instanceof ServerboundInteractPacket) {
                    return;
                }
                if (packet instanceof ServerboundUseItemPacket use) {
                    if (use.sequence() >= 0) {
                        ctx.writeAndFlush(new ClientboundBlockChangedAckPacket(use.sequence()));
                    }
                    return;
                }
                if (packet instanceof ServerboundUseItemOnPacket useOn) {
                    if (useOn.sequence() >= 0) {
                        ctx.writeAndFlush(new ClientboundBlockChangedAckPacket(useOn.sequence()));
                    }
                    return;
                }
            }

            // 1. Right-Click on an entity: receiving any gameplay click proves no Dialog is open
            if (packet instanceof ServerboundInteractPacket interact) {
                state.dialogOpen = false;
                int entityId = interact.entityId();
                if (state.skyCatcherActive && entityId == state.skyCatcherEntityId) {
                    triggerEyeCatcherOpen(ctx, now);
                    return;
                }
                int hoveredId = state.hoveredEntityId;
                UUID hoveredCombatant = state.hoveredCombatantId;
                if (hoveredId != -1 && entityId == hoveredId && hoveredCombatant != null) {
                    triggerTargetMenuOpen(ctx, now, hoveredCombatant, false);
                    return;
                }
                UUID flickTarget = state.sessionTargetIds.get(entityId);
                if (flickTarget != null) {
                    triggerTargetMenuOpen(ctx, now, flickTarget, true);
                    return;
                }
                triggerGeneralMenuOpen(ctx, now, null, null);
                return;
            }

            // 2. Right-Click on a block: target-scoped if a combatant behind foliage is glowing, else general menu
            if (packet instanceof ServerboundUseItemOnPacket useOn) {
                state.dialogOpen = false;
                if (useOn.sequence() >= 0) {
                    ctx.writeAndFlush(new ClientboundBlockChangedAckPacket(useOn.sequence()));
                }
                UUID hoveredCombatant = state.hoveredCombatantId;
                if (state.hoveredEntityId != -1 && hoveredCombatant != null) {
                    triggerTargetMenuOpen(ctx, now, hoveredCombatant, false);
                } else {
                    BlockPos clickedPos = useOn.hitResult().getBlockPos();
                    BlockPos placedPos = clickedPos.relative(useOn.hitResult().getDirection());
                    triggerGeneralMenuOpen(ctx, now, clickedPos, placedPos);
                }
                return;
            }

            // 3. Right-Click in open air (while holding any main-hand or off-hand item):
            //    open target menu if aiming at a glowing combatant, else general Action Bar
            if (packet instanceof ServerboundUseItemPacket use) {
                state.dialogOpen = false;
                if (use.sequence() >= 0) {
                    ctx.writeAndFlush(new ClientboundBlockChangedAckPacket(use.sequence()));
                }
                UUID hoveredCombatant = state.hoveredCombatantId;
                if (state.hoveredEntityId != -1 && hoveredCombatant != null) {
                    triggerTargetMenuOpen(ctx, now, hoveredCombatant, false);
                } else {
                    triggerGeneralMenuOpen(ctx, now, null, null);
                }
                return;
            }

            super.channelRead(ctx, msg);
        }

        private void triggerEyeCatcherOpen(@NotNull ChannelHandlerContext ctx, long now) {
            state.dialogOpen = false;
            state.suppressUseUntilNanos = now + USE_SUPPRESS_NANOS;
            if (now - state.lastOpenNanos < OPEN_DEBOUNCE_NANOS) {
                return;
            }
            state.lastOpenNanos = now;

            clearHoverOnEventLoop(state, ctx);

            if (!plugin.isEnabled()) {
                return;
            }
            Player viewer = state.viewer;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline() || !isFreeLookingInCombat(viewer, state, false)) {
                    return;
                }
                CombatSession session = combatManager.sessionOf(viewer.getUniqueId());
                if (session == null || !combatManager.isSessionActive(session)) {
                    return;
                }
                Map<Integer, EntityTarget> targets = collectSessionTargets(viewer, session);
                EntityTarget liveHit = raytraceHoveredCombatant(viewer, targets);
                if (CameraMenuAnchor.isGroundedStanding(viewer)) {
                    viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.45f, 1.15f);
                }
                if (liveHit != null) {
                    combatActionMenu.openForTarget(viewer, liveHit.combatant().id());
                } else {
                    combatActionMenu.openForSelf(viewer);
                }
            });
        }

        private void triggerGeneralMenuOpen(
            @NotNull ChannelHandlerContext ctx,
            long now,
            @Nullable BlockPos clickedPos,
            @Nullable BlockPos placedPos
        ) {
            state.dialogOpen = false;
            state.suppressUseUntilNanos = now + USE_SUPPRESS_NANOS;
            if (now - state.lastOpenNanos < OPEN_DEBOUNCE_NANOS) {
                return;
            }
            state.lastOpenNanos = now;

            clearHoverOnEventLoop(state, ctx);

            if (!plugin.isEnabled()) {
                return;
            }
            Player viewer = state.viewer;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline() || !isFreeLookingInCombat(viewer, state, false)) {
                    return;
                }
                CombatSession session = combatManager.sessionOf(viewer.getUniqueId());
                if (session == null || !combatManager.isSessionActive(session)) {
                    return;
                }
                ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
                // Revert any client-predicted block placement/toggle and consumable/block count decrement cleanly
                // (identical stacks pass FirstPersonHandsAndItems.matchesIgnoringComponents with zero hand animation)
                resyncPredictedBlocks(viewer, handle, clickedPos, placedPos);
                int held = viewer.getInventory().getHeldItemSlot();
                handle.connection.send(new ClientboundSetPlayerInventoryPacket(held, handle.getInventory().getItem(held).copy()));
                handle.connection.send(new ClientboundSetPlayerInventoryPacket(
                    Inventory.SLOT_OFFHAND,
                    handle.getInventory().getItem(Inventory.SLOT_OFFHAND).copy()
                ));
                if (CameraMenuAnchor.isGroundedStanding(viewer)) {
                    viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.45f, 1.15f);
                }
                combatActionMenu.openForSelf(viewer);
            });
        }

        private static void resyncPredictedBlocks(
            @NotNull Player viewer,
            @NotNull ServerPlayer handle,
            @Nullable BlockPos clickedPos,
            @Nullable BlockPos placedPos
        ) {
            if (clickedPos != null && viewer.getWorld().isChunkLoaded(clickedPos.getX() >> 4, clickedPos.getZ() >> 4)) {
                handle.connection.send(new ClientboundBlockUpdatePacket(clickedPos, handle.level().getBlockState(clickedPos)));
            }
            if (placedPos != null && viewer.getWorld().isChunkLoaded(placedPos.getX() >> 4, placedPos.getZ() >> 4)) {
                handle.connection.send(new ClientboundBlockUpdatePacket(placedPos, handle.level().getBlockState(placedPos)));
            }
        }

        private void triggerTargetMenuOpen(
            @NotNull ChannelHandlerContext ctx,
            long now,
            @NotNull UUID targetCombatantId,
            boolean verifyRaytraceOnMainThread
        ) {
            state.dialogOpen = false;
            state.suppressUseUntilNanos = now + USE_SUPPRESS_NANOS;
            if (now - state.lastOpenNanos < OPEN_DEBOUNCE_NANOS) {
                return;
            }
            state.lastOpenNanos = now;

            clearHoverOnEventLoop(state, ctx);

            if (!plugin.isEnabled()) {
                return;
            }
            Player viewer = state.viewer;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline() || !isFreeLookingInCombat(viewer, state, false)) {
                    return;
                }
                CombatSession session = combatManager.sessionOf(viewer.getUniqueId());
                if (session == null || !combatManager.isSessionActive(session)) {
                    return;
                }
                if (verifyRaytraceOnMainThread) {
                    Map<Integer, EntityTarget> targets = collectSessionTargets(viewer, session);
                    EntityTarget verified = raytraceHoveredCombatant(viewer, targets);
                    if (verified == null || !verified.combatant().id().equals(targetCombatantId)) {
                        // Target moved out of crosshair (or blocked by wall): fall back to general Action Bar
                        if (CameraMenuAnchor.isGroundedStanding(viewer)) {
                            viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.45f, 1.15f);
                        }
                        combatActionMenu.openForSelf(viewer);
                        return;
                    }
                }
                if (CameraMenuAnchor.isGroundedStanding(viewer)) {
                    viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.45f, 1.15f);
                }
                combatActionMenu.openForTarget(viewer, targetCombatantId);
            });
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (!(msg instanceof Packet<?> packet)) {
                super.write(ctx, msg, promise);
                return;
            }

            if (packet instanceof ClientboundShowDialogPacket) {
                state.dialogOpen = true;
                clearHoverOnEventLoop(state, ctx);
                super.write(ctx, msg, promise);
                return;
            }

            if (packet instanceof ClientboundClearDialogPacket) {
                state.dialogOpen = false;
                super.write(ctx, msg, promise);
                return;
            }

            if (packet instanceof ClientboundOpenScreenPacket) {
                clearHoverOnEventLoop(state, ctx);
                super.write(ctx, msg, promise);
                return;
            }

            if (isCameraMenuActive(ctx)) {
                super.write(ctx, msg, promise);
                return;
            }

            if (packet instanceof ClientboundRemoveEntitiesPacket removePacket) {
                int hoveredId = state.hoveredEntityId;
                if (hoveredId != -1 && removePacket.entityIds().contains(hoveredId)) {
                    state.hoveredEntityId = -1;
                    state.hoveredCombatantId = null;
                    state.hoveredEntity = null;
                    if (state.reachBoosted && state.cachedRealReachAttribute != null) {
                        state.reachBoosted = false;
                        ctx.writeAndFlush(new ClientboundUpdateAttributesPacket(
                            state.viewerEntityId,
                            List.of(state.cachedRealReachAttribute)
                        ));
                    }
                }
                super.write(ctx, msg, promise);
                return;
            }

            // Preserve viewer-private FLAG_GLOWING whenever the hovered target sends normal metadata updates
            if (packet instanceof ClientboundSetEntityDataPacket dataPacket
                && state.hoveredEntityId != -1
                && dataPacket.id() == state.hoveredEntityId) {
                ClientboundSetEntityDataPacket glowing = forceGlowingSharedFlag(dataPacket, state);
                super.write(ctx, glowing, promise);
                return;
            }

            // Preserve boosted client-only ENTITY_INTERACTION_RANGE while hovering a target
            if (state.reachBoosted
                && packet instanceof ClientboundUpdateAttributesPacket attrPacket
                && attrPacket.getEntityId() == state.viewerEntityId) {
                ClientboundUpdateAttributesPacket boosted = rewriteEntityReachAttributePacket(attrPacket);
                super.write(ctx, boosted, promise);
                return;
            }

            super.write(ctx, msg, promise);
        }
    }

    // -------------------------------------------------------------------------
    // Entity Data & Attribute Packet Helpers
    // -------------------------------------------------------------------------

    private static byte readSharedFlags(@NotNull net.minecraft.world.entity.Entity entity) {
        for (SynchedEntityData.DataValue<?> value : entity.getEntityData().packAll()) {
            if (value.id() == SHARED_FLAGS_ID && value.value() instanceof Byte b) {
                return b;
            }
        }
        return 0;
    }

    private static @NotNull ClientboundSetEntityDataPacket buildSharedFlagsPacket(int entityId, byte flags) {
        return new ClientboundSetEntityDataPacket(
            entityId,
            List.of(new SynchedEntityData.DataValue<>(SHARED_FLAGS_ID, EntityDataSerializers.BYTE, flags))
        );
    }

    private static @NotNull ClientboundSetEntityDataPacket forceGlowingSharedFlag(
        @NotNull ClientboundSetEntityDataPacket original,
        @NotNull HoverState state
    ) {
        boolean modified = false;
        List<SynchedEntityData.DataValue<?>> items = new ArrayList<>(original.packedItems().size());
        for (SynchedEntityData.DataValue<?> value : original.packedItems()) {
            if (value.id() == SHARED_FLAGS_ID && value.value() instanceof Byte realFlags) {
                state.hoveredRealSharedFlags = realFlags;
                byte withGlow = (byte) (realFlags | FLAG_GLOWING);
                if (withGlow != realFlags) {
                    items.add(new SynchedEntityData.DataValue<>(SHARED_FLAGS_ID, EntityDataSerializers.BYTE, withGlow));
                    modified = true;
                    continue;
                }
            }
            items.add(value);
        }
        return modified ? new ClientboundSetEntityDataPacket(original.id(), items) : original;
    }

    private static @NotNull AttributeInstance createBoostedEntityReachAttribute() {
        AttributeInstance boosted = new AttributeInstance(Attributes.ENTITY_INTERACTION_RANGE, ignored -> { });
        boosted.setBaseValue(MAX_HOVER_RANGE);
        return boosted;
    }

    private static @NotNull AttributeInstance copyRealEntityReachAttribute(@NotNull ServerPlayer handle) {
        AttributeInstance real = handle.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        AttributeInstance copy = new AttributeInstance(Attributes.ENTITY_INTERACTION_RANGE, ignored -> { });
        if (real != null) {
            copy.setBaseValue(real.getBaseValue());
            for (AttributeModifier mod : real.getModifiers()) {
                copy.addTransientModifier(mod);
            }
        }
        return copy;
    }

    private static @NotNull ClientboundUpdateAttributesPacket rewriteEntityReachAttributePacket(
        @NotNull ClientboundUpdateAttributesPacket original
    ) {
        boolean hasReach = false;
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snap : original.getValues()) {
            if (snap.attribute().equals(Attributes.ENTITY_INTERACTION_RANGE)) {
                hasReach = true;
                break;
            }
        }
        if (!hasReach) {
            return original;
        }
        List<AttributeInstance> rebuilt = new ArrayList<>(original.getValues().size());
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snap : original.getValues()) {
            if (snap.attribute().equals(Attributes.ENTITY_INTERACTION_RANGE)) {
                rebuilt.add(createBoostedEntityReachAttribute());
            } else {
                AttributeInstance inst = new AttributeInstance(snap.attribute(), ignored -> { });
                inst.setBaseValue(snap.base());
                for (AttributeModifier mod : snap.modifiers()) {
                    inst.addTransientModifier(mod);
                }
                rebuilt.add(inst);
            }
        }
        return new ClientboundUpdateAttributesPacket(original.getEntityId(), rebuilt);
    }

    // -------------------------------------------------------------------------
    // State Records
    // -------------------------------------------------------------------------

    private record EntityTarget(@NotNull Combatant combatant, @NotNull Entity entity) {
    }

    private static final class HoverState {
        final Player viewer;
        final UUID viewerId;
        final int viewerEntityId;
        final Channel channel;

        volatile int hoveredEntityId = -1;
        volatile @Nullable UUID hoveredCombatantId;
        volatile @Nullable Entity hoveredEntity;
        volatile byte hoveredRealSharedFlags;
        volatile boolean skyCatcherActive;
        volatile int skyCatcherEntityId = -1;
        volatile @Nullable Interaction skyCatcherEntity;
        volatile boolean reachBoosted;
        volatile @Nullable AttributeInstance cachedRealReachAttribute;
        volatile boolean dialogOpen;
        volatile Map<Integer, UUID> sessionTargetIds = Map.of();
        volatile long suppressUseUntilNanos;
        volatile long lastOpenNanos;
        volatile float lastObservedYaw;
        volatile float lastObservedPitch;

        HoverState(
            @NotNull Player viewer,
            int viewerEntityId,
            @NotNull Channel channel,
            float initialYaw,
            float initialPitch,
            @NotNull AttributeInstance initialRealReach
        ) {
            this.viewer = viewer;
            this.viewerId = viewer.getUniqueId();
            this.viewerEntityId = viewerEntityId;
            this.channel = channel;
            this.lastObservedYaw = initialYaw;
            this.lastObservedPitch = initialPitch;
            this.cachedRealReachAttribute = initialRealReach;
        }
    }
}
