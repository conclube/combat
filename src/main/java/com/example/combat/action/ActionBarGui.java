package com.example.combat.action;

import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ConditionInstance;
import com.example.combat.pack.ActionBarContributor;
import com.example.combat.pack.ConditionInspectorContributor;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.pack.TurnQueueHudContributor;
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
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.example.combat.pack.ActionBarContributor.*;
import static com.example.combat.pack.ReceiptGuiContributor.*;

/**
 * Dialog-free, 60 Hz bottom-anchored custom tactical Action Bar (BG3-inspired split 2-row icon dock):
 * <ul>
 *     <li>Replaces the vanilla hotbar (hidden by packet-only {@link Interaction} camera) with a custom
 *     pixel-art {@code 296x74} 20-slot Forged Obsidian &amp; Burnished Brass dock anchored at
 *     {@code (centerX, guiScaledHeight - 4)} — scaling cleanly to 20, 30, 40+ actions via automatic
 *     pagination ({@code <} / {@code >} rail buttons + mouse scroll wheel).</li>
 *     <li>Both the dock and the virtual cursor share the exact same bottom-center anchor
 *     {@code (centerX, guiScaledHeight)}, guaranteeing pixel-accurate hover &amp; click hit-testing across
 *     every resolution and GUI scale without calibration, while reaching all the way to the very bottom
 *     pixel of the screen ({@code distFromBottom = 0}).</li>
 *     <li>Live-refreshes turn status, unlocked icons, badges, and tooltips every 5 ticks while open so
 *     locked actions illuminate the instant your turn starts or a new vote opens.</li>
 *     <li>Left-clicking an enabled action closes cleanly behind an ordered {@code PING}/{@code PONG} fence
 *     and executes the action callback on the main thread; Right-Click, Shift, or the header {@code X}
 *     button dismisses the bar cleanly.</li>
 * </ul>
 */
public final class ActionBarGui implements Listener {

    public enum Section {
        COMBAT,
        UTILITY
    }

    public record ActionSlot(
        @NotNull String id,
        @NotNull Section section,
        @NotNull String iconGlyph,
        @NotNull String title,
        int titlePalette,
        @NotNull String statusBadge,
        int statusPalette,
        @NotNull List<String> descriptionLines,
        @NotNull String footerText,
        int footerPalette,
        boolean enabled,
        boolean highlightPip,
        @NotNull Consumer<Player> onSelect
    ) {
    }

    public record TurnQueueEntry(
        @NotNull UUID combatantId,
        @NotNull String displayName,
        @Nullable String headerMeta,
        @NotNull Component headComponent,
        boolean slimArms,
        @NotNull List<ConditionInstance<?>> conditions
    ) {
    }

    public record ActionBarSnapshot(
        @NotNull String headerText,
        int headerPalette,
        @Nullable Component headerHead,
        @NotNull List<ActionSlot> combatActions,
        @NotNull List<ActionSlot> utilityActions,
        @NotNull List<TurnQueueEntry> turnQueue,
        @NotNull String stateKey,
        @NotNull String turnQueueKey
    ) {
        public int totalCombatPages() {
            return Math.max(1, (combatActions.size() + COMBAT_SLOTS_PER_PAGE - 1) / COMBAT_SLOTS_PER_PAGE);
        }

        public @Nullable ActionSlot slotAt(@NotNull Section section, int page, int localIndex) {
            if (section == Section.COMBAT) {
                int idx = page * COMBAT_SLOTS_PER_PAGE + localIndex;
                return (idx >= 0 && idx < combatActions.size()) ? combatActions.get(idx) : null;
            }
            return (localIndex >= 0 && localIndex < utilityActions.size()) ? utilityActions.get(localIndex) : null;
        }

        public @Nullable TurnQueueEntry turnQueueEntry(int index) {
            return (index >= 0 && index < turnQueue.size()) ? turnQueue.get(index) : null;
        }

        public @Nullable TurnQueueEntry turnQueueEntryById(@NotNull UUID combatantId) {
            for (TurnQueueEntry entry : turnQueue) {
                if (entry.combatantId().equals(combatantId)) {
                    return entry;
                }
            }
            return null;
        }
    }

    @FunctionalInterface
    public interface SnapshotSupplier {
        @Nullable ActionBarSnapshot get();
    }

    public sealed interface HitTarget permits SlotHit, PrevPageHit, NextPageHit, CloseHit, BossBarHeadHit {
    }

    public record SlotHit(@NotNull Section section, int localIndex, int slotCenterX) implements HitTarget {
    }

    public record PrevPageHit() implements HitTarget {
    }

    public record NextPageHit() implements HitTarget {
    }

    public record CloseHit() implements HitTarget {
    }

    public record BossBarHeadHit(int index) implements HitTarget {
    }

    private static final String NETTY_HANDLER_NAME = "combat_action_bar";
    private static final int SHARED_FLAGS_ID = 0;
    private static final int FLAG_ON_FIRE = 1;
    private static final int FLAG_INVISIBLE = 1 << 5;
    private static final int FLAG_GLOWING = 1 << 6;
    private static final double PIXELS_PER_DEGREE = 3.2;
    private static final long CLICK_DEBOUNCE_NANOS = Duration.ofMillis(140).toNanos();
    private static final long HELD_PULSE_TIMEOUT_NANOS = Duration.ofMillis(350).toNanos();
    private static final long ROTATION_WATCHDOG_NANOS = Duration.ofSeconds(5).toNanos();
    private static final long MAX_SESSION_NANOS = Duration.ofMinutes(5).toNanos();
    private static final int HEAD_ADVANCE = 8;

    private static final int POINTER_ARROW = 0;
    private static final int POINTER_HAND = 1;
    private static final int POINTER_DRAG = 2;

    // Smooth 3-band continuous 1:1 cursor roam bounds (matching text.vsh r in [211..218]):
    //   relX in [-220 .. +220] (expands automatically for large turn queues up to ±500)
    //   u in [0 .. 98]    -> exact 1:1 bottom-anchored GUI px (hotbar & Action Dock)
    //   u in (98 .. 314)  -> single wide 216u linear bridge (~1.0x uniform Y sensitivity at 480p-540p)
    //   u in [314 .. 480] -> exact 1:1 top-anchored GUI px: topY = 480 - u
    //                        (Turn Queue BossBar heads at topY = 1..19 AND top-docked 3D Stage at topY = 26..166)
    public static final double CURSOR_MIN_X = -220.0;
    public static final double CURSOR_MAX_X = 220.0;
    public static final double CURSOR_MIN_DIST_BOTTOM = 0.0;
    public static final double CURSOR_INSPECT_MIN = 314.0;
    public static final double CURSOR_INSPECT_MAX = 454.0;
    public static final double CURSOR_INSPECT_ORIGIN = 360.0; // topY = 480 - u, inspectCenterY = 120 -> relY = 360 - u
    public static final double CURSOR_TOP_BAND_START = 454.0; // topY in [0..26]
    public static final double CURSOR_MAX_DIST_BOTTOM = 480.0;

    // Pinned 3D Inspection Studio hit bounds in (cursorRelX, cursorDistBottom) coordinates:
    //   Chamber matches ConditionInspectorGui X in [50..206] -> relX in [-78..+78],
    //   Y in [54..172] -> relY in [-74..+44] -> u = 360 - relY in [316..434] (strictly inside 1:1 top band!)
    public static final double CHAMBER_MIN_X = -78.0;
    public static final double CHAMBER_MAX_X = 78.0;
    public static final double CHAMBER_MIN_U = 316.0;
    public static final double CHAMBER_MAX_U = 434.0;
    public static final double PANEL_MIN_X = -84.0;
    public static final double PANEL_MAX_X = 84.0;
    public static final double PANEL_MIN_U = 250.0;
    public static final double PANEL_MAX_U = 455.0;

    private static final double INITIAL_CURSOR_X = 0.0;
    private static final double INITIAL_CURSOR_DIST_BOTTOM = 60.0; // centered right on the tiered action dock

    private static final AtomicInteger FENCE_SEQ = new AtomicInteger(0x4143_0000);

    private final JavaPlugin plugin;
    private final Map<UUID, ActionBarSession> sessions = new ConcurrentHashMap<>();
    private final Set<UUID> restoring = ConcurrentHashMap.newKeySet();
    private final BukkitTask watchdogTask;
    private volatile @Nullable Consumer<Player> stateChangeListener;
    private volatile @Nullable Function<Player, @Nullable Packet<? super ClientGamePacketListener>> passiveHudHideProvider;
    private volatile @Nullable Function<Player, @Nullable Packet<? super ClientGamePacketListener>> passiveHudShowProvider;

    public ActionBarGui(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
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

    /**
     * Opens the 60 Hz bottom-anchored custom Action Bar for {@code viewer}.
     *
     * @param viewer           online player viewing the bar
     * @param snapshotSupplier main-thread supplier returning the live {@link ActionBarSnapshot}, or {@code null}
     *                         if combat ended / actor is no longer valid
     * @return {@code true} if opened (or cleanly toggled closed), or {@code false} if {@code viewer}
     *         cannot host the 60 Hz camera (Spectator mode, vehicle, or no adjacent open air cell)
     */
    public boolean open(@NotNull Player viewer, @NotNull SnapshotSupplier snapshotSupplier) {
        if (!viewer.isOnline()) {
            return false;
        }
        ActionBarSession existing = sessions.get(viewer.getUniqueId());
        if (existing != null) {
            closeSession(viewer.getUniqueId(), "toggled", null);
            return true;
        }

        if (!CameraMenuAnchor.isGroundedStanding(viewer)) {
            return false;
        }

        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        if (handle.getCamera() != handle) {
            return false;
        }

        Channel channel = handle.connection.connection.channel;
        if (channel == null || !channel.isActive()) {
            return false;
        }

        ActionBarSnapshot initial = snapshotSupplier.get();
        if (initial == null) {
            return false;
        }

        viewer.closeDialog();

        ActionBarSession session = new ActionBarSession(
            viewer,
            handle,
            channel,
            snapshotSupplier,
            initial,
            HotbarOverlayRenderer.capture(viewer)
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
        closeSession(playerId, reason, null);
    }

    public void shutdown() {
        watchdogTask.cancel();
        for (UUID id : List.copyOf(sessions.keySet())) {
            closeSession(id, "shutdown", null);
        }
        restoring.clear();
    }

    private void closeSession(
        @NotNull UUID playerId,
        @NotNull String reason,
        @Nullable Consumer<Player> postCloseAction
    ) {
        restoring.add(playerId);
        ActionBarSession session = sessions.remove(playerId);
        if (session != null) {
            session.close(reason, postCloseAction);
        } else {
            restoring.remove(playerId);
        }
    }

    private void tickWatchdog() {
        long now = System.nanoTime();
        for (ActionBarSession session : List.copyOf(sessions.values())) {
            Player player = session.viewer;
            if (!CameraMenuAnchor.isGroundedStanding(player)) {
                closeSession(player.getUniqueId(), "ineligible", null);
                continue;
            }
            if (now >= session.expiresAtNanos) {
                closeSession(player.getUniqueId(), "timeout", null);
                continue;
            }
            if (now - session.lastRotationReplyNanos > ROTATION_WATCHDOG_NANOS) {
                closeSession(player.getUniqueId(), "rotation-timeout", null);
                continue;
            }
            Location loc = player.getLocation();
            if (!loc.getWorld().equals(session.anchorLocation.getWorld())
                || loc.distanceSquared(session.anchorLocation) > 1.0) {
                closeSession(player.getUniqueId(), "moved", null);
                continue;
            }

            // Live-refresh action snapshot, hotbar overlay, and first-person display hands every 5 ticks
            ActionBarSnapshot latest = session.snapshotSupplier.get();
            if (latest == null) {
                closeSession(player.getUniqueId(), "combat-ended", null);
                continue;
            }
            HotbarOverlayRenderer.HotbarSnapshot latestHotbar = HotbarOverlayRenderer.capture(player);
            List<ItemStack> latestRealHotbar = copyHotbarItems(session.handle);
            ItemStack latestMain = latestRealHotbar.get(session.heldSlot);
            ItemStack latestOff = session.handle.getInventory().getItem(Inventory.SLOT_OFFHAND).copy();
            AttributeInstance latestBreakSpeed = copyBreakSpeedAttribute(session.handle);
            session.pushLiveSnapshot(latest, latestHotbar, latestRealHotbar, latestMain, latestOff, latestBreakSpeed);
        }
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        restoring.remove(id);
        closeSession(id, "quit", null);
    }

    @EventHandler
    public void onDeath(@NotNull PlayerDeathEvent event) {
        closeSession(event.getPlayer().getUniqueId(), "death", null);
    }

    @EventHandler
    public void onWorldChange(@NotNull PlayerChangedWorldEvent event) {
        closeSession(event.getPlayer().getUniqueId(), "world-change", null);
    }

    @EventHandler
    public void onTeleport(@NotNull PlayerTeleportEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            closeSession(event.getPlayer().getUniqueId(), "teleport", null);
        }
    }

    @EventHandler
    public void onDamage(@NotNull EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && sessions.containsKey(player.getUniqueId())) {
            closeSession(player.getUniqueId(), "damage", null);
        }
    }

    // -------------------------------------------------------------------------
    // Exact Pixel-Level Hit Testing (origin = (centerX, guiScaledHeight))
    // -------------------------------------------------------------------------

    /**
     * Tests which interactive element on the bottom-anchored Action Dock or top Turn Queue BossBar
     * sits under {@code (cursorRelX, distFromBottom)}.
     * Bottom coordinates ({@code <= 98}) are 1:1 GUI pixels from {@code guiScaledHeight}; top
     * coordinates ({@code >= 314}) map 1:1 to {@code topY = 480 - distFromBottom}, matching {@code text.vsh}.
     */
    public static @Nullable HitTarget hitTest(double cursorRelX, double distFromBottom, int turnQueueCount) {
        // 0. Top Turn Queue BossBar heads (active 16x16 at y in [1..19], queued 8x8 at y in [5..15])
        if (turnQueueCount > 0 && distFromBottom >= CURSOR_TOP_BAND_START) {
            double topY = CURSOR_MAX_DIST_BOTTOM - distFromBottom;
            int totalWidth = 16 + (turnQueueCount - 1) * 11;
            int startRelX = -(totalWidth / 2);

            // Head 0 (active 16x16 + 1px border -> [startRelX - 1 .. startRelX + 17] x [1 .. 19])
            if (cursorRelX >= startRelX - 2 && cursorRelX <= startRelX + 17
                && topY >= 0.0 && topY <= 21.0) {
                return new BossBarHeadHit(0);
            }

            // Heads 1..N-1 (queued 8x8 + 1px border -> [headX - 1 .. headX + 9] x [5 .. 15])
            if (topY >= 3.0 && topY <= 17.0) {
                for (int i = 1; i < turnQueueCount; i++) {
                    int headX = startRelX + 8 + i * 11;
                    if (cursorRelX >= headX - 1 && cursorRelX <= headX + 9) {
                        return new BossBarHeadHit(i);
                    }
                }
            }
            return null;
        }

        // 1. Header Close X button (9x9, padded by 1px for comfortable clicking)
        if (cursorRelX >= CLOSE_BTN_X - 1 && cursorRelX < CLOSE_BTN_X + CLOSE_BTN_SIZE + 1
            && distFromBottom >= CLOSE_BTN_TOP_DIST - CLOSE_BTN_SIZE - 1 && distFromBottom < CLOSE_BTN_TOP_DIST + 1) {
            return new CloseHit();
        }

        // 2. Left / Right pagination chevrons (10x14, padded by 1px)
        if (distFromBottom >= CHEVRON_TOP_DIST - CHEVRON_H - 1 && distFromBottom < CHEVRON_TOP_DIST + 1) {
            if (cursorRelX >= PREV_CHEVRON_X - 1 && cursorRelX < PREV_CHEVRON_X + CHEVRON_W + 1) {
                return new PrevPageHit();
            }
            if (cursorRelX >= NEXT_CHEVRON_X - 1 && cursorRelX < NEXT_CHEVRON_X + CHEVRON_W + 1) {
                return new NextPageHit();
            }
        }

        // 3. 2-Row Action Slot Grids (Row 0: [36..60), Row 1: [10..34))
        int row = -1;
        if (distFromBottom >= ROW0_TOP_DIST - SLOT_SIZE && distFromBottom < ROW0_TOP_DIST) {
            row = 0;
        } else if (distFromBottom >= ROW1_TOP_DIST - SLOT_SIZE && distFromBottom < ROW1_TOP_DIST) {
            row = 1;
        }
        if (row < 0) {
            return null;
        }

        // Combat section (7 columns x 2 rows)
        double combatDx = cursorRelX - COMBAT_GRID_LEFT_X;
        if (combatDx >= 0.0 && combatDx < COMBAT_COLS * SLOT_PITCH - SLOT_GAP) {
            int col = (int) (combatDx / SLOT_PITCH);
            double inSlot = combatDx - col * SLOT_PITCH;
            if (inSlot < SLOT_SIZE) {
                int slotCenterX = COMBAT_GRID_LEFT_X + col * SLOT_PITCH + SLOT_SIZE / 2;
                return new SlotHit(Section.COMBAT, row * COMBAT_COLS + col, slotCenterX);
            }
        }

        // Utility section (3 columns x 2 rows)
        double utilDx = cursorRelX - UTILITY_GRID_LEFT_X;
        if (utilDx >= 0.0 && utilDx < UTILITY_COLS * SLOT_PITCH - SLOT_GAP) {
            int col = (int) (utilDx / SLOT_PITCH);
            double inSlot = utilDx - col * SLOT_PITCH;
            if (inSlot < SLOT_SIZE) {
                int slotCenterX = UTILITY_GRID_LEFT_X + col * SLOT_PITCH + SLOT_SIZE / 2;
                return new SlotHit(Section.UTILITY, row * UTILITY_COLS + col, slotCenterX);
            }
        }

        return null;
    }

    /** Returns {@code true} when {@code (cursorRelX, distFromBottom)} sits inside the draggable 3D chamber. */
    public static boolean isOverPinnedChamber(double cursorRelX, double distFromBottom) {
        return cursorRelX >= CHAMBER_MIN_X && cursorRelX <= CHAMBER_MAX_X
            && distFromBottom >= CHAMBER_MIN_U && distFromBottom <= CHAMBER_MAX_U;
    }

    /** Returns {@code true} when {@code (cursorRelX, distFromBottom)} sits over the pinned inspection stage. */
    public static boolean isOverPinnedPanel(double cursorRelX, double distFromBottom) {
        return cursorRelX >= PANEL_MIN_X && cursorRelX <= PANEL_MAX_X
            && distFromBottom >= PANEL_MIN_U && distFromBottom <= PANEL_MAX_U;
    }

    /** Runs exact 3D Z-buffer body-part hit-testing inside Zone 2 ({@code u in [135..277]}). */
    public static @Nullable BodyPart hitTestPinnedBodyPart(
        double cursorRelX,
        double distFromBottom,
        int yaw10,
        boolean slimArms
    ) {
        if (distFromBottom < CURSOR_INSPECT_MIN || distFromBottom > CURSOR_INSPECT_MAX) {
            return null;
        }
        double inspectorX = 128.0 + cursorRelX;
        double inspectorY = 128.0 + (CURSOR_INSPECT_ORIGIN - distFromBottom);
        return ConditionInspectorGui.hitTestBodyPart(inspectorX, inspectorY, yaw10, slimArms);
    }

    /** Word-wraps tooltip text cleanly into at most {@code maxLines} lines fitting within {@code maxPxWidth}. */
    public static @NotNull List<String> wrapTooltipText(@NotNull String text, int maxPxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (text.isBlank()) {
            return lines;
        }
        String[] words = text.trim().split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            if (current.isEmpty()) {
                current.append(word);
                continue;
            }
            String candidate = current + " " + word;
            if (measureDefaultText(candidate) <= maxPxWidth) {
                current.append(' ').append(word);
            } else {
                lines.add(current.toString());
                if (lines.size() >= maxLines) {
                    int lastIdx = lines.size() - 1;
                    lines.set(lastIdx, truncateDefaultText(lines.get(lastIdx) + " " + word, maxPxWidth));
                    return lines;
                }
                current = new StringBuilder(word);
            }
        }
        if (!current.isEmpty() && lines.size() < maxLines) {
            lines.add(truncateDefaultText(current.toString(), maxPxWidth));
        }
        return List.copyOf(lines);
    }

    // -------------------------------------------------------------------------
    // Client-Only Mask Helpers
    // -------------------------------------------------------------------------

    private static @NotNull Abilities copyGroundedAbilities(@NotNull Abilities real) {
        Abilities masked = new Abilities();
        masked.invulnerable = real.invulnerable;
        masked.mayfly = false;
        masked.flying = false;
        masked.instabuild = false;
        masked.mayBuild = real.mayBuild;
        masked.setFlyingSpeed(real.getFlyingSpeed());
        masked.setWalkingSpeed(real.getWalkingSpeed());
        return masked;
    }

    private static @NotNull Abilities copyAbilitiesExact(@NotNull Abilities real) {
        Abilities copy = new Abilities();
        copy.invulnerable = real.invulnerable;
        copy.mayfly = real.mayfly;
        copy.flying = real.flying;
        copy.instabuild = real.instabuild;
        copy.mayBuild = real.mayBuild;
        copy.setFlyingSpeed(real.getFlyingSpeed());
        copy.setWalkingSpeed(real.getWalkingSpeed());
        return copy;
    }

    private static byte readSharedFlags(@NotNull ServerPlayer handle) {
        for (SynchedEntityData.DataValue<?> value : handle.getEntityData().packAll()) {
            if (value.id() == SHARED_FLAGS_ID && value.value() instanceof Byte b) {
                return b;
            }
        }
        return 0;
    }

    private static byte maskHiddenFlags(byte realFlags) {
        return (byte) ((realFlags | FLAG_INVISIBLE) & ~(FLAG_ON_FIRE | FLAG_GLOWING));
    }

    private static @NotNull ClientboundSetEntityDataPacket maskEntityDataInvisible(
        @NotNull ClientboundSetEntityDataPacket original
    ) {
        boolean modified = false;
        List<SynchedEntityData.DataValue<?>> items = new ArrayList<>(original.packedItems().size());
        for (SynchedEntityData.DataValue<?> value : original.packedItems()) {
            if (value.id() == SHARED_FLAGS_ID && value.value() instanceof Byte b) {
                byte masked = maskHiddenFlags(b);
                if (masked != b) {
                    items.add(new SynchedEntityData.DataValue<>(SHARED_FLAGS_ID, EntityDataSerializers.BYTE, masked));
                    modified = true;
                    continue;
                }
            }
            items.add(value);
        }
        return modified ? new ClientboundSetEntityDataPacket(original.id(), items) : original;
    }

    private static @NotNull List<ItemStack> copyHotbarItems(@NotNull ServerPlayer handle) {
        List<ItemStack> copies = new ArrayList<>(Inventory.SELECTION_SIZE);
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            copies.add(handle.getInventory().getItem(slot).copy());
        }
        return copies;
    }

    private static @NotNull AttributeInstance createZeroGravityAttribute() {
        AttributeInstance zero = new AttributeInstance(Attributes.GRAVITY, ignored -> { });
        zero.setBaseValue(0.0);
        return zero;
    }

    private static @NotNull AttributeInstance copyGravityAttribute(@NotNull ServerPlayer handle) {
        AttributeInstance real = handle.getAttribute(Attributes.GRAVITY);
        AttributeInstance copy = new AttributeInstance(Attributes.GRAVITY, ignored -> { });
        if (real != null) {
            copy.setBaseValue(real.getBaseValue());
            for (AttributeModifier mod : real.getModifiers()) {
                copy.addTransientModifier(mod);
            }
        }
        return copy;
    }

    private static @NotNull AttributeInstance createZeroBreakSpeedAttribute() {
        AttributeInstance zero = new AttributeInstance(Attributes.BLOCK_BREAK_SPEED, ignored -> { });
        zero.setBaseValue(0.0);
        return zero;
    }

    private static @NotNull AttributeInstance copyBreakSpeedAttribute(@NotNull ServerPlayer handle) {
        AttributeInstance real = handle.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        AttributeInstance copy = new AttributeInstance(Attributes.BLOCK_BREAK_SPEED, ignored -> { });
        if (real != null) {
            copy.setBaseValue(real.getBaseValue());
            for (AttributeModifier mod : real.getModifiers()) {
                copy.addTransientModifier(mod);
            }
        }
        return copy;
    }

    private static @NotNull ClientboundUpdateAttributesPacket maskAttributesPacket(
        @NotNull ClientboundUpdateAttributesPacket original,
        boolean maskBreakSpeed
    ) {
        boolean needsMask = false;
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snap : original.getValues()) {
            if (snap.attribute().equals(Attributes.GRAVITY)
                || (maskBreakSpeed && snap.attribute().equals(Attributes.BLOCK_BREAK_SPEED))) {
                needsMask = true;
                break;
            }
        }
        if (!needsMask) {
            return original;
        }
        List<AttributeInstance> masked = new ArrayList<>(original.getValues().size());
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snap : original.getValues()) {
            if (snap.attribute().equals(Attributes.GRAVITY)) {
                masked.add(createZeroGravityAttribute());
            } else if (maskBreakSpeed && snap.attribute().equals(Attributes.BLOCK_BREAK_SPEED)) {
                masked.add(createZeroBreakSpeedAttribute());
            } else {
                AttributeInstance inst = new AttributeInstance(snap.attribute(), ignored -> { });
                inst.setBaseValue(snap.base());
                for (AttributeModifier mod : snap.modifiers()) {
                    inst.addTransientModifier(mod);
                }
                masked.add(inst);
            }
        }
        return new ClientboundUpdateAttributesPacket(original.getEntityId(), masked);
    }

    private record RestoreSnapshot(
        byte realSharedFlags,
        @NotNull AttributeInstance realGravityCopy,
        @NotNull AttributeInstance realBreakSpeedCopy,
        @Nullable BlockPos dragBlockPos,
        @Nullable BlockState realDragBlockState,
        @NotNull List<ItemStack> realHotbarCopies,
        @NotNull ItemStack realOffhandCopy,
        @NotNull GameType realMode,
        @NotNull Abilities realAbilitiesCopy,
        @Nullable PositionMoveRotation realPos,
        @Nullable Packet<? super ClientGamePacketListener> atomicPassiveShow
    ) {
    }

    // -------------------------------------------------------------------------
    // Per-Player 60 Hz Action Bar Session
    // -------------------------------------------------------------------------

    private final class ActionBarSession {

        final Player viewer;
        final ServerPlayer handle;
        final int playerId;
        final Channel channel;
        final Location anchorLocation;
        final int heldSlot;
        final SnapshotSupplier snapshotSupplier;
        final Abilities startupMaskedAbilities;
        final byte startupSharedFlags;

        final Interaction cameraEntity;
        final int cameraId;
        final Interaction eyeClickCatcher;
        final int eyeClickCatcherId;
        final UUID dockBarId = UUID.randomUUID();
        final UUID pointerBarId = UUID.randomUUID();

        // Live mutable state accessed strictly on channel.eventLoop()
        private @NotNull ActionBarSnapshot snapshot;
        private @NotNull HotbarOverlayRenderer.HotbarSnapshot hotbarSnapshot;
        private final CameraMenuAnchor.FrozenHands frozenHands;
        private int page = 0;
        private double cursorRelX = INITIAL_CURSOR_X;
        private double cursorDistBottom = INITIAL_CURSOR_DIST_BOTTOM;
        private final CameraMenuAnchor.RotationTracker rotationTracker;
        private @Nullable HitTarget hoveredTarget;
        private long lastLeftClickNanos = 0L;
        private long lastRightClickNanos = 0L;

        // In-place pinned 3D Condition Inspector + CREATIVE drag-to-spin state (channel.eventLoop() only)
        private @Nullable UUID pinnedCombatantId;
        private int pinnedYaw10 = 0;
        private @Nullable BodyPart hoveredBodyPart;
        private boolean dragging = false;
        private boolean miningBlockHeld = false;
        private double dragStartCursorX;
        private int dragStartYaw10;
        private long lastAttackPulseNanos;
        private boolean hotbarMasked = false;
        private boolean dragPrewarmPending = false;
        private boolean dragPrewarmPongReceived = false;
        private int dragPrewarmFenceId = 0;
        private boolean dragModeActive = false;

        // Cross-thread snapshots captured on main thread for zero-bounce in-place unpin & teardown
        private volatile @Nullable BlockPos eyeDragBlockPos;
        private volatile @NotNull BlockState realDragBlockState = Blocks.AIR.defaultBlockState();
        private volatile @NotNull List<ItemStack> latestRealHotbar;
        private volatile @NotNull ItemStack latestRealOffhand;
        private volatile @NotNull AttributeInstance latestRealBreakSpeed;

        // Dirty tracking for minimal 60 Hz packet traffic
        private @Nullable String renderedStateKey = null;
        private @Nullable String renderedTurnQueueKey = null;
        private @Nullable String renderedHotbarKey = null;
        private int renderedPage = -1;
        private @Nullable HitTarget renderedHover = null;
        private boolean renderedHoverEmpty = false;
        private @Nullable UUID renderedPinnedId = null;
        private int renderedPinnedYaw10 = -1;
        private @Nullable BodyPart renderedBodyPart = null;
        private boolean renderedBodyPartEmpty = false;
        private boolean renderedDragHintActive = false;
        private int renderedPointerX = Integer.MIN_VALUE;
        private int renderedPointerY = Integer.MIN_VALUE;
        private int renderedPointerMode = -1;

        private final long expiresAtNanos;
        private volatile long lastRotationReplyNanos;
        private final AtomicBoolean closing = new AtomicBoolean(false);
        private final AtomicBoolean postCloseFired = new AtomicBoolean(false);
        private final AtomicBoolean closeNotified = new AtomicBoolean(false);
        private volatile @Nullable Consumer<Player> pendingPostCloseAction;
        private volatile boolean awaitingStartupFence = true;
        private final int prewarmFenceId = FENCE_SEQ.incrementAndGet();
        private final int startupFenceId = FENCE_SEQ.incrementAndGet();
        private boolean prewarmPongReceived;
        private boolean phase2Sent;
        private @Nullable List<SynchedEntityData.DataValue<?>> cameraEntityData;
        private @Nullable List<SynchedEntityData.DataValue<?>> eyeCatcherData;
        private final float viewerEyeHeight;
        private final float cameraEyeHeight;
        private double liveEyeX;
        private double liveEyeY;
        private double liveEyeZ;
        private float liveYaw;
        private float livePitch;
        private volatile boolean cameraTakenExternally;
        private volatile boolean awaitingFence;
        private volatile int fencePingId;
        private volatile int restoreTeleportId;
        private volatile @Nullable ScheduledFuture<?> pollFuture;
        private final ActionBarPacketHandler handler;

        ActionBarSession(
            @NotNull Player viewer,
            @NotNull ServerPlayer handle,
            @NotNull Channel channel,
            @NotNull SnapshotSupplier snapshotSupplier,
            @NotNull ActionBarSnapshot initialSnapshot,
            @NotNull HotbarOverlayRenderer.HotbarSnapshot initialHotbarSnapshot
        ) {
            this.viewer = viewer;
            this.handle = handle;
            this.playerId = handle.getId();
            this.channel = channel;
            this.anchorLocation = viewer.getLocation().clone();
            this.heldSlot = viewer.getInventory().getHeldItemSlot();
            this.snapshotSupplier = snapshotSupplier;
            this.snapshot = initialSnapshot;
            this.hotbarSnapshot = initialHotbarSnapshot;
            this.startupMaskedAbilities = copyGroundedAbilities(handle.getAbilities());
            this.startupSharedFlags = readSharedFlags(handle);
            this.eyeDragBlockPos = CameraMenuAnchor.findEyeTargetBlockForAttackRange(viewer);
            if (this.eyeDragBlockPos != null) {
                this.realDragBlockState = handle.level().getBlockState(this.eyeDragBlockPos);
            }
            this.latestRealHotbar = copyHotbarItems(handle);
            this.latestRealOffhand = handle.getInventory().getItem(Inventory.SLOT_OFFHAND).copy();
            this.latestRealBreakSpeed = copyBreakSpeedAttribute(handle);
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

            // Compact 1x1x1 viewer-private Interaction wrapping the camera eye: guarantees RMB close
            // via ServerboundInteractPacket at distance 0.0 in every direction/block/biome/reach setting.
            double eyeX = cameraEntity.getX();
            double eyeY = cameraEntity.getY() + cameraEntity.getEyeHeight();
            double eyeZ = cameraEntity.getZ();
            this.viewerEyeHeight = (float) viewer.getEyeHeight();
            this.cameraEyeHeight = cameraEntity.getEyeHeight();
            this.liveEyeX = eyeX;
            this.liveEyeY = eyeY;
            this.liveEyeZ = eyeZ;
            this.liveYaw = anchorLocation.getYaw();
            this.livePitch = anchorLocation.getPitch();
            this.eyeClickCatcher = new Interaction(EntityTypes.INTERACTION, handle.level());
            this.eyeClickCatcher.setWidth(1.0F);
            this.eyeClickCatcher.setHeight(1.0F);
            this.eyeClickCatcher.setResponse(false);
            this.eyeClickCatcher.refreshDimensions();
            this.eyeClickCatcher.setSilent(true);
            this.eyeClickCatcher.setNoGravity(true);
            this.eyeClickCatcher.setPos(eyeX, eyeY - 0.5, eyeZ);
            this.eyeClickCatcherId = this.eyeClickCatcher.getId();

            this.frozenHands = new CameraMenuAnchor.FrozenHands(
                viewer,
                handle,
                this.cameraEntity,
                handle.getInventory().getItem(this.heldSlot),
                handle.getInventory().getItem(Inventory.SLOT_OFFHAND)
            );

            this.handler = new ActionBarPacketHandler(this);
        }

        void start(@Nullable Packet<? super ClientGamePacketListener> atomicPassiveHide) {
            this.cameraEntityData = cameraEntity.getEntityData().getNonDefaultValues();
            this.eyeCatcherData = eyeClickCatcher.getEntityData().getNonDefaultValues();
            Packet<? super ClientGamePacketListener> stopMotionPacket = new ClientboundSetEntityMotionPacket(handle);

            channel.eventLoop().execute(() -> {
                if (closing.get() || !channel.isActive()) {
                    return;
                }
                if (channel.pipeline().get(NETTY_HANDLER_NAME) != null) {
                    channel.pipeline().remove(NETTY_HANDLER_NAME);
                }
                channel.pipeline().addBefore("packet_handler", NETTY_HANDLER_NAME, handler);

                // Phase 1 (Frame 0, instant UI open, zero blank-hand / bare-arm flicker):
                // Keep LocalPlayer as camera in CREATIVE mode (without FLAG_INVISIBLE yet!) for 1 client
                // tick so vanilla FirstPersonHandsAndItemsRenderer keeps BOTH held items AND the bare arm
                // visible at height=1.0F (and Survival hearts/XP bar hide immediately) while FrozenHands
                // spawns 80 blocks overhead (culled, same chunk) to run its first Display.tick().
                // Once ServerboundClientTickEndPacket confirms Display.tick() initialized renderState,
                // Phase 2 atomically attaches cameraEntity, sets FLAG_INVISIBLE, snaps FrozenHands to
                // the exact live eye, and switches to SPECTATOR in one single ClientboundBundlePacket.
                List<Packet<? super ClientGamePacketListener>> startup = new ArrayList<>();
                startup.add(stopMotionPacket);
                startup.add(new ClientboundGameEventPacket(
                    ClientboundGameEventPacket.CHANGE_GAME_MODE,
                    GameType.CREATIVE.getId()
                ));
                startup.add(new ClientboundPlayerAbilitiesPacket(startupMaskedAbilities));
                frozenHands.appendPrewarmSpawnPackets(startup);

                // Atomically remove passive HUD (if shown) + add the 2 interactive BossBar layers in one bundle
                if (atomicPassiveHide != null) {
                    startup.add(atomicPassiveHide);
                }
                hoveredTarget = hitTest(cursorRelX, cursorDistBottom, snapshot.turnQueue().size());
                int initialPointerMode = computePointerMode();
                Component initialDock = buildDockBar(
                    snapshot,
                    hotbarSnapshot,
                    page,
                    hoveredTarget,
                    null,
                    0,
                    null,
                    false
                );
                Component initialPointer = buildPointerBar(
                    (int) Math.round(cursorRelX),
                    (int) Math.round(cursorDistBottom),
                    initialPointerMode
                );
                startup.add(ClientboundBossEventPacket.createAddPacket(createBossEvent(dockBarId, initialDock)));
                startup.add(ClientboundBossEventPacket.createAddPacket(createBossEvent(pointerBarId, initialPointer)));

                renderedStateKey = snapshot.stateKey();
                renderedTurnQueueKey = snapshot.turnQueueKey();
                renderedHotbarKey = hotbarSnapshot.fingerprint();
                renderedPage = page;
                renderedHover = hoveredTarget;
                renderedHoverEmpty = (hoveredTarget == null);
                renderedPinnedId = null;
                renderedPinnedYaw10 = 0;
                renderedBodyPart = null;
                renderedBodyPartEmpty = true;
                renderedDragHintActive = false;
                renderedPointerX = (int) Math.round(cursorRelX);
                renderedPointerY = (int) Math.round(cursorDistBottom);
                renderedPointerMode = initialPointerMode;

                startup.add(new ClientboundPingPacket(prewarmFenceId));
                sendRaw(new ClientboundBundlePacket(startup));

                // Safety fallback: complete Phase 2 even if a tick-end packet is delayed
                channel.eventLoop().schedule(this::completeHandSwapPhase2, 150L, TimeUnit.MILLISECONDS);

                long heartbeatCheckNanos = TimeUnit.MILLISECONDS.toNanos(4);
                pollFuture = channel.eventLoop().scheduleWithFixedDelay(() -> {
                    if (closing.get() || !channel.isActive() || awaitingStartupFence) {
                        return;
                    }
                    long now = System.nanoTime();
                    if (dragModeActive && (dragging || miningBlockHeld)
                        && now - lastAttackPulseNanos > HELD_PULSE_TIMEOUT_NANOS) {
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

        void onPrePhase2Move(@NotNull ServerboundMovePlayerPacket move) {
            if (move.hasPosition()) {
                liveEyeX = move.getX(liveEyeX);
                liveEyeY = move.getY(liveEyeY - viewerEyeHeight) + viewerEyeHeight;
                liveEyeZ = move.getZ(liveEyeZ);
            }
            if (move.hasRotation()) {
                liveYaw = move.getYRot(liveYaw);
                livePitch = move.getXRot(livePitch);
            }
        }

        /**
         * Phase 2 (strictly on {@code channel.eventLoop()}): invoked immediately after the first
         * {@link ServerboundClientTickEndPacket} confirms both {@code FrozenHands} {@code ItemDisplay}
         * entities have run {@code Display.tick()} and populated {@code renderState}/{@code itemRenderState}.
         * Atomically spawns and attaches {@code cameraEntity}, hides the local player body, snaps
         * {@code FrozenHands} (held items or live-skin bare arm) to the exact camera eye, and switches
         * to {@code GameType.SPECTATOR} in one bundle for a zero-flicker, zero-pickup handoff.
         */
        void completeHandSwapPhase2() {
            if (phase2Sent || closing.get() || !channel.isActive()) {
                return;
            }
            phase2Sent = true;

            cameraEntity.setPos(liveEyeX, liveEyeY - cameraEyeHeight, liveEyeZ);
            cameraEntity.setYRot(liveYaw);
            cameraEntity.setXRot(livePitch);
            cameraEntity.setYHeadRot(liveYaw);
            cameraEntity.setYBodyRot(liveYaw);
            eyeClickCatcher.setPos(liveEyeX, liveEyeY - 0.5, liveEyeZ);
            frozenHands.setEyePosition(liveEyeX, liveEyeY, liveEyeZ);
            rotationTracker.onStartupSample(liveYaw, livePitch);

            List<Packet<? super ClientGamePacketListener>> phase2 = new ArrayList<>();
            byte packedYaw = (byte) Math.round(Mth.wrapDegrees(liveYaw) * 256.0F / 360.0F);
            phase2.add(new ClientboundAddEntityPacket(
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
            if (cameraEntityData != null) {
                phase2.add(new ClientboundSetEntityDataPacket(cameraId, cameraEntityData));
            }
            phase2.add(ClientboundEntityPositionSyncPacket.of(cameraEntity));
            phase2.add(new ClientboundSetEntityDataPacket(
                playerId,
                List.of(new SynchedEntityData.DataValue<>(
                    SHARED_FLAGS_ID,
                    EntityDataSerializers.BYTE,
                    maskHiddenFlags(startupSharedFlags)
                ))
            ));
            phase2.add(new ClientboundSetCameraPacket(cameraEntity));
            frozenHands.appendSnapToEyePackets(phase2);
            phase2.add(new ClientboundGameEventPacket(
                ClientboundGameEventPacket.CHANGE_GAME_MODE,
                GameType.SPECTATOR.getId()
            ));
            phase2.add(new ClientboundPlayerAbilitiesPacket(startupMaskedAbilities));
            phase2.add(new ClientboundUpdateAttributesPacket(playerId, List.of(createZeroGravityAttribute())));
            phase2.add(new ClientboundAddEntityPacket(
                eyeClickCatcherId,
                eyeClickCatcher.getUUID(),
                eyeClickCatcher.getX(),
                eyeClickCatcher.getY(),
                eyeClickCatcher.getZ(),
                0.0F,
                0.0F,
                eyeClickCatcher.getType(),
                0,
                Vec3.ZERO,
                0.0
            ));
            if (eyeCatcherData != null) {
                phase2.add(new ClientboundSetEntityDataPacket(eyeClickCatcherId, eyeCatcherData));
            }
            phase2.add(CameraMenuAnchor.RotationTracker.startupRotationPacket(livePitch));
            phase2.add(new ClientboundPingPacket(startupFenceId));
            sendRaw(new ClientboundBundlePacket(phase2));

            // If pre-Phase-2 drift moved the camera eye into a different voxel than anchorLocation,
            // verify the finalized AttackRange voxel on the main thread before the user pins a head.
            Vec3 headLook = Entity.calculateViewVector(livePitch, 0.0F);
            BlockPos finalizedPos = BlockPos.containing(
                liveEyeX + headLook.x * 0.001,
                liveEyeY + headLook.y * 0.001,
                liveEyeZ + headLook.z * 0.001
            );
            if (!finalizedPos.equals(eyeDragBlockPos) && plugin.isEnabled()) {
                double ex = liveEyeX;
                double ey = liveEyeY;
                double ez = liveEyeZ;
                float ep = livePitch;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (closing.get() || !viewer.isOnline() || !viewer.getWorld().equals(anchorLocation.getWorld())) {
                        return;
                    }
                    BlockPos verified = CameraMenuAnchor.findEyeTargetBlockForAttackRange(
                        viewer.getWorld(), ex, ey, ez, ep
                    );
                    this.eyeDragBlockPos = verified;
                    this.realDragBlockState = (verified != null)
                        ? handle.level().getBlockState(verified)
                        : Blocks.AIR.defaultBlockState();
                });
            }
        }

        void pushLiveSnapshot(
            @NotNull ActionBarSnapshot latest,
            @NotNull HotbarOverlayRenderer.HotbarSnapshot latestHotbar,
            @NotNull List<ItemStack> latestRealHotbarCopies,
            @NotNull ItemStack latestMainHand,
            @NotNull ItemStack latestOffhand,
            @NotNull AttributeInstance latestBreakSpeed
        ) {
            if (closing.get() || !channel.isActive()) {
                return;
            }
            this.latestRealHotbar = latestRealHotbarCopies;
            this.latestRealOffhand = latestOffhand;
            this.latestRealBreakSpeed = latestBreakSpeed;
            channel.eventLoop().execute(() -> {
                if (closing.get() || !channel.isActive()) {
                    return;
                }
                frozenHands.updateIfChanged(latestMainHand, latestOffhand, this::sendRaw);
                boolean actionChanged = !latest.stateKey().equals(snapshot.stateKey());
                boolean queueChanged = !latest.turnQueueKey().equals(snapshot.turnQueueKey());
                boolean hotbarChanged = !latestHotbar.fingerprint().equals(hotbarSnapshot.fingerprint());
                if (!actionChanged && !queueChanged && !hotbarChanged) {
                    return;
                }
                snapshot = latest;
                hotbarSnapshot = latestHotbar;
                int maxPage = Math.max(0, snapshot.totalCombatPages() - 1);
                if (page > maxPage) {
                    page = maxPage;
                }
                if (pinnedCombatantId != null && snapshot.turnQueueEntryById(pinnedCombatantId) == null) {
                    unpinInspectorInPlace();
                    return;
                }
                hoveredTarget = hitTest(cursorRelX, cursorDistBottom, snapshot.turnQueue().size());
                updatePinnedBodyPartHover();
                flushLayers();
            });
        }

        private @NotNull RestoreSnapshot captureRestoreSnapshotMainThread() {
            byte realSharedFlags = readSharedFlags(handle);
            AttributeInstance realGravityCopy = copyGravityAttribute(handle);
            AttributeInstance realBreakSpeedCopy = copyBreakSpeedAttribute(handle);
            BlockPos dragPos = this.eyeDragBlockPos;
            BlockState realDragState = null;
            if (dragPos != null
                && viewer.isOnline()
                && viewer.getWorld().equals(anchorLocation.getWorld())
                && viewer.getWorld().isChunkLoaded(dragPos.getX() >> 4, dragPos.getZ() >> 4)) {
                realDragState = handle.level().getBlockState(dragPos);
            }
            List<ItemStack> realHotbarCopies = copyHotbarItems(handle);
            ItemStack realOffhandCopy = handle.getInventory().getItem(Inventory.SLOT_OFFHAND).copy();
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
            if (pendingPostCloseAction == null) {
                Function<Player, @Nullable Packet<? super ClientGamePacketListener>> showProvider = passiveHudShowProvider;
                if (showProvider != null) {
                    atomicPassiveShow = showProvider.apply(viewer);
                }
            }
            return new RestoreSnapshot(
                realSharedFlags,
                realGravityCopy,
                realBreakSpeedCopy,
                dragPos,
                realDragState,
                realHotbarCopies,
                realOffhandCopy,
                realMode,
                realAbilitiesCopy,
                realPos,
                atomicPassiveShow
            );
        }

        void close(@NotNull String reason, @Nullable Consumer<Player> postCloseAction) {
            if (!closing.compareAndSet(false, true)) {
                restoring.remove(viewer.getUniqueId());
                return;
            }
            this.pendingPostCloseAction = postCloseAction;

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
            restore.add(ClientboundBossEventPacket.createRemovePacket(dockBarId));
            restore.add(ClientboundBossEventPacket.createRemovePacket(pointerBarId));

            if (dragModeActive && snap.dragBlockPos() != null && snap.realDragBlockState() != null) {
                restore.add(new ClientboundBlockUpdatePacket(snap.dragBlockPos(), snap.realDragBlockState()));
            }
            if (hotbarMasked || dragModeActive) {
                for (int slot = 0; slot < snap.realHotbarCopies().size(); slot++) {
                    restore.add(new ClientboundSetPlayerInventoryPacket(slot, snap.realHotbarCopies().get(slot)));
                }
                restore.add(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, snap.realOffhandCopy()));
                restore.add(new ClientboundSetHeldSlotPacket(heldSlot));
            }

            restore.add(new ClientboundSetEntityDataPacket(
                playerId,
                List.of(new SynchedEntityData.DataValue<>(
                    SHARED_FLAGS_ID,
                    EntityDataSerializers.BYTE,
                    snap.realSharedFlags()
                ))
            ));
            if (dragModeActive) {
                restore.add(new ClientboundUpdateAttributesPacket(
                    playerId,
                    List.of(snap.realGravityCopy(), snap.realBreakSpeedCopy())
                ));
            } else {
                restore.add(new ClientboundUpdateAttributesPacket(playerId, List.of(snap.realGravityCopy())));
            }

            if (!cameraTakenExternally) {
                restore.add(new ClientboundSetCameraPacket(handle));
            }
            restore.add(new ClientboundRemoveEntitiesPacket(cameraId, eyeClickCatcherId));
            frozenHands.appendRemovePacket(restore);

            restore.add(new ClientboundGameEventPacket(
                ClientboundGameEventPacket.CHANGE_GAME_MODE,
                snap.realMode().getId()
            ));
            restore.add(new ClientboundPlayerAbilitiesPacket(snap.realAbilitiesCopy()));
            if (snap.atomicPassiveShow() != null) {
                restore.add(snap.atomicPassiveShow());
            }

            restoreTeleportId = FENCE_SEQ.incrementAndGet();
            if (!cameraTakenExternally && snap.realPos() != null) {
                restore.add(ClientboundPlayerPositionPacket.of(
                    restoreTeleportId,
                    snap.realPos(),
                    Set.of()
                ));
            }

            fencePingId = FENCE_SEQ.incrementAndGet();
            awaitingFence = true;
            restore.add(new ClientboundPingPacket(fencePingId));

            sendRaw(new ClientboundBundlePacket(restore));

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
            Consumer<Player> action = pendingPostCloseAction;
            if (confirmedByPong && action != null
                && postCloseFired.compareAndSet(false, true) && plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (viewer.isOnline() && !viewer.isDead()) {
                        action.accept(viewer);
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

            // Moving mouse DOWN (+dPitch) decreases distFromBottom toward 0 (exact bottom pixel of screen!)
            int queueCount = snapshot.turnQueue().size();
            double maxRelX = Math.min(500.0, Math.max(CURSOR_MAX_X, ((16 + Math.max(0, queueCount - 1) * 11) * 0.5) + 16.0));
            cursorRelX = Math.clamp(cursorRelX + dYaw * PIXELS_PER_DEGREE, -maxRelX, maxRelX);
            cursorDistBottom = Math.clamp(
                cursorDistBottom - dPitch * PIXELS_PER_DEGREE,
                CURSOR_MIN_DIST_BOTTOM,
                CURSOR_MAX_DIST_BOTTOM
            );

            if (dragging && pinnedCombatantId != null) {
                int deltaSteps = (int) Math.round((cursorRelX - dragStartCursorX) * 4.5);
                pinnedYaw10 = Math.floorMod(dragStartYaw10 + deltaSteps, ConditionInspectorContributor.YAW_STEPS);
                hoveredTarget = null;
                hoveredBodyPart = null;
            } else {
                hoveredTarget = hitTest(cursorRelX, cursorDistBottom, queueCount);
                updatePinnedBodyPartHover();
            }
            flushLayers();
        }

        private void updatePinnedBodyPartHover() {
            if (dragging || pinnedCombatantId == null || hoveredTarget instanceof BossBarHeadHit) {
                hoveredBodyPart = null;
                return;
            }
            TurnQueueEntry pinned = snapshot.turnQueueEntryById(pinnedCombatantId);
            if (pinned == null) {
                hoveredBodyPart = null;
                return;
            }
            hoveredBodyPart = hitTestPinnedBodyPart(cursorRelX, cursorDistBottom, pinnedYaw10, pinned.slimArms());
        }

        /**
         * Pins {@code entry} in-place inside the active {@link ActionBarGui} session without closing
         * the Action Bar or detaching the camera. Uses a 1-tick SPECTATOR inventory prewarm before
         * flipping to CREATIVE + silent {@code RESIN_CLUMP} drag mode so vanilla hands never flash.
         */
        private void pinInspectorInPlace(@NotNull TurnQueueEntry entry) {
            pinnedCombatantId = entry.combatantId();
            pinnedYaw10 = 0;
            dragging = false;
            miningBlockHeld = false;
            updatePinnedBodyPartHover();

            if (!dragModeActive && !dragPrewarmPending && eyeDragBlockPos != null) {
                hotbarMasked = true;
                dragPrewarmPending = true;
                dragPrewarmPongReceived = false;
                int fenceId = FENCE_SEQ.incrementAndGet();
                dragPrewarmFenceId = fenceId;

                ItemStack invisibleHand = CameraMenuAnchor.createInvisibleHandPlaceholder();
                List<Packet<? super ClientGamePacketListener>> prewarm = new ArrayList<>();
                for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
                    prewarm.add(new ClientboundSetPlayerInventoryPacket(slot, invisibleHand));
                }
                prewarm.add(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, invisibleHand));
                appendLayerUpdates(prewarm);
                prewarm.add(new ClientboundPingPacket(fenceId));
                sendRaw(new ClientboundBundlePacket(prewarm));

                channel.eventLoop().schedule(() -> completeDragPrewarm(fenceId), 150L, TimeUnit.MILLISECONDS);
            } else {
                flushLayers();
            }
        }

        /**
         * Phase 2 of in-place drag activation (strictly on {@code channel.eventLoop()}): once
         * {@code FirstPersonHandsAndItems.tick()} has replaced cached hands with {@code invisible_hand}
         * while still hidden in SPECTATOR, atomically enters CREATIVE + silent {@code RESIN_CLUMP} drag mode.
         */
        void completeDragPrewarm(int expectedFenceId) {
            if (!dragPrewarmPending || dragPrewarmFenceId != expectedFenceId || closing.get() || !channel.isActive()) {
                return;
            }
            dragPrewarmPending = false;
            dragPrewarmPongReceived = false;

            BlockPos dragPos = eyeDragBlockPos;
            if (dragPos == null) {
                flushLayers();
                return;
            }

            dragModeActive = true;
            frozenHands.resetPriming();

            List<Packet<? super ClientGamePacketListener>> enterDrag = new ArrayList<>();
            enterDrag.add(new ClientboundRemoveEntitiesPacket(eyeClickCatcherId));
            enterDrag.add(new ClientboundUpdateAttributesPacket(playerId, List.of(createZeroBreakSpeedAttribute())));
            enterDrag.add(new ClientboundBlockUpdatePacket(dragPos, Blocks.RESIN_CLUMP.defaultBlockState()));
            enterDrag.add(new ClientboundGameEventPacket(
                ClientboundGameEventPacket.CHANGE_GAME_MODE,
                GameType.CREATIVE.getId()
            ));
            enterDrag.add(new ClientboundPlayerAbilitiesPacket(startupMaskedAbilities));
            sendRaw(new ClientboundBundlePacket(enterDrag));
            flushLayers();
        }

        /**
         * Unpins the 3D inspector in-place while keeping the Action Bar open with zero flicker:
         * switches back to SPECTATOR first, re-spawns {@code eyeClickCatcher}, and silently restores
         * the real world block, break speed, and hotbar items so vanilla hands settle to 1.0F invisibly.
         */
        private void unpinInspectorInPlace() {
            pinnedCombatantId = null;
            pinnedYaw10 = 0;
            hoveredBodyPart = null;
            dragging = false;
            miningBlockHeld = false;

            boolean wasDragActive = dragModeActive;
            boolean wasHotbarMasked = hotbarMasked;
            dragPrewarmPending = false;
            dragPrewarmPongReceived = false;
            dragModeActive = false;
            hotbarMasked = false;

            hoveredTarget = hitTest(cursorRelX, cursorDistBottom, snapshot.turnQueue().size());

            List<Packet<? super ClientGamePacketListener>> unpin = new ArrayList<>();
            if (wasDragActive) {
                unpin.add(new ClientboundGameEventPacket(
                    ClientboundGameEventPacket.CHANGE_GAME_MODE,
                    GameType.SPECTATOR.getId()
                ));
                unpin.add(new ClientboundPlayerAbilitiesPacket(startupMaskedAbilities));
                eyeClickCatcher.setPos(liveEyeX, liveEyeY - 0.5, liveEyeZ);
                unpin.add(new ClientboundAddEntityPacket(
                    eyeClickCatcherId,
                    eyeClickCatcher.getUUID(),
                    eyeClickCatcher.getX(),
                    eyeClickCatcher.getY(),
                    eyeClickCatcher.getZ(),
                    0.0F,
                    0.0F,
                    eyeClickCatcher.getType(),
                    0,
                    Vec3.ZERO,
                    0.0
                ));
                if (eyeCatcherData != null) {
                    unpin.add(new ClientboundSetEntityDataPacket(eyeClickCatcherId, eyeCatcherData));
                }
                BlockPos dragPos = eyeDragBlockPos;
                if (dragPos != null) {
                    unpin.add(new ClientboundBlockUpdatePacket(dragPos, realDragBlockState));
                }
                unpin.add(new ClientboundUpdateAttributesPacket(playerId, List.of(latestRealBreakSpeed)));
            }
            if (wasHotbarMasked) {
                List<ItemStack> realSlots = latestRealHotbar;
                for (int slot = 0; slot < realSlots.size(); slot++) {
                    unpin.add(new ClientboundSetPlayerInventoryPacket(slot, realSlots.get(slot)));
                }
                unpin.add(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, latestRealOffhand));
                unpin.add(new ClientboundSetHeldSlotPacket(heldSlot));
            }
            appendLayerUpdates(unpin);
            if (!unpin.isEmpty()) {
                sendRaw(new ClientboundBundlePacket(unpin));
            }
        }

        void onDragAttackDown() {
            miningBlockHeld = true;
            lastAttackPulseNanos = System.nanoTime();
            if (pinnedCombatantId != null
                && !(hoveredTarget instanceof BossBarHeadHit)
                && isOverPinnedChamber(cursorRelX, cursorDistBottom)) {
                dragging = true;
                dragStartCursorX = cursorRelX;
                dragStartYaw10 = pinnedYaw10;
                hoveredBodyPart = null;
                flushLayers();
            } else {
                onLeftClick();
            }
        }

        void onDragAttackPulse() {
            lastAttackPulseNanos = System.nanoTime();
        }

        void onDragAttackUp() {
            miningBlockHeld = false;
            endDrag();
        }

        private void endDrag() {
            if (!dragging) {
                return;
            }
            dragging = false;
            hoveredTarget = hitTest(cursorRelX, cursorDistBottom, snapshot.turnQueue().size());
            updatePinnedBodyPartHover();
            flushLayers();
        }

        void onDragClientTickEnd() {
            if (!closing.get() && channel.isActive() && dragModeActive) {
                frozenHands.onClientTickEnd(heldSlot, miningBlockHeld, this::sendRaw);
            }
        }

        void onRightClick(@NotNull String reason) {
            long now = System.nanoTime();
            if (now - lastRightClickNanos < CLICK_DEBOUNCE_NANOS) {
                return;
            }
            lastRightClickNanos = now;

            if (hoveredTarget instanceof BossBarHeadHit headHit) {
                TurnQueueEntry entry = snapshot.turnQueueEntry(headHit.index());
                if (entry != null) {
                    if (entry.combatantId().equals(pinnedCombatantId)) {
                        playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.45f, 0.9f);
                        unpinInspectorInPlace();
                    } else {
                        playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.55f, 1.15f);
                        pinInspectorInPlace(entry);
                    }
                    return;
                }
            }
            if (pinnedCombatantId != null
                && (hoveredBodyPart != null || isOverPinnedPanel(cursorRelX, cursorDistBottom))) {
                playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.45f, 0.9f);
                unpinInspectorInPlace();
                return;
            }
            requestCloseAsync(reason, null);
        }

        void onLeftClick() {
            long now = System.nanoTime();
            if (now - lastLeftClickNanos < CLICK_DEBOUNCE_NANOS) {
                return;
            }
            lastLeftClickNanos = now;

            HitTarget hit = hoveredTarget;
            if (hit == null) {
                return;
            }

            if (hit instanceof CloseHit) {
                playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.45f, 0.9f);
                requestCloseAsync("close-button", null);
                return;
            }

            if (hit instanceof PrevPageHit) {
                if (page > 0) {
                    page--;
                    playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.5f, 1.15f);
                    flushLayers();
                }
                return;
            }

            if (hit instanceof NextPageHit) {
                if (page + 1 < snapshot.totalCombatPages()) {
                    page++;
                    playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.5f, 1.15f);
                    flushLayers();
                }
                return;
            }

            if (hit instanceof SlotHit slotHit) {
                ActionSlot slot = snapshot.slotAt(slotHit.section(), page, slotHit.localIndex());
                if (slot == null) {
                    return;
                }
                if (!slot.enabled()) {
                    // Subtle low-pitch click feedback for locked actions without dismissing the action bar
                    playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.4f, 0.55f);
                    return;
                }
                playSoundMainThread(Sound.UI_BUTTON_CLICK, 0.55f, 1.05f);
                requestCloseAsync("action-selected", slot.onSelect());
            }
        }

        void requestCloseAsync(@NotNull String reason, @Nullable Consumer<Player> postCloseAction) {
            if (closing.get()) {
                return;
            }
            restoring.add(viewer.getUniqueId());
            sessions.remove(viewer.getUniqueId(), this);
            close(reason, postCloseAction);
        }

        private void playSoundMainThread(@NotNull Sound sound, float volume, float pitch) {
            if (!plugin.isEnabled()) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (viewer.isOnline()) {
                    viewer.playSound(viewer.getLocation(), sound, volume, pitch);
                }
            });
        }

        private int computePointerMode() {
            if (pinnedCombatantId != null
                && (dragModeActive || dragPrewarmPending)
                && (dragging || (!(hoveredTarget instanceof BossBarHeadHit) && isOverPinnedChamber(cursorRelX, cursorDistBottom)))) {
                return POINTER_DRAG;
            }
            return isClickableTarget(hoveredTarget, snapshot, page) ? POINTER_HAND : POINTER_ARROW;
        }

        private void appendLayerUpdates(@NotNull List<Packet<? super ClientGamePacketListener>> out) {
            BodyPart activeBodyPart = dragging ? null : hoveredBodyPart;
            boolean dragHintActive = dragModeActive || dragPrewarmPending;
            boolean hoverChanged = (hoveredTarget == null)
                ? !renderedHoverEmpty
                : (renderedHoverEmpty || !Objects.equals(hoveredTarget, renderedHover));
            boolean bodyPartChanged = (activeBodyPart == null)
                ? !renderedBodyPartEmpty
                : (renderedBodyPartEmpty || activeBodyPart != renderedBodyPart);
            boolean stateChanged = !snapshot.stateKey().equals(renderedStateKey)
                || !snapshot.turnQueueKey().equals(renderedTurnQueueKey)
                || !hotbarSnapshot.fingerprint().equals(renderedHotbarKey)
                || page != renderedPage
                || !Objects.equals(pinnedCombatantId, renderedPinnedId)
                || pinnedYaw10 != renderedPinnedYaw10
                || dragHintActive != renderedDragHintActive;

            if (stateChanged || hoverChanged || bodyPartChanged) {
                Component dockTitle = buildDockBar(
                    snapshot,
                    hotbarSnapshot,
                    page,
                    hoveredTarget,
                    pinnedCombatantId,
                    pinnedYaw10,
                    activeBodyPart,
                    dragHintActive
                );
                out.add(ClientboundBossEventPacket.createUpdateNamePacket(createBossEvent(dockBarId, dockTitle)));
                renderedStateKey = snapshot.stateKey();
                renderedTurnQueueKey = snapshot.turnQueueKey();
                renderedHotbarKey = hotbarSnapshot.fingerprint();
                renderedPage = page;
                renderedHover = hoveredTarget;
                renderedHoverEmpty = (hoveredTarget == null);
                renderedPinnedId = pinnedCombatantId;
                renderedPinnedYaw10 = pinnedYaw10;
                renderedBodyPart = activeBodyPart;
                renderedBodyPartEmpty = (activeBodyPart == null);
                renderedDragHintActive = dragHintActive;
            }

            int px = (int) Math.round(cursorRelX);
            int py = (int) Math.round(cursorDistBottom);
            int pointerMode = computePointerMode();
            if (px != renderedPointerX || py != renderedPointerY || pointerMode != renderedPointerMode) {
                Component pointerTitle = buildPointerBar(px, py, pointerMode);
                out.add(ClientboundBossEventPacket.createUpdateNamePacket(createBossEvent(pointerBarId, pointerTitle)));
                renderedPointerX = px;
                renderedPointerY = py;
                renderedPointerMode = pointerMode;
            }
        }

        private void flushLayers() {
            if (closing.get() || !channel.isActive()) {
                return;
            }
            List<Packet<? super ClientGamePacketListener>> updates = new ArrayList<>(2);
            appendLayerUpdates(updates);
            if (updates.size() == 1) {
                sendRaw(updates.getFirst());
            } else if (!updates.isEmpty()) {
                sendRaw(new ClientboundBundlePacket(updates));
            }
        }
    }

    private static boolean isClickableTarget(
        @Nullable HitTarget hit,
        @NotNull ActionBarSnapshot snapshot,
        int page
    ) {
        if (hit == null) {
            return false;
        }
        if (hit instanceof CloseHit) {
            return true;
        }
        if (hit instanceof BossBarHeadHit headHit) {
            return snapshot.turnQueueEntry(headHit.index()) != null;
        }
        if (hit instanceof PrevPageHit) {
            return page > 0;
        }
        if (hit instanceof NextPageHit) {
            return page + 1 < snapshot.totalCombatPages();
        }
        if (hit instanceof SlotHit slotHit) {
            ActionSlot slot = snapshot.slotAt(slotHit.section(), page, slotHit.localIndex());
            return slot != null && slot.enabled();
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Netty Packet Interceptor
    // -------------------------------------------------------------------------

    private static final class ActionBarPacketHandler extends ChannelDuplexHandler {

        private final ActionBarSession session;

        ActionBarPacketHandler(@NotNull ActionBarSession session) {
            this.session = session;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (!(msg instanceof Packet<?> packet)) {
                super.channelRead(ctx, msg);
                return;
            }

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
                    || packet instanceof ServerboundAttackPacket
                    || packet instanceof ServerboundSpectatorActionPacket
                    || packet instanceof ServerboundTeleportToEntityPacket) {
                    return;
                }
                super.channelRead(ctx, msg);
                return;
            }

            if (packet instanceof ServerboundPongPacket pong) {
                if (session.awaitingStartupFence) {
                    if (pong.getId() == session.prewarmFenceId) {
                        session.prewarmPongReceived = true;
                        return;
                    }
                    if (pong.getId() == session.startupFenceId) {
                        session.onStartupFenceComplete();
                        return;
                    }
                }
                if (session.dragPrewarmPending && pong.getId() == session.dragPrewarmFenceId) {
                    session.dragPrewarmPongReceived = true;
                    return;
                }
            }

            if (packet instanceof ServerboundClientTickEndPacket) {
                if (session.prewarmPongReceived && !session.phase2Sent) {
                    session.completeHandSwapPhase2();
                } else if (session.dragPrewarmPending && session.dragPrewarmPongReceived) {
                    session.completeDragPrewarm(session.dragPrewarmFenceId);
                } else if (!session.awaitingStartupFence && session.dragModeActive) {
                    session.onDragClientTickEnd();
                }
                super.channelRead(ctx, msg);
                return;
            }

            if (packet instanceof ServerboundMovePlayerPacket move) {
                if (!session.phase2Sent) {
                    session.onPrePhase2Move(move);
                    return;
                }
                if (move.hasRotation()) {
                    session.onRotationSample(
                        move.getYRot(session.rotationTracker.lastYaw()),
                        move.getXRot(session.rotationTracker.lastPitch())
                    );
                }
                return;
            }

            if (packet instanceof ServerboundSpectatorActionPacket) {
                if (!session.awaitingStartupFence && !session.dragModeActive) {
                    session.onLeftClick();
                }
                return;
            }

            if (packet instanceof ServerboundTeleportToEntityPacket) {
                return;
            }

            if (packet instanceof ServerboundPlayerActionPacket action) {
                if (action.getSequence() >= 0) {
                    session.sendRaw(new ClientboundBlockChangedAckPacket(action.getSequence()));
                }
                if (!session.awaitingStartupFence
                    && session.dragModeActive
                    && Objects.equals(session.eyeDragBlockPos, action.getPos())) {
                    switch (action.getAction()) {
                        case START_DESTROY_BLOCK -> session.onDragAttackDown();
                        case ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> session.onDragAttackUp();
                        default -> {
                        }
                    }
                }
                return;
            }

            if (packet instanceof ServerboundPunchPacket) {
                if (!session.awaitingStartupFence && session.dragModeActive) {
                    session.onDragAttackPulse();
                }
                return;
            }

            if (packet instanceof ServerboundSetCarriedItemPacket carried) {
                if (session.hotbarMasked || session.dragModeActive) {
                    if (carried.getSlot() != session.heldSlot) {
                        session.sendRaw(new ClientboundSetHeldSlotPacket(session.heldSlot));
                    }
                    return;
                }
            }

            if (packet instanceof ServerboundAttackPacket) {
                return;
            }

            if (packet instanceof ServerboundPlayerInputPacket input) {
                if (!session.awaitingStartupFence && input.input().shift()) {
                    session.requestCloseAsync("sneak", null);
                }
                return;
            }

            if (packet instanceof ServerboundUseItemPacket use) {
                if (use.sequence() >= 0) {
                    session.sendRaw(new ClientboundBlockChangedAckPacket(use.sequence()));
                }
                if (!session.awaitingStartupFence) {
                    session.onRightClick("right-click");
                }
                return;
            }

            if (packet instanceof ServerboundUseItemOnPacket useOn) {
                if (useOn.sequence() >= 0) {
                    session.sendRaw(new ClientboundBlockChangedAckPacket(useOn.sequence()));
                }
                if (!session.awaitingStartupFence) {
                    session.onRightClick("right-click-block");
                }
                return;
            }

            if (packet instanceof ServerboundInteractPacket) {
                if (!session.awaitingStartupFence) {
                    session.onRightClick("right-click-entity");
                }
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
                } else if (session.phase2Sent && packet instanceof ClientboundSetEntityDataPacket dataPacket && dataPacket.id() == session.playerId) {
                    ClientboundSetEntityDataPacket masked = maskEntityDataInvisible(dataPacket);
                    if (masked != dataPacket) {
                        super.write(ctx, masked, promise);
                        return;
                    }
                } else if (packet instanceof ClientboundUpdateAttributesPacket attrPacket && attrPacket.getEntityId() == session.playerId) {
                    ClientboundUpdateAttributesPacket masked = maskAttributesPacket(attrPacket, session.dragModeActive);
                    if (masked != attrPacket) {
                        super.write(ctx, masked, promise);
                        return;
                    }
                } else if ((session.hotbarMasked || session.dragModeActive)
                    && packet instanceof ClientboundSetPlayerInventoryPacket invPacket
                    && ((invPacket.slot() >= 0 && invPacket.slot() < Inventory.SELECTION_SIZE)
                        || invPacket.slot() == Inventory.SLOT_OFFHAND)) {
                    promise.setSuccess();
                    return;
                } else if ((session.hotbarMasked || session.dragModeActive)
                    && packet instanceof ClientboundContainerSetSlotPacket slotPacket
                    && slotPacket.getContainerId() == 0
                    && slotPacket.getSlot() >= 36 && slotPacket.getSlot() <= 45) {
                    promise.setSuccess();
                    return;
                } else if (packet instanceof ClientboundSetCameraPacket) {
                    session.cameraTakenExternally = true;
                    session.requestCloseAsync("external-camera", null);
                } else if (packet instanceof ClientboundShowDialogPacket
                    || packet instanceof ClientboundOpenScreenPacket) {
                    session.requestCloseAsync("external-screen", null);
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
        ) {
        };
        event.setProgress(0.0F);
        return event;
    }

    /**
     * Builds the passive, always-on combat HUD version of the {@code 280x68} Action Dock rendered directly
     * above the player's real vanilla hotbar via a private invisible {@code BossBar} while in combat.
     *
     * @param snapshot     live combat action snapshot for the viewer
     * @param bottomMargin distance in GUI pixels from the bottom edge of the screen ({@code 29} in Creative
     *                     for zero-jump parity with interactive {@code /actions}, or {@code 42}/{@code 52} in
     *                     Survival to clear hearts/hunger/armor bars)
     */
    public static @NotNull Component buildPassiveDockBar(
        @NotNull ActionBarSnapshot snapshot,
        int bottomMargin
    ) {
        int yShift = Math.max(0, bottomMargin - DOCK_BOTTOM_MARGIN);
        int dockTopDist = DOCK_TOP_DIST + yShift;
        int row0TopDist = ROW0_TOP_DIST + yShift;
        int row1TopDist = ROW1_TOP_DIST + yShift;
        int chevronTopDist = CHEVRON_TOP_DIST + yShift;
        int headerTextDist = dockTopDist - 4;

        TextComponent.Builder b = Component.text();

        // 1. Split 280x68 Action Dock backdrop right above the real vanilla hotbar
        appendSpriteAt(b, -DOCK_HALF_W, dockTopDist, DOCK_LEFT_GLYPH, DOCK_HALF_W + 1, HEIGHT_DOCK, TINT_NORMAL);
        appendSpriteAt(b, 0, dockTopDist, DOCK_RIGHT_GLYPH, DOCK_HALF_W + 1, HEIGHT_DOCK, TINT_NORMAL);

        // 2. Right-aligned passive right-click cue + left-aligned live turn status header
        int totalPages = snapshot.totalCombatPages();
        String rightCue = totalPages > 1 ? "[RMB] ACTIONS (" + totalPages + "p)" : "[RMB] ACTIONS";
        int cueW = measureDefaultText(rightCue);
        int cueX = DOCK_HALF_W - 7 - cueW;
        appendTextAt(b, cueX, headerTextDist, rightCue, PALETTE_CARD_GOLD, false);

        int headerX = -DOCK_HALF_W + 7;
        if (snapshot.headerHead() != null) {
            appendHeadAt(b, headerX, headerTextDist, snapshot.headerHead());
            headerX += HEAD_ADVANCE + 4;
        }
        int maxHeaderW = Math.max(40, cueX - headerX - 6);
        String headerLabel = truncateBoldText(snapshot.headerText(), maxHeaderW);
        appendTextAt(b, headerX, headerTextDist, headerLabel, snapshot.headerPalette(), true);

        // 3. Dimmed page chevrons when > 1 page so player sees additional actions exist
        if (totalPages > 1) {
            appendSpriteAt(b, PREV_CHEVRON_X, chevronTopDist, CHEVRON_PREV_GLYPH, CHEVRON_W + 1, HEIGHT_CHEVRON, TINT_DIMMED);
            appendSpriteAt(b, NEXT_CHEVRON_X, chevronTopDist, CHEVRON_NEXT_GLYPH, CHEVRON_W + 1, HEIGHT_CHEVRON, TINT_NORMAL);
        }

        // 4. Combat Action Slots (page 0, 7x2)
        for (int local = 0; local < COMBAT_SLOTS_PER_PAGE; local++) {
            ActionSlot slot = snapshot.slotAt(Section.COMBAT, 0, local);
            if (slot == null) {
                continue;
            }
            int row = local / COMBAT_COLS;
            int col = local % COMBAT_COLS;
            int slotX = COMBAT_GRID_LEFT_X + col * SLOT_PITCH;
            int slotTopDist = (row == 0) ? row0TopDist : row1TopDist;
            appendActionSlot(b, slotX, slotTopDist, slot, false);
        }

        // 5. Tactical Utility Slots (3x2)
        for (int local = 0; local < UTILITY_SLOTS_PER_PAGE; local++) {
            ActionSlot slot = snapshot.slotAt(Section.UTILITY, 0, local);
            if (slot == null) {
                continue;
            }
            int row = local / UTILITY_COLS;
            int col = local % UTILITY_COLS;
            int slotX = UTILITY_GRID_LEFT_X + col * SLOT_PITCH;
            int slotTopDist = (row == 0) ? row0TopDist : row1TopDist;
            appendActionSlot(b, slotX, slotTopDist, slot, false);
        }

        return b.build();
    }

    /**
     * Layer 0 (Non-clickable Vanilla Hotbar + Offhand + Redesigned 280x68 Action Dock + Icons +
     * Hover Frame + Header + Floating Tooltip Card), all zero-net-width anchored horizontally on
     * {@code centerX} and vertically on {@code guiScaledHeight}.
     */
    private static @NotNull Component buildDockBar(
        @NotNull ActionBarSnapshot snapshot,
        @NotNull HotbarOverlayRenderer.HotbarSnapshot hotbar,
        int page,
        @Nullable HitTarget hovered,
        @Nullable UUID pinnedCombatantId,
        int pinnedYaw10,
        @Nullable BodyPart hoveredBodyPart,
        boolean dragHintActive
    ) {
        TextComponent.Builder b = Component.text();

        // 0. Non-clickable Vanilla Hotbar + Offhand + Real 2D/3D Items (distFromBottom in [0..24))
        HotbarOverlayRenderer.append(b, hotbar);

        // 1. Split 280x68 Redesigned Action Dock backdrop right above the vanilla hotbar (distFromBottom in [29..97))
        appendSpriteAt(b, -DOCK_HALF_W, DOCK_TOP_DIST, DOCK_LEFT_GLYPH, DOCK_HALF_W + 1, HEIGHT_DOCK, TINT_NORMAL);
        appendSpriteAt(b, 0, DOCK_TOP_DIST, DOCK_RIGHT_GLYPH, DOCK_HALF_W + 1, HEIGHT_DOCK, TINT_NORMAL);

        int headerTextDist = DOCK_TOP_DIST - 4; // dockY = 4 -> centered inside slim 12px header band

        // Right-aligned compact hint + optional page indicator + Close X button
        int totalPages = snapshot.totalCombatPages();
        String rightHint = totalPages > 1
            ? "PAGE " + (page + 1) + "/" + totalPages + "  RMB CLOSE"
            : "LMB SELECT  RMB CLOSE";
        int hintW = measureDefaultText(rightHint);
        int hintX = CLOSE_BTN_X - 6 - hintW;
        appendTextAt(b, hintX, headerTextDist, rightHint, PALETTE_CARD_MUTED, false);

        // 2. Header status bar (optional 8x8 player head + bold title) clamped strictly left of rightHint
        int headerX = -DOCK_HALF_W + 7; // -133
        if (snapshot.headerHead() != null) {
            appendHeadAt(b, headerX, headerTextDist, snapshot.headerHead());
            headerX += HEAD_ADVANCE + 4;
        }
        int maxHeaderW = Math.max(40, hintX - headerX - 6);
        String headerLabel = truncateBoldText(snapshot.headerText(), maxHeaderW);
        appendTextAt(b, headerX, headerTextDist, headerLabel, snapshot.headerPalette(), true);

        int closeTint = (hovered instanceof CloseHit) ? TINT_PULSE_RED : TINT_NORMAL;
        appendSpriteAt(b, CLOSE_BTN_X, CLOSE_BTN_TOP_DIST, CLOSE_BTN_GLYPH, CLOSE_BTN_SIZE + 1, HEIGHT_CLOSE, closeTint);

        // 3. Left / Right pagination chevrons (shown when > 1 page; subtle dimmed brass at boundary)
        if (totalPages > 1) {
            int prevTint = (page > 0)
                ? ((hovered instanceof PrevPageHit) ? TINT_PULSE_GOLD : TINT_NORMAL)
                : TINT_DIMMED;
            int nextTint = (page + 1 < totalPages)
                ? ((hovered instanceof NextPageHit) ? TINT_PULSE_GOLD : TINT_NORMAL)
                : TINT_DIMMED;
            appendSpriteAt(b, PREV_CHEVRON_X, CHEVRON_TOP_DIST, CHEVRON_PREV_GLYPH, CHEVRON_W + 1, HEIGHT_CHEVRON, prevTint);
            appendSpriteAt(b, NEXT_CHEVRON_X, CHEVRON_TOP_DIST, CHEVRON_NEXT_GLYPH, CHEVRON_W + 1, HEIGHT_CHEVRON, nextTint);
        }

        // 4. Combat Action Slots (7 cols x 2 rows = 14 slots/page)
        for (int local = 0; local < COMBAT_SLOTS_PER_PAGE; local++) {
            ActionSlot slot = snapshot.slotAt(Section.COMBAT, page, local);
            if (slot == null) {
                continue;
            }
            int row = local / COMBAT_COLS;
            int col = local % COMBAT_COLS;
            int slotX = COMBAT_GRID_LEFT_X + col * SLOT_PITCH;
            int slotTopDist = (row == 0) ? ROW0_TOP_DIST : ROW1_TOP_DIST;
            boolean isHovered = (hovered instanceof SlotHit sh
                && sh.section() == Section.COMBAT
                && sh.localIndex() == local);
            appendActionSlot(b, slotX, slotTopDist, slot, isHovered);
        }

        // 5. Tactical Utility Slots (3 cols x 2 rows = 6 slots)
        for (int local = 0; local < UTILITY_SLOTS_PER_PAGE; local++) {
            ActionSlot slot = snapshot.slotAt(Section.UTILITY, 0, local);
            if (slot == null) {
                continue;
            }
            int row = local / UTILITY_COLS;
            int col = local % UTILITY_COLS;
            int slotX = UTILITY_GRID_LEFT_X + col * SLOT_PITCH;
            int slotTopDist = (row == 0) ? ROW0_TOP_DIST : ROW1_TOP_DIST;
            boolean isHovered = (hovered instanceof SlotHit sh
                && sh.section() == Section.UTILITY
                && sh.localIndex() == local);
            appendActionSlot(b, slotX, slotTopDist, slot, isHovered);
        }

        // 5b. Centered 3D Condition Inspector Overlay (either live BossBar head hover preview OR in-place pinned 3D model):
        //     Rendered BEFORE dock tooltips so at compact GUI scales (360p) an action slot tooltip stays readable on top.
        TurnQueueEntry hoveredHeadEntry = (hovered instanceof BossBarHeadHit headHit)
            ? snapshot.turnQueueEntry(headHit.index())
            : null;
        if (hoveredHeadEntry != null) {
            boolean isPinnedHead = hoveredHeadEntry.combatantId().equals(pinnedCombatantId);
            ConditionInspectorGui.appendInspectorOverlay(
                b,
                hoveredHeadEntry.displayName(),
                hoveredHeadEntry.headerMeta(),
                hoveredHeadEntry.headComponent(),
                hoveredHeadEntry.slimArms(),
                isPinnedHead ? pinnedYaw10 : 0,
                null,
                hoveredHeadEntry.conditions(),
                isPinnedHead ? "RMB UNPIN" : "RMB PIN TO SPIN",
                PALETTE_CARD_GOLD
            );
        } else if (pinnedCombatantId != null) {
            TurnQueueEntry pinnedEntry = snapshot.turnQueueEntryById(pinnedCombatantId);
            if (pinnedEntry != null) {
                ConditionInspectorGui.appendInspectorOverlay(
                    b,
                    pinnedEntry.displayName(),
                    pinnedEntry.headerMeta(),
                    pinnedEntry.headComponent(),
                    pinnedEntry.slimArms(),
                    pinnedYaw10,
                    hoveredBodyPart,
                    pinnedEntry.conditions(),
                    dragHintActive ? "LMB DRAG  \u2022  RMB UNPIN" : "RMB UNPIN",
                    PALETTE_CARD_MUTED
                );
            }
        }

        // 6. Floating Hover Tooltip Card (rendered cleanly 4px above dock when hovering any populated slot or nav)
        if (hovered instanceof SlotHit sh) {
            ActionSlot hoveredSlot = snapshot.slotAt(sh.section(), page, sh.localIndex());
            if (hoveredSlot != null) {
                appendSlotTooltip(b, sh.slotCenterX(), hoveredSlot);
            }
        } else if (hovered instanceof PrevPageHit && totalPages > 1) {
            appendMiniTooltip(
                b,
                -50,
                "Previous Page",
                PALETTE_CARD_GOLD,
                (page + 1) + "/" + totalPages,
                PALETTE_CARD_MUTED,
                List.of("View the previous page of combat actions."),
                page > 0 ? "Click to go back" : "Already on first page",
                page > 0 ? PALETTE_CARD_GREEN : PALETTE_CARD_MUTED
            );
        } else if (hovered instanceof NextPageHit && totalPages > 1) {
            appendMiniTooltip(
                b,
                50,
                "Next Page",
                PALETTE_CARD_GOLD,
                (page + 1) + "/" + totalPages,
                PALETTE_CARD_MUTED,
                List.of("View the next page of combat actions."),
                page + 1 < totalPages ? "Click to see more" : "Already on last page",
                page + 1 < totalPages ? PALETTE_CARD_GREEN : PALETTE_CARD_MUTED
            );
        } else if (hovered instanceof CloseHit) {
            appendMiniTooltip(
                b,
                50,
                "Close Action Bar",
                PALETTE_CARD_WHITE,
                "RMB / SHIFT",
                PALETTE_CARD_MUTED,
                List.of("Dismiss the combat action bar and return", "to normal camera control."),
                "Click to close",
                PALETTE_CARD_GOLD
            );
        }

        return b.build();
    }

    private static void appendActionSlot(
        @NotNull TextComponent.Builder b,
        int slotX,
        int slotTopDist,
        @NotNull ActionSlot slot,
        boolean isHovered
    ) {
        // 16x16 icon centered inside the 24x24 socket
        int iconTint = !slot.enabled()
            ? TINT_DIMMED
            : (isHovered ? TINT_HOVER_LIFT : TINT_NORMAL);
        appendSpriteAt(
            b,
            slotX + ICON_INSET,
            slotTopDist - ICON_INSET,
            slot.iconGlyph(),
            ICON_SIZE + 1,
            HEIGHT_ICON,
            iconTint
        );

        // Pulsating 24x24 hover highlight frame over icon
        if (isHovered) {
            int frameTint = slot.enabled() ? TINT_PULSE_GOLD : TINT_PULSE_RED;
            appendSpriteAt(b, slotX, slotTopDist, SLOT_HOVER_GLYPH, SLOT_SIZE + 1, HEIGHT_SLOT_FRAME, frameTint);
        }

        // Pulsating aqua notification pip at top-right corner of socket (e.g. active votes)
        if (slot.highlightPip()) {
            appendSpriteAt(
                b,
                slotX + SLOT_SIZE - PIP_SIZE - 1,
                slotTopDist - 1,
                BADGE_PIP_GLYPH,
                PIP_SIZE + 1,
                HEIGHT_PIP,
                TINT_PULSE_AQUA
            );
        }
    }

    private static void appendSlotTooltip(
        @NotNull TextComponent.Builder b,
        int anchorCenterX,
        @NotNull ActionSlot slot
    ) {
        appendMiniTooltip(
            b,
            anchorCenterX,
            slot.title(),
            slot.titlePalette(),
            slot.statusBadge(),
            slot.statusPalette(),
            slot.descriptionLines(),
            slot.footerText(),
            slot.footerPalette()
        );
    }

    private static void appendMiniTooltip(
        @NotNull TextComponent.Builder b,
        int anchorCenterX,
        @NotNull String title,
        int titlePalette,
        @NotNull String statusBadge,
        int statusPalette,
        @NotNull List<String> descLines,
        @NotNull String footer,
        int footerPalette
    ) {
        // Keep the 196px tooltip aligned cleanly above the 296px dock ([-148 .. +148])
        int clampedCenter = Math.clamp(anchorCenterX, -DOCK_HALF_W + TOOLTIP_WIDTH / 2, DOCK_HALF_W - TOOLTIP_WIDTH / 2);
        int tipLeft = clampedCenter - TOOLTIP_WIDTH / 2;
        int tipRight = tipLeft + TOOLTIP_WIDTH;

        appendSpriteAt(b, tipLeft, TOOLTIP_TOP_DIST, TOOLTIP_CARD_GLYPH, TOOLTIP_WIDTH + 1, HEIGHT_TOOLTIP, TINT_NORMAL);

        // Header line (tipY = 7 -> distFromBottom = TOOLTIP_TOP_DIST - 7 = 139)
        int titleDist = TOOLTIP_TOP_DIST - 7;
        int badgeW = measureDefaultText(statusBadge);
        int maxTitleW = TOOLTIP_WIDTH - 22 - badgeW;
        appendTextAt(b, tipLeft + 8, titleDist, truncateDefaultText(title, Math.max(48, maxTitleW)), titlePalette, true);
        if (!statusBadge.isEmpty()) {
            appendTextAt(b, tipRight - 8 - badgeW, titleDist, statusBadge, statusPalette, false);
        }

        // Description lines (up to 3 lines: tipY = 22, 31, 40)
        int maxLines = Math.min(3, descLines.size());
        for (int i = 0; i < maxLines; i++) {
            int lineDist = TOOLTIP_TOP_DIST - (22 + i * 9);
            appendTextAt(b, tipLeft + 8, lineDist, truncateDefaultText(descLines.get(i), TOOLTIP_WIDTH - 16), PALETTE_CARD_WHITE, false);
        }

        // Footer line (tipY = 52 -> distFromBottom = TOOLTIP_TOP_DIST - 52 = 94)
        if (!footer.isEmpty()) {
            appendTextAt(b, tipLeft + 8, TOOLTIP_TOP_DIST - 52, truncateDefaultText(footer, TOOLTIP_WIDTH - 16), footerPalette, false);
        }
    }

    /** Layer 1 (1-glyph 60 Hz 5-band virtual cursor pointer: arrow, clickable hand, or centered drag double-arrow). */
    private static @NotNull Component buildPointerBar(int relX, int distFromBottom, int pointerMode) {
        if (pointerMode == POINTER_DRAG) {
            int drawX = relX - 6;
            int drawU = Math.clamp(distFromBottom + 5, 0, (int) CURSOR_MAX_DIST_BOTTOM);
            return Component.text(ConditionInspectorContributor.CURSOR_DRAG_GLYPH)
                .font(ConditionInspectorContributor.INSPECTOR_FONT)
                .color(encodeCursorColor(drawX, drawU))
                .shadowColor(ShadowColor.none());
        }
        String glyph = (pointerMode == POINTER_HAND) ? CURSOR_HAND_GLYPH : CURSOR_ARROW_GLYPH;
        return Component.text(glyph)
            .font(ACTIONBAR_FONT)
            .color(encodeCursorColor(relX, distFromBottom))
            .shadowColor(ShadowColor.none());
    }

    // -------------------------------------------------------------------------
    // Zero-Net-Width Positioning Helpers
    // -------------------------------------------------------------------------

    private static void appendSpriteAt(
        @NotNull TextComponent.Builder b,
        int relX,
        int distFromBottom,
        @NotNull String glyph,
        int advance,
        int heightPreset,
        int tintMode
    ) {
        appendMove(b, relX);
        b.append(Component.text(glyph)
            .font(ACTIONBAR_FONT)
            .color(encodeSpriteColor(distFromBottom, heightPreset, tintMode))
            .shadowColor(ShadowColor.none()));
        appendMove(b, -(relX + advance));
    }

    private static void appendHeadAt(
        @NotNull TextComponent.Builder b,
        int relX,
        int distFromBottom,
        @NotNull Component rawHead
    ) {
        appendMove(b, relX);
        b.append(rawHead
            .color(encodeTextColor(distFromBottom, PALETTE_SPRITE))
            .shadowColor(ShadowColor.none()));
        appendMove(b, -(relX + HEAD_ADVANCE));
    }

    private static void appendTextAt(
        @NotNull TextComponent.Builder b,
        int relX,
        int distFromBottom,
        @NotNull String text,
        int paletteIndex,
        boolean bold
    ) {
        if (text.isEmpty()) {
            return;
        }
        TextColor encodedColor = encodeTextColor(distFromBottom, paletteIndex);
        if (!bold || text.indexOf(' ') < 0) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            appendMove(b, relX);
            b.append(Component.text(text, encodedColor)
                .font(TurnQueueHudContributor.DEFAULT_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, bold)
                .decoration(TextDecoration.ITALIC, false));
            appendMove(b, -(relX + width));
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
            appendMove(b, pos);
            b.append(Component.text(word, encodedColor)
                .font(TurnQueueHudContributor.DEFAULT_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, true)
                .decoration(TextDecoration.ITALIC, false));
            appendMove(b, -(pos + w));
            pos += w;
            idx = nextSpace < 0 ? text.length() : nextSpace;
        }
    }

    private static void appendMove(@NotNull TextComponent.Builder b, int px) {
        if (px == 0) {
            return;
        }
        b.append(TurnQueueHudContributor.space(px));
    }

    public static int measureDefaultText(@NotNull String text) {
        return TurnQueueHudContributor.measureDefaultTextWidth(text, false);
    }

    private static int measureBoldText(@NotNull String text) {
        if (text.indexOf(' ') < 0) {
            return TurnQueueHudContributor.measureDefaultTextWidth(text, true);
        }
        int total = 0;
        int idx = 0;
        while (idx < text.length()) {
            if (text.charAt(idx) == ' ') {
                total += 4;
                idx++;
                continue;
            }
            int nextSpace = text.indexOf(' ', idx);
            String word = nextSpace < 0 ? text.substring(idx) : text.substring(idx, nextSpace);
            total += TurnQueueHudContributor.measureDefaultTextWidth(word, true);
            idx = nextSpace < 0 ? text.length() : nextSpace;
        }
        return total;
    }

    private static @NotNull String truncateDefaultText(@NotNull String text, int maxWidth) {
        if (measureDefaultText(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "..";
        int ellipsisW = measureDefaultText(ellipsis);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            String candidate = sb.toString() + text.charAt(i);
            if (measureDefaultText(candidate) + ellipsisW > maxWidth) {
                break;
            }
            sb.append(text.charAt(i));
        }
        return sb + ellipsis;
    }

    private static @NotNull String truncateBoldText(@NotNull String text, int maxWidth) {
        if (measureBoldText(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "..";
        int ellipsisW = measureBoldText(ellipsis);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            String candidate = sb.toString() + text.charAt(i);
            if (measureBoldText(candidate) + ellipsisW > maxWidth) {
                break;
            }
            sb.append(text.charAt(i));
        }
        return sb + ellipsis;
    }
}
