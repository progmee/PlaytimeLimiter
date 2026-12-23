package com.playtimelimiter;

import com.google.gson.JsonSyntaxException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimerStoreTest {
    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @TempDir
    Path tempDir;

    private Path configFile() {
        return tempDir.resolve("playtimelimiter").resolve("timers.json");
    }

    @Test
    void savesAndLoadsTheSameLimits() throws IOException {
        Map<UUID, Integer> limits = new LinkedHashMap<>();
        limits.put(ALICE, 3600);
        limits.put(BOB, 60);

        TimerStore.save(configFile(), limits);

        assertEquals(limits, TimerStore.load(configFile()));
    }

    @Test
    void createsMissingParentDirectories() throws IOException {
        TimerStore.save(configFile(), Map.of(ALICE, 60));

        assertTrue(Files.exists(configFile()));
    }

    @Test
    void overwritesAPreviousSaveInsteadOfMerging() throws IOException {
        TimerStore.save(configFile(), Map.of(ALICE, 60));
        TimerStore.save(configFile(), Map.of(BOB, 120));

        assertEquals(Map.of(BOB, 120), TimerStore.load(configFile()));
    }

    @Test
    void storesUuidsAsStringKeys() throws IOException {
        TimerStore.save(configFile(), Map.of(ALICE, 60));

        assertTrue(Files.readString(configFile()).contains("\"" + ALICE + "\""),
            "UUID keys must be serialised as strings for Gson to read them back");
    }

    @Test
    void loadsAnEmptyMapWhenTheFileIsMissing() throws IOException {
        assertTrue(TimerStore.load(configFile()).isEmpty());
    }

    @Test
    void loadsAnEmptyMapFromAnEmptyJsonObject() throws IOException {
        writeConfig("{}");

        assertTrue(TimerStore.load(configFile()).isEmpty());
    }

    @Test
    void loadsAnEmptyMapFromAnEmptyFile() throws IOException {
        writeConfig("");

        assertTrue(TimerStore.load(configFile()).isEmpty());
    }

    @Test
    void skipsMalformedUuidKeysButKeepsTheRest() throws IOException {
        writeConfig("{\"not-a-uuid\": 30, \"" + ALICE + "\": 60}");

        assertEquals(Map.of(ALICE, 60), TimerStore.load(configFile()));
    }

    @Test
    void skipsNullValues() throws IOException {
        writeConfig("{\"" + ALICE + "\": null, \"" + BOB + "\": 60}");

        assertEquals(Map.of(BOB, 60), TimerStore.load(configFile()));
    }

    @Test
    void rejectsAFileThatIsNotAJsonObject() throws IOException {
        writeConfig("[1, 2, 3]");

        assertThrows(JsonSyntaxException.class, () -> TimerStore.load(configFile()));
    }

    @Test
    void roundTripsAnEmptyRegistry() throws IOException {
        TimerStore.save(configFile(), Map.of());

        assertTrue(TimerStore.load(configFile()).isEmpty());
    }

    private void writeConfig(String json) throws IOException {
        Files.createDirectories(configFile().getParent());
        Files.writeString(configFile(), json);
    }
}
