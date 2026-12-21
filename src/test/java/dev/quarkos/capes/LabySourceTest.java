package dev.quarkos.capes;

import dev.quarkos.capes.client.net.LabyMark;
import dev.quarkos.capes.client.net.LabySource;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LabySourceTest {
    private static final UUID ID = UUID.fromString("34e57efa-5783-46c7-a9fc-890296aaba1f");

    @Test
    void closedGateSendsNothing() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        byte[] png = LabySource.worn(false, ID, Files.createTempDirectory("laby"), url -> {
            calls.incrementAndGet();
            return new LabySource.Hit(200, new byte[] {1}, "image/png", 10, 9, 0);
        });
        assertNull(png);
        assertEquals(0, calls.get());
    }

    @Test
    void cloakImageWinsBeforeTheCapeHash() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby");
        byte[] cloak = solid(40, 30, 0xFF2266AA);
        List<String> urls = new ArrayList<>();
        byte[] worn = LabySource.worn(true, ID, cache, url -> {
            urls.add(url);
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(200, cloak, "image/png", 100, 99, 0);
            }
            throw new AssertionError(url);
        });
        assertNotNull(worn);
        assertEquals(List.of(LabySource.EQUIPPED + ID), urls);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(worn));
        assertEquals(40, image.getWidth());
        assertEquals(30, image.getHeight());
        byte[] again = LabySource.worn(true, ID, cache, url -> {
            throw new AssertionError(url);
        });
        assertEquals(worn.length, again.length);
    }

    @Test
    void activeCloakHashBeatsTheCapeWhenTheEquippedFileIsMissing() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby");
        String cloak = "a0c8e54d8f03aaa9f1ba58190b75ef4a";
        String cape = "5b37a01fde6a3e075f3bc5694c18e667";
        byte[] banner = solid(48, 36, 0xFF112233);
        String json = "{\"CLOAK\":[{\"image_hash\":\"" + cloak + "\",\"active\":true}],"
                + "\"CAPE\":[{\"image_hash\":\"" + cape + "\",\"active\":true}]}";
        List<String> urls = new ArrayList<>();
        byte[] worn = LabySource.worn(true, ID, cache, url -> {
            urls.add(url);
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(404, new byte[0], "text/plain", 100, 99, 0);
            }
            if (url.equals(LabySource.TEXTURES + ID + "/textures")) {
                return new LabySource.Hit(200, json.getBytes(), "application/json", 10, 9, 0);
            }
            if (url.equals(LabySource.TEXTURE_FILE + cloak + ".png")) {
                return new LabySource.Hit(200, banner, "image/png", 100, 98, 0);
            }
            throw new AssertionError(url);
        });
        assertNotNull(worn);
        assertTrue(urls.contains(LabySource.TEXTURE_FILE + cloak + ".png"));
        assertTrue(urls.stream().noneMatch(url -> url.contains(cape)));
    }

    @Test
    void rateLimitStopsTheTexturesRead() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby");
        AtomicInteger textures = new AtomicInteger();
        long reset = System.currentTimeMillis() + 60_000L;
        LabySource.Get http = url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(404, new byte[0], "text/plain", -1, -1, 0);
            }
            if (url.contains("/textures")) {
                textures.incrementAndGet();
                return new LabySource.Hit(429, new byte[0], "application/json", 10, 0, reset);
            }
            throw new AssertionError(url);
        };
        assertNull(LabySource.worn(true, ID, cache, http));
        assertNull(LabySource.worn(true, ID, cache, http));
        assertEquals(1, textures.get());
    }

    @Test
    void vanillaCapeKeepsItsLayout() throws Exception {
        BufferedImage src = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        src.setRGB(2, 2, 0xFFFF0000);
        src.setRGB(40, 2, 0xFF0000FF);
        byte[] shown = LabySource.present(png(src));
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(shown));
        assertEquals(64, out.getWidth());
        assertEquals(32, out.getHeight());
        assertEquals(0xFFFF0000, out.getRGB(2, 2));
        assertEquals(0xFF0000FF, out.getRGB(40, 2));
        BufferedImage strip = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        strip.setRGB(2, 2, 0xFF00FF00);
        strip.setRGB(2, 34, 0xFFFFFF00);
        BufferedImage stacked = ImageIO.read(new ByteArrayInputStream(LabySource.present(png(strip))));
        assertEquals(64, stacked.getWidth());
        assertEquals(64, stacked.getHeight());
        assertEquals(0xFF00FF00, stacked.getRGB(2, 2));
        assertEquals(0xFFFFFF00, stacked.getRGB(2, 34));
    }

    @Test
    void netIsCopiedIntoTheVanillaFrame() throws Exception {
        BufferedImage net = new BufferedImage(22, 17, BufferedImage.TYPE_INT_ARGB);
        net.setRGB(1, 1, 0xFFFF0000);
        net.setRGB(12, 8, 0xFF0000FF);
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(LabySource.present(png(net))));
        assertEquals(64, out.getWidth());
        assertEquals(32, out.getHeight());
        assertEquals(0xFFFF0000, out.getRGB(1, 1));
        assertEquals(0xFF0000FF, out.getRGB(12, 8));
        assertEquals(0, out.getRGB(22, 0));
        assertEquals(0, out.getRGB(0, 17));
    }

    @Test
    void scaledNetKeepsUnitTexelAtPixelK() throws Exception {
        int scale = 16;
        BufferedImage net = new BufferedImage(22 * scale, 17 * scale, BufferedImage.TYPE_INT_ARGB);
        net.setRGB(scale, scale, 0xFFFF8800);
        net.setRGB(12 * scale, 8 * scale, 0xFF0088FF);
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(LabySource.present(png(net))));
        assertEquals(64 * scale, out.getWidth());
        assertEquals(32 * scale, out.getHeight());
        assertEquals(0xFFFF8800, out.getRGB(scale, scale));
        assertEquals(0xFF0088FF, out.getRGB(12 * scale, 8 * scale));
        assertEquals(0, out.getRGB(22 * scale, 0));
        BufferedImage strip = new BufferedImage(44, 68, BufferedImage.TYPE_INT_ARGB);
        strip.setRGB(2, 2, 0xFF112233);
        strip.setRGB(2, 36, 0xFF332211);
        BufferedImage stacked = ImageIO.read(new ByteArrayInputStream(LabySource.present(png(strip))));
        assertEquals(128, stacked.getWidth());
        assertEquals(128, stacked.getHeight());
        assertEquals(0xFF112233, stacked.getRGB(2, 2));
        assertEquals(0xFF332211, stacked.getRGB(2, 66));
    }

    @Test
    void placeholderImageIsDropped() throws Exception {
        long most = 0xff305f81ff305f90L;
        long least = 0xff305f90ff305f90L;
        int[] pixels = new int[] {
                (int) (most >>> 32),
                (int) most,
                (int) (least >>> 32),
                (int) least
        };
        assertTrue(LabyMark.placeholder(pixels));
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, pixels[0]);
        image.setRGB(1, 0, pixels[1]);
        image.setRGB(0, 1, pixels[2]);
        image.setRGB(1, 1, pixels[3]);
        assertNull(LabySource.present(png(image)));
        BufferedImage cloak = new BufferedImage(48, 36, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < cloak.getHeight(); y++) {
            for (int x = 0; x < cloak.getWidth(); x++) {
                cloak.setRGB(x, y, 0xFF000000 | ((x * 13 + y * 29) << 8));
            }
        }
        cloak.setRGB(0, 0, pixels[0]);
        cloak.setRGB(1, 0, pixels[1]);
        cloak.setRGB(0, 1, pixels[2]);
        cloak.setRGB(1, 1, pixels[3]);
        assertNotNull(LabySource.present(png(cloak)));
    }

    @Test
    void activeHashIgnoresHistory() {
        String json = "{\"CAPE\":[{\"image_hash\":\"aaaaaaaaaaaaaaaa\",\"active\":false},"
                + "{\"image_hash\":\"bbbbbbbbbbbbbbbb\",\"active\":true}]}";
        assertEquals("bbbbbbbbbbbbbbbb", LabySource.activeHash(json, "CAPE"));
        assertNull(LabySource.activeHash(json, "CLOAK"));
    }

    @Test
    void concurrentWritesDoNotRaceOrLeaveTempFiles() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby-concurrent");
        Path labyRoot = cache.resolve("labymod");
        String hash = "0123456789abcdef0123456789abcdef";
        byte[] atlasPng = solid(64, 32, 0xFF336699);
        byte[] directPng = solid(64, 32, 0xFF996633);

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<byte[]>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                boolean callWorn = (i % 2 == 0);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    if (callWorn) {
                        return LabySource.worn(true, ID, cache, url -> {
                            if (url.equals(LabySource.EQUIPPED + ID)) {
                                return new LabySource.Hit(200, directPng, "image/png", 100, 99, 0);
                            }
                            throw new AssertionError(url);
                        });
                    }
                    return LabySource.texture(hash, labyRoot, url -> {
                        if (url.equals(LabySource.TEXTURE_FILE + hash + ".png")) {
                            return new LabySource.Hit(200, atlasPng, "image/png", 100, 99, 0);
                        }
                        throw new AssertionError(url);
                    });
                }));
            }
            ready.await();
            start.countDown();
            for (int i = 0; i < threads; i++) {
                byte[] out = futures.get(i).get();
                assertNotNull(out);
                assertArrayEquals((i % 2 == 0) ? directPng : atlasPng, out);
            }
        } finally {
            pool.shutdownNow();
        }

        try (var stream = Files.walk(labyRoot)) {
            List<Path> temps = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".tmp") || name.endsWith(".part");
                    })
                    .toList();
            assertEquals(List.of(), temps);
        }
    }

    @Test
    void hashPointerDeduplicatesWornAndRefetchesWhenAtlasEvicted() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby-dedup");
        Path labyRoot = cache.resolve("labymod");
        String hash = "a0c8e54d8f03aaa9f1ba58190b75ef4a";
        byte[] banner = solid(64, 32, 0xFF112233);
        String json = "{\"CLOAK\":[{\"image_hash\":\"" + hash + "\",\"active\":true}]}";
        AtomicInteger textureFetches = new AtomicInteger();

        LabySource.Get http = url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(404, new byte[0], "text/plain", 100, 99, 0);
            }
            if (url.equals(LabySource.TEXTURES + ID + "/textures")) {
                return new LabySource.Hit(200, json.getBytes(StandardCharsets.UTF_8), "application/json", 100, 99, 0);
            }
            if (url.equals(LabySource.TEXTURE_FILE + hash + ".png")) {
                textureFetches.incrementAndGet();
                return new LabySource.Hit(200, banner, "image/png", 100, 98, 0);
            }
            throw new AssertionError(url);
        };

        byte[] first = LabySource.worn(true, ID, cache, http);
        assertArrayEquals(banner, first);
        assertEquals(1, textureFetches.get());

        Path wornPng = labyRoot.resolve("worn").resolve(ID + ".png");
        Path wornHash = labyRoot.resolve("worn").resolve(ID + ".hash");
        Path atlasPng = labyRoot.resolve("atlas").resolve(hash + ".png");
        assertFalse(Files.exists(wornPng));
        assertTrue(Files.isRegularFile(wornHash));
        assertTrue(Files.isRegularFile(atlasPng));
        assertEquals(hash, Files.readString(wornHash, StandardCharsets.UTF_8).trim());

        byte[] cached = LabySource.worn(true, ID, cache, url -> {
            throw new AssertionError("expected cache hit, got: " + url);
        });
        assertArrayEquals(banner, cached);

        // Simulate LRU pruning evicting atlas/<hash>.png while worn/<uuid>.hash remains.
        Files.delete(atlasPng);
        byte[] refetched = LabySource.worn(true, ID, cache, http);
        assertArrayEquals(banner, refetched);
        assertEquals(2, textureFetches.get());
        assertTrue(Files.isRegularFile(atlasPng));
        assertTrue(Files.isRegularFile(wornHash));
        assertFalse(Files.exists(wornPng));
    }

    @Test
    void wornTtlExpiryRefreshesAndCleansStaleSiblings() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby-ttl");
        Path labyRoot = cache.resolve("labymod");
        Path wornPng = labyRoot.resolve("worn").resolve(ID + ".png");
        Path wornHash = labyRoot.resolve("worn").resolve(ID + ".hash");
        String hash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        byte[] directV1 = solid(64, 32, 0xFF445566);
        byte[] hashedV2 = solid(64, 32, 0xFF778899);
        byte[] directV3 = solid(64, 32, 0xFF11AA22);
        String json = "{\"CAPE\":[{\"image_hash\":\"" + hash + "\",\"active\":true}]}";

        // 1. Direct equipped PNG cached as worn/<uuid>.png
        byte[] v1 = LabySource.worn(true, ID, cache, url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(200, directV1, "image/png", 100, 99, 0);
            }
            throw new AssertionError(url);
        });
        assertArrayEquals(directV1, v1);
        assertTrue(Files.isRegularFile(wornPng));
        assertFalse(Files.exists(wornHash));

        // 2. Expire worn/<uuid>.png and switch to hash-backed cape; stale .png must be removed.
        FileTime expired = FileTime.fromMillis(System.currentTimeMillis() - LabySource.WORN_TTL_MS - 5_000L);
        Files.setLastModifiedTime(wornPng, expired);
        byte[] v2 = LabySource.worn(true, ID, cache, url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(404, new byte[0], "text/plain", 100, 99, 0);
            }
            if (url.equals(LabySource.TEXTURES + ID + "/textures")) {
                return new LabySource.Hit(200, json.getBytes(StandardCharsets.UTF_8), "application/json", 100, 99, 0);
            }
            if (url.equals(LabySource.TEXTURE_FILE + hash + ".png")) {
                return new LabySource.Hit(200, hashedV2, "image/png", 100, 99, 0);
            }
            throw new AssertionError(url);
        });
        assertArrayEquals(hashedV2, v2);
        assertFalse(Files.exists(wornPng));
        assertTrue(Files.isRegularFile(wornHash));

        // 3. Expire worn/<uuid>.hash and switch back to direct PNG; stale .hash must be removed.
        Files.setLastModifiedTime(wornHash, expired);
        byte[] v3 = LabySource.worn(true, ID, cache, url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(200, directV3, "image/png", 100, 99, 0);
            }
            throw new AssertionError(url);
        });
        assertArrayEquals(directV3, v3);
        assertTrue(Files.isRegularFile(wornPng));
        assertFalse(Files.exists(wornHash));
    }

    @Test
    void expiredAndCorruptMissFilesAreDeletedOnLookup() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby-miss");
        Path miss = cache.resolve("labymod").resolve("miss").resolve(ID.toString());
        Files.createDirectories(miss.getParent());
        byte[] direct = solid(64, 32, 0xFF224466);

        // Expired miss marker is removed and request proceeds.
        long expiredAt = System.currentTimeMillis() - LabySource.MISS_TTL_MS - 5_000L;
        Files.writeString(miss, Long.toString(expiredAt), StandardCharsets.UTF_8);
        byte[] afterExpired = LabySource.worn(true, ID, cache, url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(200, direct, "image/png", 100, 99, 0);
            }
            throw new AssertionError(url);
        });
        assertArrayEquals(direct, afterExpired);
        assertFalse(Files.exists(miss));

        // Corrupt miss marker is removed and request proceeds.
        Files.deleteIfExists(cache.resolve("labymod").resolve("worn").resolve(ID + ".png"));
        Files.writeString(miss, "not-a-timestamp", StandardCharsets.UTF_8);
        byte[] afterCorrupt = LabySource.worn(true, ID, cache, url -> {
            if (url.equals(LabySource.EQUIPPED + ID)) {
                return new LabySource.Hit(200, direct, "image/png", 100, 99, 0);
            }
            throw new AssertionError(url);
        });
        assertArrayEquals(direct, afterCorrupt);
        assertFalse(Files.exists(miss));
    }

    @Test
    void lruPruningRefreshesHitMtimeAndEnforcesFileAndByteCaps() throws Exception {
        LabySource.resetRates();
        Path cache = Files.createTempDirectory("laby-lru");
        Path labyRoot = cache.resolve("labymod");
        String h1 = "11111111111111111111111111111111";
        String h2 = "22222222222222222222222222222222";
        String h3 = "33333333333333333333333333333333";
        byte[] p1 = solid(64, 32, 0xFF101010);
        byte[] p2 = solid(64, 32, 0xFF202020);
        byte[] p3 = solid(64, 32, 0xFF303030);

        LabySource.Get http = url -> {
            if (url.endsWith(h1 + ".png")) return new LabySource.Hit(200, p1, "image/png", 100, 99, 0);
            if (url.endsWith(h2 + ".png")) return new LabySource.Hit(200, p2, "image/png", 100, 99, 0);
            if (url.endsWith(h3 + ".png")) return new LabySource.Hit(200, p3, "image/png", 100, 99, 0);
            throw new AssertionError(url);
        };
        assertNotNull(LabySource.texture(h1, labyRoot, http));
        assertNotNull(LabySource.texture(h2, labyRoot, http));
        assertNotNull(LabySource.texture(h3, labyRoot, http));

        Path f1 = labyRoot.resolve("atlas").resolve(h1 + ".png");
        Path f2 = labyRoot.resolve("atlas").resolve(h2 + ".png");
        Path f3 = labyRoot.resolve("atlas").resolve(h3 + ".png");
        long now = System.currentTimeMillis();
        Files.setLastModifiedTime(f1, FileTime.fromMillis(now - 30_000L));
        Files.setLastModifiedTime(f2, FileTime.fromMillis(now - 20_000L));
        Files.setLastModifiedTime(f3, FileTime.fromMillis(now - 10_000L));

        // Cache hit on f1 must touch its mtime so f2 becomes the least recently used.
        byte[] hit = LabySource.texture(h1, labyRoot, url -> {
            throw new AssertionError("expected cache hit");
        });
        assertArrayEquals(p1, hit);
        assertTrue(Files.getLastModifiedTime(f1).toMillis() > Files.getLastModifiedTime(f3).toMillis());

        // Enforce maxFiles = 2 -> f2 evicted, f1 and f3 kept.
        LabySource.prune(labyRoot, 2, Long.MAX_VALUE);
        assertTrue(Files.isRegularFile(f1));
        assertFalse(Files.exists(f2));
        assertTrue(Files.isRegularFile(f3));

        // Enforce byte cap that only fits one file -> f3 evicted, f1 (newest) kept.
        long singleSize = Files.size(f1);
        LabySource.prune(labyRoot, 10, singleSize);
        assertTrue(Files.isRegularFile(f1));
        assertFalse(Files.exists(f3));
    }

    private static byte[] solid(int width, int height, int argb) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, argb);
            }
        }
        return png(image);
    }

    private static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
