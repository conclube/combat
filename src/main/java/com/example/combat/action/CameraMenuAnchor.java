package com.example.combat.action;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.example.combat.session.Combatant;
import com.mojang.math.Transformation;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwingAnimationType;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.MainHand;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * Shared ground-eligibility, movement-freeze, exact eye-level camera anchoring, and zero-sway
 * frozen first-person held-item display utility for all camera menus ({@link ActionBarGui} and
 * {@link ConditionInspectorGui}).
 *
 * <p>Anchors the packet-only {@link Interaction} camera at the player's exact eye coordinates and
 * orientation (zero upward jump or horizontal snap), places the zero-collision, silent, invisible
 * {@code RESIN_CLUMP} click target directly in the eye's ray-test cell ({@code eye + lookDir * 0.005}),
 * and mirrors main-hand &amp; off-hand held items via viewer-private {@link Display.ItemDisplay}
 * entities projected in exact 70-degree first-person hand space by {@code item.vsh}/{@code entity.vsh}/{@code glint.vsh}
 * for literally {@code 0.000°} hand movement during any mouse motion.</p>
 */
public final class CameraMenuAnchor {

    private static final double BLOCK_PRIORITY_MIN_REACH = 0.5;
    private static final double BLOCK_PRIORITY_MAX_REACH = 1.0;
    private static final double ATTACK_RANGE_TEST_STEP = BLOCK_PRIORITY_MAX_REACH * 0.001;
    private static final double VIEW_RAY_TEST_STEP = 4.5 * 0.001;
    private static final AttackRange BLOCK_PRIORITY_RANGE = new AttackRange(
        (float) BLOCK_PRIORITY_MIN_REACH,
        (float) BLOCK_PRIORITY_MAX_REACH,
        (float) BLOCK_PRIORITY_MIN_REACH,
        (float) BLOCK_PRIORITY_MAX_REACH,
        0.0F,
        1.0F
    );
    private static final SwingAnimation NO_SWING = new SwingAnimation(SwingAnimationType.NONE, 1);
    private static final Identifier INVISIBLE_HAND_OPEN_MODEL = Identifier.fromNamespaceAndPath("combat", "invisible_hand");
    private static final Identifier INVISIBLE_HAND_PRIME_A_MODEL = Identifier.fromNamespaceAndPath("combat", "invisible_hand_a");
    private static final Identifier INVISIBLE_HAND_PRIME_B_MODEL = Identifier.fromNamespaceAndPath("combat", "invisible_hand_b");

    private CameraMenuAnchor() {
    }

    /**
     * Inert empty-model hand placeholder with {@code hand_animation_on_swap = false} so vanilla
     * {@code FirstPersonHandsAndItems.tick()} hides the real held items atomically on the exact same
     * client tick that {@link FrozenHands}'s {@code ItemDisplay} entities initialize (zero dip, zero
     * double-hand flicker on menu open).
     *
     * <p>Also carries a {@code [0.5, 1.0]} {@link DataComponents#ATTACK_RANGE} so vanilla MC 26.3's
     * {@code LocalPlayer.raycastHitResult()} returns the eye-cell {@code RESIN_CLUMP} block hit
     * ({@code dist = 0.001 < minReach = 0.5}) directly from {@code ProjectileUtil.getHitEntitiesAlong()}
     * before entity picking can hit the player's own bounding box surrounding the eye-level
     * {@code Interaction} camera.</p>
     */
    public static @NotNull ItemStack createInvisibleHandPlaceholder() {
        return createInvisibleHandItem(INVISIBLE_HAND_OPEN_MODEL);
    }

    private static @NotNull ItemStack createInvisibleHandItem(@NotNull Identifier modelId) {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.set(DataComponents.ITEM_MODEL, modelId);
        stack.set(DataComponents.ATTACK_RANGE, BLOCK_PRIORITY_RANGE);
        stack.set(DataComponents.ATTACK_ANIMATION, NO_SWING);
        stack.set(DataComponents.INTERACT_ANIMATION, NO_SWING);
        stack.set(DataComponents.ITEM_NAME, net.minecraft.network.chat.Component.empty());
        return stack;
    }

    /**
     * Viewer-private packet-only {@link Display.ItemDisplay} pair replicating the player's first-person
     * main-hand and off-hand items — plus the player's exact live-skin bare arm (classic/slim,
     * right/left hand, sleeve toggle) when the main hand is empty — with literally {@code 0.000°}
     * mouse sway.
     *
     * <p>Both entities sit at the {@link Interaction} camera's exact eye point with
     * {@link Display.BillboardConstraints#CENTER} (matching {@code Camera.rotation()} identically).
     * Held items use uniform scale {@link #HAND_SCALE} ({@code 0.002}, placing vertices in
     * {@code 0.2..6.5 mm} of the eye), while empty-hand bare arms spawn a resolved {@link Items#PLAYER_HEAD}
     * in the completely disjoint {@code 12.5..20.5 mm} pinhole band ({@link #BARE_ARM_SCALE}) whose depth
     * encodes {@code (isRightArm, isSlim, showSleeve)} for {@code pack/entity.vsh} to morph cleanly into
     * vanilla's exact {@code FirstPersonHandsAndItemsRenderer.renderPlayerArm()} geometry, UVs, and world
     * lighting at {@code 70°} HUD hand FOV.</p>
     */
    public static final class FrozenHands {

        /** Scale factor decoded by {@code pack/item.vsh}, {@code pack/entity.vsh}, and {@code pack/glint.vsh}. */
        public static final float HAND_SCALE = 0.002F;
        /** Scale and disjoint depth band decoded by {@code pack/entity.vsh} for bare-arm rendering. */
        public static final float BARE_ARM_SCALE = 0.0002F;
        public static final float BARE_ARM_BASE_Z = 0.013F;
        public static final float BARE_ARM_STEP_Z = 0.001F;
        /** Vertical pre-warm offset (> 64m so {@code snapTo} fires and strictly culled at {@code viewRange = 0.05F}). */
        private static final double PREWARM_Y_OFFSET = 80.0;

        private double eyeX;
        private double eyeY;
        private double eyeZ;
        private final int mainInvert;
        private final int offInvert;
        private final ItemDisplayContext mainItemContext;
        private final ItemStack bareArmHead;
        private final boolean slimArms;
        private final boolean showMainSleeve;
        private final boolean viewerInvisible;
        private final Display.ItemDisplay mainDisplay;
        private final Display.ItemDisplay offDisplay;
        private @NotNull ItemStack currentMain;
        private @NotNull ItemStack currentOff;
        private boolean showingBareArm;
        private boolean mainChargedCrossbow;
        private final ItemStack primeItemA;
        private final ItemStack primeItemB;
        private int clientTicksSinceOpen;
        private boolean primeToggleB;

        public FrozenHands(
            @NotNull Player viewer,
            @NotNull ServerPlayer handle,
            @NotNull Interaction cameraEntity,
            @NotNull ItemStack initialMain,
            @NotNull ItemStack initialOff
        ) {
            this.eyeX = cameraEntity.getX();
            this.eyeY = cameraEntity.getY() + cameraEntity.getEyeHeight();
            this.eyeZ = cameraEntity.getZ();

            boolean mainRight = viewer.getMainHand() == MainHand.RIGHT;
            this.mainInvert = mainRight ? 1 : -1;
            this.offInvert = -this.mainInvert;
            this.mainItemContext = mainRight ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;

            this.bareArmHead = createBareArmHead(handle);
            this.slimArms = detectViewerSlimArms(viewer);
            this.showMainSleeve = handle.isModelPartShown(mainRight ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
            this.viewerInvisible = viewer.isInvisible();

            this.currentMain = initialMain.copy();
            this.currentOff = initialOff.copy();
            this.showingBareArm = shouldShowBareArm(this.currentMain);
            this.mainChargedCrossbow = !this.showingBareArm && isChargedCrossbow(this.currentMain);
            this.primeItemA = createInvisibleHandItem(INVISIBLE_HAND_PRIME_A_MODEL);
            this.primeItemB = createInvisibleHandItem(INVISIBLE_HAND_PRIME_B_MODEL);

            this.mainDisplay = createDisplay(
                handle,
                this.eyeX, this.eyeY, this.eyeZ,
                this.showingBareArm ? ItemDisplayContext.NONE : this.mainItemContext,
                this.showingBareArm
                    ? buildBareArmTransformation(mainRight, this.slimArms, this.showMainSleeve)
                    : buildHandTransformation(this.mainInvert, this.mainChargedCrossbow),
                this.showingBareArm ? this.bareArmHead : this.currentMain
            );
            this.offDisplay = createDisplay(
                handle,
                this.eyeX, this.eyeY, this.eyeZ,
                mainRight ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                buildHandTransformation(this.offInvert, false),
                this.currentOff
            );
        }

        private boolean shouldShowBareArm(@NotNull ItemStack stack) {
            return stack.isEmpty() && !viewerInvisible;
        }

        private static @NotNull ItemStack createBareArmHead(@NotNull ServerPlayer handle) {
            ItemStack head = new ItemStack(Items.PLAYER_HEAD);
            head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(handle.getGameProfile()));
            return head;
        }

        private static boolean detectViewerSlimArms(@NotNull Player viewer) {
            PlayerProfile profile = viewer.getPlayerProfile();
            return Combatant.detectSlimSkinModel(
                null,
                profile.getTextures().getSkinModel(),
                profile.getProperties(),
                profile.getId() != null ? profile.getId() : viewer.getUniqueId()
            );
        }

        private static @NotNull Display.ItemDisplay createDisplay(
            @NotNull ServerPlayer handle,
            double eyeX,
            double eyeY,
            double eyeZ,
            @NotNull ItemDisplayContext context,
            @NotNull Transformation transformation,
            @NotNull ItemStack stack
        ) {
            Display.ItemDisplay display = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, handle.level());
            display.setPos(eyeX, eyeY, eyeZ);
            display.setBillboardConstraints(Display.BillboardConstraints.CENTER);
            display.setTransformationInterpolationDuration(0);
            display.setWidth(0.0F);
            display.setHeight(0.0F);
            display.setShadowRadius(0.0F);
            // 0.05 * 64 * maxViewScale(12.5) = 40m: strictly culled at PREWARM_Y_OFFSET (80m), always visible at eye (0m)
            display.setViewRange(0.05F);
            display.setItemTransform(context);
            display.setTransformation(transformation);
            display.setItemStack(stack);
            return display;
        }

        private static @NotNull Transformation buildHandTransformation(int invert, boolean chargedCrossbowPose) {
            float tx = invert * 0.56F;
            float ty = -0.52F;
            float tz = -0.72F;
            // ItemDisplayRenderer.submitInner() appends rotateY(PI); pre-rotating by PI cancels it to identity.
            float extraYawRad = 0.0F;
            if (chargedCrossbowPose) {
                tx += invert * -0.641864F;
                extraYawRad = (float) Math.toRadians(invert * 10.0F);
            }
            return new Transformation(
                new Vector3f(tx * HAND_SCALE, ty * HAND_SCALE, tz * HAND_SCALE),
                new Quaternionf(),
                new Vector3f(HAND_SCALE, HAND_SCALE, HAND_SCALE),
                new Quaternionf().rotationY((float) Math.PI + extraYawRad)
            );
        }

        private static @NotNull Transformation buildBareArmTransformation(
            boolean isRightArm,
            boolean isSlim,
            boolean showSleeve
        ) {
            int code = (isRightArm ? 1 : 0) | (isSlim ? 2 : 0) | (showSleeve ? 4 : 0);
            float tz = -(BARE_ARM_BASE_Z + code * BARE_ARM_STEP_Z);
            // After player_head.json's translate(0, -0.5, 0) * rotX(PI), SkullModel's head+hat cube
            // is centered at (0, -0.25, 0). Shifting by +0.25 * BARE_ARM_SCALE centers all 48 vertices
            // within ±0.000053 of (0, 0, tz) in view space. rotY(PI) cancels ItemDisplayRenderer's rotY(PI).
            return new Transformation(
                new Vector3f(0.0F, 0.25F * BARE_ARM_SCALE, tz),
                new Quaternionf(),
                new Vector3f(BARE_ARM_SCALE, BARE_ARM_SCALE, BARE_ARM_SCALE),
                new Quaternionf().rotationY((float) Math.PI)
            );
        }

        private static boolean isChargedCrossbow(@NotNull ItemStack stack) {
            return stack.is(Items.CROSSBOW) && CrossbowItem.isCharged(stack);
        }

        /** Updates the target eye coordinates used by {@link #appendSnapToEyePackets}. */
        public void setEyePosition(double eyeX, double eyeY, double eyeZ) {
            this.eyeX = eyeX;
            this.eyeY = eyeY;
            this.eyeZ = eyeZ;
            this.mainDisplay.setPos(eyeX, eyeY, eyeZ);
            this.offDisplay.setPos(eyeX, eyeY, eyeZ);
        }

        /** Appends packet-only spawn & metadata packets for both frozen hands directly at the eye. */
        public void appendSpawnPackets(@NotNull List<Packet<? super ClientGamePacketListener>> packets) {
            appendSingleSpawn(packets, mainDisplay, eyeY);
            appendSingleSpawn(packets, offDisplay, eyeY);
        }

        /**
         * Spawns both frozen hands 80 blocks overhead in the player's own loaded chunk (strictly
         * culled by {@code viewRange = 0.05F}) so the client runs one {@code Display.tick()} to
         * initialize {@code renderState}/{@code itemRenderState} before {@link #appendSnapToEyePackets}
         * snaps them instantaneously to the eye on the exact frame vanilla hands hide.
         */
        public void appendPrewarmSpawnPackets(@NotNull List<Packet<? super ClientGamePacketListener>> packets) {
            appendSingleSpawn(packets, mainDisplay, eyeY + PREWARM_Y_OFFSET);
            appendSingleSpawn(packets, offDisplay, eyeY + PREWARM_Y_OFFSET);
        }

        /**
         * Snaps pre-warmed frozen hands instantaneously from {@code eyeY + 80} to exact {@code (eyeX, eyeY, eyeZ)}
         * ({@code 80^2 = 6400 > 4096} triggers vanilla's zero-lerp {@code Entity.snapTo} branch).
         */
        public void appendSnapToEyePackets(@NotNull List<Packet<? super ClientGamePacketListener>> packets) {
            packets.add(ClientboundEntityPositionSyncPacket.of(mainDisplay));
            packets.add(ClientboundEntityPositionSyncPacket.of(offDisplay));
        }

        private void appendSingleSpawn(
            @NotNull List<Packet<? super ClientGamePacketListener>> packets,
            @NotNull Display.ItemDisplay display,
            double spawnY
        ) {
            packets.add(new ClientboundAddEntityPacket(
                display.getId(),
                display.getUUID(),
                eyeX,
                spawnY,
                eyeZ,
                0.0F,
                0.0F,
                display.getType(),
                0,
                Vec3.ZERO,
                0.0
            ));
            List<SynchedEntityData.DataValue<?>> initialData = display.getEntityData().getNonDefaultValues();
            if (initialData != null && !initialData.isEmpty()) {
                packets.add(new ClientboundSetEntityDataPacket(display.getId(), initialData));
            }
            // Clear dirty flags so subsequent live updates only transmit changed fields
            display.getEntityData().packDirty();
        }

        /** Updates main-hand / off-hand displays on the Netty event loop only when an item actually changed. */
        public void updateIfChanged(
            @NotNull ItemStack latestMain,
            @NotNull ItemStack latestOff,
            @NotNull Consumer<Packet<? super ClientGamePacketListener>> sender
        ) {
            if (!ItemStack.matches(currentMain, latestMain)) {
                currentMain = latestMain.copy();
                boolean nextBareArm = shouldShowBareArm(currentMain);
                boolean nextCharged = !nextBareArm && isChargedCrossbow(currentMain);
                if (nextBareArm != showingBareArm || nextCharged != mainChargedCrossbow) {
                    showingBareArm = nextBareArm;
                    mainChargedCrossbow = nextCharged;
                    mainDisplay.setItemTransform(showingBareArm ? ItemDisplayContext.NONE : mainItemContext);
                    mainDisplay.setTransformation(
                        showingBareArm
                            ? buildBareArmTransformation(mainInvert > 0, slimArms, showMainSleeve)
                            : buildHandTransformation(mainInvert, mainChargedCrossbow)
                    );
                }
                mainDisplay.setItemStack(showingBareArm ? bareArmHead : currentMain);
                List<SynchedEntityData.DataValue<?>> dirty = mainDisplay.getEntityData().packDirty();
                if (dirty != null && !dirty.isEmpty()) {
                    sender.accept(new ClientboundSetEntityDataPacket(mainDisplay.getId(), dirty));
                }
            }
            if (!ItemStack.matches(currentOff, latestOff)) {
                currentOff = latestOff.copy();
                offDisplay.setItemStack(currentOff);
                List<SynchedEntityData.DataValue<?>> dirty = offDisplay.getEntityData().packDirty();
                if (dirty != null && !dirty.isEmpty()) {
                    sender.accept(new ClientboundSetEntityDataPacket(offDisplay.getId(), dirty));
                }
            }
        }

        /** Resets the hand-height priming state when entering CREATIVE drag mode mid-session. */
        public void resetPriming() {
            this.clientTicksSinceOpen = 0;
            this.primeToggleB = false;
        }

        /**
         * Silently primes vanilla {@code FirstPersonHandsAndItems} {@code mainHandHeight}/{@code offHandHeight}
         * to {@code 0.0F} after Tick 1's instant atomic swap completes, eliminating the 150 ms blank-hand
         * dip delay when real items are restored on menu close.
         *
         * @param pauseMainHandPrime {@code true} while LMB is actively held against a target block so
         *                           {@code MultiPlayerGameMode.sameDestroyTarget()} does not see a main-hand
         *                           component swap and abort/restart block mining every tick
         */
        public void onClientTickEnd(
            int heldSlot,
            boolean pauseMainHandPrime,
            @NotNull Consumer<Packet<? super ClientGamePacketListener>> sender
        ) {
            clientTicksSinceOpen++;
            // Tick 1 just swapped real item -> combat:invisible_hand atomically while ItemDisplay initialized.
            // On Tick 1 send PRIME_A (hand_animation_on_swap=true, empty model) so height quietly reaches 0.0
            // by Tick 4, then alternate PRIME_B/PRIME_A each tick so height stays pinned at 0.0F until close.
            if (clientTicksSinceOpen == 1) {
                if (!pauseMainHandPrime) {
                    sender.accept(new ClientboundSetPlayerInventoryPacket(heldSlot, primeItemA));
                }
                sender.accept(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, primeItemA));
                primeToggleB = true;
            } else if (clientTicksSinceOpen >= 4) {
                ItemStack next = primeToggleB ? primeItemB : primeItemA;
                primeToggleB = !primeToggleB;
                if (!pauseMainHandPrime) {
                    sender.accept(new ClientboundSetPlayerInventoryPacket(heldSlot, next));
                }
                sender.accept(new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, next));
            }
        }

        /** Appends packet-only removal of both frozen hands to the teardown bundle. */
        public void appendRemovePacket(@NotNull List<Packet<? super ClientGamePacketListener>> packets) {
            packets.add(new ClientboundRemoveEntitiesPacket(mainDisplay.getId(), offDisplay.getId()));
        }
    }

    /**
     * Checks whether {@code viewer} is standing upright on solid ground (not airborne, flying,
     * gliding, swimming, sleeping, sneaking, or riding a vehicle).
     */
    public static boolean isGroundedStanding(@NotNull Player viewer) {
        if (!viewer.isOnline()
            || viewer.isDead()
            || viewer.getGameMode() == GameMode.SPECTATOR
            || viewer.isInsideVehicle()
            || viewer.isFlying()
            || viewer.isGliding()
            || viewer.isSwimming()
            || viewer.isSleeping()
            || viewer.getPose() != Pose.STANDING) {
            return false;
        }
        ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
        if (handle.onGround()) {
            return true;
        }
        AABB box = handle.getBoundingBox();
        AABB feet = new AABB(box.minX, box.minY - 1.0E-6, box.minZ, box.maxX, box.minY, box.maxZ);
        return handle.level().findSupportingBlock(handle, feet).isPresent();
    }

    /**
     * Checks ground eligibility for opening a 60 Hz camera menu, notifying the player on their action
     * bar if they are airborne, flying, swimming, or not standing upright. Spectators bypass this
     * check so callers can still present a graceful Dialog fallback.
     */
    public static boolean requireGroundedOrNotify(@NotNull Player viewer) {
        if (viewer.getGameMode() == GameMode.SPECTATOR) {
            return true;
        }
        if (isGroundedStanding(viewer)) {
            return true;
        }
        viewer.sendActionBar(Component.text(
            "You must be standing on the ground to open this menu.",
            NamedTextColor.RED
        ));
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.35f, 0.65f);
        return false;
    }

    /**
     * Stops residual player velocity/inputs and anchors {@code cameraEntity} so its eye sits at
     * the player's exact opening eye position and orientation (zero camera jump on open or close).
     */
    public static void freezeAndAnchorCamera(
        @NotNull Player viewer,
        @NotNull ServerPlayer handle,
        @NotNull Interaction cameraEntity
    ) {
        if (!handle.onGround()) {
            AABB box = handle.getBoundingBox();
            AABB feet = new AABB(box.minX, box.minY - 1.0E-6, box.minZ, box.maxX, box.minY, box.maxZ);
            if (handle.level().findSupportingBlock(handle, feet).isPresent()) {
                handle.setOnGround(true);
            }
        }
        handle.setLastClientInput(Input.EMPTY);
        handle.setSprinting(false);
        handle.setDeltaMovement(Vec3.ZERO);
        handle.setKnownMovement(Vec3.ZERO);

        Location origin = viewer.getLocation();
        double cameraY = origin.getY() + (float) viewer.getEyeHeight() - cameraEntity.getEyeHeight();
        cameraEntity.setPos(origin.getX(), cameraY, origin.getZ());
        cameraEntity.setYRot(origin.getYaw());
        cameraEntity.setXRot(origin.getPitch());
        cameraEntity.setYHeadRot(origin.getYaw());
        cameraEntity.setYBodyRot(origin.getYaw());
    }

    /**
     * Returns the open air voxel that vanilla MC 26.3's {@code AttackRange} block raytrace
     * ({@code ProjectileUtil.getHitEntitiesAlong} + {@code VoxelShape.clip}) tests first from the
     * {@code Interaction} camera's exact eye position ({@code eye + headLook * 0.001}, where
     * {@code Interaction.getHeadLookAngle()} uses {@code yHeadRot = 0} and {@code xRot = pitch}).
     * Used by hold-drag menus ({@link ConditionInspectorGui}) that run in {@code CREATIVE} mode
     * with {@code BLOCK_PRIORITY_RANGE}.
     */
    public static @Nullable BlockPos findEyeTargetBlockForAttackRange(@NotNull Player viewer) {
        Location origin = viewer.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return null;
        }
        return findEyeTargetBlockForAttackRange(
            world,
            origin.getX(),
            origin.getY() + (float) viewer.getEyeHeight(),
            origin.getZ(),
            origin.getPitch()
        );
    }

    /**
     * Exact-coordinate overload of {@link #findEyeTargetBlockForAttackRange(Player)} for sessions
     * whose packet-only {@code Interaction} camera eye was finalized at {@code (eyeX, eyeY, eyeZ, pitch)}.
     */
    public static @Nullable BlockPos findEyeTargetBlockForAttackRange(
        @NotNull World world,
        double eyeX,
        double eyeY,
        double eyeZ,
        float pitch
    ) {
        Vec3 headLook = Entity.calculateViewVector(pitch, 0.0F);
        int tx = (int) Math.floor(eyeX + headLook.x * ATTACK_RANGE_TEST_STEP);
        int ty = (int) Math.floor(eyeY + headLook.y * ATTACK_RANGE_TEST_STEP);
        int tz = (int) Math.floor(eyeZ + headLook.z * ATTACK_RANGE_TEST_STEP);
        return isOpenAirCell(world, tx, ty, tz) ? new BlockPos(tx, ty, tz) : null;
    }

    /**
     * Returns the open air voxel that vanilla MC 26.3's standard {@code cameraEntity.pick(4.5, a, false)}
     * raytrace ({@code VoxelShape.clip}) tests first from the {@code Interaction} camera's exact eye
     * position ({@code eye + viewDir * 0.0045}). Used by {@code SPECTATOR}-mode click menus
     * ({@link ActionBarGui}) where {@code LocalPlayer.isPickable()} is {@code false}.
     */
    public static @Nullable BlockPos findEyeTargetBlockForViewRay(@NotNull Player viewer) {
        Location origin = viewer.getLocation();
        Vec3 viewLook = Entity.calculateViewVector(origin.getPitch(), origin.getYaw());
        return findEyeTargetBlockAlong(viewer, origin, viewLook, VIEW_RAY_TEST_STEP);
    }

    private static @Nullable BlockPos findEyeTargetBlockAlong(
        @NotNull Player viewer,
        @NotNull Location origin,
        @NotNull Vec3 lookDir,
        double step
    ) {
        World world = origin.getWorld();
        if (world == null) {
            return null;
        }
        double eyeX = origin.getX();
        double eyeY = origin.getY() + (float) viewer.getEyeHeight();
        double eyeZ = origin.getZ();

        int tx = (int) Math.floor(eyeX + lookDir.x * step);
        int ty = (int) Math.floor(eyeY + lookDir.y * step);
        int tz = (int) Math.floor(eyeZ + lookDir.z * step);
        if (isOpenAirCell(world, tx, ty, tz)) {
            return new BlockPos(tx, ty, tz);
        }
        return null;
    }

    private static boolean isOpenAirCell(@NotNull World world, int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return false;
        }
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return false;
        }
        Block block = world.getBlockAt(x, y, z);
        return block.getType().isAir();
    }

    /**
     * Exact 1-to-1 FIFO frame-locked relative rotation sampler and recenterer for {@link Interaction}-camera menus.
     *
     * <p>While viewing an {@link Interaction} camera, {@code LocalPlayer.isControlledCamera()} is {@code false},
     * so vanilla freezes {@code xBob}/{@code yBob} at the opening orientation while every render frame adds mouse
     * movement via {@code MouseHandler.handleAccumulatedMovement()} right before rendering first-person hands with
     * {@code (viewRot - bob) * 0.1F}. To eliminate hand orbiting and minimize even transient 1-frame sway:</p>
     * <ul>
     *     <li><b>Frame-locked immediate recentering:</b> As soon as a {@code ServerboundMovePlayerPacket.Rot}
     *     reply arrives, the next relative {@link ClientboundPlayerRotationPacket} is flushed immediately on the
     *     Netty event loop (capped at ~285 Hz), locking 1-to-1 to the client's exact render rate (60–240+ FPS)
     *     instead of waiting an extra 16.7 ms timer period.</li>
     *     <li><b>Damped velocity lead:</b> Because vanilla processes packets at the start of a frame and runs mouse
     *     turns immediately before rendering, a lightly damped, clamped velocity lead pre-compensates the 1-frame
     *     pipeline bias during motion and settles cleanly back to {@code 0.000°} on stop.</li>
     *     <li><b>Exact FIFO accounting:</b> Every sent relative delta is tracked in FIFO order so zero mouse input
     *     is ever lost or drifted, regardless of framerate, mouse speed, or network latency.</li>
     * </ul>
     */
    public static final class RotationTracker {

        public record Delta(double dYaw, double dPitch) {
        }

        private record InFlightPoll(float yaw, float pitch, long sentNanos) {
        }

        private static final float MAX_PINNED_PITCH = 75.0F;
        private static final float MAX_TARGET_PITCH = 84.0F;
        private static final Delta ZERO_DELTA = new Delta(0.0, 0.0);

        private static final int MAX_IN_FLIGHT = 16;
        private static final long MIN_IMMEDIATE_INTERVAL_NANOS = 3_500_000L; // ~285 Hz safety ceiling
        private static final long ACTIVE_LOCK_HOLD_NANOS = 400_000_000L;     // stay frame-locked 400 ms after motion
        private static final long HEARTBEAT_IDLE_NANOS = 8_333_333L;         // 120 Hz wakeup when idle & queue empty
        private static final long HEARTBEAT_STALL_NANOS = 12_000_000L;       // ~83 Hz steady pipeline under RTT
        private static final long STALE_VELOCITY_NANOS = 25_000_000L;        // decay lead to 0 if replies pause

        private static final double LEAD_GAIN = 1.35;
        private static final double MAX_RTT_LEAD_MS = 14.0;
        private static final double MAX_TOTAL_LEAD_MS = 26.0;
        private static final double MAX_YAW_LEAD_DEG = 16.0;
        private static final double MAX_PITCH_LEAD_DEG = 12.0;

        private final Deque<InFlightPoll> inFlightPolls = new ArrayDeque<>();
        private float lastYaw;
        private float lastPitch;
        private float pinnedYaw;
        private float pinnedPitch;
        private boolean initialized;
        private boolean active;
        private double inFlightYawSum;
        private double inFlightPitchSum;
        private float pendingRecenterYaw;
        private float pendingRecenterPitch;

        private double emaVelYawDegPerSec;
        private double emaVelPitchDegPerSec;
        private double emaFrameMs = 8.0;
        private double emaRttMs;
        private long lastReplyNanos;
        private long lastMotionNanos;
        private long lastPollSentNanos;
        private long lastImmediateSentNanos;

        public RotationTracker(float initialYaw, float initialPitch) {
            this.lastYaw = initialYaw;
            this.lastPitch = initialPitch;
            this.pinnedYaw = initialYaw;
            this.pinnedPitch = Math.clamp(initialPitch, -MAX_PINNED_PITCH, MAX_PINNED_PITCH);
        }

        /**
         * Builds the startup rotation packet that preserves the client's exact unwrapped {@code yRot == yBob}
         * (zero yaw jump even after spinning multiple full turns) while gently pulling extreme ±90° vertical
         * pitch inside {@code [-75°, +75°]} so cursor pitch never hits the ±90° clamp.
         */
        public static @NotNull ClientboundPlayerRotationPacket startupRotationPacket(float openingPitch) {
            float clamped = Math.clamp(openingPitch, -MAX_PINNED_PITCH, MAX_PINNED_PITCH);
            float pitchDelta = clamped - openingPitch;
            return new ClientboundPlayerRotationPacket(0.0F, true, pitchDelta, true);
        }

        public float lastYaw() {
            return lastYaw;
        }

        public float lastPitch() {
            return lastPitch;
        }

        /** Records startup rotation packets received before the startup PING/PONG fence completes. */
        public void onStartupSample(float yaw, float pitch) {
            this.lastYaw = yaw;
            this.lastPitch = pitch;
            this.pinnedYaw = yaw;
            this.pinnedPitch = Math.clamp(pitch, -MAX_PINNED_PITCH, MAX_PINNED_PITCH);
            this.initialized = true;
        }

        /** Unlocks frame-locked FIFO polling right as the startup PING/PONG fence completes. */
        public void onStartupFenceComplete(long nowNanos) {
            this.inFlightPolls.clear();
            this.inFlightYawSum = 0.0;
            this.inFlightPitchSum = 0.0;
            this.pendingRecenterYaw = 0.0F;
            this.pendingRecenterPitch = 0.0F;
            this.emaVelYawDegPerSec = 0.0;
            this.emaVelPitchDegPerSec = 0.0;
            this.emaFrameMs = 8.0;
            this.emaRttMs = 0.0;
            this.lastReplyNanos = nowNanos;
            this.lastMotionNanos = nowNanos;
            this.lastPollSentNanos = 0L;
            this.lastImmediateSentNanos = 0L;
            this.active = true;
        }

        /** Produces the next relative rotation poll packet (including any queued recenter delta). */
        public @NotNull ClientboundPlayerRotationPacket nextPollPacket(long nowNanos) {
            float sendYaw = pendingRecenterYaw;
            float sendPitch = pendingRecenterPitch;
            pendingRecenterYaw = 0.0F;
            pendingRecenterPitch = 0.0F;
            inFlightPolls.addLast(new InFlightPoll(sendYaw, sendPitch, nowNanos));
            inFlightYawSum += sendYaw;
            inFlightPitchSum += sendPitch;
            lastPollSentNanos = nowNanos;
            return new ClientboundPlayerRotationPacket(sendYaw, true, sendPitch, true);
        }

        /**
         * Processes a 1-to-1 FIFO {@code ServerboundMovePlayerPacket} reply, returning the exact user mouse
         * rotation delta since the previous reply while computing damped predictive recentering toward
         * {@code (pinnedYaw, pinnedPitch)}.
         */
        public @NotNull Delta onPollReply(float yaw, float pitch, long nowNanos) {
            if (!active) {
                onStartupSample(yaw, pitch);
                return ZERO_DELTA;
            }
            InFlightPoll applied = inFlightPolls.pollFirst();
            double appliedYaw = 0.0;
            double appliedPitch = 0.0;
            if (applied != null) {
                appliedYaw = applied.yaw();
                appliedPitch = applied.pitch();
                inFlightYawSum -= appliedYaw;
                inFlightPitchSum -= appliedPitch;
                double sampleRttMs = Math.max(0.0, (nowNanos - applied.sentNanos()) * 1.0e-6);
                if (sampleRttMs <= 250.0) {
                    emaRttMs = (emaRttMs <= 0.0) ? sampleRttMs : (emaRttMs * 0.85 + sampleRttMs * 0.15);
                }
            }
            if (inFlightPolls.isEmpty()) {
                inFlightYawSum = 0.0;
                inFlightPitchSum = 0.0;
            }
            if (!initialized) {
                onStartupSample(yaw, pitch);
                return ZERO_DELTA;
            }

            double dYaw = yaw - (lastYaw + appliedYaw);
            double dPitch = pitch - (lastPitch + appliedPitch);
            lastYaw = yaw;
            lastPitch = pitch;

            double dtReplyMs = (lastReplyNanos > 0L) ? (nowNanos - lastReplyNanos) * 1.0e-6 : 16.6667;
            lastReplyNanos = nowNanos;

            boolean moved = Math.abs(dYaw) > 0.005 || Math.abs(dPitch) > 0.005;
            if (moved) {
                lastMotionNanos = nowNanos;
            }

            // Ignore same-frame duplicate replies (< 1.5 ms) so velocity & frame period stay accurate
            if (dtReplyMs >= 1.5 && dtReplyMs <= 60.0) {
                emaFrameMs = emaFrameMs * 0.70 + Math.min(dtReplyMs, 20.0) * 0.30;
                if (moved) {
                    double dtSec = dtReplyMs * 0.001;
                    emaVelYawDegPerSec = emaVelYawDegPerSec * 0.25 + (dYaw / dtSec) * 0.75;
                    emaVelPitchDegPerSec = emaVelPitchDegPerSec * 0.25 + (dPitch / dtSec) * 0.75;
                } else {
                    emaVelYawDegPerSec = 0.0;
                    emaVelPitchDegPerSec = 0.0;
                }
            } else if (!moved && dtReplyMs > 60.0) {
                emaVelYawDegPerSec = 0.0;
                emaVelPitchDegPerSec = 0.0;
            }

            double extraRttMs = Math.min(Math.max(0.0, emaRttMs - emaFrameMs) * 0.5, MAX_RTT_LEAD_MS);
            double leadSec = Math.min(emaFrameMs * LEAD_GAIN + extraRttMs, MAX_TOTAL_LEAD_MS) * 0.001;

            double leadYaw = Math.abs(emaVelYawDegPerSec) > 1.0
                ? Math.clamp(-emaVelYawDegPerSec * leadSec, -MAX_YAW_LEAD_DEG, MAX_YAW_LEAD_DEG)
                : 0.0;
            double leadPitch = Math.abs(emaVelPitchDegPerSec) > 1.0
                ? Math.clamp(-emaVelPitchDegPerSec * leadSec, -MAX_PITCH_LEAD_DEG, MAX_PITCH_LEAD_DEG)
                : 0.0;

            double targetYaw = pinnedYaw + leadYaw;
            double targetPitch = Math.clamp(pinnedPitch + leadPitch, -MAX_TARGET_PITCH, MAX_TARGET_PITCH);

            pendingRecenterYaw = (float) (targetYaw - (lastYaw + inFlightYawSum));
            pendingRecenterPitch = (float) (targetPitch - (lastPitch + inFlightPitchSum));
            return new Delta(dYaw, dPitch);
        }

        /**
         * Immediately emits a frame-locked recenter poll right after {@link #onPollReply} whenever the player
         * is moving, recently moved, or still settling back to {@code (pinnedYaw, pinnedPitch)}.
         */
        public @Nullable ClientboundPlayerRotationPacket pollImmediateIfReady(long nowNanos) {
            if (!active || inFlightPolls.size() >= MAX_IN_FLIGHT) {
                return null;
            }
            if (lastImmediateSentNanos > 0L && (nowNanos - lastImmediateSentNanos) < MIN_IMMEDIATE_INTERVAL_NANOS) {
                return null;
            }
            boolean hasPending = Math.abs(pendingRecenterYaw) > 0.05F || Math.abs(pendingRecenterPitch) > 0.05F;
            boolean offCenter = Math.abs(lastYaw - pinnedYaw) > 0.02F || Math.abs(lastPitch - pinnedPitch) > 0.02F;
            boolean recentlyActive = (nowNanos - lastMotionNanos) <= ACTIVE_LOCK_HOLD_NANOS;

            if (inFlightPolls.isEmpty()) {
                if (!recentlyActive && !hasPending && !offCenter) {
                    return null;
                }
            } else if (!hasPending) {
                return null;
            }

            lastImmediateSentNanos = nowNanos;
            return nextPollPacket(nowNanos);
        }

        /**
         * Periodic heartbeat poll that wakes up idle sessions within ~8 ms and keeps the pipeline fed under
         * elevated RTT without double-stuffing two packets into the same client frame.
         */
        public @Nullable ClientboundPlayerRotationPacket pollHeartbeatIfDue(long nowNanos) {
            if (!active || inFlightPolls.size() >= MAX_IN_FLIGHT) {
                return null;
            }
            long sinceLastSend = (lastPollSentNanos > 0L) ? (nowNanos - lastPollSentNanos) : Long.MAX_VALUE;
            boolean due = (inFlightPolls.isEmpty() && sinceLastSend >= HEARTBEAT_IDLE_NANOS)
                || sinceLastSend >= HEARTBEAT_STALL_NANOS;
            if (!due) {
                return null;
            }
            if (lastReplyNanos > 0L && (nowNanos - lastReplyNanos) > STALE_VELOCITY_NANOS) {
                emaVelYawDegPerSec = 0.0;
                emaVelPitchDegPerSec = 0.0;
                pendingRecenterYaw = (float) (pinnedYaw - (lastYaw + inFlightYawSum));
                pendingRecenterPitch = (float) (pinnedPitch - (lastPitch + inFlightPitchSum));
            }
            return nextPollPacket(nowNanos);
        }
    }
}
