package com.example.combat.action;

import com.example.combat.condition.ConditionInstance;
import com.example.combat.condition.ConditionManager;
import com.example.combat.condition.ConditionsMenu;
import com.example.combat.pack.ParticipantsGuiContributor;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import com.example.combat.session.BorderColorPalette;
import com.example.combat.session.CombatSession;
import com.example.combat.session.Combatant;
import io.papermc.paper.connection.PlayerGameConnection;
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
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static com.example.combat.pack.ParticipantsGuiContributor.*;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_GOLD;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_GREEN;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_MUTED;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_RED;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_WHITE;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_SPRITE;

/**
 * Interactive Participants tactical browser rendered inside a native Paper {@link Dialog}:
 * <ol>
 *     <li><b>Participants Grid</b> ({@code 4x4} = 16 cells/page): Cell 0 is always yourself, followed
 *     by all remaining combatants sorted by ascending distance (left-to-right, top-to-bottom).
 *     Each card renders the combatant's 3D isometric full-body skin, {@code 10x10} 4-corner
 *     gradient bordered head icon, name, distance, and condition count.</li>
 *     <li><b>3D Condition Inspector</b>: Clicking any cell closes the dialog and opens the interactive
 *     60 Hz 360-degree eye-level {@link ConditionInspectorGui} for that participant (with Right-Click /
 *     Sneak returning cleanly to the exact Participants Grid page).</li>
 * </ol>
 */
@SuppressWarnings("UnstableApiUsage")
public final class ParticipantsGui implements Listener {

    private static final Key PARTICIPANTS_CLICK_KEY = Key.key("combat", "participants_click");
    private static final Duration SESSION_LIFETIME = Duration.ofMinutes(15);
    private static final int GRID_DIALOG_BODY_WIDTH = 422; // inner FocusableTextWidget = 414 > 406px row
    private static final int HEAD_ADVANCE = 8;
    private static final int BORDERED_HEAD_WIDTH = 10;
    private static final int PREV_BTN_X = GRID_INTERIOR_LEFT_X;                 // 11..63
    private static final int NEXT_BTN_X = GRID_INTERIOR_RIGHT_X - BTN_WIDTH;    // 339..391

    // Exact mapping for each of the 4 grid rows (panelY = 37, 88, 139, 190):
    //   cellLine   = Dialog line carrying the 92x48 hitbox, 3D isometric skin, and card text
    //   cellOffset = cellTopPanelY - (cellLine * 9 + 4)  in {-3, +3, 0, -3}
    //   headLine   = Dialog line carrying the 10x10 4-corner gradient bordered head (at cellTop + 6)
    //   headDy     = (cellTopPanelY + 6) - (headLine * 9 + 4)  in {+3, 0, -3, +3}
    private static final int[] GRID_ROW_CELL_LINES = {4, 9, 15, 21};
    private static final int[] GRID_ROW_CELL_OFFSETS = {-3, 3, 0, -3};
    private static final int[] GRID_ROW_HEAD_LINES = {4, 10, 16, 21};
    private static final int[] GRID_ROW_HEAD_DYS = {3, 0, -3, 3};

    private final JavaPlugin plugin;
    private final ConditionManager conditionManager;
    private final ConditionInspectorGui conditionInspectorGui;
    private final ConditionsMenu fallbackConditionsMenu;
    private final Map<UUID, OpenGridView> openGridViews = new HashMap<>();

    public ParticipantsGui(
        @NotNull JavaPlugin plugin,
        @NotNull ConditionManager conditionManager,
        @NotNull ConditionInspectorGui conditionInspectorGui,
        @NotNull ConditionsMenu fallbackConditionsMenu
    ) {
        this.plugin = plugin;
        this.conditionManager = conditionManager;
        this.conditionInspectorGui = conditionInspectorGui;
        this.fallbackConditionsMenu = fallbackConditionsMenu;
    }

    public void openGrid(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        @Nullable Consumer<Player> onBackToActions
    ) {
        openGridInternal(viewer, actor, session, 0, onBackToActions);
    }

    private void openGridInternal(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int requestedPage,
        @Nullable Consumer<Player> onBackToActions
    ) {
        if (!viewer.isOnline()) {
            return;
        }

        List<ParticipantEntry> sorted = buildSortedParticipants(actor, session);
        int totalPages = Math.max(1, (sorted.size() + CELLS_PER_PAGE - 1) / CELLS_PER_PAGE);
        int page = Math.clamp(requestedPage, 0, totalPages - 1);
        int startIdx = page * CELLS_PER_PAGE;
        int endIdx = Math.min(sorted.size(), startIdx + CELLS_PER_PAGE);
        List<ParticipantEntry> pageEntries = List.copyOf(sorted.subList(startIdx, endIdx));

        String token = UUID.randomUUID().toString();
        openGridViews.put(viewer.getUniqueId(), new OpenGridView(
            token,
            actor,
            session,
            page,
            totalPages,
            pageEntries,
            onBackToActions,
            Instant.now().plus(SESSION_LIFETIME)
        ));

        Component gridBody = buildGridDocument(
            session,
            sorted.size(),
            page,
            totalPages,
            pageEntries,
            token
        );

        ClickCallback.Options backOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(SESSION_LIFETIME)
            .build();

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .width(140)
            .tooltip(Component.text("Return to Combat Actions", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                OpenGridView active = openGridViews.get(clicker.getUniqueId());
                if (active == null || !active.token().equals(token)) {
                    return;
                }
                openGridViews.remove(clicker.getUniqueId());
                clicker.playSound(clicker.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
                if (active.onBackToActions() != null) {
                    active.onBackToActions().accept(clicker);
                } else {
                    clicker.closeDialog();
                }
            }, backOptions))
            .build();

        Component title = Component.text("Combat Participants", NamedTextColor.GOLD, TextDecoration.BOLD);

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(gridBody, GRID_DIALOG_BODY_WIDTH)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.notice(backButton))
        );

        viewer.showDialog(dialog);
    }

    private void openInspector(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        @NotNull ParticipantEntry targetEntry,
        int returnPage,
        @Nullable Consumer<Player> onBackToActions
    ) {
        if (!viewer.isOnline()) {
            return;
        }

        // Dismiss the Grid Dialog first so the client re-grabs the mouse cleanly before the 60 Hz 3D HUD starts
        viewer.closeDialog();

        Combatant target = targetEntry.combatant();
        String headerMeta = targetEntry.isSelf()
            ? " (You)"
            : (targetEntry.distance() != null ? " (" + formatDistance(targetEntry.distance()) + ")" : null);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!viewer.isOnline()) {
                return;
            }
            if (!CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
                return;
            }
            boolean opened3d = conditionInspectorGui.open(
                viewer,
                target,
                headerMeta,
                () -> openGridInternal(viewer, actor, session, returnPage, onBackToActions)
            );
            if (!opened3d) {
                // Graceful fallback for Spectator mode or non-air eye cell
                fallbackConditionsMenu.openConditionsSheet(
                    viewer,
                    Component.text("Conditions: " + target.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                    conditionManager.conditionsOf(target.id())
                );
            }
        }, 1L);
    }

    @EventHandler
    public void onCustomClick(@NotNull PlayerCustomClickEvent event) {
        if (!PARTICIPANTS_CLICK_KEY.equals(event.getIdentifier())) {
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
        OpenGridView active = openGridViews.get(clicker.getUniqueId());
        if (active == null || !active.token().equals(token)) {
            return;
        }
        if (Instant.now().isAfter(active.expiresAt())) {
            openGridViews.remove(clicker.getUniqueId());
            return;
        }

        switch (action) {
            case "prev" -> {
                if (active.page() > 0) {
                    clicker.playSound(clicker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.05f);
                    openGridInternal(clicker, active.actor(), active.session(), active.page() - 1, active.onBackToActions());
                }
            }
            case "next" -> {
                if (active.page() + 1 < active.totalPages()) {
                    clicker.playSound(clicker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.0f);
                    openGridInternal(clicker, active.actor(), active.session(), active.page() + 1, active.onBackToActions());
                }
            }
            case "inspect" -> {
                String cellRaw = view.getText("cell");
                if (cellRaw == null) {
                    return;
                }
                int cellIndex;
                try {
                    cellIndex = Integer.parseInt(cellRaw);
                } catch (NumberFormatException ignored) {
                    return;
                }
                if (cellIndex < 0 || cellIndex >= active.pageEntries().size()) {
                    return;
                }
                ParticipantEntry picked = active.pageEntries().get(cellIndex);
                openGridViews.remove(clicker.getUniqueId());
                clicker.playSound(clicker.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.1f);
                openInspector(clicker, active.actor(), active.session(), picked, active.page(), active.onBackToActions());
            }
            default -> {
            }
        }
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        openGridViews.remove(event.getPlayer().getUniqueId());
    }

    /**
     * Sorts all combatants in {@code session} so cell 0 is always {@code self}, followed by all
     * other combatants sorted by ascending Euclidean distance from {@code self} (left-to-right,
     * top-to-bottom across the 4x4 grid).
     */
    private @NotNull List<ParticipantEntry> buildSortedParticipants(
        @NotNull Combatant self,
        @NotNull CombatSession session
    ) {
        List<Combatant> all = new ArrayList<>(session.turnQueue());
        List<ParticipantEntry> result = new ArrayList<>(all.size());

        Combatant selfMatch = null;
        List<ParticipantEntry> others = new ArrayList<>();
        for (Combatant c : all) {
            List<ConditionInstance<?>> conds = conditionManager.conditionsOf(c.id());
            if (c.id().equals(self.id())) {
                selfMatch = c;
            } else {
                Double dist = self.distanceTo(c);
                others.add(new ParticipantEntry(c, false, dist, conds));
            }
        }

        if (selfMatch != null) {
            result.add(new ParticipantEntry(selfMatch, true, 0.0, conditionManager.conditionsOf(selfMatch.id())));
        } else {
            result.add(new ParticipantEntry(self, true, 0.0, conditionManager.conditionsOf(self.id())));
        }

        others.sort(Comparator
            .comparing((ParticipantEntry e) -> e.distance() == null ? Double.POSITIVE_INFINITY : e.distance())
            .thenComparing(e -> e.combatant().displayName().toLowerCase(Locale.ROOT))
            .thenComparing(e -> e.combatant().id())
        );
        result.addAll(others);
        return result;
    }

    // -------------------------------------------------------------------------
    // Screen 1: 4x4 (16-cell) Participants Grid Document
    // -------------------------------------------------------------------------

    private @NotNull Component buildGridDocument(
        @NotNull CombatSession session,
        int totalParticipants,
        int page,
        int totalPages,
        @NotNull List<ParticipantEntry> pageEntries,
        @NotNull String token
    ) {
        boolean canPrev = page > 0;
        boolean canNext = page + 1 < totalPages;
        HoverEvent<Component> prevHover = HoverEvent.showText(buildNavTooltip(
            canPrev ? "< Previous Page" : "First Page",
            canPrev ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY,
            canPrev ? "Go to page " + page + " of " + totalPages : "You are already on page 1."
        ));
        ClickEvent prevClick = canPrev
            ? ClickEvent.custom(PARTICIPANTS_CLICK_KEY, BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"action\":\"prev\"}"))
            : null;

        HoverEvent<Component> nextHover = HoverEvent.showText(buildNavTooltip(
            canNext ? "Next Page >" : "Last Page",
            canNext ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY,
            canNext ? "Go to page " + (page + 2) + " of " + totalPages : "You are on the last page."
        ));
        ClickEvent nextClick = canNext
            ? ClickEvent.custom(PARTICIPANTS_CLICK_KEY, BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"action\":\"next\"}"))
            : null;

        // Precompute grid-row lookups by dialog line
        int[] lineToCellRow = new int[GRID_DIALOG_LINES];
        int[] lineToHeadRow = new int[GRID_DIALOG_LINES];
        java.util.Arrays.fill(lineToCellRow, -1);
        java.util.Arrays.fill(lineToHeadRow, -1);
        for (int r = 0; r < GRID_ROWS; r++) {
            lineToCellRow[GRID_ROW_CELL_LINES[r]] = r;
            lineToHeadRow[GRID_ROW_HEAD_LINES[r]] = r;
        }

        TextComponent.Builder doc = Component.text();
        for (int line = 0; line < GRID_DIALOG_LINES; line++) {
            if (line > 0) {
                doc.appendNewline();
            }
            if (line == 0) {
                doc.append(buildGridLine0Header());
            } else if (line == 1) {
                doc.append(buildGridLine1Nav(totalParticipants, page, totalPages, canPrev, canNext, prevHover, prevClick, nextHover, nextClick));
            } else if (lineToCellRow[line] >= 0 || lineToHeadRow[line] >= 0) {
                doc.append(buildGridContentLine(
                    session,
                    pageEntries,
                    token,
                    lineToCellRow[line],
                    lineToHeadRow[line]
                ));
            } else {
                doc.append(new GridRowCanvas().finish());
            }
        }
        return doc.build();
    }

    private static @NotNull Component buildGridLine0Header() {
        GridRowCanvas row = new GridRowCanvas();
        row.drawRawBitmapZeroNet(GRID_PANEL_X, GRID_PANEL_L_GLYPH, GRID_PANEL_HALF_WIDTH);
        row.drawRawBitmapZeroNet(GRID_PANEL_X + GRID_PANEL_HALF_WIDTH, GRID_PANEL_R_GLYPH, GRID_PANEL_HALF_WIDTH);

        String heading = "PARTICIPANTS";
        int headingW = measureWidth(heading, true);
        int gap = 5;
        int totalW = CREST_WIDTH + gap + headingW;
        int startX = GRID_CENTER_X - totalW / 2;

        row.drawBitmapZeroNet(startX, 4, ROSTER_CREST_GLYPH, CREST_WIDTH, PALETTE_SPRITE);
        row.drawTextZeroNet(startX + CREST_WIDTH + gap, 4, heading, PALETTE_CARD_GOLD, true);
        return row.finish();
    }

    private static @NotNull Component buildGridLine1Nav(
        int totalParticipants,
        int page,
        int totalPages,
        boolean canPrev,
        boolean canNext,
        @NotNull HoverEvent<Component> prevHover,
        @Nullable ClickEvent prevClick,
        @NotNull HoverEvent<Component> nextHover,
        @Nullable ClickEvent nextClick
    ) {
        GridRowCanvas row = new GridRowCanvas();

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
            + "  |  " + totalParticipants + (totalParticipants == 1 ? " combatant" : " combatants");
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

        row.advanceInteractiveHitbox(PREV_BTN_X, HITBOX_BTN_GLYPH, BTN_WIDTH, prevHover, prevClick);
        row.advanceInteractiveHitbox(NEXT_BTN_X, HITBOX_BTN_GLYPH, BTN_WIDTH, nextHover, nextClick);
        return row.finish();
    }

    private @NotNull Component buildGridContentLine(
        @NotNull CombatSession session,
        @NotNull List<ParticipantEntry> pageEntries,
        @NotNull String token,
        int cellRow,
        int headRow
    ) {
        GridRowCanvas row = new GridRowCanvas();

        // 1. Visual elements for cellRow (gold highlight on self, 13-face 3D isometric skin, distance, name, status)
        if (cellRow >= 0) {
            int offset = GRID_ROW_CELL_OFFSETS[cellRow];
            for (int col = 0; col < GRID_COLS; col++) {
                int cellIndex = cellRow * GRID_COLS + col;
                if (cellIndex >= pageEntries.size()) {
                    break;
                }
                ParticipantEntry entry = pageEntries.get(cellIndex);
                Combatant c = entry.combatant();
                int cellX = GRID_INTERIOR_LEFT_X + col * (CELL_WIDTH + CELL_GAP_X);

                if (entry.isSelf()) {
                    row.drawBitmapZeroNet(cellX, offset, SELF_CARD_GLYPH, CELL_WIDTH, PALETTE_SPRITE);
                }

                // 13-face 3D isometric full-body skin grounded on the recessed left stage (cellX + 4..24)
                row.drawIsometricSkinZeroNet(cellX + 5, offset + 4, c.headComponent(), c.hasSlimArms());

                // Right info stack (cellX + 29..88, 60px wide)
                int infoX = cellX + 29;
                int maxInfoW = 59;

                // Distance / Self badge beside the 10x10 bordered head (cellTop + 7)
                String distTag = entry.isSelf() ? "You" : formatDistance(entry.distance());
                int distPalette = entry.isSelf() ? PALETTE_CARD_GOLD : PALETTE_CARD_MUTED;
                row.drawTextZeroNet(infoX + BORDERED_HEAD_WIDTH + 4, offset + 7, distTag, distPalette, false);

                // Participant name (cellTop + 20)
                String displayName = truncateToPixels(c.displayName(), maxInfoW, false);
                row.drawTextZeroNet(infoX, offset + 20, displayName, PALETTE_CARD_WHITE, false);

                // Compact condition summary (cellTop + 33)
                int condCount = entry.conditions().size();
                String statusText;
                int statusPalette;
                if (condCount == 0) {
                    statusText = "Healthy";
                    statusPalette = PALETTE_CARD_GREEN;
                } else {
                    statusText = condCount == 1 ? "1 cond." : condCount + " cond.";
                    statusPalette = PALETTE_CARD_RED;
                }
                row.drawTextZeroNet(infoX, offset + 33, statusText, statusPalette, false);
            }
        }

        // 2. 10x10 4-corner gradient bordered heads for headRow (may coincide with cellRow on rows 0 and 3)
        if (headRow >= 0) {
            int headDy = GRID_ROW_HEAD_DYS[headRow];
            for (int col = 0; col < GRID_COLS; col++) {
                int cellIndex = headRow * GRID_COLS + col;
                if (cellIndex >= pageEntries.size()) {
                    break;
                }
                ParticipantEntry entry = pageEntries.get(cellIndex);
                Combatant c = entry.combatant();
                int cellX = GRID_INTERIOR_LEFT_X + col * (CELL_WIDTH + CELL_GAP_X);
                row.drawBorderedHeadZeroNet(cellX + 29, headDy, c.headComponent(), session.borderGradient(c.id()));
            }
        }

        // 3. Monotonic left-to-right 92x48 invisible clickable/hoverable card hitboxes for cellRow
        if (cellRow >= 0) {
            int offset = GRID_ROW_CELL_OFFSETS[cellRow];
            String hitGlyph = cellHitboxGlyph(offset);
            for (int col = 0; col < GRID_COLS; col++) {
                int cellIndex = cellRow * GRID_COLS + col;
                if (cellIndex >= pageEntries.size()) {
                    break;
                }
                ParticipantEntry entry = pageEntries.get(cellIndex);
                int cellX = GRID_INTERIOR_LEFT_X + col * (CELL_WIDTH + CELL_GAP_X);
                HoverEvent<Component> hover = HoverEvent.showText(buildGridCellTooltip(session, entry));
                ClickEvent click = ClickEvent.custom(
                    PARTICIPANTS_CLICK_KEY,
                    BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"action\":\"inspect\",\"cell\":\"" + cellIndex + "\"}")
                );
                row.advanceInteractiveHitbox(cellX, hitGlyph, CELL_WIDTH, hover, click);
            }
        }

        return row.finish();
    }

    private static @NotNull Component buildGridCellTooltip(
        @NotNull CombatSession session,
        @NotNull ParticipantEntry entry
    ) {
        Combatant c = entry.combatant();
        TextComponent.Builder tip = Component.text()
            .append(Component.text(c.displayName(), entry.isSelf() ? NamedTextColor.GOLD : NamedTextColor.WHITE, TextDecoration.BOLD));

        if (entry.isSelf()) {
            tip.append(Component.text(" (You)", NamedTextColor.GOLD));
        } else if (entry.distance() != null) {
            tip.append(Component.text(" (" + formatDistance(entry.distance()) + ")", NamedTextColor.GRAY));
        }

        if (session.isCurrentTurn(c.id())) {
            tip.appendNewline().append(Component.text("Current Turn", NamedTextColor.GREEN));
        }

        tip.appendNewline();
        if (entry.conditions().isEmpty()) {
            tip.append(Component.text("Conditions: ", NamedTextColor.GRAY))
                .append(Component.text("None", NamedTextColor.GREEN));
        } else {
            tip.append(Component.text("Conditions (" + entry.conditions().size() + "):", NamedTextColor.GRAY));
            int shown = 0;
            for (ConditionInstance<?> ci : entry.conditions()) {
                if (shown >= 5) {
                    tip.appendNewline()
                        .append(Component.text("  +" + (entry.conditions().size() - shown) + " more...", NamedTextColor.DARK_GRAY));
                    break;
                }
                tip.appendNewline()
                    .append(Component.text("  • ", NamedTextColor.DARK_GRAY))
                    .append(ci.displayComponent());
                shown++;
            }
        }

        tip.appendNewline()
            .appendNewline()
            .append(Component.text("Click to inspect 3D body & conditions", NamedTextColor.YELLOW));
        return tip.build();
    }

    // -------------------------------------------------------------------------
    // Helpers & Strictly Monotonic Row Canvas
    // -------------------------------------------------------------------------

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

    private static @NotNull String formatDistance(@Nullable Double distance) {
        if (distance == null) {
            return "Far";
        }
        return String.format(Locale.ROOT, "%.1fm", distance);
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
            .font(PARTICIPANTS_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }

    private record ParticipantEntry(
        @NotNull Combatant combatant,
        boolean isSelf,
        @Nullable Double distance,
        @NotNull List<ConditionInstance<?>> conditions
    ) {
    }

    private record OpenGridView(
        @NotNull String token,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int page,
        int totalPages,
        @NotNull List<ParticipantEntry> pageEntries,
        @Nullable Consumer<Player> onBackToActions,
        @NotNull Instant expiresAt
    ) {
    }

    /**
     * Strictly monotonic {@code 406px} Dialog row canvas for the 4x4 Participants Grid.
     */
    private static final class GridRowCanvas {
        private final TextComponent.Builder builder = Component.text();
        private int cursor = 0;

        GridRowCanvas() {
            builder.append(invisibleAnchor());
            cursor = 2;
        }

        void drawRawBitmapZeroNet(int x, @NotNull String glyph, int bitmapWidth) {
            Component comp = Component.text(glyph, NamedTextColor.WHITE)
                .font(PARTICIPANTS_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, bitmapWidth + 1, comp);
        }

        void drawBitmapZeroNet(int x, int dy, @NotNull String glyph, int bitmapWidth, int paletteIndex) {
            Component comp = Component.text(glyph, ReceiptGuiContributor.encodeGuiColor(dy, paletteIndex))
                .font(PARTICIPANTS_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);
            appendZeroNet(x, bitmapWidth + 1, comp);
        }

        void drawIsometricSkinZeroNet(
            int originX,
            int dy,
            @NotNull Component headComponent,
            boolean slimArms
        ) {
            for (int faceId = 0; faceId < ISO_FACE_COUNT; faceId++) {
                Component face = headComponent
                    .color(ParticipantsGuiContributor.encodeIsoFaceColor(slimArms, faceId, dy))
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, false)
                    .decoration(TextDecoration.ITALIC, false);
                appendZeroNet(originX, HEAD_ADVANCE, face);
            }
        }

        void drawBorderedHeadZeroNet(
            int boxX,
            int borderDy,
            @NotNull Component headComponent,
            @Nullable BorderColorPalette.BorderGradient borderGradient
        ) {
            if (borderGradient != null) {
                Component border = Component.text(
                        headBorderGlyphForDy(borderDy),
                        TurnQueueHudContributor.borderGradientColor(borderGradient)
                    )
                    .font(PARTICIPANTS_FONT)
                    .shadowColor(ShadowColor.none())
                    .decoration(TextDecoration.BOLD, false)
                    .decoration(TextDecoration.ITALIC, false);
                appendZeroNet(boxX, BORDERED_HEAD_WIDTH + 1, border);
            }
            // PlayerHead default top is lineY - 1, so dy = borderDy + 2 puts 8x8 head 1px inside 10x10 border
            Component positionedHead = headComponent
                .color(ReceiptGuiContributor.encodeGuiColor(borderDy + 2, PALETTE_SPRITE))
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

        void drawCenteredText(int dy, @NotNull String text, int paletteIndex, boolean bold) {
            int width = TurnQueueHudContributor.measureDefaultTextWidth(text, bold);
            drawTextZeroNet(GRID_CENTER_X - width / 2, dy, text, paletteIndex, bold);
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
                .font(PARTICIPANTS_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .hoverEvent(hover);
            if (click != null) {
                hitbox = hitbox.clickEvent(click);
            }
            builder.append(hitbox);
            cursor += hitboxWidth + 1;
        }

        @NotNull Component finish() {
            int rightPad = (GRID_ROW_WIDTH - 2) - cursor;
            if (rightPad != 0) {
                builder.append(TurnQueueHudContributor.space(rightPad));
                cursor += rightPad;
            }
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
