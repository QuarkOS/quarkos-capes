package dev.quarkos.capes.sim;

/**
 * Picks a frame from a strip. Equal delays use {@code (ageMs / delay) % count}.
 * Unequal delays walk the timeline, which matches that formula when every delay is the same.
 */
public final class StripFrames {
    private StripFrames() {
    }

    public static int index(long ageMs, int[] frameDelayMs) {
        if (frameDelayMs == null || frameDelayMs.length <= 1) {
            return 0;
        }
        int count = frameDelayMs.length;
        int first = frameDelayMs[0];
        boolean uniform = first > 0;
        long total = 0;
        for (int delay : frameDelayMs) {
            if (delay != first) {
                uniform = false;
            }
            total += delay;
        }
        if (total <= 0) {
            return 0;
        }
        if (uniform) {
            return (int) Math.floorMod(ageMs / first, count);
        }
        long cursor = Math.floorMod(ageMs, total);
        for (int i = 0; i < count; i++) {
            if (cursor < frameDelayMs[i]) {
                return i;
            }
            cursor -= frameDelayMs[i];
        }
        return 0;
    }

    /** Immutable precomputed frame timeline for O(1) uniform or O(log N) variable-delay lookup. */
    public static final class Timeline {
        public static final Timeline SINGLE = new Timeline(1, true, 0, 0, null, null);

        private final int count;
        private final boolean uniform;
        private final int uniformDelay;
        private final long totalMs;
        private final long[] cumulative;
        private final int[] fallbackDelays;

        private Timeline(int count, boolean uniform, int uniformDelay, long totalMs, long[] cumulative, int[] fallbackDelays) {
            this.count = count;
            this.uniform = uniform;
            this.uniformDelay = uniformDelay;
            this.totalMs = totalMs;
            this.cumulative = cumulative;
            this.fallbackDelays = fallbackDelays;
        }

        public static Timeline of(int[] frameDelayMs) {
            if (frameDelayMs == null || frameDelayMs.length <= 1) {
                return SINGLE;
            }
            int count = frameDelayMs.length;
            int first = frameDelayMs[0];
            boolean uniform = first > 0;
            boolean hasNegative = false;
            long total = 0;
            for (int delay : frameDelayMs) {
                if (delay != first) {
                    uniform = false;
                }
                if (delay < 0) {
                    hasNegative = true;
                }
                total += delay;
            }
            if (total <= 0) {
                return SINGLE;
            }
            if (uniform) {
                return new Timeline(count, true, first, total, null, null);
            }
            if (hasNegative) {
                return new Timeline(count, false, 0, total, null, frameDelayMs.clone());
            }
            long[] cumulative = new long[count];
            long sum = 0;
            for (int i = 0; i < count; i++) {
                sum += frameDelayMs[i];
                cumulative[i] = sum;
            }
            return new Timeline(count, false, 0, total, cumulative, null);
        }

        public int count() {
            return count;
        }

        public boolean uniform() {
            return uniform;
        }

        public long totalMs() {
            return totalMs;
        }

        public int index(long ageMs) {
            if (count <= 1 || totalMs <= 0) {
                return 0;
            }
            if (uniform) {
                return (int) Math.floorMod(ageMs / uniformDelay, count);
            }
            long cursor = Math.floorMod(ageMs, totalMs);
            if (cumulative != null) {
                int lo = 0;
                int hi = cumulative.length - 1;
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    if (cursor < cumulative[mid]) {
                        hi = mid;
                    } else {
                        lo = mid + 1;
                    }
                }
                return cursor < cumulative[lo] ? lo : 0;
            }
            for (int i = 0; i < fallbackDelays.length; i++) {
                if (cursor < fallbackDelays[i]) {
                    return i;
                }
                cursor -= fallbackDelays[i];
            }
            return 0;
        }
    }
}
