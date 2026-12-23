package dev.quarkos.capes.client.render;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.sim.CapeLift;
import dev.quarkos.capes.sim.WaveCloth;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerFactsAndClothTickTest {
    private static final float EPSILON = 1e-6f;

    @AfterEach
    void cleanup() {
        PlayerFacts.clearForTest();
        ClothSim.clear();
        ClientSettings.get().cloth = WaveCloth.Settings.defaults();
    }

    @Test
    void departureSweepRemovesOnlyUnstampedPlayersAndHandlesEntityIdReuse() {
        int total = 500;
        List<UUID> ids = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            ids.add(new UUID(0, i + 1));
        }

        long tick1 = PlayerFacts.beginTick();
        List<PlayerFacts.Fact> initialFacts = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            initialFacts.add(PlayerFacts.track(ids.get(i), 1000 + i, "Player" + i,
                    false, false, false, false, true, 0f, 0f, 0f, 1, i, 64, 0, tick1));
        }
        Set<UUID> forgotten = new HashSet<>();
        PlayerFacts.sweepDeparted(tick1, forgotten::add);
        assertTrue(forgotten.isEmpty());

        for (int i = 0; i < total; i++) {
            assertSame(initialFacts.get(i), PlayerFacts.byUuid(ids.get(i)));
            assertSame(initialFacts.get(i), PlayerFacts.byEntity(1000 + i));
        }

        // Tick 2: first 400 remain, last 100 depart, and a new player reuses departed entityId 1400.
        long tick2 = PlayerFacts.beginTick();
        for (int i = 0; i < 400; i++) {
            PlayerFacts.Fact updated = PlayerFacts.track(ids.get(i), 1000 + i, null,
                    false, false, false, false, true, 0f, 5f, 5f, 2, i + 0.2, 64, 0, tick2);
            assertSame(initialFacts.get(i), updated);
            assertEquals("Player" + i, updated.name());
        }
        UUID newcomer = new UUID(1, 999);
        int reusedEntityId = 1400;
        PlayerFacts.Fact newcomerFact = PlayerFacts.track(newcomer, reusedEntityId, "Newcomer",
                false, false, false, false, true, 0f, 0f, 0f, 1, 0, 64, 0, tick2);

        PlayerFacts.sweepDeparted(tick2, forgotten::add);
        assertEquals(100, forgotten.size());
        for (int i = 400; i < total; i++) {
            assertTrue(forgotten.contains(ids.get(i)));
            assertNull(PlayerFacts.byUuid(ids.get(i)));
            if (1000 + i != reusedEntityId) {
                assertNull(PlayerFacts.byEntity(1000 + i));
            }
        }
        // Reused entity ID must still point to the newcomer, not be wiped by the departing sweep.
        assertSame(newcomerFact, PlayerFacts.byUuid(newcomer));
        assertSame(newcomerFact, PlayerFacts.byEntity(reusedEntityId));
    }

    @Test
    void respawnResetsStateAndUpdatesEntityMappingWhileSteadyTicksCacheName() {
        UUID id = new UUID(2, 42);
        long t1 = PlayerFacts.beginTick();
        PlayerFacts.Fact first = PlayerFacts.track(id, 10, "Alice",
                false, false, false, false, true, 0f, 10f, 10f, 1, 0, 64, 0, t1);
        PlayerFacts.sweepDeparted(t1, ignored -> fail("unexpected forget"));

        long t2 = PlayerFacts.beginTick();
        PlayerFacts.Fact second = PlayerFacts.track(id, 10, null,
                false, false, false, true, true, 0f, 25f, 25f, 2, 0.281, 64, 0, t2);
        assertSame(first, second);
        assertEquals("Alice", second.name());
        assertTrue(second.sneakStarted());
        assertEquals(15f, second.turn(), EPSILON);
        assertEquals(0.0, second.px(), EPSILON);
        assertEquals(0.281, second.x(), EPSILON);
        assertTrue(second.capeLiftAt(0.5f) > WaveCloth.REST_ANGLE_DEGREES);

        // Respawn: same UUID, new entityId 20.
        long t3 = PlayerFacts.beginTick();
        PlayerFacts.Fact respawned = PlayerFacts.track(id, 20, "AliceRespawned",
                false, false, false, false, true, 0f, 90f, 90f, 1, 50, 70, 50, t3);
        assertSame(first, respawned);
        assertNull(PlayerFacts.byEntity(10));
        assertSame(respawned, PlayerFacts.byEntity(20));
        assertEquals("AliceRespawned", respawned.name());
        assertEquals(0f, respawned.turn(), EPSILON);
        assertEquals(50.0, respawned.px(), EPSILON);
        assertEquals(CapeLift.RESTING, respawned.capeLift());
    }

    @Test
    void inPlaceCapeLiftMatchesImmutableCapeLiftRecord() {
        UUID id = new UUID(3, 7);
        double[][] steps = {
                {0.0, 0.0},
                {0.216, 0.0},
                {0.281, 0.0},
                {0.15, 0.2},
                {0.0, 0.0},
                {0.0, 0.0}
        };
        CapeLift expected = CapeLift.RESTING;
        double x = 10.0;
        double z = 20.0;

        long firstTick = PlayerFacts.beginTick();
        PlayerFacts.Fact fact = PlayerFacts.track(id, 1, "Runner",
                false, false, false, false, true, 0f, 0f, 0f, 0, x, 64, z, firstTick);
        assertEquals(expected, fact.capeLift());

        for (int i = 0; i < steps.length; i++) {
            double dx = steps[i][0];
            double dz = steps[i][1];
            x += dx;
            z += dz;
            expected = expected.advance(dx, dz);
            long tick = PlayerFacts.beginTick();
            PlayerFacts.track(id, 1, null,
                    false, false, false, false, true, 0f, 0f, 0f, i + 1, x, 64, z, tick);
            assertEquals(expected, fact.capeLift());
            for (float partial : new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}) {
                assertEquals(expected.at(partial), fact.capeLiftAt(partial), EPSILON);
            }
        }
    }

    @Test
    void mutableMotionProducesIdenticalWaveClothPhysicsAcrossModes() {
        WaveCloth.MutableMotion mutable = new WaveCloth.MutableMotion();
        for (WaveCloth.Movement movement : WaveCloth.Movement.values()) {
            for (WaveCloth.Wind wind : WaveCloth.Wind.values()) {
                for (boolean gravityVec : new boolean[]{false, true}) {
                    WaveCloth.Settings settings = new WaveCloth.Settings(
                            movement, WaveCloth.Mesh.SMOOTH, wind, 20, 10, 4, gravityVec);
                    WaveCloth.State immutableState = new WaveCloth.State();
                    WaveCloth.State mutableState = new WaveCloth.State();

                    for (int tick = 0; tick < 30; tick++) {
                        double dx = tick % 7 == 0 ? 0.0 : 0.18;
                        double dy = (tick % 5 - 2) * 0.08;
                        double dz = 0.22;
                        float yaw = (tick * 13f) % 360f;
                        float turn = (tick % 3 - 1) * 12f;
                        boolean underwater = tick >= 15 && tick < 22;
                        boolean swimming = tick >= 18 && tick < 21;
                        float pitch = swimming ? 20f : 0f;
                        boolean sneaking = tick == 5 || tick == 6;
                        boolean sneakStarted = tick == 5;
                        long timeMs = tick * 50L;
                        float gx = 0.15f, gy = -0.95f, gz = 0.25f;

                        WaveCloth.Motion motion = WaveCloth.playerMotion(
                                dx, dy, dz, yaw, turn, underwater, swimming, pitch,
                                sneaking, sneakStarted, timeMs, gx, gy, gz);
                        mutable.setPlayerMotion(
                                dx, dy, dz, yaw, turn, underwater, swimming, pitch,
                                sneaking, sneakStarted, timeMs, gx, gy, gz);

                        if (tick == 0) {
                            WaveCloth.run(immutableState, settings, motion, 5);
                            WaveCloth.run(mutableState, settings, mutable, 5);
                        } else {
                            WaveCloth.step(immutableState, settings, motion);
                            WaveCloth.step(mutableState, settings, mutable);
                        }

                        assertArrayEquals(immutableState.x, mutableState.x, EPSILON);
                        assertArrayEquals(immutableState.y, mutableState.y, EPSILON);
                        assertArrayEquals(immutableState.z, mutableState.z, EPSILON);
                        assertArrayEquals(immutableState.px, mutableState.px, EPSILON);
                        assertArrayEquals(immutableState.py, mutableState.py, EPSILON);
                        assertArrayEquals(immutableState.pz, mutableState.pz, EPSILON);
                    }

                    WaveCloth.Motion classicMotion = WaveCloth.playerMotion(
                            0.1, 0.05, 0.25, 45f, 8f, false, false, 0f, false, true, 1200L, 0.1f, -0.9f, 0.2f);
                    mutable.setPlayerMotion(
                            0.1, 0.05, 0.25, 45f, 8f, false, false, 0f, false, true, 1200L, 0.1f, -0.9f, 0.2f);
                    WaveCloth.ClassicPose expectedPose = WaveCloth.classic(settings, classicMotion, immutableState);
                    WaveCloth.classic(settings, mutable, mutableState);
                    assertArrayEquals(expectedPose.pitch(), mutableState.pitch(), EPSILON);
                    assertArrayEquals(expectedPose.roll(), mutableState.roll(), EPSILON);
                }
            }
        }
    }

    @Test
    void clothSimPrepareDrawAndClientTickStepAndResetOnRespawn() {
        UUID id = new UUID(4, 99);
        WaveCloth.Settings settings = WaveCloth.Settings.defaults();
        ClientSettings.get().cloth = settings;

        long t1 = PlayerFacts.beginTick();
        PlayerFacts.track(id, 1, "ClothPlayer",
                false, false, false, false, true, 0f, 0f, 0f, 1, 0, 64, 0, t1);
        WaveCloth.State state = ClothSim.prepareDraw(id, true, 0f, -1f, 0f, false, settings);
        assertSame(state, ClothSim.state(id));

        for (int i = 2; i <= 10; i++) {
            long t = PlayerFacts.beginTick();
            PlayerFacts.track(id, 1, null,
                    false, false, false, false, true, 0f, 0f, 0f, i, 0, 64, (i - 1) * 0.281, t);
            ClothSim.prepareDraw(id, false, 0f, -1f, 0f, false, settings);
            ClothSim.clientTick();
        }
        assertTrue(state.x[WaveCloth.SEGMENTS - 1] > 1.0f);

        // Respawn with new entityId resets the cloth state before stepping.
        long respawnTick = PlayerFacts.beginTick();
        PlayerFacts.track(id, 2, "ClothPlayer",
                false, false, false, false, true, 0f, 0f, 0f, 1, 100, 64, 100, respawnTick);
        ClothSim.clientTick();
        assertTrue(Math.abs(state.x[WaveCloth.SEGMENTS - 1]) < 2.5f);
    }
}
