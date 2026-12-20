package com.example.combat.pack;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;

public record PackConfig(
    boolean enabled,
    @NotNull String bindHost,
    @NotNull String publicHost,
    int port,
    @NotNull String publicUrl,
    boolean validMinecraftClientsOnly,
    boolean required,
    boolean replace,
    @Nullable Component prompt,
    @NotNull Component description,
    boolean mergeBetterModel,
    boolean writeDebugZip
) {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    public static @NotNull PackConfig from(@NotNull FileConfiguration root) {
        ConfigurationSection section = root.getConfigurationSection("resource-pack");
        if (section == null) {
            return new PackConfig(
                true,
                "0.0.0.0",
                "127.0.0.1",
                7270,
                "",
                false,
                true,
                true,
                Component.text("Combat requires the server resource pack."),
                Component.text("Combat Server Resource Pack"),
                true,
                false
            );
        }

        boolean enabled = section.getBoolean("enabled", true);
        String bindHost = section.getString("bind-host", "0.0.0.0").trim();
        String publicHost = section.getString("public-host", "127.0.0.1").trim();
        int port = section.getInt("port", 7270);
        String publicUrl = section.getString("public-url", "").trim();
        boolean validOnly = section.getBoolean("valid-minecraft-clients-only", false);
        boolean required = section.getBoolean("required", true);
        boolean replace = section.getBoolean("replace", true);

        String rawPrompt = section.getString("prompt", "").trim();
        Component prompt = rawPrompt.isEmpty() ? null : MINI_MESSAGE.deserialize(rawPrompt);

        String rawDescription = section.getString("description", "<gold>Combat Server Resource Pack</gold>").trim();
        Component description = rawDescription.isEmpty()
            ? Component.text("Combat Server Resource Pack")
            : MINI_MESSAGE.deserialize(rawDescription);

        boolean mergeBetterModel = section.getBoolean("merge-bettermodel", true);
        boolean writeDebugZip = section.getBoolean("write-debug-zip", false);

        return new PackConfig(
            enabled,
            bindHost.isEmpty() ? "0.0.0.0" : bindHost,
            publicHost.isEmpty() ? "127.0.0.1" : publicHost,
            port,
            publicUrl,
            validOnly,
            required,
            replace,
            prompt,
            description,
            mergeBetterModel,
            writeDebugZip
        );
    }

    public @NotNull String baseUrl() {
        String base = publicUrl.isEmpty()
            ? "http://" + publicHost + ":" + port
            : publicUrl;
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public @NotNull URI packUri(@NotNull String sha1Hash) {
        return URI.create(baseUrl() + "/" + sha1Hash + ".zip");
    }

    public boolean sameServerBinding(@NotNull PackConfig other) {
        return enabled == other.enabled
            && port == other.port
            && bindHost.equals(other.bindHost);
    }
}
