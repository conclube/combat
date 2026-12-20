package com.example.combat.stats;

import com.example.combat.session.Combatant;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Stores and persists player {@link CombatStats} in {@code stats.yml} and tracks
 * runtime stats for combat dummy NPCs. All participants start at {@code 0} in every stat.
 */
public final class StatsManager {

    private static final String PLAYERS_SECTION = "players";

    private final JavaPlugin plugin;
    private final File statsFile;
    private final Map<UUID, CombatStats> playerStats = new HashMap<>();
    private final Map<UUID, CombatStats> dummyStats = new HashMap<>();

    public StatsManager(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
        this.statsFile = new File(plugin.getDataFolder(), "stats.yml");
    }

    public void load() {
        playerStats.clear();
        if (!statsFile.exists()) {
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(statsFile);
        ConfigurationSection players = yaml.getConfigurationSection(PLAYERS_SECTION);
        if (players == null) {
            return;
        }

        for (String uuidKey : players.getKeys(false)) {
            UUID playerId;
            try {
                playerId = UUID.fromString(uuidKey);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Skipping invalid player UUID in stats.yml: " + uuidKey);
                continue;
            }

            ConfigurationSection entry = players.getConfigurationSection(uuidKey);
            if (entry == null) {
                continue;
            }

            CombatStats parsed = readStats(entry);
            if (!parsed.isAllZero()) {
                playerStats.put(playerId, parsed);
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, CombatStats> entry : playerStats.entrySet()) {
            CombatStats stats = entry.getValue();
            if (stats.isAllZero()) {
                continue;
            }
            String basePath = PLAYERS_SECTION + "." + entry.getKey();
            for (StatType stat : StatType.values()) {
                yaml.set(basePath + "." + stat.configKey(), stats.score(stat));
            }
        }

        try {
            File parent = statsFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            yaml.save(statsFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save stats.yml", e);
        }
    }

    public @NotNull CombatStats playerStats(@NotNull UUID playerId) {
        return playerStats.getOrDefault(playerId, CombatStats.zero());
    }

    public void setPlayerStats(@NotNull UUID playerId, @NotNull CombatStats stats) {
        if (stats.isAllZero()) {
            playerStats.remove(playerId);
        } else {
            playerStats.put(playerId, stats);
        }
        save();
    }

    public @NotNull CombatStats setPlayerStat(@NotNull UUID playerId, @NotNull StatType stat, int value) {
        CombatStats updated = playerStats(playerId).withScore(stat, value);
        setPlayerStats(playerId, updated);
        return updated;
    }

    public @NotNull CombatStats dummyStats(@NotNull UUID dummyEntityId) {
        return dummyStats.getOrDefault(dummyEntityId, CombatStats.zero());
    }

    public void setDummyStats(@NotNull UUID dummyEntityId, @NotNull CombatStats stats) {
        if (stats.isAllZero()) {
            dummyStats.remove(dummyEntityId);
        } else {
            dummyStats.put(dummyEntityId, stats);
        }
    }

    public void removeDummyStats(@NotNull UUID dummyEntityId) {
        dummyStats.remove(dummyEntityId);
    }

    public @NotNull CombatStats statsOf(@NotNull Combatant combatant) {
        if (combatant instanceof Combatant.PlayerCombatant) {
            return playerStats(combatant.id());
        }
        return dummyStats(combatant.id());
    }

    private static @NotNull CombatStats readStats(@NotNull ConfigurationSection section) {
        EnumMap<StatType, Integer> scores = new EnumMap<>(StatType.class);
        for (StatType stat : StatType.values()) {
            if (section.isInt(stat.configKey())) {
                scores.put(stat, CombatStats.clamp(section.getInt(stat.configKey())));
            } else {
                scores.put(stat, CombatStats.MIN_SCORE);
            }
        }
        return new CombatStats(scores);
    }
}
