package dev.quarkos.capes.sim;

/** A GUI pose independent of the world player's motion and simulation. */
public final class PreviewCloth {
    private PreviewCloth() { }

    public static WaveCloth.State state(WaveCloth.Settings settings) {
        return state(settings, WaveCloth.Motion.still());
    }

    public static WaveCloth.State state(WaveCloth.Settings settings, WaveCloth.Motion motion) {
        WaveCloth.State state = new WaveCloth.State();
        pose(state, settings, motion);
        return state;
    }

    public static void pose(WaveCloth.State state, WaveCloth.Settings settings, WaveCloth.Motion motion) {
        WaveCloth.settle(state, settings, motion);
    }

    /** Settles the preview pose at most once per 50 ms tick or when settings change, without allocating Motion. */
    public static boolean pose(WaveCloth.State state, WaveCloth.Settings settings, long timeMs) {
        long tick = Math.floorDiv(timeMs, 50L);
        if (state.previewTick == tick && settings.equals(state.previewSettings)) {
            return false;
        }
        WaveCloth.settleIdle(state, settings, tick * 50L);
        state.previewTick = tick;
        state.previewSettings = settings;
        return true;
    }
}
