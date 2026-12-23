# PlaytimeLimiter

![PlaytimeLimiter banner](assets/preview/banner.png)

A lightweight, server-side Fabric mod that limits how long a player may stay on a Minecraft server in one session, intended for family servers and parental control. The mod runs entirely on the server: players need nothing installed, because every piece of feedback — the live countdown, the milestone warnings, the kick — is delivered over vanilla packets. The timing logic is deliberately kept apart from the Minecraft-facing code, so the rules that decide when a session ends are plain integer arithmetic that can be tested without launching a game.

## Commands

All commands require operator permission level `2`. Player arguments resolve online players only, with tab completion.

| Command | Description |
| :--- | :--- |
| `/timer set <player> <seconds>` | Sets or replaces a player's session limit and restarts their session from now. |
| `/timer remove <player>` | Removes the limit from a player and clears any pause. |
| `/timer pause <player>` | Freezes the player's countdown and shows a pause indicator in their action bar. |
| `/timer unpause <player>` | Resumes the countdown, giving back exactly the time spent paused. |
| `/timer list` | Lists every stored limit with its pause state, including offline players. |

## Visual feedback

![PlaytimeLimiter gameplay](assets/preview/gameplay.png)

The remaining time sits in the action bar, formatted as `MM:SS` and widening to `H:MM:SS` past an hour. Its colour tracks the fraction of the limit still left: green above 50%, yellow above 10%, red below that. Milestone titles appear in the centre of the screen at one minute, at fifteen seconds, and once per second over the last ten, turning bold red for the final three. When the limit runs out the player is disconnected with an explanatory message.

## Project Structure

```
src/
  main/java/com/playtimelimiter/
    PlaytimeLimiter.java      Mod entrypoint: events, tick loop, commands
    PlaytimeNotifier.java     Action bar and title rendering
    SessionTracker.java       Limits, sessions and pause arithmetic
    TimeFormat.java           Seconds to MM:SS / H:MM:SS
    TimerConfig.java          Config location and failure handling
    TimerStore.java           JSON persistence of the limit registry
  main/resources/
    fabric.mod.json           Mod metadata and entrypoint declaration
    assets/playtimelimiter/   Mod icon
  tests/java/com/playtimelimiter/
    SessionTrackerTest.java   Countdown, pausing, tracking
    TimeFormatTest.java       Duration formatting
    TimerStoreTest.java       Save, load and malformed-config handling
```

## Directory Overview

The source is split by whether a class touches Minecraft, which is what makes the project testable.

**Minecraft-facing.** `PlaytimeLimiter` is the `ModInitializer` entrypoint. It registers three things — a tick listener, join and disconnect listeners, and the `/timer` command tree — and delegates every decision to a single `SessionTracker`. `PlaytimeNotifier` does presentation only: given a player and their remaining and total seconds, it chooses a colour and fires the milestone titles. `TimerConfig` resolves `config/playtimelimiter/timers.json` through Fabric Loader and turns I/O failures into log output, so no caller has to handle them. The path is resolved inside a method rather than a static field, which keeps the class loadable outside a running game.

**Minecraft-free.** `SessionTracker` owns all of the arithmetic: limits, session start times and pause state. `TimerStore` reads and writes the registry as JSON at a path it is handed. `TimeFormat` turns a duration into a display string. None of the three imports anything from Minecraft or Fabric, so all three are covered by ordinary unit tests.

## Parameters

| Field | Stored in | Persisted | Meaning |
| :--- | :--- | :--- | :--- |
| `limits` | `SessionTracker` | Yes | Session limit per player UUID, in seconds. |
| `sessionStarts` | `SessionTracker` | No | Server second at which the current session began. |
| `pauseStarts` | `SessionTracker` | No | Server second an ongoing pause began; its presence means "paused". |

Limits are written to `config/playtimelimiter/timers.json` inside the server directory whenever `/timer set` or `/timer remove` runs, and read back on startup. UUIDs are stored as strings, since Gson cannot use them as map keys. An entry with an unparseable UUID is skipped on load rather than failing the whole file, so one hand-edited line cannot erase everyone else's timer.

Session and pause state deliberately live in memory only. Both are cleared when a player disconnects, and neither survives a server restart.

**Time model.** Every value above is a "server second", derived from the server's tick count rather than the wall clock, so time only advances while the server is actually running. Remaining time is the limit minus the seconds elapsed since the session started, with any ongoing pause subtracted — which is what freezes the countdown while a player is paused. Resuming does not accumulate elapsed time; it shifts the session's start point forward by the length of the pause, leaving the remaining time unchanged across the resume.

**Sessions, not days.** The limit applies per session. A player who is disconnected may reconnect and receive a fresh allowance, because joining restarts the session. Making limits cumulative across a day would mean persisting consumed time, which the mod does not currently do.

## Usage

Build the mod, then drop the resulting jar into the server's `mods` folder:

```bash
./gradlew build          # compile, test and remap
# -> build/libs/playtimelimiter-0.2.0.jar
```

Run a development server with the mod already loaded, which is the realistic way to check behaviour end to end:

```bash
./gradlew runServer      # dev server in ./run
./gradlew runClient      # dev client, for checking action bar and title rendering
```

Then, in game, `/timer set <player> 60` and watch the countdown, the colour transitions and the kick.

**Tests.** Test sources live in `src/tests/java` rather than Gradle's default location; the `test` source set is repointed in `build.gradle`. They cover only the Minecraft-free classes and declare their own JUnit and Gson dependencies, so they run without any game or mapping setup.

```bash
./gradlew test
./gradlew test --tests 'SessionTrackerTest$Pausing'                     # one nested class
./gradlew test --tests '*doesNotCreditPauseTimeFromBeforeTheNewLimit'   # one method
```

**Adding things.** New rules about when a session ends belong in `SessionTracker`, with the Minecraft layer calling into it; this keeps them testable. A pure class must not reference `PlaytimeLimiter.LOGGER`, because touching that class pulls in `ModInitializer` and takes the test classpath with it. New subcommands are registered in `PlaytimeLimiter.registerCommands`, and anything that changes a limit must call `TimerConfig.save` to persist it.

Dependency versions are declared in `gradle.properties`, not `build.gradle`. The Loom version is the exception: it is pinned in the `plugins` block and mirrored by the `loom_version` property, which has to be kept in sync by hand.

## Prerequisites

- Minecraft 1.21.1
- Java 21 or newer
- [Fabric Loader](https://fabricmc.net/) 0.16.5 or newer
- [Fabric API](https://modrinth.com/mod/fabric-api) 0.102.0+1.21.1

Gradle itself does not need to be installed; the wrapper fetches it.

## License

Released under the MIT License. See [LICENSE](LICENSE).
