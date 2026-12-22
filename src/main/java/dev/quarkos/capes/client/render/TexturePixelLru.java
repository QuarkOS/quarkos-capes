package dev.quarkos.capes.client.render;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pixel-budgeted LRU cache with pinned local keys.
 * Synchronized so background threads can query while the render thread mutates and releases GPU textures.
 */
final class TexturePixelLru<T> {
    static final long DEFAULT_MAX_PIXELS = 33_554_432L;
    private static final Set<String> PINNED = Set.of("local", "try-on", "preview", "laby-catalog");

    private record Slot<T>(T value, long pixels) { }

    private final Map<String, Slot<T>> entries = new LinkedHashMap<>(32, 0.75f, true);
    private final long maxPixels;
    private long totalPixels;

    TexturePixelLru() {
        this(DEFAULT_MAX_PIXELS);
    }

    TexturePixelLru(long maxPixels) {
        this.maxPixels = Math.max(0L, maxPixels);
    }

    static boolean isPinned(String key) {
        return key != null && PINNED.contains(key);
    }

    synchronized T get(String key) {
        if (key == null) return null;
        Slot<T> slot = entries.get(key);
        return slot == null ? null : slot.value();
    }

    synchronized List<T> evictToFit(String incomingKey, long incomingPixels) {
        long clamped = Math.max(0L, incomingPixels);
        Slot<T> existing = incomingKey == null ? null : entries.get(incomingKey);
        long existingPixels = existing == null ? 0L : existing.pixels();
        long projected = totalPixels - existingPixels + clamped;
        if (projected <= maxPixels) {
            return List.of();
        }
        List<T> evicted = new ArrayList<>();
        Iterator<Map.Entry<String, Slot<T>>> it = entries.entrySet().iterator();
        while (projected > maxPixels && it.hasNext()) {
            Map.Entry<String, Slot<T>> entry = it.next();
            String key = entry.getKey();
            if (key.equals(incomingKey) || isPinned(key)) {
                continue;
            }
            Slot<T> victim = entry.getValue();
            it.remove();
            totalPixels -= victim.pixels();
            projected -= victim.pixels();
            evicted.add(victim.value());
        }
        return evicted;
    }

    synchronized T put(String key, T value, long pixels) {
        long clamped = Math.max(0L, pixels);
        Slot<T> old = entries.put(key, new Slot<>(value, clamped));
        if (old != null) {
            totalPixels -= old.pixels();
        }
        totalPixels += clamped;
        return old == null ? null : old.value();
    }

    synchronized T remove(String key) {
        if (key == null) return null;
        Slot<T> old = entries.remove(key);
        if (old == null) return null;
        totalPixels -= old.pixels();
        return old.value();
    }

    synchronized long totalPixels() {
        return totalPixels;
    }

    synchronized long maxPixels() {
        return maxPixels;
    }

    synchronized int size() {
        return entries.size();
    }

    synchronized List<T> clearAll() {
        List<T> removed = new ArrayList<>(entries.size());
        for (Slot<T> slot : entries.values()) {
            removed.add(slot.value());
        }
        entries.clear();
        totalPixels = 0L;
        return removed;
    }
}
