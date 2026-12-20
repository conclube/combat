package com.example.combat.pack;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import team.unnamed.creative.ResourcePack;
import team.unnamed.creative.base.Writable;
import team.unnamed.creative.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Consumer;

/**
 * Contributes fully transparent PNG sprites for the {@link BossBar.Color#WHITE} bossbar
 * so combat UI bossbars can render text and player-head components without a visible bar.
 */
public final class InvisibleBossBarContributor implements Consumer<ResourcePack> {

    public static final BossBar.Color INVISIBLE_COLOR = BossBar.Color.WHITE;
    public static final BossBar.Overlay INVISIBLE_OVERLAY = BossBar.Overlay.PROGRESS;

    private static final int VANILLA_BOSS_BAR_WIDTH = 182;
    private static final int VANILLA_BOSS_BAR_HEIGHT = 5;

    private static final Key WHITE_BACKGROUND_KEY = Key.key(
        "minecraft",
        "gui/sprites/boss_bar/white_background.png"
    );
    private static final Key WHITE_PROGRESS_KEY = Key.key(
        "minecraft",
        "gui/sprites/boss_bar/white_progress.png"
    );

    private static final byte[] TRANSPARENT_BAR_PNG = createTransparentPng(
        VANILLA_BOSS_BAR_WIDTH,
        VANILLA_BOSS_BAR_HEIGHT
    );

    @Override
    public void accept(@NotNull ResourcePack resourcePack) {
        Writable transparent = Writable.bytes(TRANSPARENT_BAR_PNG);
        resourcePack.texture(Texture.texture(WHITE_BACKGROUND_KEY, transparent));
        resourcePack.texture(Texture.texture(WHITE_PROGRESS_KEY, transparent));
    }

    private static byte[] createTransparentPng(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate transparent bossbar PNG", e);
        }
    }
}
