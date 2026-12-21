package dev.quarkos.capes.client.render;

import com.sun.management.ThreadMXBean;
import dev.quarkos.capes.client.McBridge;
import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.client.local.Samples;
import dev.quarkos.capes.sim.CapeGeometry;
import dev.quarkos.capes.sim.PreviewCloth;
import dev.quarkos.capes.sim.WaveCloth;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ZeroAllocRenderTest {
    private static volatile float floatSink;
    private static volatile Object objSink;
    private static volatile boolean boolSink;

    public static final class FakeIrisApi {
        private static final FakeIrisApi INSTANCE = new FakeIrisApi();
        public static boolean shadow;

        public static FakeIrisApi getInstance() {
            return INSTANCE;
        }

        public boolean isRenderingShadowPass() {
            return shadow;
        }
    }

    public static final class FakeOptiFineShaders {
        public static boolean isShadowPass;
    }

    private static ThreadMXBean threadAllocBean() {
        var management = ManagementFactory.getThreadMXBean();
        assumeTrue(management instanceof ThreadMXBean && ((ThreadMXBean) management).isThreadAllocatedMemorySupported());
        ThreadMXBean bean = (ThreadMXBean) management;
        bean.setThreadAllocatedMemoryEnabled(true);
        return bean;
    }

    @Test
    void emitClothMatchesClothAcrossModesAndPartials() {
        var motion = WaveCloth.playerMotion(0.05, -0.02, 0.25, 30f, false, false, 0f, false, false, 123450L, 0f, -1f, 0f);
        for (var movement : WaveCloth.Movement.values()) {
            var settings = new WaveCloth.Settings(movement, WaveCloth.Mesh.SMOOTH, WaveCloth.Wind.WAVES, 25, 6, 2, false);
            var state = new WaveCloth.State();
            WaveCloth.run(state, settings, motion, 5);
            for (boolean blocky : new boolean[]{false, true}) {
                for (float partial : new float[]{0f, 0.35f, 1f}) {
                    List<CapeGeometry.Quad> expected = CapeGeometry.cloth(state, settings, null, null, 1, 4, true, blocky, partial);
                    List<CapeGeometry.Quad> actual = new ArrayList<>(expected.size());
                    CapeGeometry.emitCloth(state, settings, null, null, 1, 4, true, blocky, partial,
                            (x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, u0, v0, u1, v1, nx, ny, nz) ->
                                    actual.add(new CapeGeometry.Quad(
                                            x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3,
                                            u0, v0, u1, v1, nx, ny, nz)));
                    assertEquals(expected, actual, movement + " blocky=" + blocky + " partial=" + partial);
                }
            }
        }
    }

    @Test
    void emitClothAllocatesZeroBytesInSmoothAndBlockyModes() {
        ThreadMXBean bean = threadAllocBean();
        long threadId = Thread.currentThread().threadId();
        var state = new WaveCloth.State();
        var settings = WaveCloth.Settings.defaults();
        var motion = WaveCloth.playerMotion(0, 0, 0.2, 0, false, false, 0, false, false, 1700000000000L, 0, -1, 0);
        WaveCloth.run(state, settings, motion, 10);

        final float[] acc = new float[1];
        CapeGeometry.QuadSink sink = (x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, u0, v0, u1, v1, nx, ny, nz) ->
                acc[0] += x0 + y1 + z2 + u0 + v1 + nx;

        for (int i = 0; i < 20_000; i++) {
            CapeGeometry.emitCloth(state, settings, null, null, 0, 1, false, false, 0.5f, sink);
            CapeGeometry.emitCloth(state, settings, null, null, 0, 1, false, true, 0.5f, sink);
        }

        long start = bean.getThreadAllocatedBytes(threadId);
        for (int i = 0; i < 50_000; i++) {
            CapeGeometry.emitCloth(state, settings, null, null, 0, 1, false, false, 0.5f, sink);
        }
        long smoothBytes = bean.getThreadAllocatedBytes(threadId) - start;
        assertEquals(0L, smoothBytes, "SMOOTH emitCloth must allocate 0 B per draw");

        start = bean.getThreadAllocatedBytes(threadId);
        for (int i = 0; i < 50_000; i++) {
            CapeGeometry.emitCloth(state, settings, null, null, 0, 1, false, true, 0.5f, sink);
        }
        long blockyBytes = bean.getThreadAllocatedBytes(threadId) - start;
        assertEquals(0L, blockyBytes, "BLOCKY emitCloth must allocate 0 B per draw");
        floatSink = acc[0];
    }

    @Test
    void modelCacheHitAllocatesZeroBytes() {
        ThreadMXBean bean = threadAllocBean();
        long threadId = Thread.currentThread().threadId();
        String json = Samples.cloak();
        for (int i = 0; i < 20_000; i++) {
            objSink = CapeGeometry.model(json, 0, 1, 64, 32, false);
        }
        long start = bean.getThreadAllocatedBytes(threadId);
        for (int i = 0; i < 50_000; i++) {
            objSink = CapeGeometry.model(json, 0, 1, 64, 32, false);
        }
        long bytes = bean.getThreadAllocatedBytes(threadId) - start;
        assertEquals(0L, bytes, "CapeGeometry.model cache hit must allocate 0 B per draw");
    }

    @Test
    void previewClothPoseThrottlesPerTickAndAllocatesZeroBytes() {
        ThreadMXBean bean = threadAllocBean();
        long threadId = Thread.currentThread().threadId();
        var state = new WaveCloth.State();
        var settings = WaveCloth.Settings.defaults();
        var altSettings = new WaveCloth.Settings(WaveCloth.Movement.SIMULATION_V2, WaveCloth.Mesh.BLOCKY, WaveCloth.Wind.WAVES, 25, 6, 2, false);

        assertTrue(PreviewCloth.pose(state, settings, 1000L));
        assertFalse(PreviewCloth.pose(state, settings, 1000L));
        assertFalse(PreviewCloth.pose(state, settings, 1049L));
        assertTrue(PreviewCloth.pose(state, settings, 1050L));
        assertTrue(PreviewCloth.pose(state, altSettings, 1051L));
        assertFalse(PreviewCloth.pose(state, altSettings, 1099L));

        for (int i = 0; i < 20_000; i++) {
            boolSink = PreviewCloth.pose(state, altSettings, 2000L + (i & 31));
        }
        long start = bean.getThreadAllocatedBytes(threadId);
        for (int i = 0; i < 50_000; i++) {
            boolSink = PreviewCloth.pose(state, altSettings, 2000L + (i & 31));
        }
        long bytes = bean.getThreadAllocatedBytes(threadId) - start;
        assertEquals(0L, bytes, "PreviewCloth.pose steady state must allocate 0 B");
    }

    @Test
    void shadowPassMethodHandleAllocatesZeroBytes() {
        ThreadMXBean bean = threadAllocBean();
        long threadId = Thread.currentThread().threadId();

        BooleanSupplier iris = CapeRenderPass.probe(new String[]{FakeIrisApi.class.getName()}, "non.existent.Shaders");
        FakeIrisApi.shadow = false;
        assertFalse(iris.getAsBoolean());
        FakeIrisApi.shadow = true;
        assertTrue(iris.getAsBoolean());

        BooleanSupplier optifine = CapeRenderPass.probe(new String[]{"non.existent.IrisApi"}, FakeOptiFineShaders.class.getName());
        FakeOptiFineShaders.isShadowPass = false;
        assertFalse(optifine.getAsBoolean());
        FakeOptiFineShaders.isShadowPass = true;
        assertTrue(optifine.getAsBoolean());

        for (int i = 0; i < 20_000; i++) {
            boolSink = iris.getAsBoolean() & optifine.getAsBoolean();
        }
        long start = bean.getThreadAllocatedBytes(threadId);
        for (int i = 0; i < 50_000; i++) {
            boolSink = iris.getAsBoolean() & optifine.getAsBoolean();
        }
        long bytes = bean.getThreadAllocatedBytes(threadId) - start;
        assertEquals(0L, bytes, "CapeRenderPass.shadow must not box Booleans");
    }

    @Test
    void capeBookCachesLocalAndVanillaChoicesWithZeroAllocations() {
        ThreadMXBean bean = threadAllocBean();
        long threadId = Thread.currentThread().threadId();
        boolean prevLocalOnly = ClientSettings.get().localOnly;
        boolean prevShowOthers = ClientSettings.get().showOthers;
        try {
            ClientSettings.get().localOnly = false;
            ClientSettings.get().showOthers = true;
            CapeBook.clearPlayers();

            OwnerCape owner = OwnerCape.sampleBands();
            Identifier localId = McBridge.id("test/local");
            CapeTextures.Image localImg = new CapeTextures.Image(localId, 64, 32, false, 1, false, false);
            CapeBook.Choice firstLocal = CapeBook.local(owner, localImg);
            assertSame(firstLocal, CapeBook.local(owner, localImg));

            // In-place mutation of OwnerCape must produce an updated Choice
            owner.style = "wave";
            CapeBook.Choice waveLocal = CapeBook.local(owner, localImg);
            assertNotSame(firstLocal, waveLocal);
            assertEquals(CapeBook.Kind.CLOTH, waveLocal.kind());
            assertSame(waveLocal, CapeBook.local(owner, localImg));

            UUID otherId = UUID.randomUUID();
            Identifier vanillaId = McBridge.id("test/vanilla");
            CapeBook.Choice firstVanilla = CapeBook.other(otherId, vanillaId, true);
            assertSame(firstVanilla, CapeBook.other(otherId, vanillaId, true));

            for (int i = 0; i < 20_000; i++) {
                objSink = CapeBook.local(owner, localImg);
                objSink = CapeBook.other(otherId, vanillaId, true);
            }
            long start = bean.getThreadAllocatedBytes(threadId);
            for (int i = 0; i < 50_000; i++) {
                objSink = CapeBook.local(owner, localImg);
                objSink = CapeBook.other(otherId, vanillaId, true);
            }
            long bytes = bean.getThreadAllocatedBytes(threadId) - start;
            assertEquals(0L, bytes, "Cached CapeBook.local and CapeBook.other must allocate 0 B");

            CapeBook.clearPlayers();
            assertNotSame(firstVanilla, CapeBook.other(otherId, vanillaId, true));
        } finally {
            ClientSettings.get().localOnly = prevLocalOnly;
            ClientSettings.get().showOthers = prevShowOthers;
            CapeBook.clearPlayers();
        }
    }

    //? if >=1.21.11 {
    @Test
    void deferredClothSlotsIsolateSnapshotsAndRecycleWithZeroAllocation() {
        ThreadMXBean bean = threadAllocBean();
        long threadId = Thread.currentThread().threadId();
        CapeDraw.clearPools();

        var settingsSmooth = WaveCloth.Settings.defaults();
        var settingsBlocky = new WaveCloth.Settings(WaveCloth.Movement.SIMULATION_V2, WaveCloth.Mesh.BLOCKY, WaveCloth.Wind.WAVES, 25, 6, 2, false);

        var playerA = new WaveCloth.State();
        WaveCloth.run(playerA, settingsSmooth, WaveCloth.playerMotion(0, 0, 0.3, 0, false, false, 0, false, false, 1000L, 0, -1, 0), 10);
        var playerB = new WaveCloth.State();
        WaveCloth.run(playerB, settingsBlocky, WaveCloth.playerMotion(0.1, 0, 0.05, 45, false, false, 0, false, false, 2000L, 0, -1, 0), 10);
        var preview = new WaveCloth.State();
        PreviewCloth.pose(preview, settingsSmooth, 3000L);

        List<CapeGeometry.Quad> expectedA = CapeGeometry.cloth(playerA, settingsSmooth, null, null, 0, 1, false, false, 0.25f);
        List<CapeGeometry.Quad> expectedB = CapeGeometry.cloth(playerB, settingsBlocky, null, null, 0, 1, false, true, 0.75f);
        List<CapeGeometry.Quad> expectedPreview = CapeGeometry.cloth(preview, settingsSmooth, null, null, 0, 1, false, false, 1f);

        CapeDraw.ClothDrawSlot slotA = CapeDraw.acquireClothSlot();
        CapeDraw.ClothDrawSlot slotB = CapeDraw.acquireClothSlot();
        CapeDraw.ClothDrawSlot slotPreview = CapeDraw.acquireClothSlot();
        assertNotSame(slotA, slotB);
        assertNotSame(slotA, slotPreview);
        assertNotSame(slotB, slotPreview);

        slotA.init(15728880, UUID.randomUUID(), CapeBook.none(), false, 0);
        CapeGeometry.emitCloth(playerA, settingsSmooth, null, null, 0, 1, false, false, 0.25f, slotA);

        slotB.init(15728880, UUID.randomUUID(), CapeBook.none(), false, 0);
        CapeGeometry.emitCloth(playerB, settingsBlocky, null, null, 0, 1, false, true, 0.75f, slotB);

        slotPreview.init(15728880, UUID.randomUUID(), CapeBook.none(), true, 0);
        CapeGeometry.emitCloth(preview, settingsSmooth, null, null, 0, 1, false, false, 1f, slotPreview);

        // Verify all three deferred snapshots remained isolated before flush
        assertEquals(expectedA, slotA.toQuads());
        assertEquals(expectedB, slotB.toQuads());
        assertEquals(expectedPreview, slotPreview.toQuads());

        CapeDraw.releaseClothSlot(slotA);
        CapeDraw.releaseClothSlot(slotB);
        CapeDraw.releaseClothSlot(slotPreview);

        // Warm up steady-state acquire -> emitCloth -> release cycle
        UUID id = UUID.randomUUID();
        CapeBook.Choice choice = CapeBook.none();
        for (int i = 0; i < 20_000; i++) {
            CapeDraw.ClothDrawSlot s = CapeDraw.acquireClothSlot();
            s.init(15728880, id, choice, false, 0);
            CapeGeometry.emitCloth(playerB, settingsBlocky, null, null, 0, 1, false, true, 0.5f, s);
            CapeDraw.releaseClothSlot(s);
        }
        long start = bean.getThreadAllocatedBytes(threadId);
        for (int i = 0; i < 50_000; i++) {
            CapeDraw.ClothDrawSlot s = CapeDraw.acquireClothSlot();
            s.init(15728880, id, choice, false, 0);
            CapeGeometry.emitCloth(playerB, settingsBlocky, null, null, 0, 1, false, true, 0.5f, s);
            CapeDraw.releaseClothSlot(s);
        }
        long bytes = bean.getThreadAllocatedBytes(threadId) - start;
        assertEquals(0L, bytes, "Steady-state deferred ClothDrawSlot cycle must allocate 0 B");

        CapeDraw.clearPools();
    }

    @Test
    void resourceTextureCacheReusesInstancesAndClears() {
        CapeBook.clearPlayers();
        Identifier id = McBridge.id("test/resource_tex");
        var first = CapeBook.resourceTexture(id);
        assertNotNull(first);
        assertSame(first, CapeBook.resourceTexture(id));
        CapeBook.clearPlayers();
        assertNotSame(first, CapeBook.resourceTexture(id));
    }
    //?}
}
