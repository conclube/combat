package com.example.combat.action;

import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ConditionManager;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.core.NonNullList;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import static com.example.combat.pack.ReceiptGuiContributor.*;

/**
 * Displays a full-screen custom-glyph, multi-line Combat Receipt Statement inside a 54-slot
 * container GUI using container-title bitmap glyphs and {@code assets/minecraft/shaders/core/text.vsh}
 * vertical-offset positioning.
 *
 * <p>While open, the client receives a visual-only empty slot packet (never modifying the server-side
 * inventory) so player hotbar/inventory items and hover tooltips cannot overlap the receipt.
 * Clicking anywhere or pressing ESC/E dismisses the receipt and immediately resyncs the player's
 * real inventory.</p>
 */
public final class PunchReceiptGui implements Listener {

    private static final int CONTAINER_SIZE = 54;
    private static final int HEAD_ADVANCE = 8;
    private static final int CARD_INNER_LEFT_X = INTERIOR_LEFT_X + 8;   // -20
    private static final int CARD_INNER_RIGHT_X = INTERIOR_RIGHT_X - 8; // +180
    private static final int TRACK_PIP_GAP = 2;

    private static final String[] STAGE_NAMES = {
        "Uninjured",
        "Sore",
        "Bruised",
        "Strained",
        "Injured",
        "Disabled"
    };

    public record PunchReceipt(
        int turnNumber,
        @NotNull String attackerName,
        @NotNull Component attackerHead,
        @NotNull String targetName,
        @NotNull Component targetHead,
        @NotNull BodyPart bodyPart,
        int attackD20,
        int attackDc,
        boolean hit,
        int injuryD10First,
        int injuryD10Second,
        int injuryDc,
        boolean injuryTriggered,
        @Nullable ConditionManager.BodyInjuryPromotion injuryPromotion,
        int finalStageNumber
    ) {
        public int injuryTotal() {
            return injuryD10First + injuryD10Second;
        }
    }

    private final JavaPlugin plugin;

    public PunchReceiptGui(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(@NotNull Player viewer, @NotNull PunchReceipt receipt) {
        open(viewer, receipt, null);
    }

    public void open(
        @NotNull Player viewer,
        @NotNull PunchReceipt receipt,
        @Nullable Runnable onClose
    ) {
        if (!viewer.isOnline()) {
            return;
        }

        Component title = buildReceiptTitle(receipt);
        ReceiptHolder holder = new ReceiptHolder(onClose);
        Inventory inventory = Bukkit.createInventory(holder, CONTAINER_SIZE, title);
        holder.bind(inventory);

        viewer.openInventory(inventory);
        sendEmptyClientSlotOverlay(viewer);
    }

    public void closeIfOpen(@NotNull Player viewer) {
        if (viewer.isOnline() && viewer.getOpenInventory().getTopInventory().getHolder() instanceof ReceiptHolder holder) {
            holder.consumeOnClose();
            viewer.closeInventory();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(@NotNull InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof ReceiptHolder)) {
            return;
        }
        event.setCancelled(true);
        if (event.getWhoClicked() instanceof Player player) {
            Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(@NotNull InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof ReceiptHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(@NotNull InventoryCloseEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof ReceiptHolder holder)) {
            return;
        }
        Runnable onClose = holder.consumeOnClose();
        if (event.getPlayer() instanceof Player player && player.isOnline()) {
            player.updateInventory();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.updateInventory();
                    if (onClose != null) {
                        onClose.run();
                    }
                }
            });
        }
    }

    private static void sendEmptyClientSlotOverlay(@NotNull Player viewer) {
        if (!(viewer instanceof CraftPlayer craftPlayer)) {
            return;
        }
        ServerPlayer handle = craftPlayer.getHandle();
        AbstractContainerMenu menu = handle.containerMenu;
        int slotCount = menu.slots.size();
        NonNullList<ItemStack> emptySlots = NonNullList.withSize(slotCount, ItemStack.EMPTY);
        handle.connection.send(new ClientboundContainerSetContentPacket(
            menu.containerId,
            menu.incrementStateId(),
            emptySlots,
            ItemStack.EMPTY
        ));
    }

    public static @NotNull Component buildReceiptTitle(@NotNull PunchReceipt receipt) {
        TitleCanvas canvas = new TitleCanvas();

        // 1. Base 248x236 serrated aged-parchment receipt card (covers entire 176x222 chest + margins)
        canvas.drawRawBitmap(PANEL_OFFSET_X, PANEL_GLYPH, PANEL_WIDTH);

        // 2. Header Banner (dark obsidian-gold band: dy = -6 .. +22)
        drawHeader(canvas, receipt);

        // 3. Combatants & Target Body Part (dy = +26 .. +49)
        drawCombatantsSection(canvas, receipt);
        canvas.drawDivider(47, DIVIDER_DOTTED_GLYPH); // visual y = +51..+53

        // 4. Section 1: Attack Roll (1d20 vs DC 10)
        drawAttackSection(canvas, receipt);
        canvas.drawDivider(78, DIVIDER_DOTTED_GLYPH); // visual y = +82..+84

        // 5. Section 2: Injury Roll (2d10 vs DC 10) OR Miss Statement
        if (receipt.hit()) {
            drawInjuryRollSection(canvas, receipt);
        } else {
            drawMissSection(canvas, receipt);
        }
        canvas.drawDivider(132, DIVIDER_DOUBLE_GLYPH); // visual y = +136..+138

        // 6. Section 3: Dark Obsidian Outcome & 5-Stage Body Injury Track Card (dy = +143 .. +194)
        drawOutcomeCardSection(canvas, receipt);

        // 7. Footer Band (dy = +200 .. +215)
        canvas.drawCenteredText(205, "Click anywhere or press ESC to continue", PALETTE_FOOTER_MUTED, false);

        return canvas.build();
    }

    private static void drawHeader(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        String title = "COMBAT RECEIPT";
        int titleW = measureWidth(title, true);
        int gap = 5;
        int totalW = FIST_WIDTH + gap + titleW;
        int startX = PANEL_CENTER_X - totalW / 2;

        canvas.drawBitmap(startX, -1, FIST_GLYPH, FIST_WIDTH, PALETTE_SPRITE);
        canvas.drawText(startX + FIST_WIDTH + gap, -1, title, PALETTE_HEADER_GOLD, true);

        String subtitle = "PUNCH ACTION  |  TURN #" + receipt.turnNumber();
        canvas.drawCenteredText(11, subtitle, PALETTE_HEADER_CREAM, false);
    }

    private static void drawCombatantsSection(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        String attacker = truncate(receipt.attackerName(), 12);
        String target = truncate(receipt.targetName(), 12);

        int attackerW = measureWidth(attacker, true);
        int targetW = measureWidth(target, true);
        int headGap = 3;
        int arrowGap = 6;
        int totalW = HEAD_ADVANCE + headGap + attackerW + arrowGap + ARROW_WIDTH + arrowGap + HEAD_ADVANCE + headGap + targetW;
        int x = PANEL_CENTER_X - totalW / 2;

        canvas.drawHead(x, 28, receipt.attackerHead());
        x += HEAD_ADVANCE + headGap;
        canvas.drawText(x, 28, attacker, PALETTE_INK_DARK, true);
        x += attackerW + arrowGap;
        canvas.drawBitmap(x, 28, ARROW_GLYPH, ARROW_WIDTH, PALETTE_SPRITE);
        x += ARROW_WIDTH + arrowGap;
        canvas.drawHead(x, 28, receipt.targetHead());
        x += HEAD_ADVANCE + headGap;
        canvas.drawText(x, 28, target, PALETTE_INK_DARK, true);

        // Target Body Part itemized line
        drawItemizedRow(
            canvas,
            40,
            null,
            0,
            "Target Body Part",
            PALETTE_INK_MUTED,
            false,
            receipt.bodyPart().displayName(),
            PALETTE_BODY_PART,
            true
        );
    }

    private static void drawAttackSection(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        canvas.drawText(INTERIOR_LEFT_X, 57, "ATTACK ROLL", PALETTE_INK_MUTED, true);
        canvas.drawRightText(INTERIOR_RIGHT_X, 57, "DC " + receipt.attackDc(), PALETTE_INK_MUTED, false);

        String badge;
        int badgePalette;
        if (receipt.attackD20() == 20) {
            badge = "CRIT HIT";
            badgePalette = PALETTE_CRIT_GOLD;
        } else if (receipt.hit()) {
            badge = "HIT";
            badgePalette = PALETTE_HIT_GREEN;
        } else if (receipt.attackD20() == 1) {
            badge = "CRIT MISS";
            badgePalette = PALETTE_MISS_RED;
        } else {
            badge = "MISS";
            badgePalette = PALETTE_MISS_RED;
        }

        String rollPart = receipt.attackD20() + "  ";
        int rollW = measureWidth(rollPart, true);
        int badgeW = measureWidth(badge, true);
        int rightTotalW = rollW + badgeW;

        int leftX = INTERIOR_LEFT_X;
        canvas.drawBitmap(leftX, 69, D20_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
        int labelX = leftX + ICON_WIDTH + 4;
        String label = "1d20 Roll";
        canvas.drawText(labelX, 69, label, PALETTE_INK_DARK, false);
        int labelEndX = labelX + measureWidth(label, false);

        int rightStartX = INTERIOR_RIGHT_X - rightTotalW;
        drawDotLeader(canvas, 69, labelEndX + 4, rightStartX - 4);
        canvas.drawText(rightStartX, 69, rollPart, PALETTE_INK_DARK, true);
        canvas.drawText(rightStartX + rollW, 69, badge, badgePalette, true);
    }

    private static void drawInjuryRollSection(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        canvas.drawText(INTERIOR_LEFT_X, 88, "INJURY ROLL (2d10)", PALETTE_INK_MUTED, true);
        canvas.drawRightText(INTERIOR_RIGHT_X, 88, "DC " + receipt.injuryDc(), PALETTE_INK_MUTED, false);

        drawItemizedRow(
            canvas,
            100,
            D10_GLYPH,
            ICON_WIDTH,
            "First d10",
            PALETTE_INK_DARK,
            false,
            String.valueOf(receipt.injuryD10First()),
            PALETTE_INK_DARK,
            true
        );

        drawItemizedRow(
            canvas,
            111,
            D10_GLYPH,
            ICON_WIDTH,
            "Second d10",
            PALETTE_INK_DARK,
            false,
            String.valueOf(receipt.injuryD10Second()),
            PALETTE_INK_DARK,
            true
        );

        String sumPart = receipt.injuryD10First() + " + " + receipt.injuryD10Second() + " = " + receipt.injuryTotal() + "  ";
        String verdict = receipt.injuryTriggered() ? "INJURY" : "RESISTED";
        int verdictPalette = receipt.injuryTriggered() ? PALETTE_MISS_RED : PALETTE_RESIST_BLUE;

        int sumW = measureWidth(sumPart, false);
        int verdictW = measureWidth(verdict, true);
        int rightStartX = INTERIOR_RIGHT_X - (sumW + verdictW);

        String totalLabel = "Total Impact";
        canvas.drawText(INTERIOR_LEFT_X, 123, totalLabel, PALETTE_INK_DARK, true);
        int labelEndX = INTERIOR_LEFT_X + measureWidth(totalLabel, true);

        drawDotLeader(canvas, 123, labelEndX + 4, rightStartX - 4);
        canvas.drawText(rightStartX, 123, sumPart, PALETTE_INK_DARK, false);
        canvas.drawText(rightStartX + sumW, 123, verdict, verdictPalette, true);
    }

    private static void drawMissSection(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        String headline = receipt.attackD20() == 1 ? "CRITICAL MISS" : "ATTACK MISSED";
        int headlineW = measureWidth(headline, true);
        int totalW = ICON_WIDTH + 5 + headlineW;
        int startX = PANEL_CENTER_X - totalW / 2;

        canvas.drawBitmap(startX, 96, MISS_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
        canvas.drawText(startX + ICON_WIDTH + 5, 96, headline, PALETTE_MISS_RED, true);

        canvas.drawCenteredText(
            110,
            "Rolled " + receipt.attackD20() + " against DC " + receipt.attackDc() + ".",
            PALETTE_INK_MUTED,
            false
        );
        canvas.drawCenteredText(
            121,
            "2d10 injury roll was not triggered.",
            PALETTE_INK_MUTED,
            false
        );
    }

    private static void drawOutcomeCardSection(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        // Dark obsidian inset card (216x52, ascent 7 -> top at dy = +143..+194)
        canvas.drawBitmap(INTERIOR_LEFT_X, 143, OUTCOME_CARD_GLYPH, OUTCOME_CARD_WIDTH, PALETTE_SPRITE);

        // Card Header Row (dy = +148)
        canvas.drawText(CARD_INNER_LEFT_X, 148, "OUTCOME", PALETTE_CARD_MUTED, true);
        String statusBadge;
        int statusPalette;
        if (!receipt.hit()) {
            statusBadge = "MISSED";
            statusPalette = PALETTE_CARD_MUTED;
        } else if (!receipt.injuryTriggered() || receipt.injuryPromotion() == null) {
            statusBadge = "NO INJURY";
            statusPalette = PALETTE_CARD_BLUE;
        } else {
            switch (receipt.injuryPromotion().status()) {
                case ADDED -> {
                    statusBadge = "INJURY ADDED";
                    statusPalette = PALETTE_CARD_RED;
                }
                case PROMOTED -> {
                    statusBadge = "PROMOTED";
                    statusPalette = PALETTE_CARD_RED;
                }
                case ALREADY_MAX -> {
                    statusBadge = "MAX STAGE";
                    statusPalette = PALETTE_CARD_GOLD;
                }
                default -> {
                    statusBadge = "UPDATED";
                    statusPalette = PALETTE_CARD_WHITE;
                }
            }
        }
        canvas.drawRightText(CARD_INNER_RIGHT_X, 148, statusBadge, statusPalette, true);

        // Card Primary Result Line (dy = +160)
        drawOutcomeHeadline(canvas, receipt);

        // 5-Stage Body Injury Track Progress Bar (dy = +172 -> visual y = +173..+178)
        int totalTrackW = 5 * TRACK_PIP_WIDTH + 4 * TRACK_PIP_GAP; // 198px centered on +80
        int pipX = PANEL_CENTER_X - totalTrackW / 2;
        int stage = Math.clamp(receipt.finalStageNumber(), 0, 5);
        for (int s = 1; s <= 5; s++) {
            if (s <= stage) {
                boolean newlyReached = receipt.injuryTriggered() && s == stage;
                String pipGlyph = newlyReached ? TRACK_PIP_ACTIVE_GLYPH : TRACK_PIP_FILL_GLYPH;
                canvas.drawBitmap(pipX, 172, pipGlyph, TRACK_PIP_WIDTH, stagePipPalette(s));
            } else {
                canvas.drawBitmap(pipX, 172, TRACK_PIP_EMPTY_GLYPH, TRACK_PIP_WIDTH, PALETTE_SPRITE);
            }
            pipX += TRACK_PIP_WIDTH + TRACK_PIP_GAP;
        }

        // Track Stage Caption (dy = +182)
        String stageName = STAGE_NAMES[stage];
        String prefix = receipt.bodyPart().displayName() + " Track: " + stage + "/5 (";
        String suffix = ")";
        int prefixW = measureWidth(prefix, false);
        int stageW = measureWidth(stageName, stage > 0);
        int suffixW = measureWidth(suffix, false);
        int capX = PANEL_CENTER_X - (prefixW + stageW + suffixW) / 2;

        canvas.drawText(capX, 182, prefix, PALETTE_CARD_MUTED, false);
        canvas.drawText(
            capX + prefixW,
            182,
            stageName,
            stage > 0 ? stageTextPalette(stage) : PALETTE_CARD_MUTED,
            stage > 0
        );
        canvas.drawText(capX + prefixW + stageW, 182, suffix, PALETTE_CARD_MUTED, false);
    }

    private static void drawOutcomeHeadline(@NotNull TitleCanvas canvas, @NotNull PunchReceipt receipt) {
        if (!receipt.hit()) {
            String msg = truncate(receipt.targetName(), 14) + " avoided the punch";
            int totalW = ICON_WIDTH + 4 + measureWidth(msg, false);
            int x = PANEL_CENTER_X - totalW / 2;
            canvas.drawBitmap(x, 160, MISS_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
            canvas.drawText(x + ICON_WIDTH + 4, 160, msg, PALETTE_CARD_WHITE, false);
            return;
        }

        if (!receipt.injuryTriggered() || receipt.injuryPromotion() == null) {
            String msg = "Strike glanced off " + receipt.bodyPart().inlineName();
            int totalW = ICON_WIDTH + 4 + measureWidth(msg, false);
            int x = PANEL_CENTER_X - totalW / 2;
            canvas.drawBitmap(x, 160, SHIELD_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
            canvas.drawText(x + ICON_WIDTH + 4, 160, msg, PALETTE_CARD_BLUE, false);
            return;
        }

        ConditionManager.BodyInjuryPromotion promo = receipt.injuryPromotion();
        switch (promo.status()) {
            case ADDED -> {
                String lead = "Added ";
                String cond = promo.current().displayName();
                int leadW = measureWidth(lead, false);
                int condW = measureWidth(cond, true);
                int totalW = ICON_WIDTH + 4 + leadW + condW;
                int x = PANEL_CENTER_X - totalW / 2;
                canvas.drawBitmap(x, 160, INJURY_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
                canvas.drawText(x + ICON_WIDTH + 4, 160, lead, PALETTE_CARD_WHITE, false);
                canvas.drawText(x + ICON_WIDTH + 4 + leadW, 160, cond, stageTextPalette(promo.stageNumber()), true);
            }
            case PROMOTED -> {
                int prevStage = Math.max(1, promo.stageNumber() - 1);
                String prevLabel = STAGE_NAMES[prevStage];
                String nextFull = promo.current().displayName();
                int gap = 4;
                int prevW = measureWidth(prevLabel, true);
                int nextW = measureWidth(nextFull, true);
                int totalW = ICON_WIDTH + gap + prevW + gap + ARROW_WIDTH + gap + nextW;

                // Keep cleanly within the 200px card interior even for long stage + body-part names
                if (totalW > 198) {
                    nextFull = STAGE_NAMES[promo.stageNumber()];
                    nextW = measureWidth(nextFull, true);
                    totalW = ICON_WIDTH + gap + prevW + gap + ARROW_WIDTH + gap + nextW;
                }

                int x = PANEL_CENTER_X - totalW / 2;
                canvas.drawBitmap(x, 160, INJURY_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
                x += ICON_WIDTH + gap;
                canvas.drawText(x, 160, prevLabel, stageTextPalette(prevStage), true);
                x += prevW + gap;
                canvas.drawBitmap(x, 160, ARROW_GLYPH, ARROW_WIDTH, PALETTE_SPRITE);
                x += ARROW_WIDTH + gap;
                canvas.drawText(x, 160, nextFull, stageTextPalette(promo.stageNumber()), true);
            }
            case ALREADY_MAX -> {
                String lead = "Already ";
                String cond = promo.current().displayName();
                int leadW = measureWidth(lead, false);
                int condW = measureWidth(cond, true);
                int totalW = ICON_WIDTH + 4 + leadW + condW;
                int x = PANEL_CENTER_X - totalW / 2;
                canvas.drawBitmap(x, 160, INJURY_GLYPH, ICON_WIDTH, PALETTE_SPRITE);
                canvas.drawText(x + ICON_WIDTH + 4, 160, lead, PALETTE_CARD_MUTED, false);
                canvas.drawText(x + ICON_WIDTH + 4 + leadW, 160, cond, stageTextPalette(5), true);
            }
        }
    }

    private static void drawItemizedRow(
        @NotNull TitleCanvas canvas,
        int dy,
        @Nullable String iconGlyph,
        int iconWidth,
        @NotNull String leftLabel,
        int leftPalette,
        boolean leftBold,
        @NotNull String rightValue,
        int rightPalette,
        boolean rightBold
    ) {
        int x = INTERIOR_LEFT_X;
        if (iconGlyph != null && iconWidth > 0) {
            canvas.drawBitmap(x, dy, iconGlyph, iconWidth, PALETTE_SPRITE);
            x += iconWidth + 4;
        }
        canvas.drawText(x, dy, leftLabel, leftPalette, leftBold);
        int leftEndX = x + measureWidth(leftLabel, leftBold);

        int rightW = measureWidth(rightValue, rightBold);
        int rightStartX = INTERIOR_RIGHT_X - rightW;
        drawDotLeader(canvas, dy, leftEndX + 4, rightStartX - 4);
        canvas.drawText(rightStartX, dy, rightValue, rightPalette, rightBold);
    }

    private static void drawDotLeader(@NotNull TitleCanvas canvas, int dy, int startX, int endX) {
        int available = endX - startX;
        if (available < 8) {
            return;
        }
        // Each "." advances 2px; ". " advances 6px -> clean evenly spaced receipt dots
        int dotCount = available / 6;
        if (dotCount <= 0) {
            return;
        }
        StringBuilder dots = new StringBuilder(dotCount * 2);
        for (int i = 0; i < dotCount; i++) {
            if (i > 0) {
                dots.append(' ');
            }
            dots.append('.');
        }
        int dotsW = measureWidth(dots.toString(), false);
        int centeredX = startX + (available - dotsW) / 2;
        canvas.drawText(centeredX, dy, dots.toString(), PALETTE_INK_DOTS, false);
    }

    private static int measureWidth(@NotNull String text, boolean bold) {
        return TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
    }

    private static @NotNull String truncate(@NotNull String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, Math.max(1, maxChars - 2)) + "..";
    }

    private static final class ReceiptHolder implements InventoryHolder {
        private Inventory inventory;
        private @Nullable Runnable onClose;

        ReceiptHolder(@Nullable Runnable onClose) {
            this.onClose = onClose;
        }

        void bind(@NotNull Inventory inventory) {
            this.inventory = inventory;
        }

        @Nullable Runnable consumeOnClose() {
            Runnable callback = this.onClose;
            this.onClose = null;
            return callback;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /**
     * Zero-net-width cursor builder for multi-line container GUI titles. Every draw call moves
     * horizontally to {@code x}, renders the glyph/text/head with its shader-encoded vertical
     * offset {@code dy} and palette index, and returns the cursor cleanly back to {@code 0}.
     */
    private static final class TitleCanvas {
        private final TextComponent.Builder builder = Component.text();

        void drawRawBitmap(int x, @NotNull String glyph, int bitmapWidth) {
            int advance = bitmapWidth + 1;
            Component comp = Component.text(glyph, NamedTextColor.WHITE)
                .font(RECEIPT_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, advance, comp);
        }

        void drawBitmap(int x, int dy, @NotNull String glyph, int bitmapWidth, int paletteIndex) {
            int advance = bitmapWidth + 1;
            Component comp = Component.text(glyph, ReceiptGuiContributor.encodeGuiColor(dy, paletteIndex))
                .font(RECEIPT_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, advance, comp);
        }

        void drawDivider(int dy, @NotNull String dividerGlyph) {
            drawBitmap(INTERIOR_LEFT_X, dy, dividerGlyph, DIVIDER_WIDTH, PALETTE_SPRITE);
        }

        void drawHead(int x, int dy, @NotNull Component headComponent) {
            Component positioned = headComponent
                .color(ReceiptGuiContributor.encodeGuiColor(dy, PALETTE_SPRITE))
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, HEAD_ADVANCE, positioned);
        }

        void drawText(int x, int dy, @NotNull String text, int paletteIndex, boolean bold) {
            if (text.isEmpty()) {
                return;
            }
            TextColor color = ReceiptGuiContributor.encodeGuiColor(dy, paletteIndex);
            if (!bold || text.indexOf(' ') < 0) {
                int advance = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
                Component comp = Component.text(text, color)
                    .font(TurnQueueHudContributor.DEFAULT_FONT)
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, bold)
                    .decoration(TextDecoration.ITALIC, false);
                appendZeroNet(x, advance, comp);
                return;
            }

            // Split bold multi-word strings on spaces using exact 4px combat:space advances so
            // vanilla's 0.5px SpaceGlyph bold offset never introduces sub-pixel alignment drift.
            int cursor = x;
            int idx = 0;
            while (idx < text.length()) {
                if (text.charAt(idx) == ' ') {
                    cursor += 4;
                    idx++;
                    continue;
                }
                int nextSpace = text.indexOf(' ', idx);
                String word = nextSpace < 0 ? text.substring(idx) : text.substring(idx, nextSpace);
                int wordAdvance = TurnQueueHudContributor.measureDefaultTextWidth(word, true);
                Component wordComp = Component.text(word, color)
                    .font(TurnQueueHudContributor.DEFAULT_FONT)
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, true)
                    .decoration(TextDecoration.ITALIC, false);
                appendZeroNet(cursor, wordAdvance, wordComp);
                cursor += wordAdvance;
                idx = nextSpace < 0 ? text.length() : nextSpace;
            }
        }

        void drawRightText(int rightX, int dy, @NotNull String text, int paletteIndex, boolean bold) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            drawText(rightX - width, dy, text, paletteIndex, bold);
        }

        void drawCenteredText(int dy, @NotNull String text, int paletteIndex, boolean bold) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            drawText(PANEL_CENTER_X - width / 2, dy, text, paletteIndex, bold);
        }

        private void appendZeroNet(int x, int advance, @NotNull Component content) {
            if (x != 0) {
                builder.append(TurnQueueHudContributor.space(x));
            }
            builder.append(content);
            int returnShift = -(x + advance);
            if (returnShift != 0) {
                builder.append(TurnQueueHudContributor.space(returnShift));
            }
        }

        @NotNull Component build() {
            return builder.build();
        }
    }
}
