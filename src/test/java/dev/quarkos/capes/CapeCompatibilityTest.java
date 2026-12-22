package dev.quarkos.capes;

import dev.quarkos.capes.client.render.CapeCompatibility;
import dev.quarkos.capes.client.render.CapeRenderPass;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CapeCompatibilityTest {
    private static class VanillaCape { }
    private static final class MissingCape extends VanillaCape { }

    @Test void vanillaCapeLayerPreventsFallback() {
        assertFalse(CapeCompatibility.needsFallback(List.of(new Object(), new VanillaCape()), VanillaCape.class::isInstance));
    }

    @Test void absentCapeGetsExactlyOneFallbackEvenWithOtherFeatures() {
        List<Object> layers = new ArrayList<>(List.of(new Object()));
        assertTrue(CapeCompatibility.needsFallback(layers, VanillaCape.class::isInstance));
        layers.add(new MissingCape());
        assertFalse(CapeCompatibility.needsFallback(layers, VanillaCape.class::isInstance));
        assertTrue(CapeCompatibility.needsFallback(List.of(), VanillaCape.class::isInstance));
    }

    @Test void firstPersonHidesCameraEntityButPreservesOtherPlayersAndGui() {
        assertFalse(CapeRenderPass.allowed(false, true, true, false));
        assertTrue(CapeRenderPass.allowed(false, false, true, false));
        assertTrue(CapeRenderPass.allowed(false, true, false, false));
        assertTrue(CapeRenderPass.allowed(true, true, true, false));
    }

    @Test void shaderShadowPassKeepsVanillaVisibilityAndNeverCountsAsWorldDraw() {
        assertTrue(CapeRenderPass.allowed(false, true, true, true));
        assertFalse(CapeRenderPass.worldDraw(false, true));
        assertFalse(CapeRenderPass.worldDraw(true, false));
        assertFalse(CapeRenderPass.worldDraw(true, true));
        assertTrue(CapeRenderPass.worldDraw(false, false));
    }

    @Test void guiDepthRestoresAfterExceptionAndNestedCalls() {
        CapeRenderPass.guiDepth = 0;
        CapeRenderPass.inGui(() -> assertEquals(1, CapeRenderPass.guiDepth));
        assertEquals(0, CapeRenderPass.guiDepth);

        assertThrows(IllegalStateException.class, () -> CapeRenderPass.inGui(() -> {
            assertEquals(1, CapeRenderPass.guiDepth);
            throw new IllegalStateException("gui render failure");
        }));
        assertEquals(0, CapeRenderPass.guiDepth);
        assertFalse(CapeRenderPass.allowed(CapeRenderPass.guiDepth > 0, true, true, false));
        assertTrue(CapeRenderPass.worldDraw(CapeRenderPass.guiDepth > 0, false));

        CapeRenderPass.inGui(() -> {
            assertEquals(1, CapeRenderPass.guiDepth);
            assertThrows(RuntimeException.class, () -> CapeRenderPass.inGui(() -> {
                assertEquals(2, CapeRenderPass.guiDepth);
                throw new RuntimeException("nested failure");
            }));
            assertEquals(1, CapeRenderPass.guiDepth);
        });
        assertEquals(0, CapeRenderPass.guiDepth);
    }

    @Test void cachedVanillaLayerDetectionHandlesSteadyStateRemovalAndInPlaceReplacement() {
        int[] predicateCalls = {0};
        CapeCompatibility.VanillaCapeCache cache = new CapeCompatibility.VanillaCapeCache(layer -> {
            predicateCalls[0]++;
            return layer instanceof VanillaCape;
        });
        VanillaCape cape = new VanillaCape();
        Object other = new Object();
        List<Object> layers = new ArrayList<>(List.of(other, cape));

        assertTrue(cache.isPresent(layers));
        int afterInitialScan = predicateCalls[0];
        assertTrue(afterInitialScan > 0);

        // Steady-state frames skip linear scanning in O(1).
        assertTrue(cache.isPresent(layers));
        assertTrue(cache.isPresent(layers));
        assertEquals(afterInitialScan, predicateCalls[0]);

        // In-place move (same list reference and size) re-scans and keeps detecting the cape.
        layers.set(1, other);
        layers.set(0, cape);
        assertTrue(cache.isPresent(layers));
        int afterMove = predicateCalls[0];
        assertTrue(afterMove > afterInitialScan);
        assertTrue(cache.isPresent(layers));
        assertEquals(afterMove, predicateCalls[0]);

        // In-place replacement with a non-cape layer (same size) activates fallback.
        layers.set(0, new Object());
        assertFalse(cache.isPresent(layers));
        int afterReplacement = predicateCalls[0];
        assertTrue(afterReplacement > afterMove);

        // Absent-to-present in-place replacement (same list reference and size) deactivates fallback
        // and resumes O(1) caching on subsequent frames.
        layers.set(0, cape);
        assertTrue(cache.isPresent(layers));
        int afterReinstall = predicateCalls[0];
        assertTrue(afterReinstall > afterReplacement);
        assertTrue(cache.isPresent(layers));
        assertEquals(afterReinstall, predicateCalls[0]);

        // Runtime removal activates fallback.
        layers.remove(cape);
        assertFalse(cache.isPresent(layers));

        // Different list instance with the same size triggers re-scan.
        List<Object> swappedList = new ArrayList<>(List.of(cape));
        assertEquals(layers.size(), swappedList.size());
        assertTrue(cache.isPresent(swappedList));
    }

    @Test void fallbackPassCullingMatchesCapeLayerVisibilityRules() {
        assertFalse(CapeCompatibility.shouldHide(false, false, false, false, true));
        assertTrue(CapeCompatibility.shouldHide(true, false, false, false, true));
        assertTrue(CapeCompatibility.shouldHide(false, true, false, false, true));
        assertTrue(CapeCompatibility.shouldHide(false, false, true, false, true));
        assertTrue(CapeCompatibility.shouldHide(false, false, false, true, true));
        assertTrue(CapeCompatibility.shouldHide(false, false, false, false, false));
    }
}
