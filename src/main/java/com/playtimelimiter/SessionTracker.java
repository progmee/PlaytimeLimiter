package com.playtimelimiter;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks playtime limits, session start times and pause state for players.
 *
 * <p>All time values are "server seconds" ({@code server.getTicks() / 20}), not wall clock, so the
 * whole class is integer arithmetic with no dependency on Minecraft or Fabric.
 *
 * <p>Pause state is held as a single map: a player is paused exactly while a pause start is
 * recorded for them. Keeping the flag and the timestamp together makes it impossible for the two
 * to disagree.
 *
 * <p>Not thread safe; the mod only touches the tracker from the server thread.
 */
public class SessionTracker {
    /** Playtime limit per session, in seconds. The only state persisted to disk. */
    private final Map<UUID, Integer> limits = new LinkedHashMap<>();

    /** Server second at which the player's current session started. Online players only. */
    private final Map<UUID, Integer> sessionStarts = new HashMap<>();

    /** Server second at which an ongoing pause began. Presence of a key means "paused". */
    private final Map<UUID, Integer> pauseStarts = new HashMap<>();

    /** Replaces every known limit, e.g. with the contents loaded from disk on startup. */
    public void replaceLimits(Map<UUID, Integer> loadedLimits) {
        limits.clear();
        limits.putAll(loadedLimits);
    }

    /** Snapshot of all limits, including those of offline players. */
    public Map<UUID, Integer> limits() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(limits));
    }

    public OptionalInt limitSeconds(UUID player) {
        Integer limit = limits.get(player);
        return limit == null ? OptionalInt.empty() : OptionalInt.of(limit);
    }

    /**
     * Sets or replaces a player's limit and restarts their session at {@code serverSeconds}.
     *
     * <p>If the player is currently paused the pause stays in effect but is rebased to now.
     * Without the rebase, the stretch of pause that happened before the new limit was set would be
     * credited back on unpause and hand the player time beyond their limit.
     */
    public void setLimit(UUID player, int limitSeconds, int serverSeconds) {
        limits.put(player, limitSeconds);
        sessionStarts.put(player, serverSeconds);
        if (pauseStarts.containsKey(player)) {
            pauseStarts.put(player, serverSeconds);
        }
    }

    /** @return whether the player actually had a limit to remove */
    public boolean removeLimit(UUID player) {
        pauseStarts.remove(player);
        return limits.remove(player) != null;
    }

    public void beginSession(UUID player, int serverSeconds) {
        sessionStarts.put(player, serverSeconds);
    }

    /** Drops all per-session state. Pause state does not survive a disconnect. */
    public void endSession(UUID player) {
        sessionStarts.remove(player);
        pauseStarts.remove(player);
    }

    /**
     * Players that have both a limit and a live session. Returned as a copy so callers can mutate
     * the tracker while iterating.
     */
    public Set<UUID> trackedPlayers() {
        Set<UUID> tracked = new HashSet<>(limits.keySet());
        tracked.retainAll(sessionStarts.keySet());
        return tracked;
    }

    public boolean isPaused(UUID player) {
        return pauseStarts.containsKey(player);
    }

    /** @return false if the player was already paused */
    public boolean pause(UUID player, int serverSeconds) {
        if (pauseStarts.containsKey(player)) {
            return false;
        }
        pauseStarts.put(player, serverSeconds);
        return true;
    }

    /**
     * Resumes a paused player by shifting their session start forward by the length of the pause,
     * which leaves {@link #remainingSeconds} unchanged across the resume.
     *
     * @return false if the player was not paused
     */
    public boolean unpause(UUID player, int serverSeconds) {
        Integer pauseStart = pauseStarts.remove(player);
        if (pauseStart == null) {
            return false;
        }

        Integer sessionStart = sessionStarts.get(player);
        if (sessionStart != null) {
            sessionStarts.put(player, sessionStart + (serverSeconds - pauseStart));
        }
        return true;
    }

    /**
     * Seconds left in the player's current session. An ongoing pause is subtracted, so the value is
     * frozen while paused and continuous across the unpause that makes the freeze permanent.
     *
     * @return 0 for players without a limit or without a live session
     */
    public int remainingSeconds(UUID player, int serverSeconds) {
        Integer limit = limits.get(player);
        Integer sessionStart = sessionStarts.get(player);
        if (limit == null || sessionStart == null) {
            return 0;
        }

        int elapsed = serverSeconds - sessionStart;

        Integer pauseStart = pauseStarts.get(player);
        if (pauseStart != null) {
            elapsed -= serverSeconds - pauseStart;
        }

        return limit - elapsed;
    }
}
