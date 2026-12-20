package com.example.combat.action;

import com.example.combat.condition.BodyPart;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Defines the 8 directional viewing octants ({@code 0, pi/4, pi/2, 3pi/4, pi, 5pi/4, 3pi/2, 7pi/4})
 * where EVERY rendered skin pixel across all 12 body parts (wide and slim skins) is an exact
 * {@code 3x3} (1:1 square) GUI pixel block with ZERO spacing between head, torso, arms, hands,
 * legs, and feet, and pixel-exact borderless yellow hover highlights.
 */
public final class BodyDollLayout {

    // Fixed 15-line PlainMessage dialog canvas (height = 15 * 9 + 8 = 143px -> 33 + 143 = 176)
    public static final int TOTAL_LINES = 15;
    public static final int DOLL_START_LINE = 2;
    public static final int DOLL_END_LINE = 12;
    public static final int DIALOG_BODY_WIDTH = 280;
    public static final int ROW_WIDTH = 160; // x in [-80 .. +80) centered on midX

    // 6 exact skin-top Y coordinates relative to dollLine0Y (matching DOLL_HOVER_Y[0..5] in pack/text.vsh)
    public static final int Y_SLOT_HEAD = 0;  // y =  21 (Lines 2..4,   24px tall ->  21..45)
    public static final int Y_SLOT_UPPER = 1; // y =  45 (Lines 5..8,   Chest 18 / Arm 27 / Back 36)
    public static final int Y_SLOT_BELLY = 2; // y =  63 (Lines 7..8,   18px tall ->  63..81)
    public static final int Y_SLOT_HAND = 3;  // y =  72 (Line  8,       9px tall ->  72..81)
    public static final int Y_SLOT_LEG = 4;   // y =  81 (Lines 9..11,  27px tall ->  81..108)
    public static final int Y_SLOT_FOOT = 5;  // y = 108 (Line  12,      9px tall -> 108..117)

    public static final int[] HOVER_Y_OFFSETS = {21, 45, 63, 72, 81, 108};

    // 14 exact skin box sizes for the borderless yellow hover tint (matching DOLL_HOVER_SIZES[0..13] in pack/text.vsh)
    public static final int HOVER_HEAD_24 = 0;   // 24x24
    public static final int HOVER_HEAD_30 = 1;   // 30x24
    public static final int HOVER_TORSO_24 = 2;  // 24x18
    public static final int HOVER_TORSO_30 = 3;  // 30x18
    public static final int HOVER_BACK_24 = 4;   // 24x36
    public static final int HOVER_BACK_30 = 5;   // 30x36
    public static final int HOVER_LIMB_12 = 6;   // 12x27
    public static final int HOVER_LIMB_9 = 7;    //  9x27
    public static final int HOVER_LIMB_18 = 8;   // 18x27
    public static final int HOVER_LIMB_15 = 9;   // 15x27
    public static final int HOVER_END_12 = 10;   // 12x9
    public static final int HOVER_END_9 = 11;    //  9x9
    public static final int HOVER_END_18 = 12;   // 18x9
    public static final int HOVER_END_15 = 13;   // 15x9

    public static final int[][] HOVER_SIZES = {
        {24, 24}, {30, 24},
        {24, 18}, {30, 18},
        {24, 36}, {30, 36},
        {12, 27}, { 9, 27}, {18, 27}, {15, 27},
        {12,  9}, { 9,  9}, {18,  9}, {15,  9}
    };

    // 45 canonical 1:1 skin UV slice IDs (matching DOLL_SKIN_UV[0..44] in pack/text.vsh).
    // Limb entries 17..44 hold the full 12px limb column; text.vsh picks top 9px for Arm/Leg or bottom 3px for Hand/Foot.
    public static final int UV_HEAD_FRONT = 0;       // 8x8  (8..16,  8..16)
    public static final int UV_HEAD_BACK = 1;        // 8x8  (24..32, 8..16)
    public static final int UV_HEAD_LEFT = 2;        // 8x8  (16..24, 8..16)
    public static final int UV_HEAD_RIGHT = 3;       // 8x8  (0..8,   8..16)
    public static final int UV_HEAD_LEFT_FRONT = 4;  // 2x8  (16..18, 8..16)
    public static final int UV_HEAD_LEFT_BACK = 5;   // 2x8  (22..24, 8..16)
    public static final int UV_HEAD_RIGHT_FRONT = 6; // 2x8  (6..8,   8..16)
    public static final int UV_HEAD_RIGHT_BACK = 7;  // 2x8  (0..2,   8..16)

    public static final int UV_CHEST_FRONT = 8;      // 8x6  (20..28, 20..26)
    public static final int UV_CHEST_LEFT_EDGE = 9;  // 2x6  (28..30, 20..26)
    public static final int UV_CHEST_RIGHT_EDGE = 10;// 2x6  (18..20, 20..26)

    public static final int UV_BELLY_FRONT = 11;     // 8x6  (20..28, 26..32)
    public static final int UV_BELLY_LEFT_EDGE = 12; // 2x6  (28..30, 26..32)
    public static final int UV_BELLY_RIGHT_EDGE = 13;// 2x6  (18..20, 26..32)

    public static final int UV_BACK_REAR = 14;       // 8x12 (32..40, 20..32)
    public static final int UV_BACK_LEFT_EDGE = 15;  // 2x12 (30..32, 20..32)
    public static final int UV_BACK_RIGHT_EDGE = 16; // 2x12 (16..18, 20..32)

    // Right Arm / Hand (7 slices: 17..23)
    public static final int UV_R_ARM_FRONT = 17;       // 4px wide / 3px slim
    public static final int UV_R_ARM_FRONT_FAR = 18;   // 3px outer front
    public static final int UV_R_ARM_BACK = 19;        // 4px wide / 3px slim
    public static final int UV_R_ARM_BACK_FAR = 20;    // 3px outer back
    public static final int UV_R_ARM_OUTER = 21;       // 4px full outer side
    public static final int UV_R_ARM_OUTER_FRONT = 22; // 2px outer side adjacent to front
    public static final int UV_R_ARM_OUTER_BACK = 23;  // 2px outer side adjacent to back

    // Left Arm / Hand (7 slices: 24..30)
    public static final int UV_L_ARM_FRONT = 24;
    public static final int UV_L_ARM_FRONT_FAR = 25;
    public static final int UV_L_ARM_BACK = 26;
    public static final int UV_L_ARM_BACK_FAR = 27;
    public static final int UV_L_ARM_OUTER = 28;
    public static final int UV_L_ARM_OUTER_FRONT = 29;
    public static final int UV_L_ARM_OUTER_BACK = 30;

    // Right Leg / Foot (7 slices: 31..37)
    public static final int UV_R_LEG_FRONT = 31;
    public static final int UV_R_LEG_FRONT_FAR = 32;
    public static final int UV_R_LEG_BACK = 33;
    public static final int UV_R_LEG_BACK_FAR = 34;
    public static final int UV_R_LEG_OUTER = 35;
    public static final int UV_R_LEG_OUTER_FRONT = 36;
    public static final int UV_R_LEG_OUTER_BACK = 37;

    // Left Leg / Foot (7 slices: 38..44)
    public static final int UV_L_LEG_FRONT = 38;
    public static final int UV_L_LEG_FRONT_FAR = 39;
    public static final int UV_L_LEG_BACK = 40;
    public static final int UV_L_LEG_BACK_FAR = 41;
    public static final int UV_L_LEG_OUTER = 42;
    public static final int UV_L_LEG_OUTER_FRONT = 43;
    public static final int UV_L_LEG_OUTER_BACK = 44;

    // 20 exact 1:1 (3px per skin pixel) quad sizes + vertical nudges (matching DOLL_SKIN_SIZE[0..19] in pack/text.vsh)
    public static final int SIZE_HEAD_24 = 0;   // 24x24, dy=+4 (Line  2 ->  21..45)
    public static final int SIZE_HEAD_6 = 1;    //  6x24, dy=+4 (Line  2 ->  21..45)
    public static final int SIZE_CHEST_24 = 2;  // 24x18, dy=+1 (Line  5 ->  45..63)
    public static final int SIZE_CHEST_6 = 3;   //  6x18, dy=+1 (Line  5 ->  45..63)
    public static final int SIZE_BELLY_24 = 4;  // 24x18, dy=+1 (Line  7 ->  63..81)
    public static final int SIZE_BELLY_6 = 5;   //  6x18, dy=+1 (Line  7 ->  63..81)
    public static final int SIZE_BACK_24 = 6;   // 24x36, dy=+1 (Line  5 ->  45..81)
    public static final int SIZE_BACK_6 = 7;    //  6x36, dy=+1 (Line  5 ->  45..81)
    public static final int SIZE_ARM_12 = 8;    // 12x27, dy=+1 (Line  5 ->  45..72)
    public static final int SIZE_ARM_9 = 9;     //  9x27, dy=+1 (Line  5 ->  45..72)
    public static final int SIZE_ARM_6 = 10;    //  6x27, dy=+1 (Line  5 ->  45..72)
    public static final int SIZE_HAND_12 = 11;  // 12x9,  dy=+1 (Line  8 ->  72..81)
    public static final int SIZE_HAND_9 = 12;   //  9x9,  dy=+1 (Line  8 ->  72..81)
    public static final int SIZE_HAND_6 = 13;   //  6x9,  dy=+1 (Line  8 ->  72..81)
    public static final int SIZE_LEG_12 = 14;   // 12x27, dy=+1 (Line  9 ->  81..108)
    public static final int SIZE_LEG_9 = 15;    //  9x27, dy=+1 (Line  9 ->  81..108)
    public static final int SIZE_LEG_6 = 16;    //  6x27, dy=+1 (Line  9 ->  81..108)
    public static final int SIZE_FOOT_12 = 17;  // 12x9,  dy=+1 (Line 12 -> 108..117)
    public static final int SIZE_FOOT_9 = 18;   //  9x9,  dy=+1 (Line 12 -> 108..117)
    public static final int SIZE_FOOT_6 = 19;   //  6x9,  dy=+1 (Line 12 -> 108..117)

    // Directional shading multipliers (encoded in top 2 bits of g on r=244/245)
    public static final int SHADE_PRIMARY = 0; // 1.00
    public static final int SHADE_SIDE = 1;    // 0.68
    public static final int SHADE_FAR = 2;     // 0.88

    public record SkinSlice(int offsetX, int uvId, int sizePreset, int shadeMode) {
    }

    public record PartBox(
        @NotNull BodyPart part,
        int x,
        int width,
        int startLine,
        int endLine,
        int hoverYSlot,
        int hoverSizeId,
        @NotNull List<SkinSlice> slices
    ) {
    }

    public enum ViewAngle {
        FRONT(0, "Front", "0 rad"),
        FRONT_LEFT(1, "Front-Left", "\u03C0/4 rad"),
        LEFT_SIDE(2, "Left Side", "\u03C0/2 rad"),
        BACK_LEFT(3, "Back-Left", "3\u03C0/4 rad"),
        BACK(4, "Back", "\u03C0 rad"),
        BACK_RIGHT(5, "Back-Right", "5\u03C0/4 rad"),
        RIGHT_SIDE(6, "Right Side", "3\u03C0/2 rad"),
        FRONT_RIGHT(7, "Front-Right", "7\u03C0/4 rad");

        private final int octant;
        private final String displayName;
        private final String radiansLabel;

        ViewAngle(int octant, @NotNull String displayName, @NotNull String radiansLabel) {
            this.octant = octant;
            this.displayName = displayName;
            this.radiansLabel = radiansLabel;
        }

        public int octant() {
            return octant;
        }

        public @NotNull String displayName() {
            return displayName;
        }

        public @NotNull String radiansLabel() {
            return radiansLabel;
        }
    }

    private static final List<PartBox>[] WIDE_LAYOUTS = buildAllLayouts(false);
    private static final List<PartBox>[] SLIM_LAYOUTS = buildAllLayouts(true);

    private BodyDollLayout() {
    }

    public static @NotNull ViewAngle resolveViewAngle(
        @Nullable Location viewerLocation,
        @Nullable Location targetLocation
    ) {
        if (viewerLocation == null || targetLocation == null) {
            return ViewAngle.FRONT;
        }
        double dx = viewerLocation.getX() - targetLocation.getX();
        double dz = viewerLocation.getZ() - targetLocation.getZ();
        if (dx * dx + dz * dz < 1.0e-6) {
            return ViewAngle.FRONT;
        }

        double yawRad = Math.toRadians(targetLocation.getYaw());
        double forwardX = -Math.sin(yawRad);
        double forwardZ = Math.cos(yawRad);
        double leftX = Math.cos(yawRad);
        double leftZ = Math.sin(yawRad);

        double forwardDot = dx * forwardX + dz * forwardZ;
        double leftDot = dx * leftX + dz * leftZ;

        double angle = Math.atan2(leftDot, forwardDot); // (-pi, pi]
        if (angle < 0.0) {
            angle += 2.0 * Math.PI;
        }
        int octant = (int) Math.floor((angle + Math.PI / 8.0) / (Math.PI / 4.0)) & 7;
        return ViewAngle.values()[octant];
    }

    public static @NotNull List<PartBox> partsFor(@NotNull ViewAngle angle, boolean slimArms) {
        return (slimArms ? SLIM_LAYOUTS : WIDE_LAYOUTS)[angle.octant()];
    }

    public static @NotNull List<PartBox> partsFor(@NotNull ViewAngle angle) {
        return WIDE_LAYOUTS[angle.octant()];
    }

    public static boolean isVisible(@NotNull ViewAngle angle, @NotNull BodyPart part) {
        for (PartBox box : WIDE_LAYOUTS[angle.octant()]) {
            if (box.part() == part) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<PartBox>[] buildAllLayouts(boolean slim) {
        List<PartBox>[] all = new List[8];
        all[ViewAngle.FRONT.octant()] = buildFrontLayout(slim);
        all[ViewAngle.FRONT_LEFT.octant()] = buildFrontLeftLayout(slim);
        all[ViewAngle.LEFT_SIDE.octant()] = buildLeftSideLayout();
        all[ViewAngle.BACK_LEFT.octant()] = buildBackLeftLayout(slim);
        all[ViewAngle.BACK.octant()] = buildBackLayout(slim);
        all[ViewAngle.BACK_RIGHT.octant()] = buildBackRightLayout(slim);
        all[ViewAngle.RIGHT_SIDE.octant()] = buildRightSideLayout();
        all[ViewAngle.FRONT_RIGHT.octant()] = buildFrontRightLayout(slim);
        return all;
    }

    // 0 rad — Front (11 visible parts; flush zero-gap silhouette; every texel exact 3x3 = 1:1)
    private static List<PartBox> buildFrontLayout(boolean slim) {
        int armW = slim ? 9 : 12;
        int armSize = slim ? SIZE_ARM_9 : SIZE_ARM_12;
        int handSize = slim ? SIZE_HAND_9 : SIZE_HAND_12;
        int armHover = slim ? HOVER_LIMB_9 : HOVER_LIMB_12;
        int handHover = slim ? HOVER_END_9 : HOVER_END_12;
        int rightArmX = -12 - armW;

        return List.of(
            single(BodyPart.HEAD, -12, 24, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_24, UV_HEAD_FRONT, SIZE_HEAD_24, SHADE_PRIMARY),

            single(BodyPart.RIGHT_ARM, rightArmX, armW, 5, 7, Y_SLOT_UPPER, armHover, UV_R_ARM_FRONT, armSize, SHADE_PRIMARY),
            single(BodyPart.CHEST, -12, 24, 5, 6, Y_SLOT_UPPER, HOVER_TORSO_24, UV_CHEST_FRONT, SIZE_CHEST_24, SHADE_PRIMARY),
            single(BodyPart.LEFT_ARM, 12, armW, 5, 7, Y_SLOT_UPPER, armHover, UV_L_ARM_FRONT, armSize, SHADE_PRIMARY),

            single(BodyPart.BELLY, -12, 24, 7, 8, Y_SLOT_BELLY, HOVER_TORSO_24, UV_BELLY_FRONT, SIZE_BELLY_24, SHADE_PRIMARY),
            single(BodyPart.RIGHT_HAND, rightArmX, armW, 8, 8, Y_SLOT_HAND, handHover, UV_R_ARM_FRONT, handSize, SHADE_PRIMARY),
            single(BodyPart.LEFT_HAND, 12, armW, 8, 8, Y_SLOT_HAND, handHover, UV_L_ARM_FRONT, handSize, SHADE_PRIMARY),

            single(BodyPart.RIGHT_LEG, -12, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_R_LEG_FRONT, SIZE_LEG_12, SHADE_PRIMARY),
            single(BodyPart.LEFT_LEG, 0, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_L_LEG_FRONT, SIZE_LEG_12, SHADE_PRIMARY),
            single(BodyPart.RIGHT_FOOT, -12, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_R_LEG_FRONT, SIZE_FOOT_12, SHADE_PRIMARY),
            single(BodyPart.LEFT_FOOT, 0, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_L_LEG_FRONT, SIZE_FOOT_12, SHADE_PRIMARY)
        );
    }

    // pi/4 rad — Front-Left 3/4 (11 visible parts; near arm covers torso side edge at x=+9..+15)
    private static List<PartBox> buildFrontLeftLayout(boolean slim) {
        int armFrontW = slim ? 9 : 12;
        int nearTotalW = armFrontW + 6;
        int armSize = slim ? SIZE_ARM_9 : SIZE_ARM_12;
        int handSize = slim ? SIZE_HAND_9 : SIZE_HAND_12;
        int farArmHover = slim ? HOVER_LIMB_9 : HOVER_LIMB_12;
        int farHandHover = slim ? HOVER_END_9 : HOVER_END_12;
        int nearArmHover = slim ? HOVER_LIMB_15 : HOVER_LIMB_18;
        int nearHandHover = slim ? HOVER_END_15 : HOVER_END_18;
        int farArmX = -15 - armFrontW;

        return List.of(
            dual(BodyPart.HEAD, -15, 30, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_30,
                new SkinSlice(0, UV_HEAD_FRONT, SIZE_HEAD_24, SHADE_PRIMARY),
                new SkinSlice(24, UV_HEAD_LEFT_FRONT, SIZE_HEAD_6, SHADE_SIDE)),

            single(BodyPart.RIGHT_ARM, farArmX, armFrontW, 5, 7, Y_SLOT_UPPER, farArmHover, UV_R_ARM_FRONT, armSize, SHADE_FAR),
            single(BodyPart.CHEST, -15, 24, 5, 6, Y_SLOT_UPPER, HOVER_TORSO_24, UV_CHEST_FRONT, SIZE_CHEST_24, SHADE_PRIMARY),
            dual(BodyPart.LEFT_ARM, 9, nearTotalW, 5, 7, Y_SLOT_UPPER, nearArmHover,
                new SkinSlice(0, UV_L_ARM_FRONT, armSize, SHADE_PRIMARY),
                new SkinSlice(armFrontW, UV_L_ARM_OUTER_FRONT, SIZE_ARM_6, SHADE_SIDE)),

            single(BodyPart.BELLY, -15, 24, 7, 8, Y_SLOT_BELLY, HOVER_TORSO_24, UV_BELLY_FRONT, SIZE_BELLY_24, SHADE_PRIMARY),
            single(BodyPart.RIGHT_HAND, farArmX, armFrontW, 8, 8, Y_SLOT_HAND, farHandHover, UV_R_ARM_FRONT, handSize, SHADE_FAR),
            dual(BodyPart.LEFT_HAND, 9, nearTotalW, 8, 8, Y_SLOT_HAND, nearHandHover,
                new SkinSlice(0, UV_L_ARM_FRONT, handSize, SHADE_PRIMARY),
                new SkinSlice(armFrontW, UV_L_ARM_OUTER_FRONT, SIZE_HAND_6, SHADE_SIDE)),

            single(BodyPart.RIGHT_LEG, -15, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_R_LEG_FRONT, SIZE_LEG_12, SHADE_FAR),
            dual(BodyPart.LEFT_LEG, -3, 18, 9, 11, Y_SLOT_LEG, HOVER_LIMB_18,
                new SkinSlice(0, UV_L_LEG_FRONT, SIZE_LEG_12, SHADE_PRIMARY),
                new SkinSlice(12, UV_L_LEG_OUTER_FRONT, SIZE_LEG_6, SHADE_SIDE)),
            single(BodyPart.RIGHT_FOOT, -15, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_R_LEG_FRONT, SIZE_FOOT_12, SHADE_FAR),
            dual(BodyPart.LEFT_FOOT, -3, 18, 12, 12, Y_SLOT_FOOT, HOVER_END_18,
                new SkinSlice(0, UV_L_LEG_FRONT, SIZE_FOOT_12, SHADE_PRIMARY),
                new SkinSlice(12, UV_L_LEG_OUTER_FRONT, SIZE_FOOT_6, SHADE_SIDE))
        );
    }

    // pi/2 rad — Left Side Profile (5 visible parts; flush zero-gap profile; every texel exact 3x3 = 1:1)
    private static List<PartBox> buildLeftSideLayout() {
        return List.of(
            single(BodyPart.HEAD, -12, 24, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_24, UV_HEAD_LEFT, SIZE_HEAD_24, SHADE_PRIMARY),
            single(BodyPart.LEFT_ARM, -6, 12, 5, 7, Y_SLOT_UPPER, HOVER_LIMB_12, UV_L_ARM_OUTER, SIZE_ARM_12, SHADE_PRIMARY),
            single(BodyPart.LEFT_HAND, -6, 12, 8, 8, Y_SLOT_HAND, HOVER_END_12, UV_L_ARM_OUTER, SIZE_HAND_12, SHADE_PRIMARY),
            single(BodyPart.LEFT_LEG, -6, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_L_LEG_OUTER, SIZE_LEG_12, SHADE_PRIMARY),
            single(BodyPart.LEFT_FOOT, -6, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_L_LEG_OUTER, SIZE_FOOT_12, SHADE_PRIMARY)
        );
    }

    // 3pi/4 rad — Back-Left 3/4 (10 visible parts; Chest & Belly hidden; near arm covers torso side edge at x=-15..-9)
    private static List<PartBox> buildBackLeftLayout(boolean slim) {
        int armBackW = slim ? 9 : 12;
        int nearTotalW = 6 + armBackW;
        int armSize = slim ? SIZE_ARM_9 : SIZE_ARM_12;
        int handSize = slim ? SIZE_HAND_9 : SIZE_HAND_12;
        int farArmHover = slim ? HOVER_LIMB_9 : HOVER_LIMB_12;
        int farHandHover = slim ? HOVER_END_9 : HOVER_END_12;
        int nearArmHover = slim ? HOVER_LIMB_15 : HOVER_LIMB_18;
        int nearHandHover = slim ? HOVER_END_15 : HOVER_END_18;
        int nearArmX = -9 - nearTotalW;

        return List.of(
            dual(BodyPart.HEAD, -15, 30, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_30,
                new SkinSlice(0, UV_HEAD_LEFT_BACK, SIZE_HEAD_6, SHADE_SIDE),
                new SkinSlice(6, UV_HEAD_BACK, SIZE_HEAD_24, SHADE_PRIMARY)),

            dual(BodyPart.LEFT_ARM, nearArmX, nearTotalW, 5, 7, Y_SLOT_UPPER, nearArmHover,
                new SkinSlice(0, UV_L_ARM_OUTER_BACK, SIZE_ARM_6, SHADE_SIDE),
                new SkinSlice(6, UV_L_ARM_BACK, armSize, SHADE_PRIMARY)),
            single(BodyPart.BACK, -9, 24, 5, 8, Y_SLOT_UPPER, HOVER_BACK_24, UV_BACK_REAR, SIZE_BACK_24, SHADE_PRIMARY),
            single(BodyPart.RIGHT_ARM, 15, armBackW, 5, 7, Y_SLOT_UPPER, farArmHover, UV_R_ARM_BACK, armSize, SHADE_FAR),

            dual(BodyPart.LEFT_HAND, nearArmX, nearTotalW, 8, 8, Y_SLOT_HAND, nearHandHover,
                new SkinSlice(0, UV_L_ARM_OUTER_BACK, SIZE_HAND_6, SHADE_SIDE),
                new SkinSlice(6, UV_L_ARM_BACK, handSize, SHADE_PRIMARY)),
            single(BodyPart.RIGHT_HAND, 15, armBackW, 8, 8, Y_SLOT_HAND, farHandHover, UV_R_ARM_BACK, handSize, SHADE_FAR),

            dual(BodyPart.LEFT_LEG, -15, 18, 9, 11, Y_SLOT_LEG, HOVER_LIMB_18,
                new SkinSlice(0, UV_L_LEG_OUTER_BACK, SIZE_LEG_6, SHADE_SIDE),
                new SkinSlice(6, UV_L_LEG_BACK, SIZE_LEG_12, SHADE_PRIMARY)),
            single(BodyPart.RIGHT_LEG, 3, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_R_LEG_BACK, SIZE_LEG_12, SHADE_FAR),
            dual(BodyPart.LEFT_FOOT, -15, 18, 12, 12, Y_SLOT_FOOT, HOVER_END_18,
                new SkinSlice(0, UV_L_LEG_OUTER_BACK, SIZE_FOOT_6, SHADE_SIDE),
                new SkinSlice(6, UV_L_LEG_BACK, SIZE_FOOT_12, SHADE_PRIMARY)),
            single(BodyPart.RIGHT_FOOT, 3, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_R_LEG_BACK, SIZE_FOOT_12, SHADE_FAR)
        );
    }

    // pi rad — Back (10 visible parts; Chest & Belly hidden; flush zero-gap silhouette; every texel exact 3x3 = 1:1)
    private static List<PartBox> buildBackLayout(boolean slim) {
        int armW = slim ? 9 : 12;
        int armSize = slim ? SIZE_ARM_9 : SIZE_ARM_12;
        int handSize = slim ? SIZE_HAND_9 : SIZE_HAND_12;
        int armHover = slim ? HOVER_LIMB_9 : HOVER_LIMB_12;
        int handHover = slim ? HOVER_END_9 : HOVER_END_12;
        int leftArmX = -12 - armW;

        return List.of(
            single(BodyPart.HEAD, -12, 24, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_24, UV_HEAD_BACK, SIZE_HEAD_24, SHADE_PRIMARY),

            single(BodyPart.LEFT_ARM, leftArmX, armW, 5, 7, Y_SLOT_UPPER, armHover, UV_L_ARM_BACK, armSize, SHADE_PRIMARY),
            single(BodyPart.BACK, -12, 24, 5, 8, Y_SLOT_UPPER, HOVER_BACK_24, UV_BACK_REAR, SIZE_BACK_24, SHADE_PRIMARY),
            single(BodyPart.RIGHT_ARM, 12, armW, 5, 7, Y_SLOT_UPPER, armHover, UV_R_ARM_BACK, armSize, SHADE_PRIMARY),

            single(BodyPart.LEFT_HAND, leftArmX, armW, 8, 8, Y_SLOT_HAND, handHover, UV_L_ARM_BACK, handSize, SHADE_PRIMARY),
            single(BodyPart.RIGHT_HAND, 12, armW, 8, 8, Y_SLOT_HAND, handHover, UV_R_ARM_BACK, handSize, SHADE_PRIMARY),

            single(BodyPart.LEFT_LEG, -12, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_L_LEG_BACK, SIZE_LEG_12, SHADE_PRIMARY),
            single(BodyPart.RIGHT_LEG, 0, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_R_LEG_BACK, SIZE_LEG_12, SHADE_PRIMARY),
            single(BodyPart.LEFT_FOOT, -12, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_L_LEG_BACK, SIZE_FOOT_12, SHADE_PRIMARY),
            single(BodyPart.RIGHT_FOOT, 0, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_R_LEG_BACK, SIZE_FOOT_12, SHADE_PRIMARY)
        );
    }

    // 5pi/4 rad — Back-Right 3/4 (exact mirror of 3pi/4; near arm covers torso side edge at x=+9..+15)
    private static List<PartBox> buildBackRightLayout(boolean slim) {
        int armBackW = slim ? 9 : 12;
        int nearTotalW = armBackW + 6;
        int armSize = slim ? SIZE_ARM_9 : SIZE_ARM_12;
        int handSize = slim ? SIZE_HAND_9 : SIZE_HAND_12;
        int farArmHover = slim ? HOVER_LIMB_9 : HOVER_LIMB_12;
        int farHandHover = slim ? HOVER_END_9 : HOVER_END_12;
        int nearArmHover = slim ? HOVER_LIMB_15 : HOVER_LIMB_18;
        int nearHandHover = slim ? HOVER_END_15 : HOVER_END_18;
        int farArmX = -15 - armBackW;

        return List.of(
            dual(BodyPart.HEAD, -15, 30, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_30,
                new SkinSlice(0, UV_HEAD_BACK, SIZE_HEAD_24, SHADE_PRIMARY),
                new SkinSlice(24, UV_HEAD_RIGHT_BACK, SIZE_HEAD_6, SHADE_SIDE)),

            single(BodyPart.LEFT_ARM, farArmX, armBackW, 5, 7, Y_SLOT_UPPER, farArmHover, UV_L_ARM_BACK, armSize, SHADE_FAR),
            single(BodyPart.BACK, -15, 24, 5, 8, Y_SLOT_UPPER, HOVER_BACK_24, UV_BACK_REAR, SIZE_BACK_24, SHADE_PRIMARY),
            dual(BodyPart.RIGHT_ARM, 9, nearTotalW, 5, 7, Y_SLOT_UPPER, nearArmHover,
                new SkinSlice(0, UV_R_ARM_BACK, armSize, SHADE_PRIMARY),
                new SkinSlice(armBackW, UV_R_ARM_OUTER_BACK, SIZE_ARM_6, SHADE_SIDE)),

            single(BodyPart.LEFT_HAND, farArmX, armBackW, 8, 8, Y_SLOT_HAND, farHandHover, UV_L_ARM_BACK, handSize, SHADE_FAR),
            dual(BodyPart.RIGHT_HAND, 9, nearTotalW, 8, 8, Y_SLOT_HAND, nearHandHover,
                new SkinSlice(0, UV_R_ARM_BACK, handSize, SHADE_PRIMARY),
                new SkinSlice(armBackW, UV_R_ARM_OUTER_BACK, SIZE_HAND_6, SHADE_SIDE)),

            single(BodyPart.LEFT_LEG, -15, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_L_LEG_BACK, SIZE_LEG_12, SHADE_FAR),
            dual(BodyPart.RIGHT_LEG, -3, 18, 9, 11, Y_SLOT_LEG, HOVER_LIMB_18,
                new SkinSlice(0, UV_R_LEG_BACK, SIZE_LEG_12, SHADE_PRIMARY),
                new SkinSlice(12, UV_R_LEG_OUTER_BACK, SIZE_LEG_6, SHADE_SIDE)),
            single(BodyPart.LEFT_FOOT, -15, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_L_LEG_BACK, SIZE_FOOT_12, SHADE_FAR),
            dual(BodyPart.RIGHT_FOOT, -3, 18, 12, 12, Y_SLOT_FOOT, HOVER_END_18,
                new SkinSlice(0, UV_R_LEG_BACK, SIZE_FOOT_12, SHADE_PRIMARY),
                new SkinSlice(12, UV_R_LEG_OUTER_BACK, SIZE_FOOT_6, SHADE_SIDE))
        );
    }

    // 3pi/2 rad — Right Side Profile (5 visible parts; flush zero-gap profile; every texel exact 3x3 = 1:1)
    private static List<PartBox> buildRightSideLayout() {
        return List.of(
            single(BodyPart.HEAD, -12, 24, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_24, UV_HEAD_RIGHT, SIZE_HEAD_24, SHADE_PRIMARY),
            single(BodyPart.RIGHT_ARM, -6, 12, 5, 7, Y_SLOT_UPPER, HOVER_LIMB_12, UV_R_ARM_OUTER, SIZE_ARM_12, SHADE_PRIMARY),
            single(BodyPart.RIGHT_HAND, -6, 12, 8, 8, Y_SLOT_HAND, HOVER_END_12, UV_R_ARM_OUTER, SIZE_HAND_12, SHADE_PRIMARY),
            single(BodyPart.RIGHT_LEG, -6, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_R_LEG_OUTER, SIZE_LEG_12, SHADE_PRIMARY),
            single(BodyPart.RIGHT_FOOT, -6, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_R_LEG_OUTER, SIZE_FOOT_12, SHADE_PRIMARY)
        );
    }

    // 7pi/4 rad — Front-Right 3/4 (exact mirror of pi/4; near arm covers torso side edge at x=-15..-9)
    private static List<PartBox> buildFrontRightLayout(boolean slim) {
        int armFrontW = slim ? 9 : 12;
        int nearTotalW = 6 + armFrontW;
        int armSize = slim ? SIZE_ARM_9 : SIZE_ARM_12;
        int handSize = slim ? SIZE_HAND_9 : SIZE_HAND_12;
        int farArmHover = slim ? HOVER_LIMB_9 : HOVER_LIMB_12;
        int farHandHover = slim ? HOVER_END_9 : HOVER_END_12;
        int nearArmHover = slim ? HOVER_LIMB_15 : HOVER_LIMB_18;
        int nearHandHover = slim ? HOVER_END_15 : HOVER_END_18;
        int nearArmX = -9 - nearTotalW;

        return List.of(
            dual(BodyPart.HEAD, -15, 30, 2, 4, Y_SLOT_HEAD, HOVER_HEAD_30,
                new SkinSlice(0, UV_HEAD_RIGHT_FRONT, SIZE_HEAD_6, SHADE_SIDE),
                new SkinSlice(6, UV_HEAD_FRONT, SIZE_HEAD_24, SHADE_PRIMARY)),

            dual(BodyPart.RIGHT_ARM, nearArmX, nearTotalW, 5, 7, Y_SLOT_UPPER, nearArmHover,
                new SkinSlice(0, UV_R_ARM_OUTER_FRONT, SIZE_ARM_6, SHADE_SIDE),
                new SkinSlice(6, UV_R_ARM_FRONT, armSize, SHADE_PRIMARY)),
            single(BodyPart.CHEST, -9, 24, 5, 6, Y_SLOT_UPPER, HOVER_TORSO_24, UV_CHEST_FRONT, SIZE_CHEST_24, SHADE_PRIMARY),
            single(BodyPart.LEFT_ARM, 15, armFrontW, 5, 7, Y_SLOT_UPPER, farArmHover, UV_L_ARM_FRONT, armSize, SHADE_FAR),

            single(BodyPart.BELLY, -9, 24, 7, 8, Y_SLOT_BELLY, HOVER_TORSO_24, UV_BELLY_FRONT, SIZE_BELLY_24, SHADE_PRIMARY),
            dual(BodyPart.RIGHT_HAND, nearArmX, nearTotalW, 8, 8, Y_SLOT_HAND, nearHandHover,
                new SkinSlice(0, UV_R_ARM_OUTER_FRONT, SIZE_HAND_6, SHADE_SIDE),
                new SkinSlice(6, UV_R_ARM_FRONT, handSize, SHADE_PRIMARY)),
            single(BodyPart.LEFT_HAND, 15, armFrontW, 8, 8, Y_SLOT_HAND, farHandHover, UV_L_ARM_FRONT, handSize, SHADE_FAR),

            dual(BodyPart.RIGHT_LEG, -15, 18, 9, 11, Y_SLOT_LEG, HOVER_LIMB_18,
                new SkinSlice(0, UV_R_LEG_OUTER_FRONT, SIZE_LEG_6, SHADE_SIDE),
                new SkinSlice(6, UV_R_LEG_FRONT, SIZE_LEG_12, SHADE_PRIMARY)),
            single(BodyPart.LEFT_LEG, 3, 12, 9, 11, Y_SLOT_LEG, HOVER_LIMB_12, UV_L_LEG_FRONT, SIZE_LEG_12, SHADE_FAR),
            dual(BodyPart.RIGHT_FOOT, -15, 18, 12, 12, Y_SLOT_FOOT, HOVER_END_18,
                new SkinSlice(0, UV_R_LEG_OUTER_FRONT, SIZE_FOOT_6, SHADE_SIDE),
                new SkinSlice(6, UV_R_LEG_FRONT, SIZE_FOOT_12, SHADE_PRIMARY)),
            single(BodyPart.LEFT_FOOT, 3, 12, 12, 12, Y_SLOT_FOOT, HOVER_END_12, UV_L_LEG_FRONT, SIZE_FOOT_12, SHADE_FAR)
        );
    }

    private static PartBox single(
        BodyPart part, int x, int width, int startLine, int endLine,
        int hoverYSlot, int hoverSizeId, int uvId, int sizePreset, int shadeMode
    ) {
        return new PartBox(
            part, x, width, startLine, endLine, hoverYSlot, hoverSizeId,
            List.of(new SkinSlice(0, uvId, sizePreset, shadeMode))
        );
    }

    private static PartBox dual(
        BodyPart part, int x, int width, int startLine, int endLine,
        int hoverYSlot, int hoverSizeId, SkinSlice leftSlice, SkinSlice rightSlice
    ) {
        return new PartBox(
            part, x, width, startLine, endLine, hoverYSlot, hoverSizeId,
            List.of(leftSlice, rightSlice)
        );
    }
}
