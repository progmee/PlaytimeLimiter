package com.playtimelimiter;

import java.util.Locale;

/** Formats a duration in seconds for display in the action bar. */
public final class TimeFormat {
    private TimeFormat() {
    }

    /**
     * Formats seconds as {@code MM:SS}, widening to {@code H:MM:SS} past an hour.
     * Negative input is clamped to zero.
     */
    public static String format(int totalSeconds) {
        if (totalSeconds < 0) {
            totalSeconds = 0;
        }

        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;

        // Locale.ROOT keeps the digits ASCII regardless of the host JVM's default locale.
        return hours > 0
            ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
            : String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }
}
