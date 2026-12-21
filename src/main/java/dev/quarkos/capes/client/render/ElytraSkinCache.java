package dev.quarkos.capes.client.render;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;

/** One derived skin per player; the base must match by identity, the texture by value. */
public final class ElytraSkinCache {
    public static final int DEFAULT_MAX_ENTRIES = 256;

    private record Entry(Object base, Object texture, Object skin) { }

    private final Map<UUID, Entry> entries;

    public ElytraSkinCache() {
        this(DEFAULT_MAX_ENTRIES);
    }

    public ElytraSkinCache(int maxEntries) {
        int limit = Math.max(1, maxEntries);
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<UUID, Entry> eldest) {
                return size() > limit;
            }
        };
    }

    @SuppressWarnings("unchecked")
    public <S, T> S get(UUID player, S base, T texture, BiFunction<S, T, S> create) {
        if (base == null || texture == null) {
            forget(player);
            return base;
        }
        synchronized (entries) {
            Entry entry = entries.get(player);
            if (entry != null && entry.base == base && Objects.equals(entry.texture, texture)) {
                return (S) entry.skin;
            }
        }
        S skin = create.apply(base, texture);
        synchronized (entries) {
            Entry entry = entries.get(player);
            if (entry != null && entry.base == base && Objects.equals(entry.texture, texture)) {
                return (S) entry.skin;
            }
            entries.put(player, new Entry(base, texture, skin));
        }
        return skin;
    }

    public void forget(UUID player) {
        synchronized (entries) {
            entries.remove(player);
        }
    }

    public void invalidateTexture(Object texture) {
        if (texture == null) {
            return;
        }
        synchronized (entries) {
            entries.values().removeIf(entry -> Objects.equals(entry.texture, texture));
        }
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
    }

    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }
}
