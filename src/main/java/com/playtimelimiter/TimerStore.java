package com.playtimelimiter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Reads and writes the {@code UUID -> limit seconds} map as JSON at an explicit path.
 *
 * <p>UUIDs are stored as strings because Gson cannot use {@link UUID} as a map key.
 * {@link TimerConfig} supplies the real config location and handles failures.
 */
public final class TimerStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STRING_KEYED_MAP = new TypeToken<Map<String, Integer>>() {}.getType();

    private TimerStore() {
    }

    /** Writes the limits, creating parent directories as needed. */
    public static void save(Path path, Map<UUID, Integer> limits) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Map<String, Integer> serializable = new LinkedHashMap<>();
        limits.forEach((uuid, seconds) -> serializable.put(uuid.toString(), seconds));

        Files.writeString(path, GSON.toJson(serializable));
    }

    /**
     * Loads the limits, returning an empty map when the file does not exist or holds JSON null.
     *
     * <p>Entries with an unparseable UUID key or a null value are skipped instead of failing the
     * whole load, so one hand-edited line cannot wipe every other player's timer.
     *
     * @throws IOException the file exists but cannot be read
     * @throws com.google.gson.JsonSyntaxException the file is not a JSON object of integers
     */
    public static Map<UUID, Integer> load(Path path) throws IOException {
        Map<UUID, Integer> limits = new LinkedHashMap<>();
        if (!Files.exists(path)) {
            return limits;
        }

        Map<String, Integer> serializable = GSON.fromJson(Files.readString(path), STRING_KEYED_MAP);
        if (serializable == null) {
            return limits;
        }

        for (Map.Entry<String, Integer> entry : serializable.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            try {
                limits.put(UUID.fromString(entry.getKey()), entry.getValue());
            } catch (IllegalArgumentException malformedUuid) {
                // Keep the rest of the file usable.
            }
        }

        return limits;
    }
}
