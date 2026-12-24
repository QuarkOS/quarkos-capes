package dev.quarkos.capes;

import dev.quarkos.capes.client.WorldRules;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldRulesTest {
    private static final Set<String> PRE_1_21_11_TARGETS = Set.of("1.20.1", "1.21.1", "1.21.4", "1.21.8");
    private static final Set<String> SNAKE_CASE_TARGETS = Set.of("1.21.11", "26.3");

    @Test
    void pre12111UsesCamelCaseGamerules() {
        assertEquals("gamerule doDaylightCycle false", WorldRules.disableDaylightCycle(false));
        assertEquals("gamerule sendCommandFeedback false", WorldRules.disableCommandFeedback(false));
        assertEquals("gamerule logAdminCommands false", WorldRules.disableLogAdminCommands(false));
        assertEquals("gamerule doMobSpawning false", WorldRules.disableMobSpawning(false));
        assertEquals(
                List.of(
                        "gamerule sendCommandFeedback false",
                        "gamerule logAdminCommands false",
                        "gamerule doDaylightCycle false",
                        "time set day"
                ),
                WorldRules.prepareWorldCommands(false)
        );
    }

    @Test
    void minecraft12111AndNewerUsesSnakeCaseGamerules() {
        assertEquals("gamerule advance_time false", WorldRules.disableDaylightCycle(true));
        assertEquals("gamerule send_command_feedback false", WorldRules.disableCommandFeedback(true));
        assertEquals("gamerule log_admin_commands false", WorldRules.disableLogAdminCommands(true));
        assertEquals("gamerule spawn_mobs false", WorldRules.disableMobSpawning(true));
        assertEquals(
                List.of(
                        "gamerule send_command_feedback false",
                        "gamerule log_admin_commands false",
                        "gamerule advance_time false",
                        "time set day"
                ),
                WorldRules.prepareWorldCommands(true)
        );
    }

    @Test
    void activeTargetDefaultsMatchBoundary() {
        boolean snakeCase = WorldRules.usesSnakeCase();
        assertEquals(WorldRules.disableDaylightCycle(snakeCase), WorldRules.disableDaylightCycle());
        assertEquals(WorldRules.disableCommandFeedback(snakeCase), WorldRules.disableCommandFeedback());
        assertEquals(WorldRules.disableLogAdminCommands(snakeCase), WorldRules.disableLogAdminCommands());
        assertEquals(WorldRules.disableMobSpawning(snakeCase), WorldRules.disableMobSpawning());
        assertEquals(WorldRules.prepareWorldCommands(snakeCase), WorldRules.prepareWorldCommands());

        Path cwdName = Path.of("").toAbsolutePath().getFileName();
        if (cwdName != null) {
            String target = cwdName.toString();
            if (PRE_1_21_11_TARGETS.contains(target)) {
                assertFalse(snakeCase, "Target " + target + " must use camelCase gamerules");
            } else if (SNAKE_CASE_TARGETS.contains(target)) {
                assertTrue(snakeCase, "Target " + target + " must use snake_case gamerules");
            }
        }
    }
}
