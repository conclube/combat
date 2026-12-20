package com.example.combat.action;

import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ColorFlowRegistry;
import com.example.combat.condition.ConditionInstance;
import com.example.combat.condition.ConditionManager;
import com.example.combat.condition.ConditionRegistry;
import com.example.combat.condition.ConditionType;
import com.example.combat.pack.ConditionInspectorContributor;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import com.example.combat.session.Combatant;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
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
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.example.combat.pack.ConditionInspectorContributor.*;

/**
 * Dialog-free, 60 Hz mount-free cursor &amp; live click-and-drag 360-degree eye-level 3D Condition Inspector:
 * <ul>
 *     <li>Locks the client camera onto a packet-only {@link Interaction} entity centered inside an
 *     unobstructed air cell containing a silent, invisible zero-face {@code RESIN_CLUMP} block so
 *     Left-Click hold/drag/release streams exact {@code START_DESTROY_BLOCK} / {@code PUNCH} /
 *     {@code ABORT_DESTROY_BLOCK} packets with zero mining sound and zero swinging arm.</li>
 *     <li>Polls relative-zero {@link ClientboundPlayerRotationPacket} at 60 Hz on the Netty event loop
 *     to drive a bounded virtual cursor ({@code 256x256}) with zero server-side mount or gamemode mutation.</li>
 *     <li>Click-and-drag anywhere inside the 3D studio chamber spins the eye-level model across 360°;
 *     a centered double-directed horizontal arrow cursor marks the draggable chamber.</li>
 *     <li>Runs exact 3D Z-buffer per-body-part hit-testing across all 12 anatomical parts at all 1,024 angles,
 *     rendering a pulsating 3D yellow face wash and a docked Forged Obsidian conditions card (plus an
 *     in-chamber global status banner for non-body-part conditions such as {@code Unconscious}).</li>
 *     <li>Renders the player's live-synced non-clickable vanilla hotbar and offhand via
 *     {@link HotbarOverlayRenderer} at the bottom of the screen alongside the 3D studio stage.</li>
 *     <li>Right-Click or Sneak closes cleanly behind an ordered {@code PING}/{@code PONG} fence and
 *     invokes an optional {@code onBack} callback (e.g. returning to the Participants Grid).</li>
 * </ul>
 */
public final class ConditionInspectorGui implements Listener {

    private static final String NETTY_HANDLER_NAME = "combat_condition_inspector";
    private static final int SHARED_FLAGS_ID = 0;
    private static final int FLAG_ON_FIRE = 1;
    private static final int FLAG_INVISIBLE = 1 << 5;
    private static final int FLAG_GLOWING = 1 << 6;
    private static final double PIXELS_PER_DEGREE = 3.2;
    private static final long HELD_PULSE_TIMEOUT_NANOS = Duration.ofMillis(350).toNanos();
    private static final long ROTATION_WATCHDOG_NANOS = Duration.ofSeconds(5).toNanos();
    private static final long MAX_SESSION_NANOS = Duration.ofMinutes(3).toNanos();
    private static final int HEAD_ADVANCE = 8;

    // 3D eye-level orthographic projection constants matching assets/minecraft/shaders/core/text.vsh (pitch = 0 deg)
    private static final double COS_PITCH = 1.0;
    private static final double SIN_PITCH = 0.0;
    private static final double MODEL_SCALE = 3.0;
    private static final double MODEL_CENTER_X = 128.0;
    private static final double MODEL_CENTER_Y = 128.0 + MODEL_REL_Y; // 112.0

    // Interactive 3D chamber hit rect inside the 256x256 cursor surface (center = 128, 128)
    private static final int CHAMBER_HIT_X0 = 50;
    private static final int CHAMBER_HIT_X1 = 206;
    private static final int CHAMBER_HIT_Y0 = 54;
    private static final int CHAMBER_HIT_Y1 = 172;

    private static final AtomicInteger FENCE_SEQ = new AtomicInteger(0x434F_0000);

    private final JavaPlugin plugin;
    private final ConditionManager conditionManager;
    private final Map<UUID, CursorSession> sessions = new ConcurrentHashMap<>();
    private final Set<UUID> restoring = ConcurrentHashMap.newKeySet();
    private final BukkitTask watchdogTask;
    private volatile @Nullable Consumer<Player> stateChangeListener;
    private volatile @Nullable Function<Player, @Nullable Packet<? super ClientGamePacketListener>> passiveHudHideProvider;
    private volatile @Nullable Function<Player, @Nullable Packet<? super ClientGamePacketListener>> passiveHudShowProvider;

    public ConditionInspectorGui(@NotNull JavaPlugin plugin, @NotNull ConditionManager conditionManager) {
        this.plugin = plugin;
        this.conditionManager = conditionManager;
        this.watchdogTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickWatchdog, 5L, 5L);
    }

    public void setStateChangeListener(@Nullable Consumer<Player> listener) {
        this.stateChangeListener = listener;
    }

    public void setPassiveHudBridge(
        @Nullable Function<Player, @Nullable Packet<? super ClientGamePacketListener>> hideProvider,
        @Nullable Function<Player, @Nullable Packet<? super ClientGamePacketListener>> showProvider
    ) {
        this.passiveHudHideProvider = hideProvider;
        this.passiveHudShowProvider = showProvider;
    }

    private void notifyStateChange(@NotNull Player viewer) {
        Consumer<Player> listener = stateChangeListener;
        if (listener == null || !plugin.isEnabled()) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            listener.accept(viewer);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> listener.accept(viewer));
        }
    }

    public boolean open(@NotNull Player viewer, @NotNull Combatant target) {
        return open(viewer, target, null, null);
    }

    /**
     * Opens the 3D Condition Inspector for {@code viewer} inspecting {@code target}.
     *
     * @param headerMeta optional short metadata appended after target name (e.g. {@code " (You)"} or {@code " (3.2m)"})
     * @param onBack     optional main-thread callback run after clean user close (Right-Click / Sneak)
     * @return {@code true} if the 3D inspector opened (or toggled off), or {@code false} if {@code viewer}
     *         cannot host the 3D camera (e.g. Spectator mode, inside a vehicle, or no nearby open air cell)
     */
    public boolean open(
        @NotNull Player viewer,
        @NotNull Combatant target,
        @Nullable String headerMeta,
        @Nullable Runnable onBack
    ) {
        if (!viewer.isOnline()) {
            return false;
        }
        // Toggle off cleanly if already open
        CursorSession existing = sessions.get(viewer.getUniqueId());
        if (existing != null) {
            closeSession(viewer.getUniqueId(), "toggled");
            return true;
        }

        if (!CameraMenuAnchor.isGroundedStanding(viewer)) {
            return false;
        }

        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        if (handle.getCamera() != handle) {
            return false;
        }

        BlockPos targetBlockPos = CameraMenuAnchor.findEyeTargetBlockForAttackRange(viewer);
        if (targetBlockPos == null) {
            return false;
        }

        Channel channel = handle.connection.connection.channel;
        if (channel == null || !channel.isActive()) {
            return false;
        }

        // Dismiss any active Paper dialog cleanly before attaching the 60 Hz HUD cursor
        viewer.closeDialog();

        // Snapshot target visuals & conditions cleanly on main thread
        String targetName = target.displayName();
        Component rawHead = target.headComponent();
        boolean slimArms = target.hasSlimArms();
        List<ConditionInstance<?>> conditions = List.copyOf(conditionManager.conditionsOf(target.id()));

        CursorSession session = new CursorSession(
            viewer,
            handle,
            channel,
            targetBlockPos,
            target.id(),
            targetName,
            headerMeta,
            rawHead,
            slimArms,
            conditions,
            HotbarOverlayRenderer.capture(viewer),
            onBack
        );
        if (sessions.putIfAbsent(viewer.getUniqueId(), session) != null) {
            return false;
        }
        Function<Player, @Nullable Packet<? super ClientGamePacketListener>> hideProvider = passiveHudHideProvider;
        Packet<? super ClientGamePacketListener> atomicPassiveHide = hideProvider != null
            ? hideProvider.apply(viewer)
            : null;
        notifyStateChange(viewer);
        session.start(atomicPassiveHide);
        return true;
    }

    public boolean isOpen(@NotNull UUID playerId) {
        return sessions.containsKey(playerId) || restoring.contains(playerId);
    }

    public void close(@NotNull UUID playerId, @NotNull String reason) {
        closeSession(playerId, reason);
    }

    public void shutdown() {
        watchdogTask.cancel();
        for (UUID id : List.copyOf(sessions.keySet())) {
            closeSession(id, "shutdown");
        }
        restoring.clear();
    }

    private void closeSession(@NotNull UUID playerId, @NotNull String reason) {
        restoring.add(playerId);
        CursorSession session = sessions.remove(playerId);
        if (session != null) {
            session.close(reason);
        } else {
            restoring.remove(playerId);
        }
    }

    private void tickWatchdog() {
        long now = System.nanoTime();
        for (CursorSession session : List.copyOf(sessions.values())) {
            Player player = session.viewer;
            if (!CameraMenuAnchor.isGroundedStanding(player)) {
                closeSession(player.getUniqueId(), "ineligible");
                continue;
            }
            if (now >= session.expiresAtNanos) {
                closeSession(player.getUniqueId(), "timeout");
                continue;
            }
            if (now - session.lastRotationReplyNanos > ROTATION_WATCHDOG_NANOS) {
                closeSession(player.getUniqueId(), "rotation-timeout");
                continue;
            }
            Location loc = player.getLocation();
            if (!loc.getWorld().equals(session.anchorLocation.getWorld())
                || loc.distanceSquared(session.anchorLocation) > 1.0) {
                closeSession(player.getUniqueId(), "moved");
                continue;
            }
            HotbarOverlayRenderer.HotbarSnapshot latestHotbar = HotbarOverlayRenderer.capture(player);
            ItemStack latestMain = session.handle.getInventory().getItem(session.heldSlot).copy();
            ItemStack latestOff = session.handle.getInventory().getItem(Inventory.SLOT_OFFHAND).copy();
            List<ConditionInstance<?>> latestConditions = List.copyOf(conditionManager.conditionsOf(session.targetId));
            session.pushLiveSnapshot(latestHotbar, latestMain, latestOff, latestConditions);
        }
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        restoring.remove(id);
        closeSession(id, "quit");
    }

    @EventHandler
    public void onDeath(@NotNull PlayerDeathEvent event) {
        closeSession(event.getPlayer().getUniqueId(), "death");
    }

    @EventHandler
    public void onWorldChange(@NotNull PlayerChangedWorldEvent event) {
        closeSession(event.getPlayer().getUniqueId(), "world-change");
    }

    @EventHandler
    public void onTeleport(@NotNull PlayerTeleportEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            closeSession(event.getPlayer().getUniqueId(), "teleport");
        }
    }

    @EventHandler
    public void onDamage(@NotNull EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && sessions.containsKey(player.getUniqueId())) {
            closeSession(player.getUniqueId(), "damage");
        }
    }

    // -------------------------------------------------------------------------
    // 60 Hz Per-Player Netty Cursor Session
    // -------------------------------------------------------------------------

    private record RestoreSnapshot(
        @Nullable BlockState realTargetState,
        @NotNull List<ItemStack> realHotbarCopies,
        @NotNull ItemStack realOffhandCopy,
        byte realSharedFlags,
        @NotNull AttributeInstance realBreakSpeedCopy,
        @NotNull GameType realMode,
        @NotNull Abilities realAbilitiesCopy,
        @Nullable PositionMoveRotation realPos,
        @Nullable Packet<? super ClientGamePacketListener> atomicPassiveShow
    ) {}

    private final class CursorSession {

        private final Player viewer;
        private final ServerPlayer handle;
        private final int playerId;
        private final Channel channel;
        private final BlockPos targetBlockPos;
        private final Location anchorLocation;
        private final int heldSlot;
        private final UUID targetId;
        private final String targetName;
        private final @Nullable String headerMeta;
        private final Component rawHead;
        private final boolean slimArms;
        private @NotNull List<ConditionInstance<?>> allConditions;
        private @NotNull String conditionsKey;
        private final @Nullable Runnable onBack;
        private final Abilities startupMaskedAbilities;
        private final byte startupSharedFlags;

        // Packet-only camera entity (never added to world)
        private final Interaction cameraEntity;
        private final int cameraId;

        // 2 private invisible BossBar layers (0 = Hotbar+Stage+3D Model+Hover+Card, 1 = 1-glyph 60 Hz Pointer)
        private final UUID sceneBarId = UUID.randomUUID();
        private final UUID pointerBarId = UUID.randomUUID();

        // Mutable cursor/3D state (owned exclusively by channel.eventLoop() once started!)
        private @NotNull HotbarOverlayRenderer.HotbarSnapshot hotbarSnapshot;
        private final CameraMenuAnchor.FrozenHands frozenHands;
        private double cursorX = 128.0;
        private double cursorY = MODEL_CENTER_Y;
        private final CameraMenuAnchor.RotationTracker rotationTracker;
        private int yaw10 = 0; // 0..1023 -> 0..360 deg
        private boolean dragging = false;
        private boolean miningBlockHeld = false;
        private double dragStartCursorX;
        private int dragStartYaw10;
        private long lastAttackPulseNanos;
        private @Nullable BodyPart hoveredPart;

        // Dirty-tracking so each BossBar layer only sends packets when its visual state actually changes
        private int renderedSceneYaw10 = -1;
        private @Nullable String renderedHotbarKey = null;
        private @Nullable String renderedConditionsKey = null;
        private @Nullable BodyPart renderedHoverPart = null;
        private boolean renderedHoverEmpty = false;
        private int renderedPointerX = -1;
        private int renderedPointerY = -1;
        private boolean renderedPointerDrag = false;

        private final long expiresAtNanos;
        private volatile long lastRotationReplyNanos;
        private final AtomicBoolean closing = new AtomicBoolean(false);
        private final AtomicBoolean onBackFired = new AtomicBoolean(false);
        private final AtomicBoolean closeNotified = new AtomicBoolean(false);
        private volatile boolean shouldInvokeOnBack;
        private volatile boolean awaitingStartupFence = true;
        private final int startupFenceId = FENCE_SEQ.incrementAndGet();
        private volatile boolean cameraTakenExternally;
        private volatile boolean awaitingFence;
        private volatile int fencePingId;
        private volatile int restoreTeleportId;
        private volatile @Nullable ScheduledFuture<?> pollFuture;
        private final CursorPacketHandler handler;

        CursorSession(
            @NotNull Player viewer,
            @NotNull ServerPlayer handle,
            @NotNull Channel channel,
            @NotNull BlockPos targetBlockPos,
            @NotNull UUID targetId,
            @NotNull String targetName,
            @Nullable String headerMeta,
            @NotNull Component rawHead,
            boolean slimArms,
            @NotNull List<ConditionInstance<?>> allConditions,
            @NotNull HotbarOverlayRenderer.HotbarSnapshot initialHotbarSnapshot,
            @Nullable Runnable onBack
        ) {
            this.viewer = viewer;
            this.handle = handle;
            this.playerId = handle.getId();
            this.channel = channel;
            this.targetBlockPos = targetBlockPos;
            this.anchorLocation = viewer.getLocation().clone();
            this.heldSlot = viewer.getInventory().getHeldItemSlot();
            this.targetId = targetId;
            this.targetName = targetName;
            this.headerMeta = headerMeta;
            this.rawHead = rawHead;
            this.slimArms = slimArms;
            this.allConditions = allConditions;
            this.conditionsKey = conditionsFingerprint(allConditions);
            this.hotbarSnapshot = initialHotbarSnapshot;
            this.onBack = onBack;
            this.startupMaskedAbilities = copyGroundedAbilities(handle.getAbilities());
            this.startupSharedFlags = readSharedFlags(handle);
            this.rotationTracker = new CameraMenuAnchor.RotationTracker(anchorLocation.getYaw(), anchorLocation.getPitch());
            this.expiresAtNanos = System.nanoTime() + MAX_SESSION_NANOS;
            this.lastRotationReplyNanos = System.nanoTime();

            this.cameraEntity = new Interaction(EntityTypes.INTERACTION, handle.level());
            this.cameraEntity.setWidth(0.0F);
            this.cameraEntity.setHeight((float) (viewer.getEyeHeight() / 0.85F));
            this.cameraEntity.refreshDimensions();
            this.cameraEntity.setSilent(true);
            this.cameraEntity.setNoGravity(true);

            CameraMenuAnchor.freezeAndAnchorCamera(viewer, handle, this.cameraEntity);
            this.cameraId = this.cameraEntity.getId();
            this.frozenHands = new CameraMenuAnchor.FrozenHands(
                viewer,
                handle,
                this.cameraEntity,
                handle.getInventory().getItem(this.heldSlot),
                handle.getInventory().getItem(Inventory.SLOT_OFFHAND)
            );

            this.handler = new CursorPacketHandler(this);
        }

        void start(@Nullable Packet<? super ClientGamePacketListener> atomicPassiveHide) {
            var entityData = cameraEntity.getEntityData().getNonDefaultValues();
            Packet<? super ClientGamePacketListener> stopMotionPacket = new ClientboundSetEntityMotionPacket(handle);
            ItemStack invisibleHand = CameraMenuAnchor.createInvisibleHandPlaceholder();

            channel.eventLoop().execute(() -> {
                if (closing.get() || !channel.isActive()) {
                    return;
                }
                if (channel.pipeline().get(NETTY_HANDLER_NAME) != null) {
                    channel.pipeline().remove(NETTY_HANDLER_NAME);
                }
                channel.pipeline().addBefore("packet_handler", NETTY_HANDLER_NAME, handler);

                List<Packet<? super ClientGamePacketListener>> startup = new ArrayList<>();

                // 0. Freeze residual client velocity
                startup.add(stopMotionPacket);

                // 1. Client-only CREATIVE HUD with instabuild=false & mayfly=false: hides hearts/hunger/XP
                //    while preserving Survival-style continuous LMB digging on the silent RESIN_CLUMP cell!
                startup.add(new ClientboundGameEventPacket(
                    ClientboundGameEventPacket.CHANGE_GAME_MODE,
                    GameType.CREATIVE.getId()
                ));
                startup.add(new ClientboundPlayerAbilitiesPacket(startupMaskedAbilities));

                // 2. Swap vanilla hands atomically to combat:invisible_hand (hand_animation_on_swap = false,
                //    empty model) so real items vanish on the exact same tick FrozenHands ItemDisplays appear.
                for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
                    startup.add(new ClientboundSetPlayerInventoryPacket(slot, invisibleHand));
                }
                startup.add(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, invisibleHand));
                startup.add(new ClientboundSetEntityDataPacket(
                    playerId,
                    List.of(new SynchedEntityData.DataValue<>(
                        SHARED_FLAGS_ID,
                        EntityDataSerializers.BYTE,
                        maskHiddenFlags(startupSharedFlags)
                    ))
                ));

                // 2b. Zero client-only BLOCK_BREAK_SPEED so the silent invisible RESIN_CLUMP drag target
                //     computes 0/0 = NaN destroyProgress -> never breaks, zero cracks, and SoundType.RESIN = 0 dB!
                startup.add(new ClientboundUpdateAttributesPacket(playerId, List.of(createZeroBreakSpeedAttribute())));

                // 3. Spawn packet-only Interaction camera (offset +128 then sync to snap without lerp)
                byte packedYaw = (byte) Math.round(Mth.wrapDegrees(cameraEntity.getYRot()) * 256.0F / 360.0F);
                startup.add(new ClientboundAddEntityPacket(
                    cameraId,
                    cameraEntity.getUUID(),
                    cameraEntity.getX() + 128.0,
                    cameraEntity.getY(),
                    cameraEntity.getZ(),
                    cameraEntity.getXRot(),
                    cameraEntity.getYRot(),
                    cameraEntity.getType(),
                    0,
                    Vec3.ZERO,
                    Mth.unpackDegrees(packedYaw)
                ));
                if (entityData != null) {
                    startup.add(new ClientboundSetEntityDataPacket(cameraId, entityData));
                }
                startup.add(ClientboundEntityPositionSyncPacket.of(cameraEntity));

                // 4. Attach camera + spawn zero-sway frozen hands + preserve unwrapped rotation + silent RESIN_CLUMP
                startup.add(new ClientboundSetCameraPacket(cameraEntity));
                frozenHands.appendSpawnPackets(startup);
                startup.add(CameraMenuAnchor.RotationTracker.startupRotationPacket(anchorLocation.getPitch()));
                startup.add(new ClientboundBlockUpdatePacket(targetBlockPos, Blocks.RESIN_CLUMP.defaultBlockState()));

                // 5. Atomically hide passive HUD (if shown) + register the 2 private invisible BossBar layers
                if (atomicPassiveHide != null) {
                    startup.add(atomicPassiveHide);
                }
                hoveredPart = hitTestBodyPart(cursorX, cursorY, yaw10, slimArms);
                boolean initialDoubleArrow = isOverChamber(cursorX, cursorY);
                Component initialScene = buildSceneBar(
                    targetName,
                    headerMeta,
                    rawHead,
                    slimArms,
                    yaw10,
                    hoveredPart,
                    allConditions,
                    hotbarSnapshot
                );
                Component initialPointer = buildPointerBar(
                    (int) Math.round(cursorX),
                    (int) Math.round(cursorY),
                    initialDoubleArrow
                );

                startup.add(ClientboundBossEventPacket.createAddPacket(createBossEvent(sceneBarId, initialScene)));
                startup.add(ClientboundBossEventPacket.createAddPacket(createBossEvent(pointerBarId, initialPointer)));

                renderedSceneYaw10 = yaw10;
                renderedHotbarKey = hotbarSnapshot.fingerprint();
                renderedConditionsKey = conditionsKey;
                renderedHoverPart = hoveredPart;
                renderedHoverEmpty = (hoveredPart == null);
                renderedPointerX = (int) Math.round(cursorX);
                renderedPointerY = (int) Math.round(cursorY);
                renderedPointerDrag = initialDoubleArrow;

                // 6. Startup PING fence: absorbs any pre-session rotation jump before enabling cursor motion
                startup.add(new ClientboundPingPacket(startupFenceId));

                sendRaw(new ClientboundBundlePacket(startup));

                // 7. Start frame-locked recentering heartbeat on the connection's Netty event loop
                long heartbeatCheckNanos = TimeUnit.MILLISECONDS.toNanos(4);
                pollFuture = channel.eventLoop().scheduleWithFixedDelay(() -> {
                    if (closing.get() || !channel.isActive() || awaitingStartupFence) {
                        return;
                    }
                    long now = System.nanoTime();
                    if ((dragging || miningBlockHeld) && now - lastAttackPulseNanos > HELD_PULSE_TIMEOUT_NANOS) {
                        miningBlockHeld = false;
                        endDrag();
                    }
                    ClientboundPlayerRotationPacket heartbeat = rotationTracker.pollHeartbeatIfDue(now);
                    if (heartbeat != null) {
                        sendRaw(heartbeat);
                    }
                }, heartbeatCheckNanos, heartbeatCheckNanos, TimeUnit.NANOSECONDS);
            });
        }

        void pushLiveSnapshot(
            @NotNull HotbarOverlayRenderer.HotbarSnapshot latestHotbar,
            @NotNull ItemStack latestMainHand,
            @NotNull ItemStack latestOffhand,
            @NotNull List<ConditionInstance<?>> latestConditions
        ) {
            if (closing.get() || !channel.isActive()) {
                return;
            }
            String latestCondKey = conditionsFingerprint(latestConditions);
            channel.eventLoop().execute(() -> {
                if (closing.get() || !channel.isActive()) {
                    return;
                }
                frozenHands.updateIfChanged(latestMainHand, latestOffhand, this::sendRaw);
                boolean hotbarChanged = !latestHotbar.fingerprint().equals(hotbarSnapshot.fingerprint());
                boolean condChanged = !latestCondKey.equals(conditionsKey);
                if (!hotbarChanged && !condChanged) {
                    return;
                }
                hotbarSnapshot = latestHotbar;
                allConditions = latestConditions;
                conditionsKey = latestCondKey;
                flushLayers();
            });
        }

        private @NotNull RestoreSnapshot captureRestoreSnapshotMainThread() {
            BlockState realTargetState = null;
            if (viewer.isOnline()
                && viewer.getWorld().equals(anchorLocation.getWorld())
                && viewer.getWorld().isChunkLoaded(targetBlockPos.getX() >> 4, targetBlockPos.getZ() >> 4)) {
                realTargetState = handle.level().getBlockState(targetBlockPos);
            }
            List<ItemStack> realHotbarCopies = new ArrayList<>(Inventory.SELECTION_SIZE);
            for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
                realHotbarCopies.add(handle.getInventory().getItem(slot).copy());
            }
            ItemStack realOffhandCopy = handle.getInventory().getItem(Inventory.SLOT_OFFHAND).copy();
            byte realSharedFlags = readSharedFlags(handle);
            AttributeInstance realBreakSpeedCopy = copyBreakSpeedAttribute(handle);
            GameType realMode = switch (viewer.getGameMode()) {
                case SURVIVAL -> GameType.SURVIVAL;
                case CREATIVE -> GameType.CREATIVE;
                case ADVENTURE -> GameType.ADVENTURE;
                case SPECTATOR -> GameType.SPECTATOR;
            };
            Abilities realAbilitiesCopy = copyAbilitiesExact(handle.getAbilities());
            PositionMoveRotation realPos = (viewer.isOnline() && !viewer.isDead() && !viewer.isInsideVehicle())
                ? PositionMoveRotation.of(handle)
                : null;
            restoring.remove(viewer.getUniqueId());
            Packet<? super ClientGamePacketListener> atomicPassiveShow = null;
            if (!(shouldInvokeOnBack && onBack != null)) {
                Function<Player, @Nullable Packet<? super ClientGamePacketListener>> showProvider = passiveHudShowProvider;
                if (showProvider != null) {
                    atomicPassiveShow = showProvider.apply(viewer);
                }
            }
            return new RestoreSnapshot(
                realTargetState,
                realHotbarCopies,
                realOffhandCopy,
                realSharedFlags,
                realBreakSpeedCopy,
                realMode,
                realAbilitiesCopy,
                realPos,
                atomicPassiveShow
            );
        }

        void close(@NotNull String reason) {
            if (!closing.compareAndSet(false, true)) {
                restoring.remove(viewer.getUniqueId());
                return;
            }
            shouldInvokeOnBack = isUserBackCloseReason(reason);

            ScheduledFuture<?> future = pollFuture;
            if (future != null) {
                future.cancel(false);
            }

            if (!channel.isActive()) {
                restoring.remove(viewer.getUniqueId());
                return;
            }

            Runnable captureAndRestore = () -> {
                RestoreSnapshot snap = captureRestoreSnapshotMainThread();
                channel.eventLoop().execute(() -> sendRestoreBundle(snap));
            };

            if (Bukkit.isPrimaryThread() || !plugin.isEnabled()) {
                captureAndRestore.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, captureAndRestore);
            }
        }

        private void sendRestoreBundle(@NotNull RestoreSnapshot snap) {
            if (!channel.isActive()) {
                return;
            }
            List<Packet<? super ClientGamePacketListener>> restore = new ArrayList<>();

            // 1. Remove the 2 HUD BossBars
            restore.add(ClientboundBossEventPacket.createRemovePacket(sceneBarId));
            restore.add(ClientboundBossEventPacket.createRemovePacket(pointerBarId));

            // 2. Restore real world block over the client-only RESIN_CLUMP target
            if (snap.realTargetState() != null) {
                restore.add(new ClientboundBlockUpdatePacket(targetBlockPos, snap.realTargetState()));
            }

            // 3. Restore all 9 hotbar slots, offhand, held-slot selection, visibility flags, and BLOCK_BREAK_SPEED
            for (int slot = 0; slot < snap.realHotbarCopies().size(); slot++) {
                restore.add(new ClientboundSetPlayerInventoryPacket(slot, snap.realHotbarCopies().get(slot)));
            }
            restore.add(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, snap.realOffhandCopy()));
            restore.add(new ClientboundSetHeldSlotPacket(heldSlot));
            restore.add(new ClientboundSetEntityDataPacket(
                playerId,
                List.of(new SynchedEntityData.DataValue<>(
                    SHARED_FLAGS_ID,
                    EntityDataSerializers.BYTE,
                    snap.realSharedFlags()
                ))
            ));
            restore.add(new ClientboundUpdateAttributesPacket(playerId, List.of(snap.realBreakSpeedCopy())));

            // 4. Restore camera + destroy packet-only Interaction entity
            if (!cameraTakenExternally) {
                restore.add(new ClientboundSetCameraPacket(handle));
            }
            restore.add(new ClientboundRemoveEntitiesPacket(cameraId));
            frozenHands.appendRemovePacket(restore);

            // 5. Restore real gamemode, real abilities, and atomically restore passive HUD if not going back to a menu
            restore.add(new ClientboundGameEventPacket(
                ClientboundGameEventPacket.CHANGE_GAME_MODE,
                snap.realMode().getId()
            ));
            restore.add(new ClientboundPlayerAbilitiesPacket(snap.realAbilitiesCopy()));
            if (snap.atomicPassiveShow() != null) {
                restore.add(snap.atomicPassiveShow());
            }

            // 6. Resync authoritative orientation & position
            restoreTeleportId = FENCE_SEQ.incrementAndGet();
            if (!cameraTakenExternally && snap.realPos() != null) {
                restore.add(ClientboundPlayerPositionPacket.of(
                    restoreTeleportId,
                    snap.realPos(),
                    Set.of()
                ));
            }

            // 7. Send ordered PING fence so late rotation/dig packets are swallowed until client confirms
            fencePingId = FENCE_SEQ.incrementAndGet();
            awaitingFence = true;
            restore.add(new ClientboundPingPacket(fencePingId));

            sendRaw(new ClientboundBundlePacket(restore));

            // Safety fallback: remove Netty handler after 1s even if client drops before PONG
            channel.eventLoop().schedule(() -> detachHandler(false), 1L, TimeUnit.SECONDS);
        }

        private void detachHandler(boolean confirmedByPong) {
            awaitingFence = false;
            if (channel.isActive() && channel.pipeline().get(NETTY_HANDLER_NAME) == handler) {
                channel.pipeline().remove(handler);
            }
            if (closeNotified.compareAndSet(false, true)) {
                notifyStateChange(viewer);
            }
            if (confirmedByPong && shouldInvokeOnBack && onBack != null
                && onBackFired.compareAndSet(false, true) && plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (viewer.isOnline() && !viewer.isDead()) {
                        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 0.95f);
                        onBack.run();
                    }
                });
            }
        }

        private void sendRaw(@NotNull Packet<?> packet) {
            if (channel.isActive()) {
                ChannelHandlerContext ctx = channel.pipeline().context(NETTY_HANDLER_NAME);
                if (ctx != null) {
                    ctx.writeAndFlush(packet);
                } else {
                    channel.writeAndFlush(packet);
                }
            }
        }

        // ---- Frame-Locked Input Callbacks (strictly on channel.eventLoop()) ----

        void onStartupFenceComplete() {
            long now = System.nanoTime();
            awaitingStartupFence = false;
            rotationTracker.onStartupFenceComplete(now);
            if (!closing.get() && channel.isActive()) {
                sendRaw(rotationTracker.nextPollPacket(now));
            }
        }

        void onRotationSample(float yaw, float pitch) {
            long now = System.nanoTime();
            lastRotationReplyNanos = now;
            CameraMenuAnchor.RotationTracker.Delta delta = rotationTracker.onPollReply(yaw, pitch, now);
            ClientboundPlayerRotationPacket immediate = rotationTracker.pollImmediateIfReady(now);
            if (immediate != null && !closing.get() && channel.isActive()) {
                sendRaw(immediate);
            }
            double dYaw = delta.dYaw();
            double dPitch = delta.dPitch();

            if (Math.abs(dYaw) < 1.0e-5 && Math.abs(dPitch) < 1.0e-5) {
                return;
            }

            cursorX = Math.clamp(cursorX + dYaw * PIXELS_PER_DEGREE, 0.0, SURFACE_SIZE - 1.0);
            cursorY = Math.clamp(cursorY + dPitch * PIXELS_PER_DEGREE, 0.0, SURFACE_SIZE - 1.0);

            if (dragging) {
                int deltaSteps = (int) Math.round((cursorX - dragStartCursorX) * 4.5);
                yaw10 = Math.floorMod(dragStartYaw10 + deltaSteps, YAW_STEPS);
                hoveredPart = null;
            } else {
                hoveredPart = hitTestBodyPart(cursorX, cursorY, yaw10, slimArms);
            }

            flushLayers();
        }

        void onAttackDown() {
            miningBlockHeld = true;
            lastAttackPulseNanos = System.nanoTime();
            if (isOverChamber(cursorX, cursorY)) {
                dragging = true;
                dragStartCursorX = cursorX;
                dragStartYaw10 = yaw10;
                hoveredPart = null;
                flushLayers();
            }
        }

        void onAttackPulse() {
            lastAttackPulseNanos = System.nanoTime();
        }

        void onAttackUp() {
            miningBlockHeld = false;
            endDrag();
        }

        private void endDrag() {
            if (!dragging) {
                return;
            }
            dragging = false;
            hoveredPart = hitTestBodyPart(cursorX, cursorY, yaw10, slimArms);
            flushLayers();
        }

        void onClientTickEnd() {
            if (!closing.get() && channel.isActive()) {
                frozenHands.onClientTickEnd(heldSlot, miningBlockHeld, this::sendRaw);
            }
        }

        void requestCloseAsync(@NotNull String reason) {
            if (closing.get()) {
                return;
            }
            restoring.add(viewer.getUniqueId());
            sessions.remove(viewer.getUniqueId(), this);
            close(reason);
        }

        private void flushLayers() {
            if (closing.get() || !channel.isActive()) {
                return;
            }

            // Layer 0: Non-clickable Hotbar + Stage + 3D Model + 3D Hover Wash + Docked Conditions Card & Footer
            BodyPart activeHover = dragging ? null : hoveredPart;
            boolean hoverChanged = (activeHover == null)
                ? !renderedHoverEmpty
                : (renderedHoverEmpty || activeHover != renderedHoverPart);
            boolean hotbarChanged = !hotbarSnapshot.fingerprint().equals(renderedHotbarKey);
            boolean condChanged = !conditionsKey.equals(renderedConditionsKey);
            if (yaw10 != renderedSceneYaw10 || hoverChanged || hotbarChanged || condChanged) {
                Component sceneTitle = buildSceneBar(
                    targetName,
                    headerMeta,
                    rawHead,
                    slimArms,
                    yaw10,
                    activeHover,
                    allConditions,
                    hotbarSnapshot
                );
                sendRaw(ClientboundBossEventPacket.createUpdateNamePacket(createBossEvent(sceneBarId, sceneTitle)));
                renderedSceneYaw10 = yaw10;
                renderedHotbarKey = hotbarSnapshot.fingerprint();
                renderedConditionsKey = conditionsKey;
                renderedHoverPart = activeHover;
                renderedHoverEmpty = (activeHover == null);
            }

            // Layer 1: 1-Glyph 60 Hz Virtual Cursor Pointer (double-directed arrow inside drag chamber)
            int px = (int) Math.round(cursorX);
            int py = (int) Math.round(cursorY);
            boolean showDoubleArrow = dragging || isOverChamber(cursorX, cursorY);
            if (px != renderedPointerX || py != renderedPointerY || showDoubleArrow != renderedPointerDrag) {
                Component pointerTitle = buildPointerBar(px, py, showDoubleArrow);
                sendRaw(ClientboundBossEventPacket.createUpdateNamePacket(createBossEvent(pointerBarId, pointerTitle)));
                renderedPointerX = px;
                renderedPointerY = py;
                renderedPointerDrag = showDoubleArrow;
            }
        }
    }

    private static boolean isUserBackCloseReason(@NotNull String reason) {
        return "right-click".equals(reason)
            || "right-click-block".equals(reason)
            || "right-click-entity".equals(reason)
            || "sneak".equals(reason);
    }

    // -------------------------------------------------------------------------
    // Netty Packet Interceptor (Mount-Free 60 Hz Input + Clean Fence Teardown)
    // -------------------------------------------------------------------------

    private static final class CursorPacketHandler extends ChannelDuplexHandler {

        private final CursorSession session;

        CursorPacketHandler(@NotNull CursorSession session) {
            this.session = session;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (!(msg instanceof Packet<?> packet)) {
                super.channelRead(ctx, msg);
                return;
            }

            // Post-teardown fence: swallow late synthetic rotation/dig/teleport packets until PONG arrives
            if (session.closing.get()) {
                if (packet instanceof ServerboundPongPacket pong && session.awaitingFence && pong.getId() == session.fencePingId) {
                    session.detachHandler(true);
                    return;
                }
                if (packet instanceof ServerboundAcceptTeleportationPacket tp && tp.id() == session.restoreTeleportId) {
                    return;
                }
                if (packet instanceof ServerboundMovePlayerPacket
                    || packet instanceof ServerboundPlayerActionPacket
                    || packet instanceof ServerboundPunchPacket
                    || packet instanceof ServerboundUseItemPacket
                    || packet instanceof ServerboundUseItemOnPacket
                    || packet instanceof ServerboundInteractPacket
                    || packet instanceof ServerboundAttackPacket) {
                    return;
                }
                super.channelRead(ctx, msg);
                return;
            }

            // Active session input capture
            if (packet instanceof ServerboundPongPacket pong
                && session.awaitingStartupFence
                && pong.getId() == session.startupFenceId) {
                session.onStartupFenceComplete();
                return;
            }

            if (packet instanceof ServerboundClientTickEndPacket) {
                if (!session.awaitingStartupFence) {
                    session.onClientTickEnd();
                }
                super.channelRead(ctx, msg);
                return;
            }

            if (packet instanceof ServerboundMovePlayerPacket move) {
                if (move.hasRotation()) {
                    session.onRotationSample(
                        move.getYRot(session.rotationTracker.lastYaw()),
                        move.getXRot(session.rotationTracker.lastPitch())
                    );
                }
                return;
            }

            if (packet instanceof ServerboundPlayerActionPacket action) {
                if (action.getSequence() >= 0) {
                    session.sendRaw(new ClientboundBlockChangedAckPacket(action.getSequence()));
                }
                if (!session.awaitingStartupFence && session.targetBlockPos.equals(action.getPos())) {
                    switch (action.getAction()) {
                        case START_DESTROY_BLOCK -> session.onAttackDown();
                        case ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> session.onAttackUp();
                        default -> {
                        }
                    }
                }
                return;
            }

            if (packet instanceof ServerboundPunchPacket) {
                if (!session.awaitingStartupFence) {
                    session.onAttackPulse();
                }
                return;
            }

            if (packet instanceof ServerboundSetCarriedItemPacket carried) {
                // Keep the masked empty hotbar slot locked without rotating the model on scroll wheel
                if (carried.getSlot() != session.heldSlot) {
                    session.sendRaw(new ClientboundSetHeldSlotPacket(session.heldSlot));
                }
                return;
            }

            if (packet instanceof ServerboundPlayerInputPacket input) {
                if (!session.awaitingStartupFence && input.input().shift()) {
                    session.requestCloseAsync("sneak");
                }
                return;
            }

            if (packet instanceof ServerboundUseItemPacket use) {
                if (use.sequence() >= 0) {
                    session.sendRaw(new ClientboundBlockChangedAckPacket(use.sequence()));
                }
                if (!session.awaitingStartupFence) {
                    session.requestCloseAsync("right-click");
                }
                return;
            }

            if (packet instanceof ServerboundUseItemOnPacket useOn) {
                if (useOn.sequence() >= 0) {
                    session.sendRaw(new ClientboundBlockChangedAckPacket(useOn.sequence()));
                }
                if (!session.awaitingStartupFence) {
                    session.requestCloseAsync("right-click-block");
                }
                return;
            }

            if (packet instanceof ServerboundInteractPacket) {
                if (!session.awaitingStartupFence) {
                    session.requestCloseAsync("right-click-entity");
                }
                return;
            }

            if (packet instanceof ServerboundAttackPacket) {
                return;
            }

            super.channelRead(ctx, msg);
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (!session.closing.get() && msg instanceof Packet<?> packet) {
                if (packet instanceof ClientboundPlayerAbilitiesPacket abilitiesPacket) {
                    if (abilitiesPacket.canFly() || abilitiesPacket.isFlying() || abilitiesPacket.canInstabuild()) {
                        Abilities masked = new Abilities();
                        masked.invulnerable = abilitiesPacket.isInvulnerable();
                        masked.mayfly = false;
                        masked.flying = false;
                        masked.instabuild = false;
                        masked.setFlyingSpeed(abilitiesPacket.getFlyingSpeed());
                        masked.setWalkingSpeed(abilitiesPacket.getWalkingSpeed());
                        super.write(ctx, new ClientboundPlayerAbilitiesPacket(masked), promise);
                        return;
                    }
                } else if (packet instanceof ClientboundSetEntityDataPacket dataPacket && dataPacket.id() == session.playerId) {
                    ClientboundSetEntityDataPacket masked = maskEntityDataInvisible(dataPacket);
                    if (masked != dataPacket) {
                        super.write(ctx, masked, promise);
                        return;
                    }
                } else if (packet instanceof ClientboundUpdateAttributesPacket attrPacket && attrPacket.getEntityId() == session.playerId) {
                    ClientboundUpdateAttributesPacket masked = maskBreakSpeedAttributePacket(attrPacket);
                    if (masked != attrPacket) {
                        super.write(ctx, masked, promise);
                        return;
                    }
                } else if (packet instanceof ClientboundSetPlayerInventoryPacket invPacket
                    && ((invPacket.slot() >= 0 && invPacket.slot() < Inventory.SELECTION_SIZE)
                        || invPacket.slot() == Inventory.SLOT_OFFHAND)) {
                    promise.setSuccess();
                    return;
                } else if (packet instanceof ClientboundContainerSetSlotPacket slotPacket
                    && slotPacket.getContainerId() == 0
                    && slotPacket.getSlot() >= 36 && slotPacket.getSlot() <= 45) {
                    promise.setSuccess();
                    return;
                } else if (packet instanceof ClientboundSetCameraPacket) {
                    session.cameraTakenExternally = true;
                    session.requestCloseAsync("external-camera");
                } else if (packet instanceof ClientboundShowDialogPacket
                    || packet instanceof ClientboundOpenScreenPacket) {
                    session.requestCloseAsync("external-screen");
                }
            }
            super.write(ctx, msg, promise);
        }
    }

    // -------------------------------------------------------------------------
    // 2 Split BossBar Layer Builders (Zero-Net Width -> Anchored on centerX!)
    // -------------------------------------------------------------------------

    private static @NotNull BossEvent createBossEvent(@NotNull UUID id, @NotNull Component title) {
        BossEvent event = new BossEvent(
            id,
            PaperAdventure.asVanilla(title),
            BossEvent.BossBarColor.WHITE,
            BossEvent.BossBarOverlay.PROGRESS
        ) {};
        event.setProgress(0.0F);
        return event;
    }

    private static @NotNull Component buildSceneBar(
        @NotNull String targetName,
        @Nullable String headerMeta,
        @NotNull Component rawHead,
        boolean slimArms,
        int yaw10,
        @Nullable BodyPart hoveredPart,
        @NotNull List<ConditionInstance<?>> allConditions,
        @NotNull HotbarOverlayRenderer.HotbarSnapshot hotbarSnapshot
    ) {
        TextComponent.Builder bar = Component.text();

        // 0. Non-clickable Vanilla Hotbar + Offhand + Real 2D/3D Items (distFromBottom in [0..24), 0 net advance)
        HotbarOverlayRenderer.append(bar, hotbarSnapshot);

        // 1..5. Centered 3D Inspection Studio Stage + 3D Model + Hover Wash/Card + Docked Conditions Footer
        appendInspectorOverlay(
            bar,
            targetName,
            headerMeta,
            rawHead,
            slimArms,
            yaw10,
            hoveredPart,
            allConditions,
            "LMB DRAG  \u2022  RMB CLOSE",
            ReceiptGuiContributor.PALETTE_CARD_MUTED
        );

        return bar.build();
    }

    /**
     * Appends the centered 3D Condition Inspection Studio Stage, live 3D player model, optional
     * body-part hover wash &amp; side tooltip card, dynamic stage control hint, and docked
     * Conditions Footer onto any zero-net-width BossBar {@link TextComponent.Builder}.
     * Shared by both pinned {@link ConditionInspectorGui} and {@link ActionBarGui}'s Turn Queue
     * BossBar hover preview so pinning transitions with {@code 0px} visual jump.
     */
    public static void appendInspectorOverlay(
        @NotNull TextComponent.Builder bar,
        @NotNull String targetName,
        @Nullable String headerMeta,
        @NotNull Component rawHead,
        boolean slimArms,
        int yaw10,
        @Nullable BodyPart hoveredPart,
        @NotNull List<ConditionInstance<?>> allConditions,
        @NotNull String controlHint,
        int controlHintPalette
    ) {
        // 1. Centered 168x160 Forged Obsidian Studio Stage (0 net advance)
        bar.append(Component.text(STAGE_GLYPH, encodeUiSpriteColor(UI_SPRITE_STAGE, 0))
            .font(INSPECTOR_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false))
            .append(TurnQueueHudContributor.space(-(STAGE_WIDTH + 1)));

        // 2. Centered Header Text: "<Name><meta>  •  <deg>°" at stageY = 7
        int degrees = Math.floorMod((int) Math.round((yaw10 * 360.0) / YAW_STEPS), 360);
        String suffix = (headerMeta != null ? headerMeta : "") + "  \u2022  " + degrees + "\u00B0";
        int suffixW = TurnQueueHudContributor.measureDefaultTextWidth(suffix, false);
        int maxNameW = Math.max(40, 148 - suffixW);
        String nameTrimmed = truncateToPixels(targetName, maxNameW, true);
        int nameW = TurnQueueHudContributor.measureDefaultTextWidth(nameTrimmed, true);
        int headerStartRelX = -(nameW + suffixW) / 2;

        appendCenteredHudText(bar, headerStartRelX, STAGE_REL_Y + 7, nameTrimmed, ReceiptGuiContributor.PALETTE_CARD_GOLD, true);
        appendCenteredHudText(bar, headerStartRelX + nameW, STAGE_REL_Y + 7, suffix, ReceiptGuiContributor.PALETTE_CARD_MUTED, false);

        // 2b. Global (non-body-part) conditions banner (e.g. Unconscious) centered cleanly above the head (stageY = 21)
        List<ConditionInstance<?>> globalConditions = new ArrayList<>();
        for (ConditionInstance<?> ci : allConditions) {
            if (ci.argument() == null) {
                globalConditions.add(ci);
            }
        }
        if (!globalConditions.isEmpty()) {
            StringBuilder statusSb = new StringBuilder();
            for (int i = 0; i < globalConditions.size(); i++) {
                if (i > 0) {
                    statusSb.append(", ");
                }
                statusSb.append(globalConditions.get(i).displayName());
            }
            String statusText = truncateToPixels(statusSb.toString(), 146, false);
            int statusW = TurnQueueHudContributor.measureDefaultTextWidth(statusText, false);
            int statusPalette = conditionPaletteOrFlow(globalConditions.getFirst().type());
            appendCenteredHudText(bar, -statusW / 2, STAGE_REL_Y + 21, statusText, statusPalette, false);
        }

        // 2c. Dynamic centered control hint inside bottom stage bar (y = 140..151 -> stageY = 142)
        if (!controlHint.isEmpty()) {
            String trimmedHint = truncateToPixels(controlHint, 148, false);
            int hintW = TurnQueueHudContributor.measureDefaultTextWidth(trimmedHint, false);
            appendCenteredHudText(bar, -hintW / 2, STAGE_REL_Y + 142, trimmedHint, controlHintPalette, false);
        }

        // 3. 360-degree 3D Full-Body Player Model in exact back-to-front cuboid order (only visible faces!)
        double yaw = (yaw10 / (double) YAW_STEPS) * Math.PI * 2.0;
        double cy = Math.cos(yaw);
        double sy = Math.sin(yaw);

        int[] cuboidOrder = (sy >= 0.0)
            ? new int[]{CUBOID_RIGHT_ARM, CUBOID_RIGHT_LEG, CUBOID_LEFT_LEG, CUBOID_TORSO, CUBOID_LEFT_ARM, CUBOID_HEAD}
            : new int[]{CUBOID_LEFT_ARM, CUBOID_LEFT_LEG, CUBOID_RIGHT_LEG, CUBOID_TORSO, CUBOID_RIGHT_ARM, CUBOID_HEAD};

        for (int cuboidId : cuboidOrder) {
            for (int faceId = 0; faceId < FACE_COUNT; faceId++) {
                if (!isFaceVisible(faceId, cy, sy)) {
                    continue;
                }
                Component faceQuad = rawHead
                    .color(encodeModelFaceColor(slimArms, cuboidId, faceId, yaw10))
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, false)
                    .decoration(TextDecoration.ITALIC, false);
                bar.append(faceQuad).append(TurnQueueHudContributor.space(-HEAD_ADVANCE));
            }
        }

        // 4. Pulsating 3D Yellow Hover Wash + Docked Body-Part Tooltip Card when hovering a body part
        if (hoveredPart != null) {
            int partId = bodyPartToShaderId(hoveredPart);
            int[] partFaces = hoverFacesFor(hoveredPart);

            for (int faceId : partFaces) {
                if (!isFaceVisible(faceId, cy, sy)) {
                    continue;
                }
                bar.append(Component.text(WASH_GLYPH, encodeHoverFaceColor(slimArms, partId, faceId, yaw10))
                    .font(INSPECTOR_FONT)
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, false)
                    .decoration(TextDecoration.ITALIC, false))
                    .append(TurnQueueHudContributor.space(-(WASH_SIZE + 1)));
            }

            // Docked Forged Obsidian Conditions Tooltip Card on the right (centerX + 86, centerY - 68)
            bar.append(Component.text(TOOLTIP_CARD_GLYPH, encodeUiSpriteColor(UI_SPRITE_TOOLTIP, 0))
                .font(INSPECTOR_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false))
                .append(TurnQueueHudContributor.space(-(TOOLTIP_WIDTH + 1)));

            int textLeftRelX = TOOLTIP_REL_X + 8;
            appendCenteredHudText(bar, textLeftRelX, TOOLTIP_REL_Y + 8, hoveredPart.displayName(), ReceiptGuiContributor.PALETTE_CARD_GOLD, true);

            List<ConditionInstance<?>> partConditions = new ArrayList<>();
            for (ConditionInstance<?> ci : allConditions) {
                if (hoveredPart.equals(ci.argument())) {
                    partConditions.add(ci);
                }
            }

            if (partConditions.isEmpty()) {
                appendCenteredHudText(bar, textLeftRelX, TOOLTIP_REL_Y + 26, "No active conditions", ReceiptGuiContributor.PALETTE_CARD_GREEN, false);
            } else {
                int maxShown = Math.min(partConditions.size(), 6);
                int y = TOOLTIP_REL_Y + 25;
                for (int i = 0; i < maxShown; i++) {
                    ConditionInstance<?> ci = partConditions.get(i);
                    String line = truncateToPixels("\u2022 " + ci.displayName(), 102, false);
                    int paletteOrFlow = conditionPaletteOrFlow(ci.type());
                    appendCenteredHudText(bar, textLeftRelX, y, line, paletteOrFlow, false);
                    y += 11;
                }
                if (partConditions.size() > maxShown) {
                    String more = "+" + (partConditions.size() - maxShown) + " more...";
                    appendCenteredHudText(bar, textLeftRelX, y, more, ReceiptGuiContributor.PALETTE_CARD_MUTED, false);
                }
            }
        }

        // 5. Docked Conditions Footer Panel directly underneath the studio stage (centerX - 82, centerY + 63)
        appendConditionsFooter(bar, allConditions);
    }

    private static void appendConditionsFooter(
        @NotNull TextComponent.Builder bar,
        @NotNull List<ConditionInstance<?>> allConditions
    ) {
        bar.append(Component.text(FOOTER_CARD_GLYPH, encodeUiSpriteColor(UI_SPRITE_FOOTER, 0))
            .font(INSPECTOR_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false))
            .append(TurnQueueHudContributor.space(-(FOOTER_WIDTH + 1)));

        int leftX = FOOTER_REL_X + 8;   // -74
        int rightEdge = FOOTER_REL_X + 156; // +74
        int headerY = FOOTER_REL_Y + 6;

        appendCenteredHudText(bar, leftX, headerY, "CONDITIONS", ReceiptGuiContributor.PALETTE_CARD_GOLD, true);

        int count = allConditions.size();
        String badge = count == 0 ? "HEALTHY" : (count + " ACTIVE");
        int badgeW = TurnQueueHudContributor.measureDefaultTextWidth(badge, false);
        int badgePalette = count == 0 ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED;
        appendCenteredHudText(bar, rightEdge - badgeW, headerY, badge, badgePalette, false);

        if (count == 0) {
            String none = "No active conditions";
            int noneW = TurnQueueHudContributor.measureDefaultTextWidth(none, false);
            appendCenteredHudText(bar, -noneW / 2, FOOTER_REL_Y + 27, none, ReceiptGuiContributor.PALETTE_CARD_GREEN, false);
            return;
        }

        if (count <= 3) {
            // Spacious single-column layout (148px wide -> zero truncation for body-part condition names)
            for (int i = 0; i < count; i++) {
                ConditionInstance<?> ci = allConditions.get(i);
                String line = truncateToPixels("\u2022 " + ci.displayName(), 148, false);
                appendCenteredHudText(bar, leftX, FOOTER_REL_Y + 18 + i * 9, line, conditionPaletteOrFlow(ci.type()), false);
            }
            return;
        }

        // Compact 2-column grid (up to 6 entries simultaneously; "+N more..." in slot 6 if > 6)
        int maxSlots = count > 6 ? 5 : count;
        for (int i = 0; i < maxSlots; i++) {
            ConditionInstance<?> ci = allConditions.get(i);
            int col = i % 2;
            int row = i / 2;
            int colX = (col == 0) ? leftX : (FOOTER_REL_X + 84);
            String line = truncateToPixels("\u2022 " + ci.displayName(), 72, false);
            appendCenteredHudText(bar, colX, FOOTER_REL_Y + 18 + row * 9, line, conditionPaletteOrFlow(ci.type()), false);
        }
        if (count > 6) {
            String more = "+" + (count - 5) + " more...";
            appendCenteredHudText(bar, FOOTER_REL_X + 84, FOOTER_REL_Y + 36, more, ReceiptGuiContributor.PALETTE_CARD_MUTED, false);
        }
    }

    public static @NotNull String conditionsFingerprint(@NotNull List<ConditionInstance<?>> conditions) {
        if (conditions.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (ConditionInstance<?> ci : conditions) {
            sb.append(ci.displayName()).append('|');
        }
        return sb.toString();
    }

    private static @NotNull Component buildPointerBar(int cursorX, int cursorY, boolean doubleArrow) {
        int drawX = doubleArrow ? cursorX - 6 : cursorX;
        int drawY = doubleArrow ? cursorY - 5 : cursorY;
        return Component.text()
            .append(Component.text(
                    doubleArrow ? CURSOR_DRAG_GLYPH : CURSOR_ARROW_GLYPH,
                    encodeCursorColor(drawX, drawY)
                )
                .font(INSPECTOR_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false))
            .append(TurnQueueHudContributor.space(-(CURSOR_SIZE + 1)))
            .build();
    }

    /**
     * Appends center-anchored {@code minecraft:default} text onto a zero-net-width BossBar title
     * at exact screen coordinates {@code (centerX + relX, centerY + relY)}.
     */
    private static void appendCenteredHudText(
        @NotNull TextComponent.Builder bar,
        int relX,
        int relY,
        @NotNull String text,
        int paletteOrFlow,
        boolean bold
    ) {
        if (text.isEmpty()) {
            return;
        }
        TextColor encodedColor = encodeCenterTextColor(relY, paletteOrFlow);
        if (!bold || text.indexOf(' ') < 0) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            if (relX != 0) {
                bar.append(TurnQueueHudContributor.space(relX));
            }
            bar.append(Component.text(text, encodedColor)
                .font(TurnQueueHudContributor.DEFAULT_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, bold)
                .decoration(TextDecoration.ITALIC, false));
            bar.append(TurnQueueHudContributor.space(-(relX + width)));
            return;
        }

        int pos = relX;
        int idx = 0;
        while (idx < text.length()) {
            if (text.charAt(idx) == ' ') {
                pos += 4;
                idx++;
                continue;
            }
            int nextSpace = text.indexOf(' ', idx);
            String word = nextSpace < 0 ? text.substring(idx) : text.substring(idx, nextSpace);
            int w = TurnQueueHudContributor.measureDefaultTextWidth(word, true);
            if (pos != 0) {
                bar.append(TurnQueueHudContributor.space(pos));
            }
            bar.append(Component.text(word, encodedColor)
                .font(TurnQueueHudContributor.DEFAULT_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false));
            bar.append(TurnQueueHudContributor.space(-(pos + w)));
            pos += w;
            idx = nextSpace < 0 ? text.length() : nextSpace;
        }
    }

    // -------------------------------------------------------------------------
    // Exact 3D Z-Buffer Per-Body-Part Hit Testing (All 12 Parts, All 360°)
    // -------------------------------------------------------------------------

    public static @Nullable BodyPart hitTestBodyPart(double cursorX, double cursorY, int yaw10, boolean slimArms) {
        double yaw = (yaw10 / (double) YAW_STEPS) * Math.PI * 2.0;
        double cy = Math.cos(yaw);
        double sy = Math.sin(yaw);
        double aw = slimArms ? 3.0 : 4.0;

        BodyPart bestPart = null;
        double bestDepth = Double.NEGATIVE_INFINITY;

        for (BodyPart part : BodyPart.values()) {
            double xMin, xMax, yMin, yMax, zHalf;
            switch (part) {
                case HEAD       -> { xMin = -4.0;      xMax = 4.0;      yMin = 0.0;  yMax = 8.0;  zHalf = 4.0; }
                case CHEST      -> { xMin = -4.0;      xMax = 4.0;      yMin = 8.0;  yMax = 14.0; zHalf = 2.0; }
                case BELLY      -> { xMin = -4.0;      xMax = 4.0;      yMin = 14.0; yMax = 20.0; zHalf = 2.0; }
                case BACK       -> { xMin = -4.0;      xMax = 4.0;      yMin = 8.0;  yMax = 20.0; zHalf = 2.0; }
                case RIGHT_ARM  -> { xMin = -4.0 - aw; xMax = -4.0;     yMin = 8.0;  yMax = 17.0; zHalf = 2.0; }
                case RIGHT_HAND -> { xMin = -4.0 - aw; xMax = -4.0;     yMin = 17.0; yMax = 20.0; zHalf = 2.0; }
                case LEFT_ARM   -> { xMin = 4.0;       xMax = 4.0 + aw; yMin = 8.0;  yMax = 17.0; zHalf = 2.0; }
                case LEFT_HAND  -> { xMin = 4.0;       xMax = 4.0 + aw; yMin = 17.0; yMax = 20.0; zHalf = 2.0; }
                case RIGHT_LEG  -> { xMin = -4.0;      xMax = 0.0;      yMin = 20.0; yMax = 29.0; zHalf = 2.0; }
                case RIGHT_FOOT -> { xMin = -4.0;      xMax = 0.0;      yMin = 29.0; yMax = 32.0; zHalf = 2.0; }
                case LEFT_LEG   -> { xMin = 0.0;       xMax = 4.0;      yMin = 20.0; yMax = 29.0; zHalf = 2.0; }
                case LEFT_FOOT  -> { xMin = 0.0;       xMax = 4.0;      yMin = 29.0; yMax = 32.0; zHalf = 2.0; }
                default         -> { continue; }
            }

            double zMin = -zHalf;
            double zMax = zHalf;

            for (int faceId : hoverFacesFor(part)) {
                if (!isFaceVisible(faceId, cy, sy)) {
                    continue;
                }
                double p00x, p00y, p00z, p10x, p10y, p10z, p01x, p01y, p01z;
                switch (faceId) {
                    case FACE_FRONT -> {
                        p00x = xMin; p00y = yMin; p00z = zMax;
                        p10x = xMax; p10y = yMin; p10z = zMax;
                        p01x = xMin; p01y = yMax; p01z = zMax;
                    }
                    case FACE_BACK -> {
                        p00x = xMax; p00y = yMin; p00z = zMin;
                        p10x = xMin; p10y = yMin; p10z = zMin;
                        p01x = xMax; p01y = yMax; p01z = zMin;
                    }
                    case FACE_LEFT -> {
                        p00x = xMax; p00y = yMin; p00z = zMax;
                        p10x = xMax; p10y = yMin; p10z = zMin;
                        p01x = xMax; p01y = yMax; p01z = zMax;
                    }
                    case FACE_RIGHT -> {
                        p00x = xMin; p00y = yMin; p00z = zMin;
                        p10x = xMin; p10y = yMin; p10z = zMax;
                        p01x = xMin; p01y = yMax; p01z = zMin;
                    }
                    default -> { // FACE_TOP
                        p00x = xMin; p00y = yMin; p00z = zMin;
                        p10x = xMax; p10y = yMin; p10z = zMin;
                        p01x = xMin; p01y = yMin; p01z = zMax;
                    }
                }

                double rx00 = p00x * cy - p00z * sy, rz00 = p00x * sy + p00z * cy;
                double rx10 = p10x * cy - p10z * sy, rz10 = p10x * sy + p10z * cy;
                double rx01 = p01x * cy - p01z * sy, rz01 = p01x * sy + p01z * cy;

                double sx00 = MODEL_CENTER_X + rx00 * MODEL_SCALE;
                double sy00 = MODEL_CENTER_Y + ((p00y - 16.0) * COS_PITCH + rz00 * SIN_PITCH) * MODEL_SCALE;
                double d00  = rz00 * COS_PITCH - (p00y - 16.0) * SIN_PITCH;

                double sx10 = MODEL_CENTER_X + rx10 * MODEL_SCALE;
                double sy10 = MODEL_CENTER_Y + ((p10y - 16.0) * COS_PITCH + rz10 * SIN_PITCH) * MODEL_SCALE;
                double d10  = rz10 * COS_PITCH - (p10y - 16.0) * SIN_PITCH;

                double sx01 = MODEL_CENTER_X + rx01 * MODEL_SCALE;
                double sy01 = MODEL_CENTER_Y + ((p01y - 16.0) * COS_PITCH + rz01 * SIN_PITCH) * MODEL_SCALE;
                double d01  = rz01 * COS_PITCH - (p01y - 16.0) * SIN_PITCH;

                double ax = sx10 - sx00, ay = sy10 - sy00;
                double bx = sx01 - sx00, by = sy01 - sy00;
                double det = ax * by - ay * bx;
                if (Math.abs(det) < 1.0e-6) {
                    continue;
                }
                double dx = cursorX - sx00;
                double dy = cursorY - sy00;
                double s = (dx * by - dy * bx) / det;
                double t = (ax * dy - ay * dx) / det;
                if (s >= 0.0 && s <= 1.0 && t >= 0.0 && t <= 1.0) {
                    double depth = d00 + s * (d10 - d00) + t * (d01 - d00);
                    if (depth > bestDepth) {
                        bestDepth = depth;
                        bestPart = part;
                    }
                }
            }
        }
        return bestPart;
    }

    private static boolean isFaceVisible(int faceId, double cy, double sy) {
        double nx = 0.0, ny = 0.0, nz = 0.0;
        switch (faceId) {
            case FACE_FRONT -> nz = 1.0;
            case FACE_BACK -> nz = -1.0;
            case FACE_LEFT -> nx = 1.0;
            case FACE_RIGHT -> nx = -1.0;
            case FACE_TOP -> ny = -1.0;
            default -> {
                return false;
            }
        }
        double rnz = nx * sy + nz * cy;
        double viewDot = rnz * COS_PITCH - ny * SIN_PITCH;
        return viewDot > 0.001;
    }

    private static int[] hoverFacesFor(@NotNull BodyPart part) {
        return switch (part) {
            case HEAD -> new int[]{FACE_FRONT, FACE_BACK, FACE_LEFT, FACE_RIGHT, FACE_TOP};
            case CHEST -> new int[]{FACE_FRONT};
            case BELLY -> new int[]{FACE_FRONT};
            case BACK -> new int[]{FACE_BACK};
            case RIGHT_ARM -> new int[]{FACE_FRONT, FACE_BACK, FACE_RIGHT, FACE_TOP};
            case RIGHT_HAND -> new int[]{FACE_FRONT, FACE_BACK, FACE_RIGHT};
            case LEFT_ARM -> new int[]{FACE_FRONT, FACE_BACK, FACE_LEFT, FACE_TOP};
            case LEFT_HAND -> new int[]{FACE_FRONT, FACE_BACK, FACE_LEFT};
            case RIGHT_LEG, RIGHT_FOOT -> new int[]{FACE_FRONT, FACE_BACK, FACE_RIGHT};
            case LEFT_LEG, LEFT_FOOT -> new int[]{FACE_FRONT, FACE_BACK, FACE_LEFT};
        };
    }

    private static int bodyPartToShaderId(@NotNull BodyPart part) {
        return switch (part) {
            case HEAD -> PART_HEAD;
            case CHEST -> PART_CHEST;
            case BELLY -> PART_BELLY;
            case BACK -> PART_BACK;
            case RIGHT_ARM -> PART_RIGHT_ARM;
            case RIGHT_HAND -> PART_RIGHT_HAND;
            case LEFT_ARM -> PART_LEFT_ARM;
            case LEFT_HAND -> PART_LEFT_HAND;
            case RIGHT_LEG -> PART_RIGHT_LEG;
            case RIGHT_FOOT -> PART_RIGHT_FOOT;
            case LEFT_LEG -> PART_LEFT_LEG;
            case LEFT_FOOT -> PART_LEFT_FOOT;
        };
    }

    private static int conditionPaletteOrFlow(@NotNull ConditionType<?> type) {
        if (type.colorFlow() != null) {
            return 63 + ColorFlowRegistry.register(type.colorFlow());
        }
        if (type == ConditionRegistry.SORE) return ReceiptGuiContributor.PALETTE_STAGE_SORE;
        if (type == ConditionRegistry.BRUISED) return ReceiptGuiContributor.PALETTE_STAGE_BRUISED;
        if (type == ConditionRegistry.STRAINED) return ReceiptGuiContributor.PALETTE_STAGE_STRAINED;
        if (type == ConditionRegistry.INJURED) return ReceiptGuiContributor.PALETTE_STAGE_INJURED;
        if (type == ConditionRegistry.DISABLED) return ReceiptGuiContributor.PALETTE_STAGE_DISABLED;
        return ReceiptGuiContributor.PALETTE_CARD_RED;
    }

    private static boolean isOverChamber(double x, double y) {
        return x >= CHAMBER_HIT_X0 && x <= CHAMBER_HIT_X1 && y >= CHAMBER_HIT_Y0 && y <= CHAMBER_HIT_Y1;
    }

    private static byte readSharedFlags(@NotNull ServerPlayer player) {
        var data = player.getEntityData().getNonDefaultValues();
        if (data != null) {
            for (SynchedEntityData.DataValue<?> entry : data) {
                if (entry.id() == SHARED_FLAGS_ID && entry.value() instanceof Byte flags) {
                    return flags;
                }
            }
        }
        return 0;
    }

    private static byte maskHiddenFlags(byte flags) {
        return (byte) ((flags | FLAG_INVISIBLE) & ~(FLAG_ON_FIRE | FLAG_GLOWING));
    }

    private static @NotNull ClientboundSetEntityDataPacket maskEntityDataInvisible(
        @NotNull ClientboundSetEntityDataPacket packet
    ) {
        List<SynchedEntityData.DataValue<?>> items = packet.packedItems();
        for (int i = 0; i < items.size(); i++) {
            SynchedEntityData.DataValue<?> entry = items.get(i);
            if (entry.id() == SHARED_FLAGS_ID && entry.value() instanceof Byte flags) {
                byte masked = maskHiddenFlags(flags);
                if (masked != flags) {
                    List<SynchedEntityData.DataValue<?>> copy = new ArrayList<>(items);
                    copy.set(i, new SynchedEntityData.DataValue<>(SHARED_FLAGS_ID, EntityDataSerializers.BYTE, masked));
                    return new ClientboundSetEntityDataPacket(packet.id(), copy);
                }
                return packet;
            }
        }
        return packet;
    }

    private static @NotNull AttributeInstance createZeroBreakSpeedAttribute() {
        AttributeInstance inst = new AttributeInstance(Attributes.BLOCK_BREAK_SPEED, ignored -> {});
        inst.setBaseValue(0.0);
        return inst;
    }

    private static @NotNull AttributeInstance copyBreakSpeedAttribute(@NotNull ServerPlayer player) {
        AttributeInstance copy = new AttributeInstance(Attributes.BLOCK_BREAK_SPEED, ignored -> {});
        AttributeInstance source = player.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        if (source != null) {
            copy.setBaseValue(source.getBaseValue());
            for (AttributeModifier mod : source.getModifiers()) {
                copy.addTransientModifier(mod);
            }
        }
        return copy;
    }

    private static @NotNull ClientboundUpdateAttributesPacket maskBreakSpeedAttributePacket(
        @NotNull ClientboundUpdateAttributesPacket packet
    ) {
        boolean hasBreakSpeed = false;
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snap : packet.getValues()) {
            if (Attributes.BLOCK_BREAK_SPEED.equals(snap.attribute())) {
                hasBreakSpeed = true;
                break;
            }
        }
        if (!hasBreakSpeed) {
            return packet;
        }
        List<AttributeInstance> rebuilt = new ArrayList<>(packet.getValues().size());
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snap : packet.getValues()) {
            if (Attributes.BLOCK_BREAK_SPEED.equals(snap.attribute())) {
                rebuilt.add(createZeroBreakSpeedAttribute());
            } else {
                AttributeInstance inst = new AttributeInstance(snap.attribute(), ignored -> {});
                inst.setBaseValue(snap.base());
                for (AttributeModifier mod : snap.modifiers()) {
                    inst.addTransientModifier(mod);
                }
                rebuilt.add(inst);
            }
        }
        return new ClientboundUpdateAttributesPacket(packet.getEntityId(), rebuilt);
    }

    private static @NotNull Abilities copyGroundedAbilities(@NotNull Abilities source) {
        Abilities masked = new Abilities();
        masked.invulnerable = source.invulnerable;
        masked.mayfly = false;
        masked.flying = false;
        masked.instabuild = false;
        masked.mayBuild = source.mayBuild;
        masked.setFlyingSpeed(source.getFlyingSpeed());
        masked.setWalkingSpeed(source.getWalkingSpeed());
        return masked;
    }

    private static @NotNull Abilities copyAbilitiesExact(@NotNull Abilities source) {
        Abilities copy = new Abilities();
        copy.invulnerable = source.invulnerable;
        copy.flying = source.flying;
        copy.mayfly = source.mayfly;
        copy.instabuild = source.instabuild;
        copy.mayBuild = source.mayBuild;
        copy.setFlyingSpeed(source.getFlyingSpeed());
        copy.setWalkingSpeed(source.getWalkingSpeed());
        return copy;
    }

    private static @NotNull String truncateToPixels(@NotNull String text, int maxPixels, boolean bold) {
        if (TurnQueueHudContributor.measureDefaultTextWidth(text, bold) <= maxPixels) {
            return text;
        }
        String ellipsis = "..";
        int ellipsisW = TurnQueueHudContributor.measureDefaultTextWidth(ellipsis, bold);
        int limit = Math.max(0, maxPixels - ellipsisW);
        int end = text.length();
        while (end > 0 && TurnQueueHudContributor.measureDefaultTextWidth(text.substring(0, end), bold) > limit) {
            end--;
        }
        return text.substring(0, end).stripTrailing() + ellipsis;
    }
}
