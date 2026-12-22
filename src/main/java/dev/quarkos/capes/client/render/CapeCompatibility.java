package dev.quarkos.capes.client.render;

import java.util.List;
import java.util.function.Predicate;

/** Decisions based on the installed layers, rather than another mod's presence. */
public final class CapeCompatibility {
    private CapeCompatibility() { }

    public static <T> boolean needsFallback(Iterable<T> layers, Predicate<T> capeLayer) {
        for (T layer : layers) if (capeLayer.test(layer)) return false;
        return true;
    }

    public static boolean shouldHide(boolean invisible, boolean spectator, boolean sleeping, boolean elytra, boolean capePartEnabled) {
        return invisible || spectator || sleeping || elytra || !capePartEnabled;
    }

    /**
     * Caches vanilla cape layer presence in O(1) while a cape layer is installed using the list
     * reference, size, and last known slot. Re-scans if the list reference, size, or cached slot
     * changes, or when no cape layer is currently cached so in-place additions are detected.
     */
    public static final class VanillaCapeCache {
        private final Predicate<Object> capeLayer;
        private List<?> cachedLayers;
        private int cachedSize = -1;
        private Object cachedCape;
        private int cachedIndex = -1;

        public VanillaCapeCache(Predicate<Object> capeLayer) {
            this.capeLayer = capeLayer;
        }

        public boolean isPresent(List<?> layers) {
            if (layers == null) {
                return false;
            }
            int size = layers.size();
            if (cachedCape != null && layers == cachedLayers && size == cachedSize
                    && cachedIndex >= 0 && cachedIndex < size && layers.get(cachedIndex) == cachedCape) {
                return true;
            }
            cachedLayers = layers;
            cachedSize = size;
            for (int i = 0; i < size; i++) {
                Object layer = layers.get(i);
                if (capeLayer.test(layer)) {
                    cachedCape = layer;
                    cachedIndex = i;
                    return true;
                }
            }
            cachedCape = null;
            cachedIndex = -1;
            return false;
        }
    }
}
