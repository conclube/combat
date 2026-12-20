package com.example.combat.action;

import com.example.combat.pack.CombatLogGuiContributor;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import com.example.combat.session.BorderColorPalette;
import com.example.combat.session.CombatLog;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static com.example.combat.pack.CombatLogGuiContributor.*;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_BODY_PART;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_BLUE;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_GOLD;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_GREEN;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_MUTED;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_RED;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_WHITE;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CRIT_GOLD;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_HIT_GREEN;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_INK_MUTED;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_MISS_RED;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_RESIST_BLUE;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_SPRITE;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_STAGE_BRUISED;

/**
 * Paginated Chronological Combat Log rendered inside a native Paper {@link Dialog} with a
 * Forged Obsidian &amp; Burnished Bronze tactical chronicle UI. Displays {@code 14} entries per
 * page ({@code 14px} each) with seamless {@code 288x14} hover tooltips (including a {@code 320px}
 * 1:1 vanilla chat-preview footer for emotes), clickable {@code Combat zone merged #<id>} archive
 * portals with recursive back navigation, and beveled gunmetal-brass pagination controls.
 */
@SuppressWarnings("UnstableApiUsage")
public final class CombatLogGui implements Listener {

    public static final int ENTRIES_PER_PAGE = CombatLogGuiContributor.ENTRIES_PER_PAGE; // 14

    private static final Key LOG_CLICK_KEY = Key.key("combat", "combat_log_click");
    private static final Duration SESSION_LIFETIME = Duration.ofMinutes(15);
    private static final int DIALOG_BODY_WIDTH = 330; // inner FocusableTextWidget width = 322 > 314px row
    private static final int HEAD_ADVANCE = 8;
    private static final int BORDERED_HEAD_WIDTH = 10; // 10x10 4-corner gradient border around 8x8 head
    private static final int CONTENT_LEFT_X = INTERIOR_LEFT_X + 5;      // 16 (clears 2px left accent rail)
    private static final int CONTENT_RIGHT_X = INTERIOR_RIGHT_X - 4;    // 295
    private static final int PREV_BTN_X = INTERIOR_LEFT_X;              // 11..63 (top header bar)
    private static final int NEXT_BTN_X = INTERIOR_RIGHT_X - BTN_WIDTH; // 247..299 (top header bar)

    // Exact mapping of each 14px entry slot r (0..13, panelY = 43 + 14*r) onto its unique 9px Dialog line
    // and sub-line pixel offset in [-4..+4]: offset = (43 + 14*r) - (dialogLine * 9 + 4)
    private static final int[] ENTRY_DIALOG_LINES = new int[ENTRIES_PER_PAGE];
    private static final int[] ENTRY_LINE_OFFSETS = new int[ENTRIES_PER_PAGE];
    private static final int[] LINE_TO_ENTRY = new int[DIALOG_LINES];

    static {
        java.util.Arrays.fill(LINE_TO_ENTRY, -1);
        for (int r = 0; r < ENTRIES_PER_PAGE; r++) {
            int rowTopPanelY = LIST_TOP_PANEL_Y + r * ENTRY_HEIGHT;
            int line = Math.round((rowTopPanelY - 4) / 9.0f);
            int offset = rowTopPanelY - (line * 9 + 4);
            ENTRY_DIALOG_LINES[r] = line;
            ENTRY_LINE_OFFSETS[r] = offset;
            LINE_TO_ENTRY[line] = r;
        }
    }

    private final Map<UUID, OpenLogView> openViews = new HashMap<>();

    public CombatLogGui(@NotNull JavaPlugin ignoredPlugin) {
    }

    public void open(
        @NotNull Player viewer,
        @NotNull CombatLog combatLog,
        @Nullable Consumer<Player> onBackToActions
    ) {
        openInternal(viewer, combatLog, 0, new ArrayDeque<>(), onBackToActions);
    }

    private void openInternal(
        @NotNull Player viewer,
        @NotNull CombatLog log,
        int requestedPage,
        @NotNull Deque<LogFrame> history,
        @Nullable Consumer<Player> onBackToActions
    ) {
        if (!viewer.isOnline()) {
            return;
        }

        List<CombatLog.Entry> allEntries = log.entries();
        int totalPages = Math.max(1, (allEntries.size() + ENTRIES_PER_PAGE - 1) / ENTRIES_PER_PAGE);
        int page = Math.clamp(requestedPage, 0, totalPages - 1);
        int startIdx = page * ENTRIES_PER_PAGE;
        int endIdx = Math.min(allEntries.size(), startIdx + ENTRIES_PER_PAGE);
        List<CombatLog.Entry> pageEntries = List.copyOf(allEntries.subList(startIdx, endIdx));

        String token = UUID.randomUUID().toString();
        Instant now = Instant.now();

        openViews.put(viewer.getUniqueId(), new OpenLogView(
            token,
            log,
            page,
            totalPages,
            pageEntries,
            new ArrayDeque<>(history),
            onBackToActions,
            now.plus(SESSION_LIFETIME)
        ));

        Component ledgerBody = buildChronicleDocument(log, page, totalPages, startIdx, pageEntries, token, now);

        ClickCallback.Options backOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(SESSION_LIFETIME)
            .build();

        boolean hasParent = !history.isEmpty();
        LogFrame parentPeek = history.peek();
        Component backLabel = hasParent && parentPeek != null
            ? Component.text("Back to Zone #" + parentPeek.log().id(), NamedTextColor.YELLOW)
            : Component.text("Back", NamedTextColor.GRAY);

        ActionButton backButton = ActionButton.builder(backLabel)
            .width(140)
            .tooltip(hasParent && parentPeek != null
                ? Component.text("Return to Combat Log #" + parentPeek.log().id()
                    + " (Page " + (parentPeek.page() + 1) + ")", NamedTextColor.GRAY)
                : Component.text("Return to Combat Actions", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                OpenLogView active = openViews.get(clicker.getUniqueId());
                if (active == null || !active.token().equals(token)) {
                    return;
                }
                clicker.playSound(clicker.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
                if (!active.history().isEmpty()) {
                    Deque<LogFrame> nextHistory = new ArrayDeque<>(active.history());
                    LogFrame parent = nextHistory.pop();
                    openInternal(clicker, parent.log(), parent.page(), nextHistory, active.onBackToActions());
                } else {
                    openViews.remove(clicker.getUniqueId());
                    if (active.onBackToActions() != null) {
                        active.onBackToActions().accept(clicker);
                    } else {
                        clicker.closeDialog();
                    }
                }
            }, backOptions))
            .build();

        Component dialogTitle = log.isArchived()
            ? Component.text("Combat Log — Zone #" + log.id() + " Archive", NamedTextColor.GOLD, TextDecoration.BOLD)
            : Component.text("Combat Log — Zone #" + log.id(), NamedTextColor.GOLD, TextDecoration.BOLD);

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(dialogTitle)
                .body(List.of(DialogBody.plainMessage(ledgerBody, DIALOG_BODY_WIDTH)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.notice(backButton))
        );

        viewer.showDialog(dialog);
    }

    @EventHandler
    public void onCustomClick(@NotNull PlayerCustomClickEvent event) {
        if (!LOG_CLICK_KEY.equals(event.getIdentifier())) {
            return;
        }
        if (!(event.getCommonConnection() instanceof PlayerGameConnection gameConnection)) {
            return;
        }
        DialogResponseView view = event.getDialogResponseView();
        if (view == null) {
            return;
        }

        String token = view.getText("token");
        String action = view.getText("action");
        if (token == null || action == null) {
            return;
        }

        Player clicker = gameConnection.getPlayer();
        OpenLogView active = openViews.get(clicker.getUniqueId());
        if (active == null || !active.token().equals(token)) {
            return;
        }
        if (Instant.now().isAfter(active.expiresAt())) {
            openViews.remove(clicker.getUniqueId());
            return;
        }

        switch (action) {
            case "prev" -> {
                if (active.page() > 0) {
                    clicker.playSound(clicker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.05f);
                    openInternal(clicker, active.log(), active.page() - 1, active.history(), active.onBackToActions());
                }
            }
            case "next" -> {
                if (active.page() + 1 < active.totalPages()) {
                    clicker.playSound(clicker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.0f);
                    openInternal(clicker, active.log(), active.page() + 1, active.history(), active.onBackToActions());
                }
            }
            case "merge" -> {
                String rowRaw = view.getText("row");
                if (rowRaw == null) {
                    return;
                }
                int rowIndex;
                try {
                    rowIndex = Integer.parseInt(rowRaw);
                } catch (NumberFormatException ignored) {
                    return;
                }
                if (rowIndex < 0 || rowIndex >= active.pageEntries().size()) {
                    return;
                }
                CombatLog.Entry entry = active.pageEntries().get(rowIndex);
                if (!entry.isMergedZonePointer() || entry.mergedSourceLog() == null) {
                    return;
                }
                clicker.playSound(clicker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 0.9f);
                Deque<LogFrame> nextHistory = new ArrayDeque<>(active.history());
                nextHistory.push(new LogFrame(active.log(), active.page()));
                openInternal(clicker, entry.mergedSourceLog(), 0, nextHistory, active.onBackToActions());
            }
            default -> {
            }
        }
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        openViews.remove(event.getPlayer().getUniqueId());
    }

    private static @NotNull Component buildChronicleDocument(
        @NotNull CombatLog log,
        int page,
        int totalPages,
        int startIdx,
        @NotNull List<CombatLog.Entry> pageEntries,
        @NotNull String token,
        @NotNull Instant now
    ) {
        boolean canPrev = page > 0;
        boolean canNext = page + 1 < totalPages;
        HoverEvent<Component> prevHover = HoverEvent.showText(buildNavTooltip(
            canPrev ? "< Previous Page" : "First Page",
            canPrev ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY,
            canPrev ? "Go to page " + page + " of " + totalPages : "You are already on page 1."
        ));
        ClickEvent prevClick = canPrev
            ? ClickEvent.custom(LOG_CLICK_KEY, BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"action\":\"prev\"}"))
            : null;

        HoverEvent<Component> nextHover = HoverEvent.showText(buildNavTooltip(
            canNext ? "Next Page >" : "Last Page",
            canNext ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY,
            canNext ? "Go to page " + (page + 2) + " of " + totalPages : "You are on the last page."
        ));
        ClickEvent nextClick = canNext
            ? ClickEvent.custom(LOG_CLICK_KEY, BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"action\":\"next\"}"))
            : null;

        TextComponent.Builder doc = Component.text();
        for (int line = 0; line < DIALOG_LINES; line++) {
            if (line > 0) {
                doc.appendNewline();
            }

            if (line == 0) {
                doc.append(buildLine0Header(log));
            } else if (line == 1) {
                doc.append(buildLine1HeaderNav(log, page, totalPages, canPrev, canNext, prevHover, prevClick, nextHover, nextClick));
            } else if (line == 3) {
                doc.append(buildLine3ColumnHeader());
            } else if (LINE_TO_ENTRY[line] >= 0) {
                int row = LINE_TO_ENTRY[line];
                int offset = ENTRY_LINE_OFFSETS[row];
                if (row < pageEntries.size()) {
                    CombatLog.Entry entry = pageEntries.get(row);
                    int entryNum = startIdx + row + 1;
                    HoverEvent<?> hover = buildEntryHoverEvent(entry, entryNum, now);
                    ClickEvent click = entry.isMergedZonePointer()
                        ? ClickEvent.custom(
                            LOG_CLICK_KEY,
                            BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"action\":\"merge\",\"row\":\"" + row + "\"}")
                        )
                        : null;
                    doc.append(buildEntryLine(entry, offset, hover, click, now));
                } else if (row == 6 && pageEntries.isEmpty()) {
                    RowCanvas emptyRow = new RowCanvas();
                    emptyRow.drawCenteredText(offset + 3, "No actions recorded yet.", PALETTE_CARD_MUTED, false);
                    doc.append(emptyRow.finish());
                } else {
                    doc.append(buildBlankRow());
                }
            } else {
                doc.append(buildBlankRow());
            }
        }
        return doc.build();
    }

    private static @NotNull Component buildLine0Header(@NotNull CombatLog log) {
        RowCanvas row = new RowCanvas();
        // Draw both 156x251 panel halves raw on Line 0 so the entire 312x251 backdrop sits behind
        // every subsequent line with zero vertical seam
        row.drawRawBitmapZeroNet(PANEL_X, PANEL_L_GLYPH, PANEL_HALF_WIDTH);
        row.drawRawBitmapZeroNet(PANEL_X + PANEL_HALF_WIDTH, PANEL_R_GLYPH, PANEL_HALF_WIDTH);

        String heading = log.isArchived()
            ? "ZONE #" + log.id() + " ARCHIVE"
            : "COMBAT LOG #" + log.id();
        int headingW = measureWidth(heading, true);
        int gap = 5;
        int totalW = CREST_WIDTH + gap + headingW;
        int startX = PANEL_CENTER_X - totalW / 2;

        row.drawBitmapZeroNet(startX, 4, CREST_GLYPH, CREST_WIDTH, PALETTE_SPRITE);
        row.drawTextZeroNet(startX + CREST_WIDTH + gap, 4, heading, PALETTE_CARD_GOLD, true);
        return row.finish();
    }

    private static @NotNull Component buildLine1HeaderNav(
        @NotNull CombatLog log,
        int page,
        int totalPages,
        boolean canPrev,
        boolean canNext,
        @NotNull HoverEvent<Component> prevHover,
        @Nullable ClickEvent prevClick,
        @NotNull HoverEvent<Component> nextHover,
        @Nullable ClickEvent nextClick
    ) {
        RowCanvas row = new RowCanvas();

        // Pinned header navigation buttons at dy=-3 relative to Line 1 (panelY = 10..26) so Prev/Next
        // remain at the top of the panel and never scroll out of view on page turns
        row.drawBitmapZeroNet(PREV_BTN_X, -3, canPrev ? BTN_ACTIVE_GLYPH : BTN_DISABLED_GLYPH, BTN_WIDTH, PALETTE_SPRITE);
        String prevLabel = "< Prev";
        row.drawTextZeroNet(
            PREV_BTN_X + (BTN_WIDTH - measureWidth(prevLabel, canPrev)) / 2,
            1,
            prevLabel,
            canPrev ? PALETTE_CARD_GOLD : PALETTE_CARD_MUTED,
            canPrev
        );

        String subtitle = "Page " + (page + 1) + " / " + totalPages
            + "  |  " + log.size() + (log.size() == 1 ? " entry" : " entries");
        row.drawCenteredText(6, subtitle, PALETTE_CARD_MUTED, false);

        row.drawBitmapZeroNet(NEXT_BTN_X, -3, canNext ? BTN_ACTIVE_GLYPH : BTN_DISABLED_GLYPH, BTN_WIDTH, PALETTE_SPRITE);
        String nextLabel = "Next >";
        row.drawTextZeroNet(
            NEXT_BTN_X + (BTN_WIDTH - measureWidth(nextLabel, canNext)) / 2,
            1,
            nextLabel,
            canNext ? PALETTE_CARD_GOLD : PALETTE_CARD_MUTED,
            canNext
        );

        // Full 52x16 interactive hitboxes (ascent=10 -> top = line1Y - 3 = panelY 10..26)
        row.advanceInteractiveHitbox(PREV_BTN_X, HITBOX_BTN_GLYPH, BTN_WIDTH, prevHover, prevClick);
        row.advanceInteractiveHitbox(NEXT_BTN_X, HITBOX_BTN_GLYPH, BTN_WIDTH, nextHover, nextClick);
        return row.finish();
    }

    private static @NotNull Component buildLine3ColumnHeader() {
        RowCanvas row = new RowCanvas();
        row.drawTextZeroNet(CONTENT_LEFT_X, 2, "ACTION", PALETTE_CARD_MUTED, false);
        row.drawRightTextZeroNet(CONTENT_RIGHT_X, 2, "TIME", PALETTE_CARD_MUTED, false);
        return row.finish();
    }

    private static @NotNull Component buildEntryLine(
        @NotNull CombatLog.Entry entry,
        int offset,
        @NotNull HoverEvent<?> hover,
        @Nullable ClickEvent click,
        @NotNull Instant now
    ) {
        RowCanvas row = new RowCanvas();
        int textDy = offset + 3; // panelY = rowTop + 3..11 (centered in 13px slot above 1px channel)
        int iconDy = offset + 3; // 10x10 ascent=8 -> panelY = rowTop + 2..12

        if (entry.isMergedZonePointer() && entry.mergedSourceLog() != null) {
            row.drawBitmapZeroNet(INTERIOR_LEFT_X, offset, MERGE_RIBBON_L_GLYPH, MERGE_RIBBON_HALF_WIDTH, PALETTE_SPRITE);
            row.drawBitmapZeroNet(INTERIOR_LEFT_X + MERGE_RIBBON_HALF_WIDTH, offset, MERGE_RIBBON_R_GLYPH, MERGE_RIBBON_HALF_WIDTH, PALETTE_SPRITE);
            row.drawBitmapZeroNet(CONTENT_LEFT_X, iconDy, MERGE_GLYPH, ICON_WIDTH, PALETTE_SPRITE);

            String openBadge = "Open >";
            int badgeW = measureWidth(openBadge, false);
            row.drawRightTextZeroNet(CONTENT_RIGHT_X, textDy, openBadge, PALETTE_CARD_BLUE, false);

            String label = "Combat zone merged #" + entry.mergedSourceLog().id();
            String countSuffix = " (" + entry.mergedSourceLog().size() + ")";
            int labelStartX = CONTENT_LEFT_X + ICON_WIDTH + 5;
            int maxLabelPx = (CONTENT_RIGHT_X - badgeW - 8) - labelStartX;
            if (measureWidth(label + countSuffix, false) <= maxLabelPx) {
                int labelW = measureWidth(label, false);
                row.drawTextZeroNet(labelStartX, textDy, label, PALETTE_CARD_GOLD, false);
                row.drawTextZeroNet(labelStartX + labelW, textDy, countSuffix, PALETTE_CARD_MUTED, false);
            } else {
                row.drawTextZeroNet(labelStartX, textDy, truncateToPixels(label, maxLabelPx, false), PALETTE_CARD_GOLD, false);
            }
        } else {
            String elapsed = CombatLog.formatTimeElapsed(entry.timestamp(), now);
            int timeW = measureWidth(elapsed, false);
            row.drawRightTextZeroNet(CONTENT_RIGHT_X, textDy, elapsed, PALETTE_CARD_MUTED, false);

            int textStartX;
            if (entry.actorHead() != null) {
                row.drawBorderedHeadZeroNet(CONTENT_LEFT_X, offset, entry.actorHead(), entry.actorBorder());
                textStartX = CONTENT_LEFT_X + BORDERED_HEAD_WIDTH + 5;
            } else {
                String iconGlyph = switch (entry.kind()) {
                    case COMBAT_START -> SWORDS_GLYPH;
                    case VOTE -> VOTE_GLYPH;
                    default -> MERGE_GLYPH;
                };
                row.drawBitmapZeroNet(CONTENT_LEFT_X, iconDy, iconGlyph, ICON_WIDTH, PALETTE_SPRITE);
                textStartX = CONTENT_LEFT_X + ICON_WIDTH + 5;
            }

            int rightBoundX = CONTENT_RIGHT_X - timeW - 8;
            int maxContentPx = rightBoundX - textStartX;
            int entryColor = darkLogPalette(entry.textPalette());
            if (maxContentPx > 8) {
                if (entry.targetHead() != null) {
                    // Format: [ActorHead+Border] <verb> [TargetHead+Border] <tail>   <time>
                    String leadText = truncateToPixels(entry.leadText(), Math.min(maxContentPx, 72), false);
                    int leadW = measureWidth(leadText, false);
                    row.drawTextZeroNet(textStartX, textDy, leadText, PALETTE_CARD_WHITE, false);

                    int targetHeadX = textStartX + leadW + 5;
                    if (targetHeadX + BORDERED_HEAD_WIDTH <= rightBoundX) {
                        row.drawBorderedHeadZeroNet(targetHeadX, offset, entry.targetHead(), entry.targetBorder());
                        int tailStartX = targetHeadX + BORDERED_HEAD_WIDTH + 5;
                        int tailBudget = rightBoundX - tailStartX;
                        if (entry.tailText() != null && !entry.tailText().isEmpty() && tailBudget >= 10) {
                            String tailDisplay = truncateToPixels(entry.tailText(), tailBudget, false);
                            row.drawTextZeroNet(tailStartX, textDy, tailDisplay, entryColor, false);
                        }
                    }
                } else {
                    String display = truncateToPixels(entry.leadText(), maxContentPx, false);
                    row.drawTextZeroNet(textStartX, textDy, display, entryColor, false);
                }
            }
        }

        // Seamless 288x14 invisible hover/click hitbox (two adjacent 143x14 glyphs, advance=144 each -> 288px)
        String hitGlyph = rowHitboxGlyph(offset);
        row.advanceInteractiveHitbox(INTERIOR_LEFT_X, hitGlyph, ROW_HITBOX_HALF_WIDTH, hover, click);
        row.advanceInteractiveHitbox(INTERIOR_LEFT_X + ROW_HITBOX_HALF_WIDTH + 1, hitGlyph, ROW_HITBOX_HALF_WIDTH, hover, click);
        return row.finish();
    }

    private static @NotNull Component buildBlankRow() {
        return new RowCanvas().finish();
    }

    /**
     * Builds the hover tooltip event for a combat log entry. Entries with an associated emote use
     * {@code HoverEvent.ShowItem} (which renders {@code DataComponentTypes.LORE} lines verbatim
     * without {@code HoverEvent.ShowText}'s {@code max(guiWidth/2, 200)} auto-wrapping) so the
     * {@code 320px} ({@code 332px} box) vanilla chat preview footer never splits at any GUI scale.
     */
    private static @NotNull HoverEvent<?> buildEntryHoverEvent(
        @NotNull CombatLog.Entry entry,
        int entryNumber,
        @NotNull Instant now
    ) {
        if (entry.emoteMessage() != null && !entry.emoteMessage().isBlank() && entry.actorName() != null) {
            return buildEmoteEntryItemHover(entry, entryNumber, now);
        }
        return HoverEvent.showText(buildEntryTooltip(entry, entryNumber, now));
    }

    private static @NotNull HoverEvent<HoverEvent.ShowItem> buildEmoteEntryItemHover(
        @NotNull CombatLog.Entry entry,
        int entryNumber,
        @NotNull Instant now
    ) {
        String elapsed = CombatLog.formatTimeElapsed(entry.timestamp(), now);
        Component title = Component.text(entry.hoverTitle(), tooltipColorForPalette(entry.textPalette()), TextDecoration.BOLD)
            .decoration(TextDecoration.ITALIC, false);

        List<Component> loreLines = new ArrayList<>();
        loreLines.add(tooltipLoreLine("Entry #" + entryNumber + "  |  " + elapsed, NamedTextColor.DARK_GRAY));

        if (!entry.detailLines().isEmpty()) {
            loreLines.add(Component.empty());
            for (String detail : entry.detailLines()) {
                NamedTextColor lineColor = detail.startsWith("Outcome: ")
                    ? NamedTextColor.GOLD
                    : NamedTextColor.GRAY;
                for (String wrapped : wrapTooltipLine(detail, 52)) {
                    loreLines.add(tooltipLoreLine(wrapped, lineColor));
                }
            }
        }

        // Footer: authentic 1:1 vanilla 320px chat preview matching ActionEmoteDialog
        loreLines.add(Component.empty());
        loreLines.addAll(ActionEmoteDialog.buildVanillaEmoteChatLines(
            entry.actorName(),
            entry.emoteMessage(),
            ActionEmoteDialog.MAX_CHAT_WIDTH,
            true
        ));

        ItemStack tooltipItem = ItemStack.of(Material.PAPER);
        tooltipItem.setData(DataComponentTypes.ITEM_NAME, title);
        tooltipItem.setData(DataComponentTypes.LORE, ItemLore.lore(loreLines));
        return tooltipItem.asHoverEvent();
    }

    private static @NotNull Component tooltipLoreLine(@NotNull String text, @NotNull NamedTextColor color) {
        return Component.text(text, color)
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }

    private static @NotNull Component buildEntryTooltip(
        @NotNull CombatLog.Entry entry,
        int entryNumber,
        @NotNull Instant now
    ) {
        String elapsed = CombatLog.formatTimeElapsed(entry.timestamp(), now);
        TextComponent.Builder tip = Component.text();

        if (entry.isMergedZonePointer() && entry.mergedSourceLog() != null) {
            CombatLog src = entry.mergedSourceLog();
            tip.append(Component.text(entry.hoverTitle(), NamedTextColor.GOLD, TextDecoration.BOLD))
                .appendNewline()
                .append(Component.text("Merged: " + elapsed, NamedTextColor.DARK_GRAY))
                .appendNewline();
            for (String detail : entry.detailLines()) {
                for (String wrapped : wrapTooltipLine(detail, 44)) {
                    tip.appendNewline().append(Component.text(wrapped, NamedTextColor.GRAY));
                }
            }
            tip.appendNewline()
                .appendNewline()
                .append(Component.text("Click to open Zone #" + src.id() + "'s combat log", NamedTextColor.YELLOW));
            return tip.build();
        }

        tip.append(Component.text(entry.hoverTitle(), tooltipColorForPalette(entry.textPalette()), TextDecoration.BOLD))
            .appendNewline()
            .append(Component.text("Entry #" + entryNumber + "  |  " + elapsed, NamedTextColor.DARK_GRAY));

        if (!entry.detailLines().isEmpty()) {
            tip.appendNewline();
            for (String detail : entry.detailLines()) {
                NamedTextColor lineColor = detail.startsWith("Outcome: ")
                    ? NamedTextColor.GOLD
                    : NamedTextColor.GRAY;
                for (String wrapped : wrapTooltipLine(detail, 46)) {
                    tip.appendNewline().append(Component.text(wrapped, lineColor));
                }
            }
        }

        return tip.build();
    }

    private static @NotNull Component buildNavTooltip(
        @NotNull String title,
        @NotNull NamedTextColor color,
        @NotNull String subtitle
    ) {
        return Component.text()
            .append(Component.text(title, color, TextDecoration.BOLD))
            .appendNewline()
            .append(Component.text(subtitle, NamedTextColor.GRAY))
            .build();
    }

    private static int darkLogPalette(int entryPalette) {
        return switch (entryPalette) {
            case PALETTE_HIT_GREEN -> PALETTE_CARD_GREEN;
            case PALETTE_CRIT_GOLD -> PALETTE_CARD_GOLD;
            case PALETTE_MISS_RED -> PALETTE_CARD_RED;
            case PALETTE_BODY_PART -> PALETTE_STAGE_BRUISED;
            case PALETTE_RESIST_BLUE -> PALETTE_CARD_BLUE;
            case PALETTE_INK_MUTED -> PALETTE_CARD_MUTED;
            default -> PALETTE_CARD_WHITE;
        };
    }

    private static @NotNull NamedTextColor tooltipColorForPalette(int palette) {
        return switch (palette) {
            case PALETTE_HIT_GREEN -> NamedTextColor.GREEN;
            case PALETTE_CRIT_GOLD -> NamedTextColor.GOLD;
            case PALETTE_MISS_RED, PALETTE_BODY_PART -> NamedTextColor.RED;
            case PALETTE_RESIST_BLUE -> NamedTextColor.AQUA;
            default -> NamedTextColor.WHITE;
        };
    }

    private static @NotNull List<String> wrapTooltipLine(@NotNull String text, int maxChars) {
        List<String> out = new ArrayList<>();
        if (text.length() <= maxChars) {
            out.add(text);
            return out;
        }
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + maxChars);
            if (end < text.length()) {
                int space = text.lastIndexOf(' ', end);
                if (space > start) {
                    end = space;
                }
            }
            out.add(text.substring(start, end).trim());
            start = end;
            while (start < text.length() && text.charAt(start) == ' ') {
                start++;
            }
        }
        return out;
    }

    private static int measureWidth(@NotNull String text, boolean bold) {
        return TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
    }

    private static @NotNull String truncateToPixels(@NotNull String text, int maxPixels, boolean bold) {
        if (measureWidth(text, bold) <= maxPixels) {
            return text;
        }
        String ellipsis = "..";
        int ellipsisW = measureWidth(ellipsis, bold);
        int budget = maxPixels - ellipsisW;
        if (budget <= 0) {
            return "";
        }
        int end = 0;
        int w = 0;
        while (end < text.length()) {
            int cw = measureWidth(String.valueOf(text.charAt(end)), bold);
            if (w + cw > budget) {
                break;
            }
            w += cw;
            end++;
        }
        while (end > 0 && text.charAt(end - 1) == ' ') {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    private static @NotNull Component invisibleAnchor() {
        return Component.text(ANCHOR_GLYPH, NamedTextColor.WHITE)
            .font(LOG_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }

    private record LogFrame(@NotNull CombatLog log, int page) {
    }

    private record OpenLogView(
        @NotNull String token,
        @NotNull CombatLog log,
        int page,
        int totalPages,
        @NotNull List<CombatLog.Entry> pageEntries,
        @NotNull Deque<LogFrame> history,
        @Nullable Consumer<Player> onBackToActions,
        @NotNull Instant expiresAt
    ) {
    }

    /**
     * Builds a single strictly monotonic {@code 314px} Dialog row:
     * <ol>
     *     <li>All visual art &amp; text elements are drawn with zero net cursor movement (never exceeding {@code x = 314}).</li>
     *     <li>Interactive invisible hitboxes advance left-to-right monotonically.</li>
     *     <li>{@link #finish()} pads to {@code x = 312} and emits a trailing {@code 1x9} invisible anchor
     *     ({@code advance = 2}, NO trailing negative space) so peak width == final width == {@code 314px}
     *     and {@code FocusableTextWidget#updateHeight()} never double-splits any row.</li>
     * </ol>
     */
    private static final class RowCanvas {
        private final TextComponent.Builder builder = Component.text();
        private int cursor = 0;

        RowCanvas() {
            builder.append(invisibleAnchor());
            cursor = 2;
        }

        void drawRawBitmapZeroNet(int x, @NotNull String glyph, int bitmapWidth) {
            int advance = bitmapWidth + 1;
            Component comp = Component.text(glyph, NamedTextColor.WHITE)
                .font(LOG_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, advance, comp);
        }

        void drawBitmapZeroNet(int x, int dy, @NotNull String glyph, int bitmapWidth, int paletteIndex) {
            int advance = bitmapWidth + 1;
            Component comp = Component.text(glyph, ReceiptGuiContributor.encodeGuiColor(dy, paletteIndex))
                .font(LOG_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, advance, comp);
        }

        /**
         * Draws a combatant's 8x8 skin head wrapped in their exact 10x10 4-corner gradient
         * combat border ({@code headBorderGlyph(offset)}, ascent = 5 - offset -> y = [rowTop+2 .. rowTop+12),
         * wrapping the dy = offset + 4 head at y = [rowTop+3 .. rowTop+11) with a 1px border on all sides).
         */
        void drawBorderedHeadZeroNet(
            int boxX,
            int offset,
            @NotNull Component headComponent,
            @Nullable BorderColorPalette.BorderGradient borderGradient
        ) {
            if (borderGradient != null) {
                Component border = Component.text(
                        headBorderGlyph(offset),
                        TurnQueueHudContributor.borderGradientColor(borderGradient)
                    )
                    .font(LOG_FONT)
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, false)
                    .decoration(TextDecoration.ITALIC, false);
                appendZeroNet(boxX, BORDERED_HEAD_WIDTH + 1, border);
            }
            Component positionedHead = headComponent
                .color(ReceiptGuiContributor.encodeGuiColor(offset + 4, PALETTE_SPRITE))
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(boxX + 1, HEAD_ADVANCE, positionedHead);
        }

        void drawTextZeroNet(int x, int dy, @NotNull String text, int paletteIndex, boolean bold) {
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

            int pos = x;
            int idx = 0;
            while (idx < text.length()) {
                if (text.charAt(idx) == ' ') {
                    pos += 4;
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
                appendZeroNet(pos, wordAdvance, wordComp);
                pos += wordAdvance;
                idx = nextSpace < 0 ? text.length() : nextSpace;
            }
        }

        void drawRightTextZeroNet(int rightX, int dy, @NotNull String text, int paletteIndex, boolean bold) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            drawTextZeroNet(rightX - width, dy, text, paletteIndex, bold);
        }

        void drawCenteredText(int dy, @NotNull String text, int paletteIndex, boolean bold) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            drawTextZeroNet(PANEL_CENTER_X - width / 2, dy, text, paletteIndex, bold);
        }

        void advanceInteractiveHitbox(
            int startX,
            @NotNull String hitboxGlyph,
            int hitboxWidth,
            @NotNull HoverEvent<?> hover,
            @Nullable ClickEvent click
        ) {
            int gap = startX - cursor;
            if (gap != 0) {
                builder.append(TurnQueueHudContributor.space(gap));
                cursor += gap;
            }
            Component hitbox = Component.text(hitboxGlyph, NamedTextColor.WHITE)
                .font(LOG_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .hoverEvent(hover);
            if (click != null) {
                hitbox = hitbox.clickEvent(click);
            }
            builder.append(hitbox);
            cursor += hitboxWidth + 1; // BitmapProvider advance = width + 1
        }

        @NotNull Component finish() {
            int rightPad = (ROW_WIDTH - 2) - cursor;
            if (rightPad != 0) {
                builder.append(TurnQueueHudContributor.space(rightPad));
                cursor += rightPad;
            }
            // Trailing 1x9 anchor (advance = 2, NO negative space after it) -> exact 314px monotonic width
            builder.append(invisibleAnchor());
            return builder.build();
        }

        private void appendZeroNet(int x, int advance, @NotNull Component content) {
            int shift = x - cursor;
            if (shift != 0) {
                builder.append(TurnQueueHudContributor.space(shift));
            }
            builder.append(content);
            int returnShift = -(shift + advance);
            if (returnShift != 0) {
                builder.append(TurnQueueHudContributor.space(returnShift));
            }
        }
    }
}
