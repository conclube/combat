package com.example.combat.action;

import com.example.combat.pack.TurnQueueHudContributor;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.entity.Player;
import org.bukkit.inventory.MainHand;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.example.combat.pack.ActionBarContributor.*;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_CARD_WHITE;
import static com.example.combat.pack.ReceiptGuiContributor.PALETTE_INK_DARK;

/**
 * Shared renderer for the non-clickable authentic vanilla Hotbar + Offhand overlay used by all
 * 60 Hz mount-free camera menus ({@link ActionBarGui}, {@link ConditionInspectorGui}, etc.).
 *
 * <p>Because packet-only {@code Interaction} cameras hide the vanilla hotbar HUD and mask the
 * client's hotbar packets empty (without ever mutating the player's server-side inventory), this
 * renderer reads the player's real hotbar, offhand, durability bars, stack counts, and held slot
 * and emits a strictly zero-net-width component block anchored on {@code (centerX, guiScaledHeight)}
 * via {@code r == 219} and {@code r == 231} in {@code text.vsh}.</p>
 */
public final class HotbarOverlayRenderer {

    private static final int HEAD_ADVANCE = 8;

    private HotbarOverlayRenderer() {
    }

    public record HotbarSnapshot(
        @NotNull List<HotbarItemResolver.HotbarItemView> hotbarSlots, // always size 9, nullable elements
        @Nullable HotbarItemResolver.HotbarItemView offhandItem,
        int heldSlot,
        boolean offhandOnLeft,
        @NotNull String fingerprint
    ) {
    }

    /**
     * Captures the player's real server-side hotbar slots ({@code 0..8}), offhand item, held slot,
     * and main-hand side on the main server thread.
     */
    public static @NotNull HotbarSnapshot capture(@NotNull Player viewer) {
        PlayerInventory inv = viewer.getInventory();
        int held = Math.clamp(inv.getHeldItemSlot(), 0, 8);
        boolean offhandOnLeft = viewer.getMainHand() == MainHand.RIGHT;
        List<HotbarItemResolver.HotbarItemView> slots = new ArrayList<>(9);
        StringBuilder fp = new StringBuilder();
        fp.append(held).append('|').append(offhandOnLeft ? 'L' : 'R');
        for (int i = 0; i < 9; i++) {
            HotbarItemResolver.HotbarItemView view = HotbarItemResolver.resolve(inv.getItem(i));
            slots.add(view);
            fp.append('|').append(view != null ? view.fingerprint() : "-");
        }
        HotbarItemResolver.HotbarItemView offhand = HotbarItemResolver.resolve(inv.getItemInOffHand());
        fp.append('|').append(offhand != null ? offhand.fingerprint() : "-");
        return new HotbarSnapshot(Collections.unmodifiableList(slots), offhand, held, offhandOnLeft, fp.toString());
    }

    /**
     * Appends the non-clickable vanilla hotbar frame, active slot selection border, optional offhand
     * frame, and all populated 2D/3D items, durability bars, and stack counts onto a zero-net-width
     * BossBar {@link TextComponent.Builder}. Leaves horizontal cursor advance at {@code 0}.
     */
    public static void append(@NotNull TextComponent.Builder b, @NotNull HotbarSnapshot hotbar) {
        // 1. Vanilla hotbar background (182x22) + selected slot border (24x23) + offhand frame (29x24 if non-empty)
        appendHotbarAtlasSprite(b, HotbarItemResolver.ATLAS_GUI, HotbarItemResolver.SPRITE_HOTBAR, HOTBAR_FRAME_MAIN, 0);
        appendHotbarAtlasSprite(
            b,
            HotbarItemResolver.ATLAS_GUI,
            HotbarItemResolver.SPRITE_HOTBAR_SELECTION,
            HOTBAR_FRAME_SELECTION,
            hotbar.heldSlot()
        );
        if (hotbar.offhandItem() != null) {
            if (hotbar.offhandOnLeft()) {
                appendHotbarAtlasSprite(
                    b,
                    HotbarItemResolver.ATLAS_GUI,
                    HotbarItemResolver.SPRITE_OFFHAND_LEFT,
                    HOTBAR_FRAME_OFFHAND_LEFT,
                    0
                );
            } else {
                appendHotbarAtlasSprite(
                    b,
                    HotbarItemResolver.ATLAS_GUI,
                    HotbarItemResolver.SPRITE_OFFHAND_RIGHT,
                    HOTBAR_FRAME_OFFHAND_RIGHT,
                    0
                );
            }
        }

        // 2. All 9 hotbar items + offhand item (2D sprites, 3D isometric blocks, player heads, shields, durability, stack counts)
        for (int slot = 0; slot < hotbar.hotbarSlots().size(); slot++) {
            HotbarItemResolver.HotbarItemView item = hotbar.hotbarSlots().get(slot);
            if (item != null) {
                appendHotbarItem(b, slot, item);
            }
        }
        if (hotbar.offhandItem() != null) {
            int offhandSlotCode = hotbar.offhandOnLeft() ? HOTBAR_SLOT_OFFHAND_LEFT : HOTBAR_SLOT_OFFHAND_RIGHT;
            appendHotbarItem(b, offhandSlotCode, hotbar.offhandItem());
        }
    }

    private static void appendHotbarItem(
        @NotNull TextComponent.Builder b,
        int slotCode,
        @NotNull HotbarItemResolver.HotbarItemView item
    ) {
        switch (item.kind()) {
            case PLAYER_HEAD -> {
                if (item.playerHeadComponent() != null) {
                    b.append(item.playerHeadComponent()
                        .color(encodeHotbarColor(slotCode, HotbarItemResolver.MODE_FLAT_WHITE))
                        .shadowColor(ShadowColor.none()));
                    appendMove(b, -HEAD_ADVANCE);
                }
            }
            case SHIELD -> {
                b.append(Component.text(ITEM_SHIELD_GLYPH)
                    .font(ACTIONBAR_FONT)
                    .color(encodeHotbarColor(slotCode, HotbarItemResolver.MODE_FLAT_WHITE))
                    .shadowColor(ShadowColor.none()));
                appendMove(b, -9); // 16x16 bitmap at height=8 -> advance = 9
            }
            case FLAT_LAYERS, CUBE_3D -> {
                for (HotbarItemResolver.SpriteLayer layer : item.layers()) {
                    appendHotbarAtlasSprite(b, layer.atlas(), layer.sprite(), slotCode, layer.modeCode());
                }
            }
        }

        // Durability bar (exact vanilla 13x2 black track + colored width x 1 fill at y + 13)
        if (item.durabilityBarWidth() > 0) {
            b.append(Component.text(WHITE_PX_GLYPH)
                .font(ACTIONBAR_FONT)
                .color(encodeHotbarColor(HOTBAR_DURABILITY_BG_BASE + slotCode, 0))
                .shadowColor(ShadowColor.none()));
            appendMove(b, -9); // 8x8 white px -> advance = 9
            int fillPayload = ((item.durabilityBarWidth() & 15) << 4) | (item.durabilityColorBucket() & 15);
            b.append(Component.text(WHITE_PX_GLYPH)
                .font(ACTIONBAR_FONT)
                .color(encodeHotbarColor(HOTBAR_DURABILITY_FILL_BASE + slotCode, fillPayload))
                .shadowColor(ShadowColor.none()));
            appendMove(b, -9);
        }

        // Stack count (2..99) right-aligned at bottom-right of slot with crisp dark drop shadow
        if (item.amount() > 1) {
            String countStr = String.valueOf(item.amount());
            int countW = TurnQueueHudContributor.measureDefaultTextWidth(countStr, false);
            int slotX = (slotCode <= 8)
                ? (-88 + slotCode * 20)
                : ((slotCode == HOTBAR_SLOT_OFFHAND_LEFT) ? -117 : 101);
            int textX = slotX + 17 - countW;
            // Drop shadow (+1, +1) then bright white foreground at distFromBottom = 10 (y = guiHeight - 10)
            appendBottomText(b, textX + 1, 9, countStr, countW, PALETTE_INK_DARK);
            appendBottomText(b, textX, 10, countStr, countW, PALETTE_CARD_WHITE);
        }
    }

    private static void appendHotbarAtlasSprite(
        @NotNull TextComponent.Builder b,
        @NotNull Key atlas,
        @NotNull Key sprite,
        int slotOrFrameCode,
        int modeOrPayload
    ) {
        // Emitted at relX = 0 (advance = 8, then space(-8)) so text.vsh identifies left/right via (pos.x - centerX) > 1.0
        b.append(Component.object(ObjectContents.sprite(atlas, sprite))
            .color(encodeHotbarColor(slotOrFrameCode, modeOrPayload))
            .shadowColor(ShadowColor.none()));
        appendMove(b, -8);
    }

    private static void appendBottomText(
        @NotNull TextComponent.Builder b,
        int relX,
        int distFromBottom,
        @NotNull String text,
        int width,
        int paletteIndex
    ) {
        appendMove(b, relX);
        b.append(Component.text(text, encodeTextColor(distFromBottom, paletteIndex))
            .font(TurnQueueHudContributor.DEFAULT_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false));
        appendMove(b, -(relX + width));
    }

    private static void appendMove(@NotNull TextComponent.Builder b, int px) {
        if (px == 0) {
            return;
        }
        b.append(TurnQueueHudContributor.space(px));
    }
}
