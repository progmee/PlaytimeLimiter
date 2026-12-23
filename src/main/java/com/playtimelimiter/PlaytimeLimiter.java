package com.playtimelimiter;

// Player unique id
import com.mojang.authlib.GameProfile;

// Implement arguments support for commands
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.CommandDispatcher;

// Fabric API implement onInitialize method
import net.fabricmc.api.ModInitializer;

// Commands hooks support
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

// Player connection lib
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.command.argument.EntityArgumentType; // Argument for players with auto-completion support
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource; // Source of command execution
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text; // Modern library for creation of text messages
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier; // Util for resources identification

// Basic minecraft logger
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// Import all variables, methods into our scope
import static net.minecraft.server.command.CommandManager.*;

/**
 * Main initializer class for the PlaytimeLimiter mod.
 * Wires server tick events, player join/disconnect tracking and the administrative {@code /timer}
 * commands onto a {@link SessionTracker}, which owns all of the timing arithmetic.
 */
public class PlaytimeLimiter implements ModInitializer {
    public static final String MOD_ID = "playtimelimiter";

    /** Minimum operator level able to run {@code /timer}. */
    private static final int ADMIN_PERMISSION_LEVEL = 2;

    private static final int TICKS_PER_SECOND = 20;

    // This logger is used to write text to the console and the log file.
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** Limits, sessions and pause state for every tracked player. */
    private static final SessionTracker SESSIONS = new SessionTracker();

    // Store total ticks for server loop tracking
    private static int tickCounter = 0;

    /**
     * Runs as soon as Minecraft is in a mod-load-ready state.
     * Loads configuration, registers tick listeners, connection events and administrative commands.
     */
    @Override
    public void onInitialize() {
        LOGGER.info("Mod {} initialized successfully!", MOD_ID);
        SESSIONS.replaceLimits(TimerConfig.load()); // Load config from disk

        // Main server tick loop, throttled down to once per second (20 ticks)
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            tickCounter++;

            if (tickCounter >= TICKS_PER_SECOND) {
                tickCounter = 0;
                tickTimers(server);
            }
        });

        // Register event when a player joins the server
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            SESSIONS.beginSession(handler.getPlayer().getUuid(), serverSeconds(server)));

        // Register event when a player disconnects from the server
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
            SESSIONS.endSession(handler.getPlayer().getUuid()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            registerCommands(dispatcher));
    }

    /** In Minecraft 20 ticks equal 1 second of virtual time. */
    private static int serverSeconds(MinecraftServer server) {
        return server.getTicks() / TICKS_PER_SECOND;
    }

    /**
     * Updates every tracked online player once per second: refreshes their notification and
     * disconnects them once the session limit is used up.
     */
    private static void tickTimers(MinecraftServer server) {
        int serverSeconds = serverSeconds(server);

        for (UUID uuid : SESSIONS.trackedPlayers()) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
            if (player == null) continue; // Safety check if player is missing

            // Handle paused players: display pause status and skip time progression
            if (SESSIONS.isPaused(uuid)) {
                player.sendMessage(Text.literal("PAUSED").styled(style -> style.withColor(Formatting.AQUA)), true);
                continue;
            }

            int limitSeconds = SESSIONS.limitSeconds(uuid).orElse(0);
            int remainingSeconds = SESSIONS.remainingSeconds(uuid, serverSeconds);

            // Send notification to player with remaining time and total session limit
            PlaytimeNotifier.displayNotification(player, remainingSeconds, limitSeconds);

            // Check if playtime limit for this session has expired
            if (remainingSeconds <= 0) {
                player.networkHandler.disconnect(Text.literal("Your playtime limit for this session has expired!")
                    .styled(style -> style.withColor(Formatting.RED)));
            }
        }
    }

    /** Registers the admin {@code /timer} command hierarchy. */
    private static void registerCommands(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(
            literal("timer").requires(source -> source.hasPermissionLevel(ADMIN_PERMISSION_LEVEL))

                // Syntax: /timer set <player> <seconds>
                .then(literal("set").then(argument("player", EntityArgumentType.player()).then(argument("seconds", IntegerArgumentType.integer(1))
                    .executes(context -> {
                        ServerCommandSource source = context.getSource();
                        ServerPlayerEntity player = EntityArgumentType.getPlayer(context, "player");
                        int timeSeconds = IntegerArgumentType.getInteger(context, "seconds");
                        String playerName = player.getName().getString();

                        // Update timer in registry and reset session start time
                        SESSIONS.setLimit(player.getUuid(), timeSeconds, serverSeconds(source.getServer()));
                        TimerConfig.save(SESSIONS.limits());

                        reply(source, "Created timer for player " + playerName + " for " + timeSeconds + " seconds.", Formatting.GREEN);
                        return 1;
                    })
                )))

                // Syntax: /timer remove <player>
                .then(literal("remove").then(argument("player", EntityArgumentType.player())
                    .executes(context -> {
                        ServerCommandSource source = context.getSource();
                        ServerPlayerEntity player = EntityArgumentType.getPlayer(context, "player");
                        String playerName = player.getName().getString();

                        if (!SESSIONS.removeLimit(player.getUuid())) {
                            reply(source, "Timer not attached to player " + playerName + ".", Formatting.RED);
                            return 0;
                        }

                        TimerConfig.save(SESSIONS.limits());
                        reply(source, "Removed timer from player " + playerName + ".", Formatting.YELLOW);
                        return 1;
                    })
                ))

                // Syntax: /timer pause <player>
                .then(literal("pause").then(argument("player", EntityArgumentType.player())
                    .executes(context -> {
                        ServerCommandSource source = context.getSource();
                        ServerPlayerEntity player = EntityArgumentType.getPlayer(context, "player");
                        String playerName = player.getName().getString();

                        // Freeze the player by recording when the pause started
                        if (!SESSIONS.pause(player.getUuid(), serverSeconds(source.getServer()))) {
                            reply(source, "Player " + playerName + " is already paused!", Formatting.RED);
                            return 0;
                        }

                        reply(source, "Paused timer for player " + playerName + ".", Formatting.YELLOW);
                        return 1;
                    })
                ))

                // Syntax: /timer unpause <player>
                .then(literal("unpause").then(argument("player", EntityArgumentType.player())
                    .executes(context -> {
                        ServerCommandSource source = context.getSource();
                        ServerPlayerEntity player = EntityArgumentType.getPlayer(context, "player");
                        String playerName = player.getName().getString();

                        // Shifts the session start forward by however long the pause lasted
                        if (!SESSIONS.unpause(player.getUuid(), serverSeconds(source.getServer()))) {
                            reply(source, "Player " + playerName + " is not paused!", Formatting.RED);
                            return 0;
                        }

                        reply(source, "Resumed timer for player " + playerName + ".", Formatting.GREEN);
                        return 1;
                    })
                ))

                // Syntax: /timer list
                .then(literal("list").executes(context -> {
                    ServerCommandSource source = context.getSource();
                    Map<UUID, Integer> limits = SESSIONS.limits();

                    if (limits.isEmpty()) {
                        reply(source, "No available players with an attached timer.", Formatting.RED);
                        return 1;
                    }

                    MutableText message = Text.literal("Active timers:").styled(style -> style.withColor(Formatting.YELLOW));
                    limits.forEach((uuid, timeSeconds) -> {
                        Optional<GameProfile> profile = source.getServer().getUserCache().getByUuid(uuid);
                        String playerName = profile.map(GameProfile::getName).orElse("Unknown");

                        message.append(Text.literal("\n- ").styled(style -> style.withColor(Formatting.GRAY)))
                            .append(Text.literal(playerName).styled(style -> style.withColor(Formatting.GREEN)))
                            .append(Text.literal(": " + timeSeconds + " sec.").styled(style -> style.withColor(Formatting.WHITE)));

                        if (SESSIONS.isPaused(uuid)) {
                            message.append(Text.literal(" [PAUSED]").styled(style -> style.withColor(Formatting.AQUA)));
                        }
                    });

                    source.sendMessage(message);
                    return 1;
                }))
        );
    }

    private static void reply(ServerCommandSource source, String message, Formatting color) {
        source.sendMessage(Text.literal(message).styled(style -> style.withColor(color)));
    }

    /**
     * Helper method to generate namespaced identifiers for the mod.
     *
     * @param path The resource path string
     * @return A namespaced Identifier object
     */
    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }
}
