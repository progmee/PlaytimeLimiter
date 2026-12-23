package com.playtimelimiter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeFormatTest {

    @ParameterizedTest(name = "{0}s -> {1}")
    @CsvSource({
        "0,       00:00",
        "9,       00:09",
        "59,      00:59",
        "60,      01:00",
        "61,      01:01",
        "599,     09:59",
        "600,     10:00",
        "3599,    59:59",
    })
    void formatsUnderAnHourAsMinutesAndSeconds(int seconds, String expected) {
        assertEquals(expected, TimeFormat.format(seconds));
    }

    @ParameterizedTest(name = "{0}s -> {1}")
    @CsvSource({
        "3600,    '1:00:00'",
        "3661,    '1:01:01'",
        "7199,    '1:59:59'",
        "36000,   '10:00:00'",
    })
    void widensToHoursPastAnHour(int seconds, String expected) {
        assertEquals(expected, TimeFormat.format(seconds));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -59, Integer.MIN_VALUE})
    void clampsNegativeDurationsToZero(int seconds) {
        assertEquals("00:00", TimeFormat.format(seconds));
    }

    @Test
    void padsMinutesAndSecondsButNotHours() {
        assertEquals("02:05", TimeFormat.format(125));
        assertEquals("2:05:09", TimeFormat.format(7509));
    }
}
