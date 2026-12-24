package dev.quarkos.capes.client.render;

import dev.quarkos.capes.sim.ImageLimits;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TextureLifecycleTest {
    private record FakeEntry(String single, String[] frames) {
        List<String> allIds() {
            if (frames != null) return List.of(frames);
            return single == null ? List.of() : List.of(single);
        }
    }

    @AfterEach
    void resetBook() {
        CapeBook.clearPlayers();
        CapeBook.resetDraws();
    }

    @Test
    void lruEvictsOldestNonPinnedEntriesAndReleasesSingleAndSplitFrameIds() {
        TexturePixelLru<FakeEntry> cache = new TexturePixelLru<>(10_000L);
        List<String> released = new ArrayList<>();

        String singleA = "cape/a_0";
        String[] splitB = {"cape/b_0_f0", "cape/b_0_f1", "cape/b_0_f2"};
        String singleC = "cape/c_0";

        cache.put("remote/a", new FakeEntry(singleA, null), 4_000L);
        cache.put("provider/b", new FakeEntry(splitB[0], splitB), 6_000L);
        assertEquals(10_000L, cache.totalPixels());

        // Touch remote/a so provider/b becomes least-recently-used.
        assertNotNull(cache.get("remote/a"));

        // Uploading 5_000 pixels must evict provider/b (6_000 pixels) and keep remote/a (4_000 pixels).
        List<FakeEntry> evicted = cache.evictToFit("remote/c", 5_000L);
        for (FakeEntry entry : evicted) released.addAll(entry.allIds());
        cache.put("remote/c", new FakeEntry(singleC, null), 5_000L);

        assertEquals(List.of(splitB), released);
        assertNull(cache.get("provider/b"));
        assertNotNull(cache.get("remote/a"));
        assertNotNull(cache.get("remote/c"));
        assertEquals(9_000L, cache.totalPixels());
    }

    @Test
    void pinnedLocalKeysAreNeverEvictedByHubTraffic() {
        TexturePixelLru<String> cache = new TexturePixelLru<>(10_000L);
        cache.put("local", "local-tex", 3_000L);
        cache.put("try-on", "try-on-tex", 2_000L);
        cache.put("preview", "preview-tex", 2_000L);
        cache.put("laby-catalog", "laby-tex", 1_000L);
        cache.put("remote/hub1", "hub1-tex", 2_000L);

        assertTrue(TexturePixelLru.isPinned("local"));
        assertTrue(TexturePixelLru.isPinned("try-on"));
        assertTrue(TexturePixelLru.isPinned("preview"));
        assertTrue(TexturePixelLru.isPinned("laby-catalog"));
        assertFalse(TexturePixelLru.isPinned("remote/hub1"));

        // Hub upload exceeds budget: only remote/hub1 can be evicted, never pinned keys.
        List<String> evicted = cache.evictToFit("remote/hub2", 4_000L);
        cache.put("remote/hub2", "hub2-tex", 4_000L);

        assertEquals(List.of("hub1-tex"), evicted);
        assertEquals("local-tex", cache.get("local"));
        assertEquals("try-on-tex", cache.get("try-on"));
        assertEquals("preview-tex", cache.get("preview"));
        assertEquals("laby-tex", cache.get("laby-catalog"));
        assertEquals("hub2-tex", cache.get("remote/hub2"));
        assertNull(cache.get("remote/hub1"));

        // Removing pinned keys reclaims their pixels.
        assertEquals("preview-tex", cache.remove("preview"));
        assertEquals("laby-tex", cache.remove("laby-catalog"));
        assertEquals(9_000L, cache.totalPixels());
    }

    @Test
    void touchingUiCardKeysKeepsThemAheadOfOlderRemoteCapesDuringEviction() {
        TexturePixelLru<String> cache = new TexturePixelLru<>(10_000L);
        cache.put("gallery/card/1", "card-1", 1_000L);
        cache.put("wardrobe/current", "wardrobe-cur", 1_000L);
        cache.put("remote/old1", "old-1", 4_000L);
        cache.put("remote/old2", "old-2", 4_000L);
        assertEquals(10_000L, cache.totalPixels());

        // Live card draws touch UI card keys via get(), refreshing their LRU recency ahead of older remote capes.
        assertEquals("card-1", cache.get("gallery/card/1"));
        assertEquals("wardrobe-cur", cache.get("wardrobe/current"));

        // Incoming HD remote cape triggers eviction: older remote capes must be evicted before touched UI cards.
        List<String> evicted = cache.evictToFit("remote/hd", 5_000L);
        cache.put("remote/hd", "hd", 5_000L);

        assertEquals(List.of("old-1", "old-2"), evicted);
        assertEquals("card-1", cache.get("gallery/card/1"));
        assertEquals("wardrobe-cur", cache.get("wardrobe/current"));
        assertEquals("hd", cache.get("remote/hd"));
        assertNull(cache.get("remote/old1"));
        assertNull(cache.get("remote/old2"));
        assertEquals(7_000L, cache.totalPixels());
    }

    @Test
    void replacingKeyAccountsForExistingPixelsWithoutSelfEviction() {
        TexturePixelLru<String> cache = new TexturePixelLru<>(10_000L);
        cache.put("remote/x", "old-x", 6_000L);
        cache.put("remote/y", "y", 4_000L);

        // Replacing remote/x with same size needs no eviction.
        assertTrue(cache.evictToFit("remote/x", 6_000L).isEmpty());
        assertEquals("old-x", cache.put("remote/x", "new-x", 6_000L));
        assertEquals(10_000L, cache.totalPixels());
        assertEquals("new-x", cache.get("remote/x"));
        assertEquals("y", cache.get("remote/y"));
    }

    @Test
    void thumbnailDimensionsDownscaleOversizedCapesWhileKeepingSmallOnesIntact() {
        assertArrayEquals(new int[] {64, 32}, CapeTextures.thumbnailDimensions(64, 32));
        assertArrayEquals(new int[] {512, 256}, CapeTextures.thumbnailDimensions(512, 256));
        assertArrayEquals(new int[] {64, 2048}, CapeTextures.thumbnailDimensions(64, 2048));

        int[] hd = CapeTextures.thumbnailDimensions(4096, 2048);
        assertTrue((long) hd[0] * hd[1] <= CapeTextures.MAX_THUMBNAIL_PIXELS);
        assertEquals(hd[0], hd[1] * 2);

        int[] strip = CapeTextures.thumbnailDimensions(1024, 8192);
        assertTrue((long) strip[0] * strip[1] <= CapeTextures.MAX_THUMBNAIL_PIXELS);
        assertEquals(0, strip[1] % 16);

        // Guardrail: ImageLimits remains unchanged for full-res active wearers.
        assertEquals(8 * 1024 * 1024, ImageLimits.MAX_BYTES);
        assertTrue(ImageLimits.dimensions(4096, 4096));
    }

    @Test
    @SuppressWarnings("unchecked")
    void capeBookCleanupRemovesProviderSourcesAndPreviewFrames() throws Exception {
        Field providerSourcesField = CapeBook.class.getDeclaredField("PROVIDER_SOURCES");
        providerSourcesField.setAccessible(true);
        Map<UUID, String> providerSources = (Map<UUID, String>) providerSourcesField.get(null);

        Field previewFrameField = CapeBook.class.getDeclaredField("PREVIEW_FRAME");
        previewFrameField.setAccessible(true);
        Map<UUID, Integer> previewFrame = (Map<UUID, Integer>) previewFrameField.get(null);

        UUID id1 = UUID.randomUUID();
        providerSources.put(id1, "optifine");
        CapeBook.provider(id1, null);
        assertFalse(providerSources.containsKey(id1), "provider(id, null) must remove PROVIDER_SOURCES");

        UUID id2 = UUID.randomUUID();
        providerSources.put(id2, "labymod");
        previewFrame.put(id2, 3);
        CapeBook.forget(id2);
        assertFalse(providerSources.containsKey(id2), "forget(id) must remove PROVIDER_SOURCES");
        assertFalse(previewFrame.containsKey(id2), "forget(id) must remove PREVIEW_FRAME");
        assertEquals(-1, CapeBook.previewFrame(id2));

        UUID id3 = UUID.randomUUID();
        providerSources.put(id3, "cosmetica");
        previewFrame.put(id3, 2);
        CapeBook.clearPlayers();
        assertTrue(providerSources.isEmpty(), "clearPlayers() must clear PROVIDER_SOURCES");
        assertTrue(previewFrame.isEmpty(), "clearPlayers() must clear PREVIEW_FRAME");
    }
}
