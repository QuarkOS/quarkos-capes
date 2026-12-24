package dev.quarkos.capes.client;

import java.util.List;

/**
 * Pure gamerule command helper gated on Minecraft 1.21.11's camelCase-to-snake_case rename.
 */
public final class WorldRules {
    // Minecraft 1.21.11 (25w44a) renamed camelCase game rules to snake_case.
    //? if <1.21.11 {
    /*private static final boolean SNAKE_CASE_NAMES = false;
    *///?} else {
    private static final boolean SNAKE_CASE_NAMES = true;
    //?}

    private WorldRules() {
    }

    public static boolean usesSnakeCase() {
        return SNAKE_CASE_NAMES;
    }

    public static String disableDaylightCycle() {
        return disableDaylightCycle(SNAKE_CASE_NAMES);
    }

    public static String disableDaylightCycle(boolean snakeCase) {
        return snakeCase ? "gamerule advance_time false" : "gamerule doDaylightCycle false";
    }

    public static String disableCommandFeedback() {
        return disableCommandFeedback(SNAKE_CASE_NAMES);
    }

    public static String disableCommandFeedback(boolean snakeCase) {
        return snakeCase ? "gamerule send_command_feedback false" : "gamerule sendCommandFeedback false";
    }

    public static String disableLogAdminCommands() {
        return disableLogAdminCommands(SNAKE_CASE_NAMES);
    }

    public static String disableLogAdminCommands(boolean snakeCase) {
        return snakeCase ? "gamerule log_admin_commands false" : "gamerule logAdminCommands false";
    }

    public static String disableMobSpawning() {
        return disableMobSpawning(SNAKE_CASE_NAMES);
    }

    public static String disableMobSpawning(boolean snakeCase) {
        return snakeCase ? "gamerule spawn_mobs false" : "gamerule doMobSpawning false";
    }

    public static List<String> prepareWorldCommands() {
        return prepareWorldCommands(SNAKE_CASE_NAMES);
    }

    public static List<String> prepareWorldCommands(boolean snakeCase) {
        return List.of(
                disableCommandFeedback(snakeCase),
                disableLogAdminCommands(snakeCase),
                disableDaylightCycle(snakeCase),
                "time set day"
        );
    }
}
