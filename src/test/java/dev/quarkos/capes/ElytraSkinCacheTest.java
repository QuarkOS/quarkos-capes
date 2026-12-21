package dev.quarkos.capes;

import dev.quarkos.capes.client.render.ElytraSkinCache;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import static org.junit.jupiter.api.Assertions.*;

class ElytraSkinCacheTest {
    private final ElytraSkinCache cache = new ElytraSkinCache();
    private final UUID player = UUID.randomUUID();
    private final AtomicInteger allocations = new AtomicInteger();
    private final BiFunction<String, String, String> create = (base, texture) -> {
        allocations.incrementAndGet();
        return new String(base + texture);
    };

    @Test void repeatedFramesReuseSkinAndCompareTextureByValue() {
        String base = new String("base");
        String skin = cache.get(player, base, "cape", create);
        for (int frame = 0; frame < 100; frame++) assertSame(skin, cache.get(player, base, new String("cape"), create));
        assertEquals(1, allocations.get());
    }

    @Test void equalButDifferentBaseSkinAndChangedCapeInvalidate() {
        String base = new String("base");
        String old = cache.get(player, base, "cape", create);
        String refreshedBase = new String("base");
        String refreshed = cache.get(player, refreshedBase, "cape", create);
        assertNotSame(old, refreshed);
        assertNotSame(refreshed, cache.get(player, refreshedBase, "new-cape", create));
        assertEquals(3, allocations.get());
    }

    @Test void disabledOrMissingSkinDropsEntryBeforeReenable() {
        String base = "base";
        String old = cache.get(player, base, "cape", create);
        assertSame(base, cache.get(player, base, null, create));
        assertNotSame(old, cache.get(player, base, "cape", create));
        assertNull(cache.get(player, null, "cape", create));
        cache.get(player, base, "cape", create);
        assertEquals(3, allocations.get());
    }

    @Test void departuresArePerPlayerAndDisconnectOrTextureReleaseClearsAll() {
        String base = "base";
        UUID other = UUID.randomUUID();
        String first = cache.get(player, base, "cape", create);
        String second = cache.get(other, base, "cape", create);
        assertNotSame(first, second);
        cache.forget(player);
        assertNotSame(first, cache.get(player, base, "cape", create));
        assertSame(second, cache.get(other, base, "cape", create));
        cache.clear();
        assertNotSame(second, cache.get(other, base, "cape", create));
        assertEquals(4, allocations.get());
    }

    @Test void invalidateTextureEvictsOnlyMatchingEntries() {
        String base = "base";
        UUID firstPlayer = UUID.randomUUID();
        UUID secondPlayer = UUID.randomUUID();
        UUID thirdPlayer = UUID.randomUUID();
        String first = cache.get(firstPlayer, base, "cape-1", create);
        String second = cache.get(secondPlayer, base, "cape-1", create);
        String third = cache.get(thirdPlayer, base, "cape-2", create);
        assertEquals(3, allocations.get());

        cache.invalidateTexture(null);
        cache.invalidateTexture("unrelated");
        assertSame(first, cache.get(firstPlayer, base, "cape-1", create));
        assertSame(second, cache.get(secondPlayer, base, "cape-1", create));
        assertSame(third, cache.get(thirdPlayer, base, "cape-2", create));
        assertEquals(3, allocations.get());

        cache.invalidateTexture(new String("cape-1"));
        assertSame(third, cache.get(thirdPlayer, base, "cape-2", create));
        assertNotSame(first, cache.get(firstPlayer, base, "cape-1", create));
        assertNotSame(second, cache.get(secondPlayer, base, "cape-1", create));
        assertEquals(5, allocations.get());
    }

    @Test void boundedCacheEvictsLeastRecentlyUsed() {
        ElytraSkinCache bounded = new ElytraSkinCache(2);
        String base = "base";
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();

        String skinA = bounded.get(a, base, "cape-a", create);
        String skinB = bounded.get(b, base, "cape-b", create);
        // Touch A so B becomes least recently used.
        assertSame(skinA, bounded.get(a, base, "cape-a", create));
        String skinC = bounded.get(c, base, "cape-c", create);

        assertEquals(2, bounded.size());
        assertSame(skinA, bounded.get(a, base, "cape-a", create));
        assertSame(skinC, bounded.get(c, base, "cape-c", create));
        assertNotSame(skinB, bounded.get(b, base, "cape-b", create));
        assertEquals(2, bounded.size());
    }

    @Test void concurrentAccessIsThreadSafeAndBounded() throws Exception {
        int limit = 32;
        ElytraSkinCache concurrent = new ElytraSkinCache(limit);
        int threads = 8;
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            players.add(UUID.randomUUID());
        }
        String base = "base";
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int threadIndex = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < 500; i++) {
                        UUID id = players.get((threadIndex * 31 + i) % players.size());
                        String texture = "tex-" + (i % 16);
                        String skin = concurrent.get(id, base, texture, create);
                        assertEquals(base + texture, skin);
                        if (i % 17 == 0) {
                            concurrent.invalidateTexture("tex-" + ((i + 3) % 16));
                        } else if (i % 29 == 0) {
                            concurrent.forget(id);
                        } else if (i % 199 == 0) {
                            concurrent.clear();
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
            assertTrue(concurrent.size() <= limit, "size " + concurrent.size());
        } finally {
            pool.shutdownNow();
        }
    }
}
