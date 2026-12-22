package dev.quarkos.capes;

import com.sun.net.httpserver.HttpServer;
import dev.quarkos.capes.client.harness.HarnessAuth;
import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.local.Samples;
import dev.quarkos.capes.client.net.CapeCalls;
import dev.quarkos.capes.client.net.CapeHttp;
import dev.quarkos.capes.client.net.CatalogClient;
import dev.quarkos.capes.client.net.SiteApi;
import dev.quarkos.capes.client.render.CapeBook;
import dev.quarkos.capes.client.screen.CapeBoard;
import dev.quarkos.capes.sim.CapeGeometry;
import dev.quarkos.capes.client.screen.GalleryRows;
import dev.quarkos.capes.client.net.GalleryPages;
import dev.quarkos.capes.client.net.LabyMark;
import dev.quarkos.capes.sim.CapeModelJson;
import dev.quarkos.capes.sim.StripFrames;
import dev.quarkos.capes.sim.WaveCloth;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapeCoreTest {
    private static final UUID ID = UUID.fromString("12345678-1234-1234-1234-123456789abc");

    @Test
    void stripUsesTheDelayFormula() {
        assertEquals(2, StripFrames.index(250, new int[] {100, 100, 100, 100}));
        assertEquals(1, StripFrames.index(120, new int[] {100, 50, 100}));
        assertEquals(0, StripFrames.index(5000, new int[] {100}));
    }

    @Test
    void waveIsDeterministicAndSeparatesMovement() {
        WaveCloth.Settings defaults = WaveCloth.Settings.defaults();
        WaveCloth.Motion motion = WaveCloth.playerMotion(0.2, 0.25, 0.216, 0, false, false, 0, false, false, 1000L, 0, -1, 0);
        WaveCloth.State a = new WaveCloth.State();
        WaveCloth.State b = new WaveCloth.State();
        WaveCloth.run(a, defaults, motion, 20);
        WaveCloth.run(b, defaults, motion, 20);
        assertEquals(a.y[15], b.y[15]);
        assertEquals(a.z[15], b.z[15]);

        WaveCloth.State light = new WaveCloth.State();
        WaveCloth.State heavy = new WaveCloth.State();
        WaveCloth.run(light, new WaveCloth.Settings(WaveCloth.Movement.SIMULATION_V2, WaveCloth.Mesh.SMOOTH, WaveCloth.Wind.NONE, 5, 6, 2, false), motion, 12);
        WaveCloth.run(heavy, new WaveCloth.Settings(WaveCloth.Movement.SIMULATION_V2, WaveCloth.Mesh.SMOOTH, WaveCloth.Wind.NONE, 32, 6, 2, false), motion, 12);
        assertTrue(heavy.y[15] < light.y[15]);

        WaveCloth.State flat = new WaveCloth.State();
        WaveCloth.State sway = new WaveCloth.State();
        WaveCloth.run(flat, new WaveCloth.Settings(WaveCloth.Movement.SIMULATION, WaveCloth.Mesh.SMOOTH, WaveCloth.Wind.NONE, 25, 6, 2, false), motion, 16);
        WaveCloth.run(sway, defaults, motion, 16);
        assertEquals(0f, flat.z[15]);
        assertNotEquals(0f, sway.z[15]);
    }

    @Test
    void targetAngleRisesFromIdleThroughWalkAndSprintAndClamps() {
        assertEquals(6f, WaveCloth.targetAngleDegrees(0f));
        assertTrue(WaveCloth.targetAngleDegrees(0.03f) < 15f);
        assertEquals(34f, WaveCloth.targetAngleDegrees(0.216f));
        assertEquals(56f, WaveCloth.targetAngleDegrees(0.281f));
        assertEquals(56f, WaveCloth.targetAngleDegrees(-0.281f));
        assertEquals(75f, WaveCloth.targetAngleDegrees(0.5f));
        assertEquals(75f, WaveCloth.targetAngleDegrees(-Float.MAX_VALUE));
        assertEquals(6f, WaveCloth.targetAngleDegrees(Float.NaN));
        assertEquals(6f, WaveCloth.targetAngleDegrees(Float.POSITIVE_INFINITY));

        float previous = 6f;
        for (int i = 1; i <= 500; i++) {
            float angle = WaveCloth.targetAngleDegrees(i / 1000f);
            assertTrue(angle >= previous && angle - previous < 0.5f, "speed " + i / 1000f);
            previous = angle;
        }
    }

    @Test
    void idleHemBreathesAndWavesIncreaseTheRipple() {
        WaveCloth.Settings calm = WaveCloth.Settings.defaults();
        WaveCloth.Settings windy = new WaveCloth.Settings(calm.movement(), calm.mesh(), WaveCloth.Wind.WAVES,
                calm.gravity(), calm.heightMultiplier(), calm.straveMultiplier(), calm.computeGravityVector());
        float breathing = idleHemAmplitude(calm);
        float waves = idleHemAmplitude(windy);
        assertTrue(breathing > 1f && breathing < 3f, "breathing " + breathing);
        assertTrue(waves >= 3f && waves <= 6f, "windy hem " + waves);
        assertTrue(waves > breathing * 2f);
    }

    private static float idleHemAmplitude(WaveCloth.Settings settings) {
        WaveCloth.State state = new WaveCloth.State();
        float amplitude = 0f;
        for (int tick = 0; tick < 90; tick++) {
            WaveCloth.step(state, settings, WaveCloth.Motion.idle(tick * 50L));
            if (tick < 20) continue;
            assertTrue(angle(state, 0, 15) < 15f);
            amplitude = Math.max(amplitude, Math.abs(angle(state, 14, 15) - 6f));
        }
        return amplitude;
    }

    @Test
    void clothKeepsCapeLengthAndLiftsWhileMoving() {
        WaveCloth.Settings defaults = WaveCloth.Settings.defaults();
        WaveCloth.State stand = new WaveCloth.State();
        WaveCloth.run(stand, defaults, WaveCloth.Motion.still(), 40);
        assertCapeLength(stand);
        assertTrue(angle(stand, 0, 15) < 15f);
        assertTrue(stand.y[15] < -14f);

        WaveCloth.Motion walk = WaveCloth.playerMotion(0, 0, 0.216, 0, false, false, 0, false, false, 800L, 0, -1, 0);
        WaveCloth.Motion sprint = WaveCloth.playerMotion(0, 0, 0.281, 0, false, false, 0, false, false, 800L, 0, -1, 0);
        WaveCloth.State walking = new WaveCloth.State();
        WaveCloth.State sprinting = new WaveCloth.State();
        WaveCloth.run(walking, defaults, walk, 40);
        WaveCloth.run(sprinting, defaults, sprint, 40);
        assertCapeLength(walking);
        assertCapeLength(sprinting);
        float walkAngle = angle(walking, 0, 15);
        float sprintAngle = angle(sprinting, 0, 15);
        assertTrue(walkAngle >= 25f && walkAngle <= 40f, "walk " + walkAngle);
        assertTrue(sprintAngle >= 50f && sprintAngle <= 65f, "sprint " + sprintAngle);
        // One block behind is the whole cape. The old sim ran many blocks past that.
        assertTrue(sprinting.x[15] <= 15.02f, "tipx " + sprinting.x[15]);
        assertTrue(Math.abs(angle(sprinting, 14, 15) - sprintAngle) > 5f, "sprint hem ripple");
    }

    @Test
    void heightAndStrafeScaleTheClothWithoutBreakingTheAngleLimit() {
        WaveCloth.Settings defaults = WaveCloth.Settings.defaults();
        WaveCloth.Settings responsive = new WaveCloth.Settings(defaults.movement(), defaults.mesh(), defaults.wind(),
                defaults.gravity(), 16, 8, defaults.computeGravityVector());
        WaveCloth.State normal = new WaveCloth.State();
        WaveCloth.State tuned = new WaveCloth.State();
        var rise = WaveCloth.playerMotion(0.1, 0.4, 0.216, 0, false, false, 0, false, false, 800L, 0, -1, 0);
        WaveCloth.run(normal, defaults, rise, 40);
        WaveCloth.run(tuned, responsive, rise, 40);
        assertTrue(angle(tuned, 0, 15) > angle(normal, 0, 15));
        assertTrue(tuned.z[15] > normal.z[15]);
        var fall = WaveCloth.playerMotion(0.1, -0.4, 0.216, 0, false, false, 0, false, false, 800L, 0, -1, 0);
        WaveCloth.run(normal, defaults, fall, 40);
        WaveCloth.run(tuned, responsive, fall, 40);
        assertTrue(angle(tuned, 0, 15) < angle(normal, 0, 15));

        WaveCloth.Settings maxLift = new WaveCloth.Settings(defaults.movement(), defaults.mesh(), WaveCloth.Wind.WAVES,
                5, 16, 8, true);
        for (int tick = 0; tick < 60; tick++) {
            var burst = WaveCloth.playerMotion(1.5, 1, 1, 0, false, false, 0, false, true, tick * 50L, 0, -1, 0);
            WaveCloth.step(tuned, maxLift, burst);
            assertTrue(angle(tuned, 0, 15) <= 75.001f);
            for (int link = 1; link < WaveCloth.SEGMENTS; link++) {
                assertTrue(angle(tuned, link - 1, link) <= 75.001f);
            }
        }
        assertCapeLength(tuned);
    }

    private static float angle(WaveCloth.State state, int from, int to) {
        double horizontal = Math.hypot(state.x[to] - state.x[from], state.z[to] - state.z[from]);
        return (float) Math.toDegrees(Math.atan2(horizontal, state.y[from] - state.y[to]));
    }

    private static void assertCapeLength(WaveCloth.State state) {
        double length = 0.0;
        for (int i = 0; i < WaveCloth.SEGMENTS - 1; i++) {
            double dx = state.x[i + 1] - state.x[i];
            double dy = state.y[i + 1] - state.y[i];
            double dz = state.z[i + 1] - state.z[i];
            double link = Math.sqrt(dx * dx + dy * dy + dz * dz);
            assertTrue(link <= 1.001, "link " + i + " is " + link);
            length += link;
        }
        assertTrue(length <= WaveCloth.SEGMENTS - 1 + 0.02);
    }

    @Test
    void cloakSampleIsAFittedCape() {
        var cubes = CapeModelJson.parse(Samples.cloak(), 64, 32);
        assertEquals(List.of(
                new CapeModelJson.Cube(-6, 0, 0, 12, 3, 3, 0, 0),
                new CapeModelJson.Cube(-5, 2, 0, 10, 10, 2, 0, 0),
                new CapeModelJson.Cube(-4, 5, 1, 8, 4, 2, 0, 0),
                new CapeModelJson.Cube(-3, 8, 2, 6, 3, 2, 0, 0),
                new CapeModelJson.Cube(-4, 11, 1, 8, 5, 2, 0, 0)
        ), cubes);
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxReach = 0;
        int widest = 0;
        for (CapeModelJson.Cube cube : cubes) {
            assertEquals(0, cube.x() * 2 + cube.w());
            assertTrue(cube.d() >= 2);
            minX = Math.min(minX, cube.x());
            maxX = Math.max(maxX, cube.x() + cube.w());
            maxReach = Math.max(maxReach, cube.z() + cube.d());
            widest = Math.max(widest, cube.w());
        }
        CapeModelJson.Cube mantle = cubes.get(0);
        CapeModelJson.Cube panel = cubes.get(1);
        assertEquals(widest, mantle.w());
        assertTrue(mantle.y() <= panel.y());
        assertTrue(panel.h() >= 10 && panel.d() >= 2);
        assertTrue(cubes.get(3).z() > cubes.get(2).z());
        assertTrue(cubes.get(4).w() < panel.w());
        assertTrue(minX >= -6 && maxX <= 6);
        assertTrue(maxReach <= 4);
        var quads = CapeGeometry.cubes(cubes, 0, 1, 64, 32, false);
        assertEquals(cubes.size() * 6, quads.size());
        assertTrue(quads.stream().anyMatch(quad -> quad.ny() < 0f));
        assertTrue(quads.stream().anyMatch(quad -> quad.ny() > 0f));
        assertTrue(quads.stream().anyMatch(quad -> quad.nx() != 0f));
        assertTrue(quads.stream().anyMatch(quad -> quad.nz() > 0f));
        CapeGeometry.Quad emblem = quads.get(2 * 6);
        assertTrue(emblem.nz() > 0f);
        assertTrue(emblem.u0() * 64f < 5f && emblem.u1() * 64f > 7f, "emblem u " + emblem.u0() + " " + emblem.u1());
        assertTrue(emblem.v0() * 32f < 8f && emblem.v1() * 32f > 9f, "emblem v " + emblem.v0() + " " + emblem.v1());
        CapeGeometry.Quad side = quads.get(3);
        assertTrue(side.nx() > 0f);
        float sideLo = Math.min(side.u0(), side.u1()) * 64f;
        float sideHi = Math.max(side.u0(), side.u1()) * 64f;
        assertTrue(sideHi - sideLo < 1f, "side span " + (sideHi - sideLo));
        assertTrue(sideLo > 10f, "side column " + sideLo);
        CapeGeometry.Quad hem = quads.get(4 * 6);
        assertTrue(hem.nz() > 0f);
        assertTrue(hem.v0() * 32f > 11.5f && hem.v1() * 32f < 17.2f, "hem v " + hem.v0() + " " + hem.v1());
    }

    @Test
    void cloakSampleTextureIsTheBundledSheet() throws Exception {
        byte[] png = Samples.cloakPng();
        assertEquals(64, ((png[16] & 0xff) << 24) | ((png[17] & 0xff) << 16) | ((png[18] & 0xff) << 8) | (png[19] & 0xff));
        assertEquals(32, ((png[20] & 0xff) << 24) | ((png[21] & 0xff) << 16) | ((png[22] & 0xff) << 8) | (png[23] & 0xff));
        try (InputStream in = Samples.class.getResourceAsStream("/assets/quarkos_capes/textures/cape/cloak.png")) {
            assertTrue(in != null);
            assertArrayEquals(png, in.readAllBytes());
        }
    }

    @Test
    void modelRejectsAnExtraFieldAndAnOversizedCube() {
        assertThrows(CapeModelJson.Invalid.class, () -> CapeModelJson.parse("{\"cubes\":[],\"note\":1}", 64, 32));
        assertThrows(CapeModelJson.Invalid.class, () -> CapeModelJson.parse("{\"cubes\":[{\"x\":0,\"y\":0,\"z\":0,\"w\":33,\"h\":1,\"d\":1,\"u\":0,\"v\":0}]}", 64, 32));
    }

    @Test
    void localOnlyBuildsNoRequest() {
        for (CapeCalls.Kind kind : CapeCalls.Kind.values()) {
            assertTrue(CapeCalls.plan(true, kind, CapeCalls.DEFAULT_BASE, "Steve", ID, "optifine", "gallery-id", "cape", "wave", 8, "cursor").isEmpty());
        }
        assertNull(CapeCalls.request(true, "GET", URI.create("http://127.0.0.1/v1/gallery")));
        assertTrue(CapeCalls.equip().isEmpty());
        String agent = CapeCalls.USER_AGENT.toLowerCase();
        assertFalse(agent.contains("mozilla"));
        assertFalse(agent.contains("optifine"));
    }

    @Test
    void galleryAndProvidersHaveUrlsWhenOnline() {
        var list = CapeCalls.plan(false, CapeCalls.Kind.GALLERY_LIST, CapeCalls.DEFAULT_BASE, "Steve", ID, null, null, "cape", "frames", 8, "abc");
        assertEquals("GET", list.get(0).method());
        assertTrue(list.get(0).url().contains("/v1/gallery?q="));
        assertTrue(list.get(0).url().contains("style=frames"));
        var report = CapeCalls.plan(false, CapeCalls.Kind.GALLERY_REPORT, CapeCalls.DEFAULT_BASE, "Steve", ID, null, "gallery-id", "", "", 8, "");
        assertEquals("POST", report.get(0).method());
        assertTrue(report.get(0).url().endsWith("/v1/gallery/gallery-id/report"));
        var put = CapeCalls.plan(false, CapeCalls.Kind.GALLERY_PUT, CapeCalls.DEFAULT_BASE, "Steve", ID, null, ID.toString(), "", "", 8, "");
        assertEquals("PUT", put.get(0).method());
        var provider = CapeCalls.plan(false, CapeCalls.Kind.PROVIDER, CapeCalls.DEFAULT_BASE, "Steve", ID, "optifine");
        assertTrue(provider.get(0).url().startsWith("https://s.optifine.net/capes/"));
        assertFalse(CapeCalls.PROVIDERS.contains("cloaksplus"));
        assertThrows(IllegalArgumentException.class, () -> CapeCalls.providerUrl("cloaksplus", "Steve", ID));
        assertTrue(CapeCalls.plan(false, CapeCalls.Kind.MOJANG_JOIN, CapeCalls.DEFAULT_BASE, "Steve", ID, null).get(0).url().startsWith("https://sessionserver.mojang.com/"));
    }

    @Test
    void productionPathDoesNotSendADevToken() {
        assertFalse(CapeHttp.productionDevAuth());
        assertFalse(CapeHttp.mojangSession(null));
        assertFalse(CapeHttp.mojangSession(""));
        assertFalse(CapeHttp.mojangSession("0"));
        assertFalse(HarnessAuth.enabled(null, "0123456789abcdef"));
        assertFalse(HarnessAuth.enabled("true", "short"));
        assertFalse(HarnessAuth.enabled("TRUE", "0123456789abcdef"));
        assertFalse(HarnessAuth.enabled("yes", "0123456789abcdef"));
        assertTrue(HarnessAuth.enabled("true", "0123456789abcdef"));
        assertEquals("3befb6c6-35ed-3de0-baf2-708342de5c88", HarnessAuth.offlineUuid("CapeA").toString());
        assertEquals("45637a7f-0a9a-3524-bc32-28ee50dc4b8c", HarnessAuth.offlineUuid("CapeB").toString());
        String dev = HarnessAuth.bearer(HarnessAuth.offlineUuid("CapeA"), "0123456789abcdef");
        assertTrue(dev.startsWith("dev1.3befb6c6-35ed-3de0-baf2-708342de5c88."));
        assertEquals(64, dev.substring(dev.lastIndexOf('.') + 1).length());
        assertFalse(CapeHttp.mojangSession(dev));
        assertNull(CapeCalls.sessionHeader(dev));
        assertNull(CapeCalls.sessionHeader(null));
        assertEquals("Bearer session-token", CapeCalls.sessionHeader("session-token"));
        var complete = CapeCalls.request(false, "POST", URI.create("http://127.0.0.1:8787/v1/auth/complete"));
        assertFalse(complete.headers().map().containsKey("Authorization"));
        assertTrue(CapeHttp.mojangSession("real-access-token"));
    }

    @Test
    void galleryPageKeepsEveryStyle() {
        GalleryPages.Page page = GalleryPages.page("""
                {"api":1,"items":[
                  {"id":"a","title":"Flat","style":"flat","animateFrames":false,"frameCount":1},
                  {"id":"b","title":"Slide","style":"frames","animateFrames":true,"frameCount":4},
                  {"id":"c","title":"Cloak","style":"model","animateFrames":false,"frameCount":1}
                ],"nextCursor":null}
                """);
        assertEquals(3, page.entries().size());
        assertNull(page.nextCursor());
        GalleryPages.Page older = GalleryPages.page("""
                {"api":1,"entries":[{"id":"a","title":"Flat","style":"flat","animateFrames":false,"frameCount":1}],"nextCursor":"n"}
                """);
        assertEquals(1, older.entries().size());
        assertEquals("frames", page.entries().get(1).style());
        assertEquals("model", page.entries().get(2).style());
        assertEquals("n", older.nextCursor());
        assertEquals("", page.entries().get(0).author());
        GalleryPages.Page owned = GalleryPages.page("""
                {"api":1,"items":[{"id":"bands","title":"Bands","style":"flat","animateFrames":false,"frameCount":1,"owner":"3befb6c6-35ed-3de0-baf2-708342de5c88"}]}
                """);
        assertEquals("3befb6c6-35ed-3de0-baf2-708342de5c88", owned.entries().get(0).author());
    }

    @Test
    void gallerySearchListsOnlyMatches() {
        assertEquals("0 shared capes", GalleryRows.sharedCapes(0));
        assertEquals("1 shared cape", GalleryRows.sharedCapes(1));
        assertEquals("2 shared capes", GalleryRows.sharedCapes(2));
        assertEquals("Search for \"band\" returned 1 shared cape.", GalleryRows.searchNote("band", 1));
        var locals = java.util.List.of(
                new GalleryRows.Local("Bands", "CapeB"),
                new GalleryRows.Local("Slide", "CapeB"),
                new GalleryRows.Local("Cloak", "CapeB"));
        var shared = java.util.List.of(new GalleryRows.Shared("bands", "Bands", "CapeA"));
        var matches = GalleryRows.visible("band", locals, shared);
        assertEquals(1, matches.size());
        assertEquals("Bands", matches.get(0).name());
        assertEquals("CapeA", matches.get(0).author());
        assertEquals("shared", matches.get(0).tag());
        assertEquals("bands", matches.get(0).id());
        var slide = GalleryRows.visible("slide", locals, shared);
        assertEquals(1, slide.size());
        assertEquals("local", slide.get(0).tag());
        var idle = GalleryRows.visible("", locals, shared);
        assertEquals(3, idle.size());
        assertEquals("local", idle.get(0).tag());
        assertEquals("local", idle.get(2).tag());
    }

    @Test
    void settingsStaySetAfterReload() throws Exception {
        Path dir = Files.createTempDirectory("quarkos-capes");
        Path file = dir.resolve("quarkos_capes.json");
        ClientSettings settings = ClientSettings.get();
        settings.localOnly = false;
        settings.showOthers = false;
        settings.enableOptifine = true;
        settings.enableElytraTexture = false;
        settings.baseUrl = "http://127.0.0.1:8797";
        settings.equippedGalleryId = null;
        settings.cloth = new WaveCloth.Settings(WaveCloth.Movement.CLASSIC, WaveCloth.Mesh.BLOCKY, WaveCloth.Wind.WAVES, 12, 8, 4, true);
        settings.save(file);
        ClientSettings.load(file);
        ClientSettings loaded = ClientSettings.get();
        assertFalse(loaded.localOnly);
        assertFalse(loaded.showOthers);
        assertTrue(loaded.enableOptifine);
        assertFalse(loaded.enableElytraTexture);
        assertEquals("http://127.0.0.1:8797", loaded.baseUrl);
        assertEquals(WaveCloth.Movement.CLASSIC, loaded.cloth.movement());
        assertEquals(WaveCloth.Mesh.BLOCKY, loaded.cloth.mesh());
        assertEquals(WaveCloth.Wind.WAVES, loaded.cloth.wind());
        assertEquals(12, loaded.cloth.gravity());
        assertEquals(8, loaded.cloth.heightMultiplier());
        assertEquals(4, loaded.cloth.straveMultiplier());
        assertTrue(loaded.cloth.computeGravityVector());
        ClientSettings.load(dir.resolve("missing.json"));
    }

    @Test
    void legacyConfigIgnoresCloaksPlusAndInsecureRemoteBaseUrl() throws Exception {
        Path dir = Files.createTempDirectory("quarkos-capes-legacy");
        Path file = dir.resolve("quarkos_capes.json");
        Files.writeString(file, "{\"localOnly\":false,\"baseUrl\":\"http://service.test/api\",\"enableCloaksPlus\":true,\"enableOptifine\":true}");
        ClientSettings.load(file);
        ClientSettings loaded = ClientSettings.get();
        assertFalse(loaded.localOnly);
        assertTrue(loaded.enableOptifine);
        assertFalse(loaded.providerEnabled("cloaksplus"));
        assertEquals(CapeCalls.DEFAULT_SERVICE_URL, loaded.baseUrl);
        ClientSettings.load(dir.resolve("missing.json"));
    }

    @Test
    void labyPlaceholderMatchesTheKnownPixels() {
        int[] pixels = new int[] {0xFF305F81, 0xFF305F90, 0xFF305F90, 0xFF305F90};
        assertTrue(LabyMark.placeholder(pixels));
        assertFalse(LabyMark.placeholder(new int[] {1, 2, 3, 4}));
    }

    @Test
    void offlineToggleCancelsActiveHttpAndClearsTokenAndCaches() throws Exception {
        verifyOfflineTeardown(true);
    }

    @Test
    void settingsLoadReturningToOfflineCancelsActiveHttpAndClearsTokenAndCaches() throws Exception {
        verifyOfflineTeardown(false);
    }

    @SuppressWarnings("unchecked")
    private static void verifyOfflineTeardown(boolean viaBoardToggle) throws Exception {
        CountDownLatch requestArrived = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/v1/health", exchange -> {
            byte[] body = "{\"api\":1,\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/v1/catalog", exchange -> {
            requestArrived.countDown();
            try {
                releaseServer.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        var executor = Executors.newSingleThreadExecutor();
        Path tempDir = Files.createTempDirectory("quarkos-capes-offline");
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            ClientSettings settings = ClientSettings.get();
            settings.localOnly = false;
            settings.baseUrl = baseUrl;

            // Populate all four bearer fields and CapeHttp / SiteApi / CapeBook caches.
            setStatic(CapeHttp.class, "bearer", "secret-session-token");
            setStatic(CapeHttp.class, "bearerBase", baseUrl);
            setStatic(CapeHttp.class, "bearerPlayer", ID);
            setStatic(CapeHttp.class, "bearerUntil", System.currentTimeMillis() + 3_600_000L);
            setStatic(CapeHttp.class, "sourceConfig", baseUrl + ":true");
            setStatic(CapeHttp.class, "verifiedBase", baseUrl);
            ((Map<UUID, Long>) getStatic(CapeHttp.class, "ASSET_ATTEMPTS")).put(ID, System.currentTimeMillis());
            ((Map<UUID, Long>) getStatic(CapeHttp.class, "PROVIDER_ATTEMPTS")).put(ID, System.currentTimeMillis());
            ((Set<UUID>) getStatic(CapeHttp.class, "ASSETS_PENDING")).add(ID);
            ((Set<UUID>) getStatic(CapeHttp.class, "PROVIDERS_PENDING")).add(ID);
            ((Set<String>) getStatic(CapeHttp.class, "PROBES_PENDING")).add(baseUrl);

            ((Map<UUID, String>) getStatic(SiteApi.class, "REMOTE")).put(ID, "ours/cape-1");
            ((Map<UUID, String>) getStatic(SiteApi.class, "PENDING_IMAGES")).put(ID, "ours/cape-1");
            ((Set<String>) getStatic(SiteApi.class, "PENDING")).add("/v1/players/wearing?uuids=" + ID);
            setStatic(SiteApi.class, "config", baseUrl + "false");
            int generationBefore = SiteApi.generation();

            CapeBook.remote(ID, new CapeBook.Remote("flat", false, 1, 64, 32, new int[] {100}, null, "accepted"));
            ((Map<UUID, String>) getStatic(CapeBook.class, "TEXTURE_KEYS")).put(ID, "remote/" + ID);
            CapeBook.provider(ID, "provider/" + ID, "optifine");

            // Use GET (HTTP) for board toggle test and POST with bearer (PRIVATE_HTTP) for settings reload test.
            String method = viaBoardToggle ? "GET" : "POST";
            String token = viaBoardToggle ? null : "secret-session-token";
            Future<Throwable> callResult = executor.submit(() -> {
                try {
                    CapeHttp.siteExchange(method, baseUrl + "/v1/catalog", token, null, null);
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            assertTrue(requestArrived.await(3, TimeUnit.SECONDS), "HTTP request should be in-flight");
            long cancelStartNanos = System.nanoTime();

            if (viaBoardToggle) {
                CapeBoard.localOnly(true);
            } else {
                Path offlineFile = tempDir.resolve("quarkos_capes.json");
                Files.writeString(offlineFile, "{\"localOnly\":true}");
                ClientSettings.load(offlineFile);
            }

            Throwable thrown = callResult.get(3, TimeUnit.SECONDS);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cancelStartNanos);
            assertTrue(ClientSettings.get().localOnly);
            assertTrue(thrown instanceof CatalogClient.Failure failure && "offline".equals(failure.key),
                    "Expected offline Failure on cancellation, got: " + thrown);
            assertTrue(elapsedMs < 3000, "In-flight request should cancel immediately, took " + elapsedMs + "ms");

            // All four bearer fields must be cleared.
            assertNull(getStatic(CapeHttp.class, "bearer"));
            assertNull(getStatic(CapeHttp.class, "bearerBase"));
            assertNull(getStatic(CapeHttp.class, "bearerPlayer"));
            assertEquals(0L, getStatic(CapeHttp.class, "bearerUntil"));

            // CapeHttp caches and state must be cleared.
            assertTrue(((Map<?, ?>) getStatic(CapeHttp.class, "ASSET_ATTEMPTS")).isEmpty());
            assertTrue(((Map<?, ?>) getStatic(CapeHttp.class, "PROVIDER_ATTEMPTS")).isEmpty());
            assertTrue(((Set<?>) getStatic(CapeHttp.class, "ASSETS_PENDING")).isEmpty());
            assertTrue(((Set<?>) getStatic(CapeHttp.class, "PROVIDERS_PENDING")).isEmpty());
            assertTrue(((Set<?>) getStatic(CapeHttp.class, "PROBES_PENDING")).isEmpty());
            assertEquals("", getStatic(CapeHttp.class, "sourceConfig"));
            assertNull(getStatic(CapeHttp.class, "verifiedBase"));

            // SiteApi and CapeBook caches must be cleared without render-thread failures.
            assertTrue(((Map<?, ?>) getStatic(SiteApi.class, "REMOTE")).isEmpty());
            assertTrue(((Map<?, ?>) getStatic(SiteApi.class, "PENDING_IMAGES")).isEmpty());
            assertTrue(((Set<?>) getStatic(SiteApi.class, "PENDING")).isEmpty());
            assertEquals("", getStatic(SiteApi.class, "config"));
            assertTrue(SiteApi.generation() > generationBefore);
            assertNull(CapeBook.remote(ID));
            assertTrue(((Map<?, ?>) getStatic(CapeBook.class, "TEXTURE_KEYS")).isEmpty());
            assertTrue(((Map<?, ?>) getStatic(CapeBook.class, "PROVIDER")).isEmpty());

            // User-initiated cancellation should not poison health backoff when returning online.
            CapeBoard.localOnly(false);
            assertNull(CapeHttp.serviceIssue());
        } finally {
            releaseServer.countDown();
            server.stop(0);
            executor.shutdownNow();
            ClientSettings.load(tempDir.resolve("missing.json"));
            Files.deleteIfExists(tempDir.resolve("quarkos_capes.json"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void rawThrowsOfflineFailureWhenToggledOfflineMidRequest() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/v1/health", exchange -> {
            byte[] body = "{\"api\":1,\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/external.png", exchange -> {
            ClientSettings.get().localOnly = true;
            byte[] body = Samples.cloakPng();
            exchange.getResponseHeaders().set("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        Path tempDir = Files.createTempDirectory("quarkos-capes-raw-offline");
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            ClientSettings settings = ClientSettings.get();
            settings.localOnly = false;
            settings.baseUrl = baseUrl;

            CatalogClient.Failure failure = assertThrows(CatalogClient.Failure.class,
                    () -> CapeHttp.siteImage(baseUrl, "http://localhost:" + server.getAddress().getPort() + "/external.png"));
            assertEquals(0, failure.status);
            assertEquals("offline", failure.key);
        } finally {
            server.stop(0);
            ClientSettings.load(tempDir.resolve("missing.json"));
            Files.deleteIfExists(tempDir);
        }
    }

    private static Object getStatic(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void setStatic(Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }
}
