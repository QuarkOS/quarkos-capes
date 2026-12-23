package dev.quarkos.capes.client.render;

import dev.quarkos.capes.client.McBridge;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CapeTexturesQueueTest {
    private FakeBackend backend;

    private static final class TrackedBuffer implements AutoCloseable {
        final AtomicInteger closes = new AtomicInteger();

        @Override
        public void close() {
            closes.incrementAndGet();
        }
    }

    private static final class FakeBackend implements CapeTextures.UploadBackend {
        final List<String> registeredNames = new ArrayList<>();
        final Set<Identifier> active = new HashSet<>();
        final List<Identifier> released = new ArrayList<>();
        final List<TrackedBuffer> registeredBuffers = new ArrayList<>();
        int failAfterRegistrations = -1;
        long registerDelayNanos = 0L;
        Runnable onRegisterHook;

        @Override
        public void assertRenderThread() {
        }

        @Override
        public Identifier id(String path) {
            return McBridge.id(path);
        }

        @Override
        public void register(Identifier id, AutoCloseable image, String name) {
            if (registerDelayNanos > 0L) {
                long deadline = System.nanoTime() + registerDelayNanos;
                while (System.nanoTime() < deadline) {
                    Thread.onSpinWait();
                }
            }
            if (failAfterRegistrations >= 0 && registeredNames.size() >= failAfterRegistrations) {
                try {
                    image.close();
                } catch (Exception ignored) {
                }
                throw new IllegalStateException("simulated GPU registration failure");
            }
            registeredNames.add(name);
            active.add(id);
            if (image instanceof TrackedBuffer buf) {
                registeredBuffers.add(buf);
            }
            if (onRegisterHook != null) {
                Runnable hook = onRegisterHook;
                onRegisterHook = null;
                hook.run();
            }
        }

        @Override
        public void release(Identifier id) {
            if (id != null && id.getPath().startsWith("cape/")) {
                active.remove(id);
                released.add(id);
            }
        }
    }

    @BeforeEach
    void setUp() {
        CapeTextures.resetForTest();
        backend = new FakeBackend();
        CapeTextures.setBackendForTest(backend);
    }

    @AfterEach
    void tearDown() {
        CapeTextures.resetForTest();
    }

    private static CapeTextures.PreparedImage single(TrackedBuffer buffer) {
        return CapeTextures.PreparedImage.forTest(
                new AutoCloseable[] { buffer }, null, 64, 32, false, 1, true, false);
    }

    private static CapeTextures.PreparedImage capeBoxStrip(TrackedBuffer[] buffers) {
        return CapeTextures.PreparedImage.forTest(
                buffers.clone(), null, 64, 32, true, buffers.length, false, true);
    }

    @Test
    void drainsHighPriorityAheadOfNormalAndLowWithFifoOrder() {
        List<String> order = new ArrayList<>();
        CapeTextures.enqueue("thumb-1", single(new TrackedBuffer()), CapeTextures.Priority.LOW,
                null, img -> order.add("thumb-1"), null);
        CapeTextures.enqueue("remote-1", single(new TrackedBuffer()), CapeTextures.Priority.NORMAL,
                null, img -> order.add("remote-1"), null);
        CapeTextures.enqueue("local-1", single(new TrackedBuffer()), CapeTextures.Priority.HIGH,
                null, img -> order.add("local-1"), null);
        CapeTextures.enqueue("thumb-2", single(new TrackedBuffer()), CapeTextures.Priority.LOW,
                null, img -> order.add("thumb-2"), null);
        CapeTextures.enqueue("local-2", single(new TrackedBuffer()), CapeTextures.Priority.HIGH,
                null, img -> order.add("local-2"), null);

        int count = CapeTextures.drain(10, 60_000_000_000L);
        assertEquals(5, count);
        assertEquals(List.of("local-1", "local-2", "remote-1", "thumb-1", "thumb-2"), order);
        assertEquals(0, CapeTextures.pendingCount());
    }

    @Test
    void respectsPerTickTextureCountAndTimeBudgets() {
        for (int i = 0; i < 10; i++) {
            CapeTextures.enqueue("thumb/" + i, single(new TrackedBuffer()), CapeTextures.Priority.LOW);
        }

        assertEquals(3, CapeTextures.drain(3, 60_000_000_000L));
        assertEquals(7, CapeTextures.pendingCount());

        // Time budget of 1ns still allows 1 registration per tick so queue never starves.
        backend.registerDelayNanos = 200_000L;
        assertEquals(1, CapeTextures.drain(10, 1L));
        assertEquals(6, CapeTextures.pendingCount());

        backend.registerDelayNanos = 0L;
        assertEquals(6, CapeTextures.drain(10, 60_000_000_000L));
        assertEquals(0, CapeTextures.pendingCount());
    }

    @Test
    void splits256FrameCapeBoxAcrossTicksAndPublishesAtomically() {
        int totalFrames = 256;
        TrackedBuffer[] buffers = new TrackedBuffer[totalFrames];
        for (int i = 0; i < totalFrames; i++) {
            buffers[i] = new TrackedBuffer();
        }
        AtomicReference<CapeTextures.Image> completed = new AtomicReference<>();
        assertTrue(CapeTextures.enqueue("provider/anim", capeBoxStrip(buffers), CapeTextures.Priority.NORMAL,
                null, completed::set, null));

        // 256 frames at 4 frames/tick = 64 ticks.
        for (int tick = 0; tick < 63; tick++) {
            assertEquals(4, CapeTextures.drain(4, 60_000_000_000L));
            assertNull(CapeTextures.get("provider/anim"), "Must not publish incomplete capeBox strip at tick " + tick);
            assertNull(completed.get());
        }

        // Final 4 frames complete and publish atomically.
        assertEquals(4, CapeTextures.drain(4, 60_000_000_000L));
        CapeTextures.Image image = CapeTextures.get("provider/anim");
        assertNotNull(image);
        assertSame(image, completed.get());
        assertEquals(256, image.frames());
        assertTrue(image.capeBox());
        assertEquals(256, backend.active.size());

        Set<Identifier> distinctFrames = new HashSet<>();
        for (int i = 0; i < totalFrames; i++) {
            distinctFrames.add(CapeTextures.frame("provider/anim", i));
        }
        assertEquals(256, distinctFrames.size());

        CapeTextures.clear("provider/anim");
        assertTrue(backend.active.isEmpty());
        assertEquals(256, backend.released.size());
    }

    @Test
    void supersedingPartiallyUploadedStripClosesRemainingBuffersAndReleasesPartialFrames() {
        TrackedBuffer[] oldBuffers = new TrackedBuffer[16];
        for (int i = 0; i < oldBuffers.length; i++) {
            oldBuffers[i] = new TrackedBuffer();
        }
        AtomicBoolean oldCancelled = new AtomicBoolean();
        CapeTextures.enqueue("provider/p1", capeBoxStrip(oldBuffers), CapeTextures.Priority.NORMAL,
                null, img -> fail("superseded job must not complete"), () -> oldCancelled.set(true));

        // Upload 4 of 16 frames.
        assertEquals(4, CapeTextures.drain(4, 60_000_000_000L));
        assertEquals(4, backend.active.size());
        assertNull(CapeTextures.get("provider/p1"));

        // Supersede with a new single-frame texture.
        TrackedBuffer replacement = new TrackedBuffer();
        CapeTextures.enqueue("provider/p1", single(replacement), CapeTextures.Priority.NORMAL);

        // Remaining 12 un-registered NativeImage buffers must be closed immediately!
        for (int i = 0; i < 4; i++) {
            assertEquals(0, oldBuffers[i].closes.get(), "Frame " + i + " was already handed to TextureManager");
        }
        for (int i = 4; i < 16; i++) {
            assertEquals(1, oldBuffers[i].closes.get(), "Un-uploaded frame " + i + " must be closed immediately");
        }

        // Draining releases the 4 partial frames, notifies cancel, and uploads the replacement.
        assertEquals(1, CapeTextures.drain(4, 60_000_000_000L));
        assertTrue(oldCancelled.get());
        assertEquals(4, backend.released.size());
        assertEquals(1, backend.active.size());
        assertNotNull(CapeTextures.get("provider/p1"));
    }

    @Test
    void cancellingOrClearingClosesPendingBuffersAndReleasesPartialFrames() {
        TrackedBuffer[] buffers = new TrackedBuffer[10];
        for (int i = 0; i < buffers.length; i++) {
            buffers[i] = new TrackedBuffer();
        }
        AtomicBoolean cancelled = new AtomicBoolean();
        CapeTextures.enqueue("gallery/card/1", capeBoxStrip(buffers), CapeTextures.Priority.LOW,
                null, img -> fail("cancelled job must not complete"), () -> cancelled.set(true));

        assertEquals(3, CapeTextures.drain(3, 60_000_000_000L));
        assertEquals(3, backend.active.size());

        CapeTextures.clear("gallery/card/1");
        assertTrue(cancelled.get());
        assertEquals(0, CapeTextures.pendingCount());
        assertTrue(backend.active.isEmpty());
        assertEquals(3, backend.released.size());
        for (int i = 3; i < 10; i++) {
            assertEquals(1, buffers[i].closes.get());
        }
    }

    @Test
    void invalidGenerationGuardAbortsWithoutLeaks() {
        AtomicBoolean valid = new AtomicBoolean(true);
        TrackedBuffer[] buffers = new TrackedBuffer[8];
        for (int i = 0; i < buffers.length; i++) {
            buffers[i] = new TrackedBuffer();
        }
        AtomicBoolean cancelled = new AtomicBoolean();
        CapeTextures.enqueue("remote/player", capeBoxStrip(buffers), CapeTextures.Priority.NORMAL,
                valid::get, img -> fail("stale job must not complete"), () -> cancelled.set(true));

        assertEquals(4, CapeTextures.drain(4, 60_000_000_000L));
        assertEquals(4, backend.active.size());

        // Generation changes before next tick.
        valid.set(false);
        assertEquals(0, CapeTextures.drain(4, 60_000_000_000L));
        assertTrue(cancelled.get());
        assertNull(CapeTextures.get("remote/player"));
        assertTrue(backend.active.isEmpty());
        assertEquals(4, backend.released.size());
        for (int i = 4; i < 8; i++) {
            assertEquals(1, buffers[i].closes.get());
        }
    }

    @Test
    void registrationFailureCleansUpPartialFramesAndRemainingBuffers() {
        TrackedBuffer[] buffers = new TrackedBuffer[6];
        for (int i = 0; i < buffers.length; i++) {
            buffers[i] = new TrackedBuffer();
        }
        backend.failAfterRegistrations = 2;
        AtomicBoolean cancelled = new AtomicBoolean();
        CapeTextures.enqueue("provider/fail", capeBoxStrip(buffers), CapeTextures.Priority.NORMAL,
                null, img -> fail("failed job must not complete"), () -> cancelled.set(true));

        assertEquals(2, CapeTextures.drain(6, 60_000_000_000L));
        assertTrue(cancelled.get());
        assertNull(CapeTextures.get("provider/fail"));
        assertTrue(backend.active.isEmpty());
        assertEquals(2, backend.released.size());
        // Frame 2 was closed by register failure, frames 3..5 closed by PreparedImage.close().
        for (int i = 2; i < 6; i++) {
            assertEquals(1, buffers[i].closes.get(), "Buffer " + i + " must be closed on failure");
        }
    }

    @Test
    void bundledPreparedImagePublishesWithoutGpuUploadAndSurvivesClearRelease() {
        Identifier bands = CapeTextures.bandsTexture();
        CapeTextures.PreparedImage prepared = CapeTextures.PreparedImage.forTest(
                null, bands, 64, 32, false, 1, true, false);
        assertTrue(CapeTextures.enqueue("local", prepared, CapeTextures.Priority.HIGH));

        // Bundled image does not consume GPU registration budget.
        assertEquals(0, CapeTextures.drain(1, 60_000_000_000L));
        CapeTextures.Image img = CapeTextures.get("local");
        assertNotNull(img);
        assertEquals(bands, img.id());
        assertTrue(backend.registeredNames.isEmpty());

        CapeTextures.clear("local");
        assertTrue(backend.released.isEmpty());
    }

    @Test
    void preparedImageCloseIsIdempotent() {
        TrackedBuffer b1 = new TrackedBuffer();
        TrackedBuffer b2 = new TrackedBuffer();
        CapeTextures.PreparedImage prepared = capeBoxStrip(new TrackedBuffer[] { b1, b2 });
        assertFalse(prepared.isClosed());
        prepared.close();
        prepared.close();
        assertTrue(prepared.isClosed());
        assertEquals(1, b1.closes.get());
        assertEquals(1, b2.closes.get());
    }

    @Test
    void cancellingInProgressJobFromOffThreadInvokesOnCancelOnce() throws Exception {
        TrackedBuffer[] buffers = new TrackedBuffer[4];
        for (int i = 0; i < buffers.length; i++) {
            buffers[i] = new TrackedBuffer();
        }
        AtomicInteger cancelCount = new AtomicInteger();
        CapeTextures.enqueue("provider/race", capeBoxStrip(buffers), CapeTextures.Priority.NORMAL,
                null, img -> fail("cancelled job must not complete"), cancelCount::incrementAndGet);

        // Cancel from a background thread while the render thread is actively registering frame 0.
        backend.onRegisterHook = () -> {
            Thread worker = new Thread(() -> CapeTextures.cancel("provider/race"));
            worker.start();
            try {
                worker.join(5_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };

        assertEquals(1, CapeTextures.drain(4, 60_000_000_000L));
        // Second drain ensures any deferred cancel queue is also flushed.
        assertEquals(0, CapeTextures.drain(4, 60_000_000_000L));
        assertEquals(1, cancelCount.get(), "onCancel must be invoked exactly once");
        assertNull(CapeTextures.get("provider/race"));
        assertTrue(backend.active.isEmpty());
        assertEquals(1, backend.released.size());
        for (int i = 1; i < buffers.length; i++) {
            assertEquals(1, buffers[i].closes.get(), "Remaining buffer " + i + " must be closed");
        }
    }
}
