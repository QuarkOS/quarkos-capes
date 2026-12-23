package dev.quarkos.capes.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import dev.quarkos.capes.client.McBridge;
import dev.quarkos.capes.client.net.LabyMark;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import dev.quarkos.capes.client.local.Samples;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Memory-only textures. Nothing from a provider is written to disk. */
public final class CapeTextures {
    public record Image(Identifier id, int width, int height, boolean vertical, int frames, boolean elytra, boolean capeBox) {
    }

    public enum Priority {
        HIGH,
        NORMAL,
        LOW
    }

    static final long MAX_THUMBNAIL_PIXELS = 262_144L;

    private record Entry(Image image, Identifier[] boxFrames) { }

    /**
     * Immutable off-thread decode result holding decoded {@link NativeImage} buffers,
     * dimensions, and animation metadata until uploaded on the render thread or closed.
     */
    public static final class PreparedImage implements AutoCloseable {
        private final AutoCloseable[] buffers;
        private final Identifier bundled;
        private final int width;
        private final int height;
        private final boolean vertical;
        private final int frames;
        private final boolean elytra;
        private final boolean capeBox;
        private boolean closed;

        private PreparedImage(AutoCloseable[] buffers, Identifier bundled, int width, int height,
                              boolean vertical, int frames, boolean elytra, boolean capeBox) {
            this.buffers = buffers;
            this.bundled = bundled;
            this.width = width;
            this.height = height;
            this.vertical = vertical;
            this.frames = frames;
            this.elytra = elytra;
            this.capeBox = capeBox;
        }

        static PreparedImage forTest(AutoCloseable[] buffers, Identifier bundled, int width, int height,
                                     boolean vertical, int frames, boolean elytra, boolean capeBox) {
            return new PreparedImage(buffers, bundled, width, height, vertical, frames, elytra, capeBox);
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public boolean vertical() {
            return vertical;
        }

        public int frames() {
            return frames;
        }

        public boolean elytra() {
            return elytra;
        }

        public boolean capeBox() {
            return capeBox;
        }

        public Identifier bundled() {
            return bundled;
        }

        public synchronized boolean isClosed() {
            return closed;
        }

        synchronized AutoCloseable takeFrame(int index) {
            if (closed || buffers == null || index < 0 || index >= buffers.length) {
                return null;
            }
            AutoCloseable frame = buffers[index];
            buffers[index] = null;
            return frame;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (buffers == null) {
                return;
            }
            for (int i = 0; i < buffers.length; i++) {
                AutoCloseable frame = buffers[i];
                buffers[i] = null;
                closeQuietly(frame);
            }
        }
    }

    interface UploadBackend {
        void assertRenderThread();
        Identifier id(String path);
        void register(Identifier id, AutoCloseable image, String name);
        void release(Identifier id);
    }

    private static final UploadBackend MINECRAFT_BACKEND = new UploadBackend() {
        @Override
        public void assertRenderThread() {
            com.mojang.blaze3d.systems.RenderSystem.assertOnRenderThread();
        }

        @Override
        public Identifier id(String path) {
            return McBridge.id(path);
        }

        @Override
        public void register(Identifier id, AutoCloseable image, String name) {
            NativeImage nativeImage = (NativeImage) image;
            DynamicTexture texture = null;
            try {
                texture = McBridge.dynamic(nativeImage, name);
                Minecraft.getInstance().getTextureManager().register(id, texture);
            } catch (RuntimeException failure) {
                if (texture != null) texture.close(); else nativeImage.close();
                throw failure;
            }
        }

        @Override
        public void release(Identifier id) {
            // Bundled sample resources belong to Minecraft's resource manager.
            if (id != null && id.getPath().startsWith("cape/")) {
                Minecraft.getInstance().getTextureManager().release(id);
            }
        }
    };

    public static final int DEFAULT_MAX_TEXTURES_PER_TICK = 4;
    public static final long DEFAULT_MAX_BUDGET_NANOS = 2_000_000L;

    private static final TexturePixelLru<Entry> CACHE = new TexturePixelLru<>();
    private static final Object QUEUE_LOCK = new Object();
    private static final Map<String, UploadJob> PENDING_BY_KEY = new HashMap<>();
    private static final PriorityQueue<UploadJob> QUEUE = new PriorityQueue<>();
    private static final ConcurrentLinkedQueue<Identifier> DEFERRED_RELEASES = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Runnable> DEFERRED_CANCELS = new ConcurrentLinkedQueue<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final ThreadPoolExecutor DECODER = new ThreadPoolExecutor(
            2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(256), task -> {
        Thread thread = new Thread(task, "quarkos-capes-decode");
        thread.setDaemon(true);
        return thread;
    }, new ThreadPoolExecutor.AbortPolicy());
    private static volatile UploadBackend backend = MINECRAFT_BACKEND;
    private static int salt;
    private static final Identifier BANDS = McBridge.id("textures/cape/bands.png");
    private static final Identifier SLIDE = McBridge.id("textures/cape/slide.png");
    private static final Identifier CLOAK = McBridge.id("textures/cape/cloak.png");

    private static final class UploadJob implements Comparable<UploadJob> {
        final String key;
        final PreparedImage prepared;
        final Priority priority;
        final long sequence;
        final BooleanSupplier valid;
        final Consumer<Image> onComplete;
        final Runnable onCancel;
        Identifier[] partialIds;
        int nextFrame;
        boolean inProgress;
        volatile boolean cancelled;
        private final AtomicBoolean cancelNotified = new AtomicBoolean();

        UploadJob(String key, PreparedImage prepared, Priority priority, long sequence,
                  BooleanSupplier valid, Consumer<Image> onComplete, Runnable onCancel) {
            this.key = key;
            this.prepared = prepared;
            this.priority = priority;
            this.sequence = sequence;
            this.valid = valid;
            this.onComplete = onComplete;
            this.onCancel = onCancel;
            if (prepared.capeBox() && prepared.frames() > 1) {
                this.partialIds = new Identifier[prepared.frames()];
            }
        }

        @Override
        public int compareTo(UploadJob other) {
            int cmp = Integer.compare(this.priority.ordinal(), other.priority.ordinal());
            return cmp != 0 ? cmp : Long.compare(this.sequence, other.sequence);
        }

        boolean isValid() {
            return !cancelled && (valid == null || valid.getAsBoolean());
        }

        void abortOnRenderThread() {
            cancelled = true;
            prepared.close();
            if (partialIds != null) {
                for (Identifier id : partialIds) {
                    if (id != null) backend.release(id);
                }
                partialIds = null;
            }
            notifyCancelNow();
        }

        void abortOffThread(boolean deferPartialRelease) {
            cancelled = true;
            prepared.close();
            if (!deferPartialRelease && partialIds != null) {
                for (Identifier id : partialIds) {
                    if (id != null) DEFERRED_RELEASES.add(id);
                }
                partialIds = null;
            }
            if (onCancel != null && cancelNotified.compareAndSet(false, true)) {
                DEFERRED_CANCELS.add(onCancel);
            }
        }

        void notifyCancelNow() {
            if (onCancel != null && cancelNotified.compareAndSet(false, true)) {
                onCancel.run();
            }
        }
    }

    private CapeTextures() {
    }

    static void setBackendForTest(UploadBackend testBackend) {
        backend = testBackend == null ? MINECRAFT_BACKEND : testBackend;
    }

    static void resetForTest() {
        synchronized (QUEUE_LOCK) {
            for (UploadJob job : PENDING_BY_KEY.values()) {
                job.cancelled = true;
                job.prepared.close();
            }
            PENDING_BY_KEY.clear();
            QUEUE.clear();
        }
        DEFERRED_RELEASES.clear();
        DEFERRED_CANCELS.clear();
        CACHE.clearAll();
        salt = 0;
        backend = MINECRAFT_BACKEND;
    }

    public static Image get(String key) {
        Entry entry = CACHE.get(key);
        return entry == null ? null : entry.image();
    }

    public static int pendingCount() {
        synchronized (QUEUE_LOCK) {
            return PENDING_BY_KEY.size();
        }
    }

    public static boolean prepareAsync(Runnable task) {
        try {
            DECODER.execute(task);
            return true;
        } catch (RejectedExecutionException busy) {
            return false;
        }
    }

    public static PreparedImage prepare(byte[] png, boolean animated, boolean laby) {
        return prepare(png, animated, laby, false, false);
    }

    /** Thread-safe off-thread thumbnail decode and downscale to {@link #MAX_THUMBNAIL_PIXELS}. */
    public static PreparedImage prepareThumbnail(byte[] png) {
        return prepare(png, false, false, false, true);
    }

    /** Thread-safe off-thread thumbnail preparation and downscale from an already-decoded {@link NativeImage}. */
    public static PreparedImage prepareThumbnail(NativeImage decoded) {
        return prepare(decoded, false, false, false, true);
    }

    /**
     * Thread-safe off-thread PNG validation, decoding, LabyMod placeholder detection,
     * and multi-frame {@code capeBox} splitting. Never asserts the render thread.
     */
    public static PreparedImage prepare(byte[] png, boolean animated, boolean laby, boolean capeBox) {
        return prepare(png, animated, laby, capeBox, false);
    }

    private static PreparedImage prepare(byte[] png, boolean animated, boolean laby, boolean capeBox, boolean thumbnail) {
        if (!dev.quarkos.capes.sim.ImageLimits.png(png)) {
            return null;
        }
        if (!capeBox && !laby) {
            Identifier bundled = bundled(png);
            if (bundled != null) {
                ByteBuffer header = ByteBuffer.wrap(png);
                int width = header.getInt(16);
                int height = header.getInt(20);
                boolean vertical = animated && width / 2 > 0 && height % (width / 2) == 0 && height / (width / 2) > 1;
                int frames = vertical ? height / (width / 2) : 1;
                if (frames > 256) {
                    return null;
                }
                boolean elytra = frames == 1 && width == height * 2;
                return new PreparedImage(null, bundled, width, height, vertical, frames, elytra, false);
            }
        }
        NativeImage read = null;
        try {
            read = NativeImage.read(new ByteArrayInputStream(png));
            PreparedImage prepared = prepare(read, animated, laby, capeBox, thumbnail);
            read = null;
            return prepared;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (read != null) read.close();
        }
    }

    /**
     * Thread-safe preparation from an already-decoded {@link NativeImage}.
     * Always takes ownership of {@code decoded} and closes it on error, placeholder, or after splitting.
     */
    public static PreparedImage prepare(NativeImage decoded, boolean animated, boolean laby, boolean capeBox) {
        return prepare(decoded, animated, laby, capeBox, false);
    }

    private static PreparedImage prepare(NativeImage decoded, boolean animated, boolean laby, boolean capeBox, boolean thumbnail) {
        if (decoded == null) {
            return null;
        }
        try {
            int width = decoded.getWidth();
            int height = decoded.getHeight();
            if (!dev.quarkos.capes.sim.ImageLimits.dimensions(width, height)) {
                decoded.close();
                return null;
            }
            if (laby && placeholder(decoded)) {
                decoded.close();
                return null;
            }
            boolean vertical = animated && width / 2 > 0 && height % (width / 2) == 0 && height / (width / 2) > 1;
            int frames = vertical ? height / (width / 2) : 1;
            if (frames > 256) {
                decoded.close();
                return null;
            }
            if (capeBox && frames > 1) {
                NativeImage[] parts = splitFrameImages(decoded, frames);
                decoded.close();
                return new PreparedImage(parts, null, width, height / frames, true, frames, false, true);
            }
            if (thumbnail) {
                int[] target = thumbnailDimensions(width, height);
                if (target[0] != width || target[1] != height) {
                    NativeImage scaled = downscale(decoded, target[0], target[1]);
                    decoded.close();
                    decoded = scaled;
                    width = target[0];
                    height = target[1];
                }
            }
            boolean elytra = frames == 1 && width == height * 2;
            return new PreparedImage(new NativeImage[] { decoded }, null, width, height, vertical, frames, elytra, capeBox);
        } catch (Exception ignored) {
            closeQuietly(decoded);
            return null;
        }
    }

    /**
     * Fast-path for bundled sample resources on the render thread without calling {@code NativeImage.read}
     * or registering a dynamic GPU texture. Returns {@code null} if {@code png} is not a bundled sample.
     */
    public static Image bindBundled(String key, byte[] png) {
        backend.assertRenderThread();
        Identifier bundled = bundled(png);
        if (bundled == null || !dev.quarkos.capes.sim.ImageLimits.png(png)) {
            return null;
        }
        ByteBuffer header = ByteBuffer.wrap(png);
        int width = header.getInt(16);
        int height = header.getInt(20);
        boolean elytra = width == height * 2;
        cancel(key);
        flushDeferred();
        Image stored = new Image(bundled, width, height, false, 1, elytra, false);
        publish(key, stored, null, 0L);
        return stored;
    }

    public static boolean enqueue(String key, PreparedImage prepared, Priority priority) {
        return enqueue(key, prepared, priority, null, null, null);
    }

    /**
     * Thread-safe enqueue of a {@link PreparedImage} for frame-budgeted GPU upload on the render thread.
     * Supersedes any existing pending upload for {@code key}, closing its buffers immediately.
     */
    public static boolean enqueue(String key, PreparedImage prepared, Priority priority,
                                  BooleanSupplier valid, Consumer<Image> onComplete, Runnable onCancel) {
        if (key == null || prepared == null || prepared.isClosed()) {
            if (prepared != null) prepared.close();
            return false;
        }
        UploadJob job = new UploadJob(
                key,
                prepared,
                priority == null ? Priority.NORMAL : priority,
                SEQUENCE.getAndIncrement(),
                valid,
                onComplete,
                onCancel
        );
        UploadJob superseded;
        boolean supersededInProgress = false;
        synchronized (QUEUE_LOCK) {
            superseded = PENDING_BY_KEY.put(key, job);
            if (superseded != null) {
                superseded.cancelled = true;
                supersededInProgress = superseded.inProgress;
                QUEUE.remove(superseded);
            }
            QUEUE.add(job);
        }
        if (superseded != null) {
            superseded.abortOffThread(supersededInProgress);
        }
        return true;
    }

    /** Thread-safe cancellation of any pending upload for {@code key}. */
    public static void cancel(String key) {
        if (key == null) {
            return;
        }
        UploadJob removed;
        boolean removedInProgress = false;
        synchronized (QUEUE_LOCK) {
            removed = PENDING_BY_KEY.remove(key);
            if (removed != null) {
                removed.cancelled = true;
                removedInProgress = removed.inProgress;
                QUEUE.remove(removed);
            }
        }
        if (removed != null) {
            removed.abortOffThread(removedInProgress);
        }
    }

    /** Drains queued GPU texture uploads on the render thread within the default per-tick budget. */
    public static int drain() {
        return drain(DEFAULT_MAX_TEXTURES_PER_TICK, DEFAULT_MAX_BUDGET_NANOS);
    }

    /** Drains queued GPU texture uploads on the render thread within explicit texture and nanosecond caps. */
    public static int drain(int maxTextures, long maxNanos) {
        backend.assertRenderThread();
        flushDeferred();
        int limit = Math.max(1, maxTextures);
        long budget = Math.max(0L, maxNanos);
        long start = System.nanoTime();
        int registered = 0;

        while (true) {
            UploadJob job;
            synchronized (QUEUE_LOCK) {
                job = QUEUE.peek();
                if (job == null) {
                    break;
                }
                boolean needsGpu = job.prepared.bundled() == null;
                if (needsGpu && registered > 0 && (registered >= limit || (System.nanoTime() - start) >= budget)) {
                    break;
                }
                QUEUE.poll();
                if (job.cancelled || PENDING_BY_KEY.get(job.key) != job) {
                    job.inProgress = false;
                    job.abortOnRenderThread();
                    continue;
                }
                job.inProgress = true;
            }

            try {
                if (!job.isValid()) {
                    removeIfCurrent(job);
                    job.abortOnRenderThread();
                    continue;
                }

                if (job.prepared.bundled() != null) {
                    if (removeIfCurrent(job) && job.isValid()) {
                        Image stored = new Image(job.prepared.bundled(), job.prepared.width(), job.prepared.height(),
                                job.prepared.vertical(), job.prepared.frames(), job.prepared.elytra(), job.prepared.capeBox());
                        publish(job.key, stored, null, 0L);
                        job.prepared.close();
                        if (job.onComplete != null) job.onComplete.accept(stored);
                    } else {
                        job.abortOnRenderThread();
                    }
                    continue;
                }

                if (job.prepared.capeBox() && job.prepared.frames() > 1) {
                    int total = job.prepared.frames();
                    while (job.nextFrame < total) {
                        if (job.cancelled) {
                            break;
                        }
                        if (registered > 0 && (registered >= limit || (System.nanoTime() - start) >= budget)) {
                            break;
                        }
                        AutoCloseable part = job.prepared.takeFrame(job.nextFrame);
                        if (part == null) {
                            job.cancelled = true;
                            break;
                        }
                        Identifier id = backend.id("cape/" + Integer.toUnsignedString(job.key.hashCode())
                                + "_" + (salt++) + "_f" + job.nextFrame);
                        backend.register(id, part, job.key + "/" + job.nextFrame);
                        job.partialIds[job.nextFrame++] = id;
                        registered++;
                    }
                    if (job.cancelled) {
                        removeIfCurrent(job);
                        job.abortOnRenderThread();
                        continue;
                    }
                    if (job.nextFrame < total) {
                        boolean requeued;
                        synchronized (QUEUE_LOCK) {
                            job.inProgress = false;
                            if (!job.cancelled && PENDING_BY_KEY.get(job.key) == job) {
                                QUEUE.add(job);
                                requeued = true;
                            } else {
                                requeued = false;
                            }
                        }
                        if (!requeued) {
                            job.abortOnRenderThread();
                        }
                        continue;
                    }
                    if (removeIfCurrent(job) && job.isValid()) {
                        Identifier[] ids = job.partialIds;
                        job.partialIds = null;
                        Image stored = new Image(ids[0], job.prepared.width(), job.prepared.height(),
                                true, total, false, true);
                        long pixels = (long) job.prepared.width() * job.prepared.height() * total;
                        publish(job.key, stored, ids, pixels);
                        job.prepared.close();
                        if (job.onComplete != null) job.onComplete.accept(stored);
                    } else {
                        job.abortOnRenderThread();
                    }
                    continue;
                }

                AutoCloseable frame = job.prepared.takeFrame(0);
                if (frame == null) {
                    removeIfCurrent(job);
                    job.abortOnRenderThread();
                    continue;
                }
                Identifier id = backend.id("cape/" + Integer.toUnsignedString(job.key.hashCode()) + "_" + (salt++));
                backend.register(id, frame, job.key);
                registered++;
                if (removeIfCurrent(job) && job.isValid()) {
                    Image stored = new Image(id, job.prepared.width(), job.prepared.height(),
                            job.prepared.vertical(), job.prepared.frames(), job.prepared.elytra(), job.prepared.capeBox());
                    long pixels = (long) job.prepared.width() * job.prepared.height();
                    publish(job.key, stored, null, pixels);
                    job.prepared.close();
                    if (job.onComplete != null) job.onComplete.accept(stored);
                } else {
                    backend.release(id);
                    job.abortOnRenderThread();
                }
            } catch (RuntimeException failure) {
                removeIfCurrent(job);
                job.abortOnRenderThread();
            }
        }

        flushDeferred();
        return registered;
    }

    private static boolean removeIfCurrent(UploadJob job) {
        synchronized (QUEUE_LOCK) {
            job.inProgress = false;
            return PENDING_BY_KEY.remove(job.key, job);
        }
    }

    private static void flushDeferred() {
        Identifier id;
        while ((id = DEFERRED_RELEASES.poll()) != null) {
            backend.release(id);
        }
        Runnable cancel;
        while ((cancel = DEFERRED_CANCELS.poll()) != null) {
            cancel.run();
        }
    }

    public static Image upload(String key, byte[] png, boolean animated, boolean laby) {
        return upload(key, png, animated, laby, false);
    }

    /** Uploads a bounded thumbnail texture, downscaling oversized images before GPU upload. */
    public static Image uploadThumbnail(String key, byte[] png) {
        return upload(key, png, false, false, false, true);
    }

    /**
     * Synchronous render-thread upload kept for harness/audit fixtures.
     * Normal gameplay and UI paths should decode off-thread via {@link #prepare} and {@link #enqueue}.
     */
    public static Image upload(String key, byte[] png, boolean animated, boolean laby, boolean capeBox) {
        return upload(key, png, animated, laby, capeBox, false);
    }

    private static Image upload(String key, byte[] png, boolean animated, boolean laby, boolean capeBox, boolean thumbnail) {
        backend.assertRenderThread();
        if (!dev.quarkos.capes.sim.ImageLimits.png(png)) return null;
        NativeImage read = null;
        PreparedImage prepared = null;
        try {
            if (!capeBox && !laby) {
                Image bundled = bindBundled(key, png);
                if (bundled != null) {
                    return bundled;
                }
            }
            read = NativeImage.read(new ByteArrayInputStream(png));
            if (laby && placeholder(read)) {
                clear(key);
                return null;
            }
            prepared = prepare(read, animated, false, capeBox, thumbnail);
            read = null;
            if (prepared == null) {
                return null;
            }
            return commitImmediate(key, prepared);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (read != null) read.close();
            if (prepared != null) prepared.close();
        }
    }

    private static Image commitImmediate(String key, PreparedImage prepared) {
        cancel(key);
        flushDeferred();
        if (prepared.bundled() != null) {
            Image stored = new Image(prepared.bundled(), prepared.width(), prepared.height(),
                    prepared.vertical(), prepared.frames(), prepared.elytra(), prepared.capeBox());
            publish(key, stored, null, 0L);
            return stored;
        }
        if (prepared.capeBox() && prepared.frames() > 1) {
            int total = prepared.frames();
            Identifier[] ids = new Identifier[total];
            try {
                for (int frame = 0; frame < total; frame++) {
                    AutoCloseable part = prepared.takeFrame(frame);
                    Identifier id = backend.id("cape/" + Integer.toUnsignedString(key.hashCode()) + "_" + (salt++) + "_f" + frame);
                    backend.register(id, part, key + "/" + frame);
                    ids[frame] = id;
                }
            } catch (RuntimeException failure) {
                for (Identifier id : ids) {
                    if (id != null) backend.release(id);
                }
                throw failure;
            }
            Image stored = new Image(ids[0], prepared.width(), prepared.height(), true, total, false, true);
            long pixels = (long) prepared.width() * prepared.height() * total;
            publish(key, stored, ids, pixels);
            return stored;
        }
        AutoCloseable frame = prepared.takeFrame(0);
        Identifier id = backend.id("cape/" + Integer.toUnsignedString(key.hashCode()) + "_" + (salt++));
        backend.register(id, frame, key);
        Image stored = new Image(id, prepared.width(), prepared.height(),
                prepared.vertical(), prepared.frames(), prepared.elytra(), prepared.capeBox());
        long pixels = (long) prepared.width() * prepared.height();
        publish(key, stored, null, pixels);
        return stored;
    }

    /** The frame the vanilla cape box should sample. A single image returns its own id. */
    public static Identifier frame(String key, int index) {
        Entry entry = CACHE.get(key);
        if (entry == null) return null;
        Identifier[] frames = entry.boxFrames();
        if (frames != null && frames.length > 0) {
            return frames[Math.floorMod(index, frames.length)];
        }
        return entry.image().id();
    }

    public static Identifier bandsTexture() {
        return BANDS;
    }

    public static Identifier slideTexture() {
        return SLIDE;
    }

    public static Identifier cloakTexture() {
        return CLOAK;
    }

    public static void clear(String key) {
        backend.assertRenderThread();
        cancel(key);
        flushDeferred();
        Entry old = CACHE.remove(key);
        if (old != null) {
            CapeBook.ELYTRA_SKINS.clear();
            releaseEntry(old);
        }
    }

    private static void publish(String key, Image stored, Identifier[] boxFrames, long pixels) {
        evict(CACHE.evictToFit(key, pixels));
        Entry replaced = CACHE.put(key, new Entry(stored, boxFrames), pixels);
        if (replaced != null) {
            CapeBook.ELYTRA_SKINS.clear();
            releaseEntry(replaced);
        }
    }

    static int[] thumbnailDimensions(int width, int height) {
        long pixels = (long) width * height;
        if (pixels <= MAX_THUMBNAIL_PIXELS) {
            return new int[] {width, height};
        }
        int div = 1;
        while ((long) Math.max(1, width / div) * Math.max(1, height / div) > MAX_THUMBNAIL_PIXELS) {
            div <<= 1;
        }
        return new int[] {Math.max(1, width / div), Math.max(1, height / div)};
    }

    private static NativeImage downscale(NativeImage src, int targetWidth, int targetHeight) {
        NativeImage out = new NativeImage(targetWidth, targetHeight, true);
        int srcW = src.getWidth();
        int srcH = src.getHeight();
        try {
            for (int y = 0; y < targetHeight; y++) {
                int sy = (int) ((long) y * srcH / targetHeight);
                for (int x = 0; x < targetWidth; x++) {
                    int sx = (int) ((long) x * srcW / targetWidth);
                    McBridge.setPixel(out, x, y, McBridge.pixel(src, sx, sy));
                }
            }
            return out;
        } catch (RuntimeException failure) {
            out.close();
            throw failure;
        }
    }

    private static void evict(List<Entry> evicted) {
        if (evicted.isEmpty()) return;
        CapeBook.ELYTRA_SKINS.clear();
        for (Entry entry : evicted) {
            releaseEntry(entry);
        }
    }

    private static void releaseEntry(Entry entry) {
        Identifier[] frames = entry.boxFrames();
        if (frames != null) {
            for (Identifier id : frames) backend.release(id);
        } else if (entry.image() != null) {
            backend.release(entry.image().id());
        }
    }

    private static NativeImage[] splitFrameImages(NativeImage strip, int frames) {
        int width = strip.getWidth();
        int frameHeight = strip.getHeight() / frames;
        NativeImage[] parts = new NativeImage[frames];
        try {
            for (int frame = 0; frame < frames; frame++) {
                NativeImage part = new NativeImage(width, frameHeight, true);
                parts[frame] = part;
                int origin = frame * frameHeight;
                for (int y = 0; y < frameHeight; y++) {
                    for (int x = 0; x < width; x++) {
                        McBridge.setPixel(part, x, y, McBridge.pixel(strip, x, origin + y));
                    }
                }
            }
            return parts;
        } catch (RuntimeException failure) {
            for (NativeImage part : parts) {
                closeQuietly(part);
            }
            throw failure;
        }
    }

    private static void closeQuietly(AutoCloseable resource) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Exception ignored) {
        }
    }

    private static Identifier bundled(byte[] png) {
        if (Arrays.equals(png, Samples.bands())) {
            return bandsTexture();
        }
        if (Arrays.equals(png, Samples.slide())) {
            return slideTexture();
        }
        if (Arrays.equals(png, Samples.cloakPng())) {
            return cloakTexture();
        }
        return null;
    }

    private static boolean placeholder(NativeImage image) {
        if (image.getWidth() < 1 || image.getHeight() < 1) {
            return false;
        }
        int count = Math.min(4, image.getWidth() * image.getHeight());
        int[] direct = new int[count];
        int[] swapped = new int[count];
        int i = 0;
        for (int y = 0; y < image.getHeight() && i < count; y++) {
            for (int x = 0; x < image.getWidth() && i < count; x++) {
                int pixel = McBridge.pixel(image, x, y);
                direct[i] = pixel;
                int a = (pixel >>> 24) & 255;
                int c1 = (pixel >>> 16) & 255;
                int c2 = (pixel >>> 8) & 255;
                int c3 = pixel & 255;
                swapped[i] = (a << 24) | (c3 << 16) | (c2 << 8) | c1;
                i++;
            }
        }
        return LabyMark.placeholder(direct) || LabyMark.placeholder(swapped);
    }
}
