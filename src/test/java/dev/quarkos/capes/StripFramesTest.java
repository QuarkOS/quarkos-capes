package dev.quarkos.capes;

import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.sim.StripFrames;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class StripFramesTest {
    @Test void uniformTimelineMatchesLinearIndexInConstantTime() {
        int[] four = {100, 100, 100, 100};
        StripFrames.Timeline timeline = StripFrames.Timeline.of(four);
        assertTrue(timeline.uniform());
        assertEquals(4, timeline.count());
        assertEquals(400L, timeline.totalMs());
        for (long age = -500; age <= 1000; age += 13) {
            assertEquals(StripFrames.index(age, four), timeline.index(age), "age=" + age);
        }

        int[] large = new int[256];
        Arrays.fill(large, 100);
        StripFrames.Timeline largeTimeline = StripFrames.Timeline.of(large);
        assertTrue(largeTimeline.uniform());
        assertEquals(256, largeTimeline.count());
        assertEquals(25_600L, largeTimeline.totalMs());
        for (long age : new long[] {-25_601, -100, -1, 0, 99, 100, 12_345, 25_599, 25_600, 999_999}) {
            assertEquals(StripFrames.index(age, large), largeTimeline.index(age), "age=" + age);
        }
    }

    @Test void variableTimelineBinarySearchMatchesLinearScan() {
        int[] delays = {50, 150, 100, 300};
        StripFrames.Timeline timeline = StripFrames.Timeline.of(delays);
        assertFalse(timeline.uniform());
        assertEquals(4, timeline.count());
        assertEquals(600L, timeline.totalMs());
        for (long age = -650; age <= 1250; age++) {
            assertEquals(StripFrames.index(age, delays), timeline.index(age), "age=" + age);
        }
    }

    @Test void zeroDelayAndEdgeCasesMatchOriginalBehavior() {
        int[] withZeros = {100, 0, 200, 0, 50};
        StripFrames.Timeline timeline = StripFrames.Timeline.of(withZeros);
        assertFalse(timeline.uniform());
        assertEquals(350L, timeline.totalMs());
        for (long age = -400; age <= 750; age++) {
            assertEquals(StripFrames.index(age, withZeros), timeline.index(age), "age=" + age);
        }

        assertEquals(0, StripFrames.Timeline.of(null).index(500));
        assertEquals(0, StripFrames.Timeline.of(new int[0]).index(500));
        assertEquals(0, StripFrames.Timeline.of(new int[] {100}).index(500));
        assertEquals(0, StripFrames.Timeline.of(new int[] {0, 0, 0}).index(500));

        int[] negative = {100, -50, 200};
        StripFrames.Timeline negTimeline = StripFrames.Timeline.of(negative);
        for (long age = -300; age <= 600; age += 7) {
            assertEquals(StripFrames.index(age, negative), negTimeline.index(age), "age=" + age);
        }
    }

    @Test void timelineIsImmutableAndOwnerCapeInvalidatesOnDelayReplacement() {
        int[] delays = {100, 200};
        StripFrames.Timeline timeline = StripFrames.Timeline.of(delays);
        delays[0] = 999;
        assertEquals(0, timeline.index(50));
        assertEquals(1, timeline.index(150));

        OwnerCape cape = OwnerCape.sampleSlide();
        StripFrames.Timeline first = cape.timeline();
        assertSame(first, cape.timeline());
        assertTrue(first.uniform());
        assertEquals(4, first.count());

        cape.frameDelayMs = new int[] {50, 150};
        StripFrames.Timeline updated = cape.timeline();
        assertNotSame(first, updated);
        assertFalse(updated.uniform());
        assertEquals(0, updated.index(49));
        assertEquals(1, updated.index(50));
    }
}
