# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Server-side Fabric mod for Minecraft 1.21.1 (Java 21) that limits player **session** playtime and disconnects players when their time expires. Nothing is installed on clients — all feedback reaches players through vanilla packets (action bar messages and `TitleS2CPacket`).

## Commands

```sh
./gradlew build           # compile + test + remap -> build/libs/playtimelimiter-<version>.jar
./gradlew test            # unit tests only
./gradlew test --tests 'SessionTrackerTest$Pausing'          # one nested test class
./gradlew test --tests '*doesNotCreditPauseTimeFromBeforeTheNewLimit'  # one test method
./gradlew runServer       # dev server in ./run — the realistic end-to-end target
./gradlew runClient       # dev client, useful to see action bar / title rendering
```

Test sources live in **`src/tests/java`**, not Gradle's default `src/test/java`. The `test` source set is repointed in `build.gradle`'s `sourceSets` block — keep new test files there and leave that block alone.

Version and dependency coordinates live in `gradle.properties`, not `build.gradle`. The Loom version is the exception: it is hardcoded in `build.gradle`'s `plugins` block, and `loom_version` in `gradle.properties` must be kept in sync by hand.

There is no linter. In-game verification means `runServer`, then `/timer set <player> 60` and watching the countdown, the colour transitions and the kick.

## Architecture

The split exists to keep timing logic out of reach of Minecraft types, which is what makes it unit testable:

**Minecraft-facing** (cannot be unit tested; needs a running game)
- **`PlaytimeLimiter`** — `ModInitializer` entrypoint. Registers the tick loop, join/disconnect events and the `/timer` command tree, then delegates every decision to `SessionTracker`. Holds the single static `SESSIONS` instance.
- **`PlaytimeNotifier`** — presentation only. Given `(player, remainingSeconds, maxSeconds)` it picks an action-bar colour by percentage and fires milestone titles at 60s, 15s, 10→1s and ≤0.
- **`TimerConfig`** — resolves `config/playtimelimiter/timers.json` via `FabricLoader` and converts `TimerStore` failures into log output. The path is resolved lazily inside a method, never in a static initializer, so loading the class outside a game does not explode.

**Pure** (no Minecraft or Fabric imports — this is what `src/tests` covers)
- **`SessionTracker`** — all limit, session and pause arithmetic.
- **`TimerStore`** — Gson read/write of `Map<UUID, Integer>` at an explicit `Path`.
- **`TimeFormat`** — seconds → `MM:SS` / `H:MM:SS`.

When adding logic, put it in the pure layer and let the Minecraft layer call it. New pure classes must not reference `PlaytimeLimiter.LOGGER`, since touching that class pulls in `ModInitializer` and breaks the test classpath.

### Time model

All time arithmetic derives from `server.getTicks() / 20` ("server seconds"), **not** wall clock:

- Time only advances while the server is running; a restart resets `getTicks()` to 0. Since session state is in-memory only, that stays consistent.
- `remaining = limit - (now - sessionStart)`, with any ongoing pause subtracted so the value is frozen while paused.
- **Pausing shifts the session origin**, it does not accumulate elapsed time: `unpause` moves `sessionStart` forward by the pause duration. Any new feature touching elapsed time should follow the same shift-the-origin pattern.
- The tick handler runs every tick but gates work behind a 20-tick counter, so effectively 1 Hz.

### State (all inside `SessionTracker`)

| Map | Persisted? | Lifetime |
| --- | --- | --- |
| `limits` (UUID → limit seconds) | yes, via `TimerConfig.save` | across restarts |
| `sessionStarts` (UUID → session start second) | no | cleared on disconnect |
| `pauseStarts` (UUID → pause start second) | no | cleared on disconnect |

Only `limits` reaches disk, and only when `/timer set` or `/timer remove` explicitly calls `TimerConfig.save`. Pause state therefore does not survive a restart or a reconnect. A player is paused *exactly* while `pauseStarts` holds a key for them — there is deliberately no separate boolean flag, because the two used to be able to disagree.

`trackedPlayers()` returns players with both a limit and a live session, as a **copy**, because the tick loop disconnects players while iterating it.

### Commands

`/timer set|remove|pause|unpause|list`, all gated on `hasPermissionLevel(2)`, registered via `CommandRegistrationCallback` in `PlaytimeLimiter.registerCommands`. Only `set` and `remove` persist. Player arguments use `EntityArgumentType.player()`, so commands only work on **online** players; `/timer list` resolves names of offline players with limits through `server.getUserCache()` and falls back to `"Unknown"`.

## Behaviour worth knowing

- The limit is **per session, not per day**. A player who is kicked can reconnect and get a fresh full allowance — `beginSession` resets the origin. This is the mod's current design, pinned by `SessionTrackerTest.restartsFromTheFullLimitOnReconnect`; making limits cumulative would require persisting consumed time.
- `bin/` is a stale gitignored VS Code output directory that still exists on disk. Never read or edit it as source.
