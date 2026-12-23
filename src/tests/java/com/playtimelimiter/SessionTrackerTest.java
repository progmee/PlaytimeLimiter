package com.playtimelimiter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionTrackerTest {
    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private SessionTracker tracker;

    @BeforeEach
    void setUp() {
        tracker = new SessionTracker();
    }

    /** Puts a player online with a limit, as {@code /timer set} on a connected player would. */
    private void startSession(UUID player, int limitSeconds, int serverSeconds) {
        tracker.beginSession(player, serverSeconds);
        tracker.setLimit(player, limitSeconds, serverSeconds);
    }

    @Nested
    @DisplayName("remaining time")
    class RemainingTime {
        @Test
        void countsDownOneSecondPerServerSecond() {
            startSession(ALICE, 60, 1000);

            assertEquals(60, tracker.remainingSeconds(ALICE, 1000));
            assertEquals(59, tracker.remainingSeconds(ALICE, 1001));
            assertEquals(1, tracker.remainingSeconds(ALICE, 1059));
        }

        @Test
        void reachesZeroExactlyAtTheLimit() {
            startSession(ALICE, 60, 1000);

            assertEquals(0, tracker.remainingSeconds(ALICE, 1060));
        }

        @Test
        void goesNegativeWhenTheTickThatShouldHaveKickedIsMissed() {
            startSession(ALICE, 60, 1000);

            assertEquals(-5, tracker.remainingSeconds(ALICE, 1065));
        }

        @Test
        void isZeroForAPlayerWithoutALimit() {
            tracker.beginSession(ALICE, 1000);

            assertEquals(0, tracker.remainingSeconds(ALICE, 1500));
        }

        @Test
        void isZeroForAnOfflinePlayerThatStillHasALimit() {
            startSession(ALICE, 60, 1000);
            tracker.endSession(ALICE);

            assertEquals(0, tracker.remainingSeconds(ALICE, 1010));
        }

        @Test
        void restartsFromTheFullLimitOnReconnect() {
            startSession(ALICE, 60, 1000);
            tracker.endSession(ALICE);

            // Documents the mod's session-based model: reconnecting grants a fresh allowance.
            tracker.beginSession(ALICE, 2000);
            assertEquals(60, tracker.remainingSeconds(ALICE, 2000));
        }
    }

    @Nested
    @DisplayName("pausing")
    class Pausing {
        @Test
        void freezesRemainingTimeWhilePaused() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1100); // 100s used, 500s left

            assertEquals(500, tracker.remainingSeconds(ALICE, 1100));
            assertEquals(500, tracker.remainingSeconds(ALICE, 1400));
            assertEquals(500, tracker.remainingSeconds(ALICE, 9999));
        }

        @Test
        void resumesFromTheSameRemainingTime() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1100);
            tracker.unpause(ALICE, 1400); // paused for 300s

            assertEquals(500, tracker.remainingSeconds(ALICE, 1400));
            assertEquals(499, tracker.remainingSeconds(ALICE, 1401));
        }

        @Test
        void survivesRepeatedPauseCycles() {
            startSession(ALICE, 600, 1000);

            tracker.pause(ALICE, 1100);
            tracker.unpause(ALICE, 1200);
            tracker.pause(ALICE, 1250);
            tracker.unpause(ALICE, 1850);

            // 100s then 50s of play consumed, 450s should be left regardless of 700s spent paused.
            assertEquals(450, tracker.remainingSeconds(ALICE, 1850));
        }

        @Test
        void rejectsPausingAnAlreadyPausedPlayer() {
            startSession(ALICE, 600, 1000);

            assertTrue(tracker.pause(ALICE, 1100));
            assertFalse(tracker.pause(ALICE, 1200));
        }

        @Test
        void rejectsUnpausingAPlayerThatIsNotPaused() {
            startSession(ALICE, 600, 1000);

            assertFalse(tracker.unpause(ALICE, 1100));
        }

        @Test
        void doesNotShiftTheSessionWhenAnUnpauseIsRejected() {
            startSession(ALICE, 600, 1000);
            tracker.unpause(ALICE, 1100);

            assertEquals(500, tracker.remainingSeconds(ALICE, 1100));
        }

        @Test
        void isClearedOnDisconnect() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1100);
            tracker.endSession(ALICE);

            assertFalse(tracker.isPaused(ALICE));
        }

        @Test
        void isClearedWhenTheLimitIsRemoved() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1100);
            tracker.removeLimit(ALICE);

            assertFalse(tracker.isPaused(ALICE));
        }

        @Test
        void isTrackedPerPlayer() {
            startSession(ALICE, 600, 1000);
            startSession(BOB, 600, 1000);
            tracker.pause(ALICE, 1100);

            assertTrue(tracker.isPaused(ALICE));
            assertFalse(tracker.isPaused(BOB));
            assertEquals(400, tracker.remainingSeconds(BOB, 1200));
        }
    }

    @Nested
    @DisplayName("/timer set while paused")
    class SetLimitWhilePaused {
        /**
         * Regression test: the pause start used to survive {@code /timer set}, so the stretch of
         * pause from before the new limit was credited back on unpause and pushed remaining time
         * above the limit.
         */
        @Test
        void doesNotCreditPauseTimeFromBeforeTheNewLimit() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1000);

            // Admin re-sets the limit 100s into the pause, then resumes 10s later.
            tracker.setLimit(ALICE, 600, 1100);
            tracker.unpause(ALICE, 1110);

            assertEquals(600, tracker.remainingSeconds(ALICE, 1110));
            assertEquals(590, tracker.remainingSeconds(ALICE, 1120));
        }

        @Test
        void neverExceedsTheConfiguredLimit() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1000);
            tracker.setLimit(ALICE, 600, 1500);
            tracker.unpause(ALICE, 1600);

            assertTrue(tracker.remainingSeconds(ALICE, 1600) <= 600,
                "remaining time must never exceed the limit");
        }

        @Test
        void keepsThePlayerPaused() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1000);
            tracker.setLimit(ALICE, 600, 1100);

            assertTrue(tracker.isPaused(ALICE));
        }
    }

    @Nested
    @DisplayName("limits")
    class Limits {
        @Test
        void areEmptyForAnUnknownPlayer() {
            assertEquals(OptionalInt.empty(), tracker.limitSeconds(ALICE));
        }

        @Test
        void replaceTheOldValueOnReset() {
            startSession(ALICE, 600, 1000);
            tracker.setLimit(ALICE, 120, 1200);

            assertEquals(OptionalInt.of(120), tracker.limitSeconds(ALICE));
            assertEquals(120, tracker.remainingSeconds(ALICE, 1200));
        }

        @Test
        void removalReportsWhetherAnythingWasRemoved() {
            startSession(ALICE, 600, 1000);

            assertTrue(tracker.removeLimit(ALICE));
            assertFalse(tracker.removeLimit(ALICE));
        }

        @Test
        void areExposedAsAnImmutableSnapshot() {
            startSession(ALICE, 600, 1000);
            Map<UUID, Integer> snapshot = tracker.limits();

            assertThrows(UnsupportedOperationException.class, () -> snapshot.put(BOB, 1));

            tracker.setLimit(BOB, 300, 1000);
            assertEquals(1, snapshot.size(), "snapshot must not observe later changes");
        }

        @Test
        void areReplacedWholesaleOnLoad() {
            startSession(ALICE, 600, 1000);
            tracker.replaceLimits(Map.of(BOB, 300));

            assertEquals(OptionalInt.empty(), tracker.limitSeconds(ALICE));
            assertEquals(OptionalInt.of(300), tracker.limitSeconds(BOB));
        }
    }

    @Nested
    @DisplayName("tracked players")
    class TrackedPlayers {
        @Test
        void requireBothALimitAndALiveSession() {
            tracker.beginSession(ALICE, 1000);   // online, no limit
            tracker.setLimit(BOB, 600, 1000);    // limit, but setLimit also starts a session

            assertEquals(Set.of(BOB), tracker.trackedPlayers());
        }

        @Test
        void excludeOfflinePlayers() {
            startSession(ALICE, 600, 1000);
            startSession(BOB, 600, 1000);
            tracker.endSession(BOB);

            assertEquals(Set.of(ALICE), tracker.trackedPlayers());
        }

        @Test
        void includePausedPlayers() {
            startSession(ALICE, 600, 1000);
            tracker.pause(ALICE, 1100);

            assertEquals(Set.of(ALICE), tracker.trackedPlayers());
        }

        @Test
        void canBeIteratedWhileTheTrackerIsMutated() {
            startSession(ALICE, 600, 1000);
            startSession(BOB, 600, 1000);

            // The tick loop disconnects players while walking this set.
            for (UUID player : tracker.trackedPlayers()) {
                tracker.endSession(player);
            }

            assertTrue(tracker.trackedPlayers().isEmpty());
        }
    }
}
