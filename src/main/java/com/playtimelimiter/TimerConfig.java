package com.playtimelimiter;

// Fabric API loader
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Fabric-aware wrapper around {@link TimerStore}: resolves
 * {@code config/playtimelimiter/timers.json} and turns I/O failures into log output, so callers
 * never have to handle them.
 */
public final class TimerConfig {
    private static final String CONFIG_NAME = "timers.json";

    private TimerConfig() {
    }

    /** Resolved lazily — {@link FabricLoader} is only available inside a running game. */
    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir()
            .resolve(PlaytimeLimiter.MOD_ID)
            .resolve(CONFIG_NAME);
    }

    public static void save(Map<UUID, Integer> limits) {
        try {
            TimerStore.save(configPath(), limits);
        } catch (Exception exception) {
            PlaytimeLimiter.LOGGER.error("Failed to save playtime timers config!", exception);
        }
    }

    /** @return the stored limits, or an empty map if the config is missing or unreadable */
    public static Map<UUID, Integer> load() {
        try {
            return TimerStore.load(configPath());
        } catch (Exception exception) {
            PlaytimeLimiter.LOGGER.error("Failed to load playtime timers config!", exception);
            return new LinkedHashMap<>();
        }
    }
}
