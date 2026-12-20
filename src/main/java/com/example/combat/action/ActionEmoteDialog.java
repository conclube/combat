package com.example.combat.action;

import com.example.combat.command.EmoteCommand;
import com.example.combat.condition.ConditionManager;
import com.example.combat.pack.BodyDollContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Post-receipt roleplay emote dialog allowing the active combatant to type an emote message,
 * adjust their Chat Width ({@code 40px..320px}, matching vanilla Minecraft Client Chat Settings),
 * preview the exact left-aligned Minecraft chat rendering (normal non-bold font, drop shadow,
 * translucent black chat bar, exact line wrapping), and commit the punch &amp; turn end on send.
 */
@SuppressWarnings("UnstableApiUsage")
public final class ActionEmoteDialog {

    // Exact vanilla Minecraft ChatComponent.getWidth bounds (Options -> Chat Settings -> Width)
    public static final int MIN_CHAT_WIDTH = 40;
    public static final int MAX_CHAT_WIDTH = 320;
    public static final int DEFAULT_CHAT_WIDTH = 320;

    private static final String EMOTE_INPUT_KEY = "emote_message";
    private static final String CHAT_WIDTH_INPUT_KEY = "chat_width";
    private static final int MAX_EMOTE_LENGTH = 256;
    private static final int HEADER_BODY_WIDTH = 320;
    private static final int INPUT_WIDTH = 300;
    private static final int CHAT_LEFT_PADDING = 4;  // vanilla ChatComponent pose.translate(4, 0) & fill(-4, ...)
    private static final int CHAT_RIGHT_PADDING = 8; // vanilla ChatComponent fill(..., maxWidth + 4 + 4)
    private static final int CHAT_WRAP_INDENT = 4;   // vanilla ComponentRenderUtils.INDENT (" " = 4px)
    private static final Duration DIALOG_LIFETIME = Duration.ofMinutes(15);

    private ActionEmoteDialog() {
    }

    public static int clampChatWidth(int width) {
        return Math.clamp(width, MIN_CHAT_WIDTH, MAX_CHAT_WIDTH);
    }

    public static void open(
        @NotNull Player viewer,
        @NotNull String actorName,
        @NotNull PunchReceiptGui.PunchReceipt receipt,
        @NotNull String initialDraft,
        int chatWidth,
        boolean previewConfirmed,
        @Nullable String errorMessage,
        @NotNull Consumer<String> onDraftChanged,
        @NotNull IntConsumer onChatWidthChanged,
        @NotNull BiConsumer<Player, String> onViewReceipt,
        @NotNull BiConsumer<Player, String> onSend
    ) {
        if (!viewer.isOnline()) {
            return;
        }

        int clampedWidth = clampChatWidth(chatWidth);
        String safeDraft = initialDraft.length() > MAX_EMOTE_LENGTH
            ? initialDraft.substring(0, MAX_EMOTE_LENGTH)
            : initialDraft;

        List<DialogBody> bodyEntries = new ArrayList<>();
        bodyEntries.add(DialogBody.plainMessage(buildActionRecap(receipt), HEADER_BODY_WIDTH));
        bodyEntries.add(DialogBody.plainMessage(buildPreviewHeader(clampedWidth, previewConfirmed), HEADER_BODY_WIDTH));

        // Authentic Minecraft chat preview box: exact (chatWidth + 12)px wide matching ChatComponent.fill(-4 .. maxWidth + 8)
        int chatBoxWidth = clampedWidth + CHAT_LEFT_PADDING + CHAT_RIGHT_PADDING;
        bodyEntries.add(DialogBody.plainMessage(
            buildVanillaChatBox(actorName, safeDraft, clampedWidth),
            chatBoxWidth + 16
        ));

        if (errorMessage != null && !errorMessage.isBlank()) {
            bodyEntries.add(DialogBody.plainMessage(
                Component.text(errorMessage, NamedTextColor.RED).decoration(TextDecoration.BOLD, false),
                HEADER_BODY_WIDTH
            ));
        }

        DialogInput emoteInput = DialogInput.text(
                EMOTE_INPUT_KEY,
                Component.text("Emote Message (typed after \"" + actorName + " \")", NamedTextColor.GRAY)
            )
            .width(INPUT_WIDTH)
            .initial(safeDraft)
            .maxLength(MAX_EMOTE_LENGTH)
            .multiline(TextDialogInput.MultilineOptions.create(3, 46))
            .build();

        DialogInput chatWidthSlider = DialogInput.numberRange(
                CHAT_WIDTH_INPUT_KEY,
                Component.text("Chat Width", NamedTextColor.WHITE),
                MIN_CHAT_WIDTH,
                MAX_CHAT_WIDTH
            )
            .width(240)
            .labelFormat("options.pixel_value")
            .initial((float) clampedWidth)
            .step(1.0f)
            .build();

        ClickCallback.Options clickOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(DIALOG_LIFETIME)
            .build();

        ActionButton previewButton = ActionButton.builder(
                Component.text("Preview Emote", NamedTextColor.AQUA, TextDecoration.BOLD)
            )
            .width(146)
            .tooltip(Component.text("Update the live chat preview with your text and Chat Width.", NamedTextColor.AQUA))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                int updatedWidth = readChatWidth(response.getFloat(CHAT_WIDTH_INPUT_KEY), clampedWidth);
                onChatWidthChanged.accept(updatedWidth);

                String normalized = normalizeEmoteMessage(response.getText(EMOTE_INPUT_KEY));
                onDraftChanged.accept(normalized);

                open(
                    clicker,
                    actorName,
                    receipt,
                    normalized,
                    updatedWidth,
                    !normalized.isEmpty(),
                    normalized.isEmpty() && updatedWidth == clampedWidth
                        ? "Type an emote message first to preview it."
                        : null,
                    onDraftChanged,
                    onChatWidthChanged,
                    onViewReceipt,
                    onSend
                );
            }, clickOptions))
            .build();

        ActionButton sendButton = ActionButton.builder(
                Component.text("Send Emote", NamedTextColor.GREEN, TextDecoration.BOLD)
            )
            .width(146)
            .tooltip(Component.text("Send this emote, apply any injury condition, and end your turn.", NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                int updatedWidth = readChatWidth(response.getFloat(CHAT_WIDTH_INPUT_KEY), clampedWidth);
                onChatWidthChanged.accept(updatedWidth);

                String normalized = normalizeEmoteMessage(response.getText(EMOTE_INPUT_KEY));
                onDraftChanged.accept(normalized);
                if (normalized.isEmpty()) {
                    open(
                        clicker,
                        actorName,
                        receipt,
                        "",
                        updatedWidth,
                        false,
                        "Emote message cannot be empty.",
                        onDraftChanged,
                        onChatWidthChanged,
                        onViewReceipt,
                        onSend
                    );
                    return;
                }
                clicker.closeDialog();
                onSend.accept(clicker, normalized);
            }, clickOptions))
            .build();

        ActionButton viewReceiptButton = ActionButton.builder(
                Component.text("View Receipt", NamedTextColor.GRAY)
            )
            .width(140)
            .tooltip(Component.text("Re-open the combat receipt without losing your typed emote.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                int updatedWidth = readChatWidth(response.getFloat(CHAT_WIDTH_INPUT_KEY), clampedWidth);
                onChatWidthChanged.accept(updatedWidth);

                String normalized = normalizeEmoteMessage(response.getText(EMOTE_INPUT_KEY));
                onDraftChanged.accept(normalized);
                clicker.closeDialog();
                onViewReceipt.accept(clicker, normalized);
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Action Emote", NamedTextColor.GOLD, TextDecoration.BOLD))
                .body(bodyEntries)
                .inputs(List.of(emoteInput, chatWidthSlider))
                .canCloseWithEscape(false)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(List.of(previewButton, sendButton))
                .columns(2)
                .exitAction(viewReceiptButton)
                .build())
        );

        viewer.showDialog(dialog);
    }

    /**
     * Opens a standalone chat preview screen (for {@code /chat-preview}) using the exact same
     * 1:1 vanilla chat box rendering and {@code Chat Width} slider without any combat turn lock.
     */
    public static void openStandalonePreview(
        @NotNull Player viewer,
        @NotNull String initialDraft,
        int chatWidth,
        boolean previewConfirmed,
        @Nullable String errorMessage,
        @NotNull IntConsumer onChatWidthChanged,
        @NotNull BiConsumer<Player, String> onSend
    ) {
        if (!viewer.isOnline()) {
            return;
        }

        String actorName = viewer.getName();
        int clampedWidth = clampChatWidth(chatWidth);
        String safeDraft = initialDraft.length() > MAX_EMOTE_LENGTH
            ? initialDraft.substring(0, MAX_EMOTE_LENGTH)
            : initialDraft;

        List<DialogBody> bodyEntries = new ArrayList<>();
        bodyEntries.add(DialogBody.plainMessage(buildPreviewHeader(clampedWidth, previewConfirmed), HEADER_BODY_WIDTH));

        int chatBoxWidth = clampedWidth + CHAT_LEFT_PADDING + CHAT_RIGHT_PADDING;
        bodyEntries.add(DialogBody.plainMessage(
            buildVanillaChatBox(actorName, safeDraft, clampedWidth),
            chatBoxWidth + 16
        ));

        if (errorMessage != null && !errorMessage.isBlank()) {
            bodyEntries.add(DialogBody.plainMessage(
                Component.text(errorMessage, NamedTextColor.RED).decoration(TextDecoration.BOLD, false),
                HEADER_BODY_WIDTH
            ));
        }

        DialogInput emoteInput = DialogInput.text(
                EMOTE_INPUT_KEY,
                Component.text("Emote Message (typed after \"" + actorName + " \")", NamedTextColor.GRAY)
            )
            .width(INPUT_WIDTH)
            .initial(safeDraft)
            .maxLength(MAX_EMOTE_LENGTH)
            .multiline(TextDialogInput.MultilineOptions.create(3, 46))
            .build();

        DialogInput chatWidthSlider = DialogInput.numberRange(
                CHAT_WIDTH_INPUT_KEY,
                Component.text("Chat Width", NamedTextColor.WHITE),
                MIN_CHAT_WIDTH,
                MAX_CHAT_WIDTH
            )
            .width(240)
            .labelFormat("options.pixel_value")
            .initial((float) clampedWidth)
            .step(1.0f)
            .build();

        ClickCallback.Options clickOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(DIALOG_LIFETIME)
            .build();

        ActionButton previewButton = ActionButton.builder(
                Component.text("Preview Emote", NamedTextColor.AQUA, TextDecoration.BOLD)
            )
            .width(146)
            .tooltip(Component.text("Update the live 1:1 chat preview with your text and Chat Width.", NamedTextColor.AQUA))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                int updatedWidth = readChatWidth(response.getFloat(CHAT_WIDTH_INPUT_KEY), clampedWidth);
                onChatWidthChanged.accept(updatedWidth);

                String normalized = normalizeEmoteMessage(response.getText(EMOTE_INPUT_KEY));
                openStandalonePreview(
                    clicker,
                    normalized,
                    updatedWidth,
                    !normalized.isEmpty(),
                    normalized.isEmpty() && updatedWidth == clampedWidth
                        ? "Type an emote message first to preview it."
                        : null,
                    onChatWidthChanged,
                    onSend
                );
            }, clickOptions))
            .build();

        ActionButton sendButton = ActionButton.builder(
                Component.text("Send Emote", NamedTextColor.GREEN, TextDecoration.BOLD)
            )
            .width(146)
            .tooltip(Component.text("Send this message as /emote (15 block radius).", NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                int updatedWidth = readChatWidth(response.getFloat(CHAT_WIDTH_INPUT_KEY), clampedWidth);
                onChatWidthChanged.accept(updatedWidth);

                String normalized = normalizeEmoteMessage(response.getText(EMOTE_INPUT_KEY));
                if (normalized.isEmpty()) {
                    openStandalonePreview(
                        clicker,
                        "",
                        updatedWidth,
                        false,
                        "Emote message cannot be empty.",
                        onChatWidthChanged,
                        onSend
                    );
                    return;
                }
                clicker.closeDialog();
                onSend.accept(clicker, normalized);
            }, clickOptions))
            .build();

        ActionButton closeButton = ActionButton.builder(
                Component.text("Close", NamedTextColor.GRAY)
            )
            .width(140)
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                int updatedWidth = readChatWidth(response.getFloat(CHAT_WIDTH_INPUT_KEY), clampedWidth);
                onChatWidthChanged.accept(updatedWidth);
                clicker.closeDialog();
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Chat Preview", NamedTextColor.GOLD, TextDecoration.BOLD))
                .body(bodyEntries)
                .inputs(List.of(emoteInput, chatWidthSlider))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(List.of(previewButton, sendButton))
                .columns(2)
                .exitAction(closeButton)
                .build())
        );

        viewer.showDialog(dialog);
    }

    private static int readChatWidth(@Nullable Float raw, int fallback) {
        if (raw == null || Float.isNaN(raw)) {
            return fallback;
        }
        return clampChatWidth(Math.round(raw));
    }

    private static @NotNull Component buildActionRecap(@NotNull PunchReceiptGui.PunchReceipt receipt) {
        Component outcome;
        if (!receipt.hit()) {
            outcome = Component.text("MISS", NamedTextColor.RED, TextDecoration.BOLD);
        } else if (!receipt.injuryTriggered() || receipt.injuryPromotion() == null) {
            outcome = Component.text("HIT, no injury", NamedTextColor.AQUA, TextDecoration.BOLD);
        } else {
            ConditionManager.BodyInjuryPromotion promo = receipt.injuryPromotion();
            outcome = switch (promo.status()) {
                case ADDED -> Component.text()
                    .append(Component.text("Inflicts ", NamedTextColor.GRAY))
                    .append(promo.current().displayComponent())
                    .build();
                case PROMOTED -> Component.text()
                    .append(Component.text("Promotes to ", NamedTextColor.GRAY))
                    .append(promo.current().displayComponent())
                    .build();
                case ALREADY_MAX -> Component.text()
                    .append(Component.text("Already ", NamedTextColor.GRAY))
                    .append(promo.current().displayComponent())
                    .build();
            };
        }

        return Component.text()
            .append(Component.text("Pending Outcome: ", NamedTextColor.GRAY))
            .append(Component.text("Punch -> " + receipt.targetName() + "'s " + receipt.bodyPart().inlineName(), NamedTextColor.WHITE))
            .append(Component.text(" (", NamedTextColor.DARK_GRAY))
            .append(outcome)
            .append(Component.text(")", NamedTextColor.DARK_GRAY))
            .appendNewline()
            .append(Component.text(
                "Conditions are applied and your turn ends once you send your emote.",
                NamedTextColor.DARK_GRAY
            ))
            .build();
    }

    private static @NotNull Component buildPreviewHeader(int chatWidth, boolean previewConfirmed) {
        TextComponent.Builder header = Component.text()
            .append(Component.text("Chat Preview", NamedTextColor.GOLD, TextDecoration.BOLD))
            .append(Component.text(" (" + chatWidth + "px, 15 block radius)", NamedTextColor.GRAY));
        if (previewConfirmed) {
            header.append(Component.text("  —  Updated", NamedTextColor.GREEN));
        }
        return header.build();
    }

    /**
     * Renders an authentic left-aligned vanilla Minecraft chat box ({@code chatWidth + 12}px wide,
     * translucent {@code #80000000} backdrop matching {@code ChatComponent#render}, 4px left margin,
     * 4px wrapped continuation-line indent matching {@code ComponentRenderUtils#INDENT}, normal
     * non-bold white {@code minecraft:default} font with vanilla drop shadow, and exact pixel
     * word wrapping matching {@code StringSplitter#splitLines}).
     */
    private static @NotNull Component buildVanillaChatBox(
        @NotNull String actorName,
        @NotNull String draft,
        int chatWidth
    ) {
        int barWidth = chatWidth + CHAT_LEFT_PADDING + CHAT_RIGHT_PADDING;
        if (draft.isEmpty()) {
            String placeholder = actorName + " <type your emote below...>";
            List<String> wrapped = wrapChatLines(placeholder, chatWidth);
            int actorPrefixLen = actorName.length() + 1;
            int consumed = 0;

            TextComponent.Builder doc = Component.text();
            for (int i = 0; i < wrapped.size(); i++) {
                if (i > 0) {
                    doc.appendNewline();
                }
                String line = wrapped.get(i);
                int lineW = TurnQueueHudContributor.measureDefaultTextWidth(line, false);

                Component lineContent;
                if (consumed < actorPrefixLen) {
                    int split = Math.min(line.length(), actorPrefixLen - consumed);
                    String namePart = line.substring(0, split);
                    String hintPart = line.substring(split);
                    TextComponent.Builder seg = Component.text()
                        .append(vanillaChatText(namePart, NamedTextColor.WHITE, false));
                    if (!hintPart.isEmpty()) {
                        seg.append(vanillaChatText(hintPart, NamedTextColor.GRAY, true));
                    }
                    lineContent = seg.build();
                } else {
                    lineContent = vanillaChatText(line, NamedTextColor.GRAY, true);
                }
                consumed += line.length() + 1;

                doc.append(buildChatBoxRow(barWidth, lineContent, lineW, i > 0, false));
            }
            return doc.build();
        }

        List<Component> rows = buildVanillaEmoteChatLines(actorName, draft, chatWidth, false);
        TextComponent.Builder doc = Component.text();
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                doc.appendNewline();
            }
            doc.append(rows.get(i));
        }
        return doc.build();
    }

    /**
     * Builds the individual left-aligned vanilla Minecraft chat preview rows for an emote
     * ({@link EmoteCommand#formatEmoteText(String, String)}) at {@code chatWidth} pixels
     * (translucent {@code #80000000} backdrop {@code chatWidth + 12}px wide, 4px left margin,
     * 4px wrapped continuation-line indent matching {@code ComponentRenderUtils#INDENT}, normal
     * non-bold white {@code minecraft:default} text with vanilla drop shadow).
     *
     * @param tooltipLineHeight {@code true} to use the {@code 10px}-tall backdrop bar matching
     *                          {@code ClientTextTooltip#getHeight} so wrapped lines tile seamlessly
     *                          inside hover tooltips; {@code false} for {@code 9px} dialog lines.
     */
    public static @NotNull List<Component> buildVanillaEmoteChatLines(
        @NotNull String actorName,
        @NotNull String emoteMessage,
        int chatWidth,
        boolean tooltipLineHeight
    ) {
        int clampedWidth = clampChatWidth(chatWidth);
        int barWidth = clampedWidth + CHAT_LEFT_PADDING + CHAT_RIGHT_PADDING;
        String fullMessage = EmoteCommand.formatEmoteText(actorName, emoteMessage);
        List<String> lines = wrapChatLines(fullMessage, clampedWidth);

        List<Component> rows = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int lineW = TurnQueueHudContributor.measureDefaultTextWidth(line, false);
            Component lineContent = vanillaChatText(line, NamedTextColor.WHITE, false);
            rows.add(buildChatBoxRow(barWidth, lineContent, lineW, i > 0, tooltipLineHeight));
        }
        return rows;
    }

    private static @NotNull Component buildChatBoxRow(
        int barWidth,
        @NotNull Component textContent,
        int textWidth,
        boolean wrappedContinuation,
        boolean tooltipLineHeight
    ) {
        // 1. Translucent #80000000 chat bar stretched in text.vsh from x=0 to x=barWidth (CPU advance = 3)
        Component backdrop = Component.text(
                tooltipLineHeight ? BodyDollContributor.CHAT_BAR_TOOLTIP_GLYPH : BodyDollContributor.CHAT_BAR_GLYPH,
                BodyDollContributor.encodeChatBarWidthColor(barWidth)
            )
            .font(BodyDollContributor.DOLL_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);

        // 2. Vanilla ChatComponent left pad = 4px (+ 4px ComponentRenderUtils.INDENT on wrapped lines)
        int textStartX = CHAT_LEFT_PADDING + (wrappedContinuation ? CHAT_WRAP_INDENT : 0);
        int leadSpace = textStartX - BodyDollContributor.CHAT_BAR_ADVANCE; // 1px on line 0, 5px on wrapped lines

        // 3. Draw textContent at x = textStartX .. textStartX + textWidth
        // 4. Pad right to barWidth - 2, then emit 1px invisible anchor (advance = 2, NO trailing negative space)
        //    so cumulative width rises monotonically to exact barWidth and FocusableTextWidget#updateHeight()
        //    never splits a row on the anchor.
        int rightPad = Math.max(0, (barWidth - 2) - (textStartX + textWidth));
        Component anchor = Component.text(BodyDollContributor.rowAnchorGlyph(), NamedTextColor.WHITE)
            .font(BodyDollContributor.DOLL_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);

        TextComponent.Builder row = Component.text()
            .color(NamedTextColor.WHITE)
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false)
            .append(backdrop)
            .append(TurnQueueHudContributor.space(leadSpace))
            .append(textContent);
        if (rightPad > 0) {
            row.append(TurnQueueHudContributor.space(rightPad));
        }
        row.append(anchor);
        return row.build();
    }

    private static @NotNull Component vanillaChatText(
        @NotNull String text,
        @NotNull NamedTextColor color,
        boolean italic
    ) {
        // Explicit non-bold minecraft:default with default vanilla black drop shadow (no ShadowColor.none())
        return Component.text(text, color)
            .font(TurnQueueHudContributor.DEFAULT_FONT)
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, italic)
            .decoration(TextDecoration.UNDERLINED, false)
            .decoration(TextDecoration.OBFUSCATED, false);
    }

    /**
     * Word-wraps {@code text} at {@code maxWidth} pixels in vanilla {@code minecraft:default}
     * font, matching Minecraft's {@code StringSplitter#splitLines} chat wrapping behavior.
     */
    public static @NotNull List<String> wrapChatLines(@NotNull String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text.isEmpty()) {
            lines.add("");
            return lines;
        }

        int effectiveMax = Math.max(12, maxWidth);
        int len = text.length();
        int lineStart = 0;

        while (lineStart < len) {
            int width = 0;
            int lastSpace = -1;
            int i = lineStart;

            while (i < len) {
                char ch = text.charAt(i);
                int charW = TurnQueueHudContributor.measureDefaultTextWidth(String.valueOf(ch), false);
                if (width + charW > effectiveMax) {
                    break;
                }
                width += charW;
                if (ch == ' ') {
                    lastSpace = i;
                }
                i++;
            }

            if (i >= len) {
                lines.add(text.substring(lineStart));
                break;
            }

            if (text.charAt(i) == ' ') {
                lines.add(text.substring(lineStart, i));
                lineStart = i + 1;
            } else if (lastSpace >= lineStart) {
                lines.add(text.substring(lineStart, lastSpace));
                lineStart = lastSpace + 1;
            } else {
                // Single unbroken token exceeds maxWidth: hard-break at the last fitting character
                int breakAt = Math.max(lineStart + 1, i);
                lines.add(text.substring(lineStart, breakAt));
                lineStart = breakAt;
            }
        }

        if (lines.isEmpty()) {
            lines.add("");
        }
        return lines;
    }

    private static @NotNull String normalizeEmoteMessage(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String collapsed = raw.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        if (collapsed.length() > MAX_EMOTE_LENGTH) {
            return collapsed.substring(0, MAX_EMOTE_LENGTH).trim();
        }
        return collapsed;
    }
}
