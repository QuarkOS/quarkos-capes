package dev.quarkos.capes.client.screen;

import dev.quarkos.capes.client.net.CatalogClient;
import dev.quarkos.capes.client.net.LabyGallery;
import dev.quarkos.capes.client.screen.ui.CapeGridLayout;
import dev.quarkos.capes.client.screen.ui.CapeGridLayout.Rect;
import dev.quarkos.capes.client.screen.ui.CapeText;
import dev.quarkos.capes.client.screen.ui.CapeTheme;
import dev.quarkos.capes.sim.JsonValues;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BrowseOfflineDisclosureTest {
    @Test void openedOnlineSkipsWearingOnLabyModAndWithoutCachedBearer() {
        // Default LabyMod tab never triggers /v1/me/wearing, even in a world with a cached bearer.
        assertFalse(BrowseScreen.shouldLookupWearing(true, LabyGallery.SOURCE, true, false));
        assertFalse(BrowseScreen.shouldLookupWearing(true, LabyGallery.SOURCE, true, true));

        // Cape-service tabs skip /v1/me/wearing when no cached bearer exists or player is not in a world.
        assertFalse(BrowseScreen.shouldLookupWearing(true, CatalogClient.FEATURED, true, false));
        assertFalse(BrowseScreen.shouldLookupWearing(true, "ours", true, false));
        assertFalse(BrowseScreen.shouldLookupWearing(true, "ours", false, true));

        // Reopening Browse on a cape-service tab in a world with a valid cached bearer may refresh worn state.
        assertTrue(BrowseScreen.shouldLookupWearing(true, CatalogClient.FEATURED, true, true));
        assertTrue(BrowseScreen.shouldLookupWearing(true, "ours", true, true));

        // Non-SITE test/bundled catalogs keep their existing behavior.
        assertTrue(BrowseScreen.shouldLookupWearing(false, LabyGallery.SOURCE, false, false));
    }

    @Test void unwearRemainsUsableWithoutAutomaticWearingLookup() {
        // Disabled when offline or already writing.
        assertFalse(BrowseScreen.canUnwear(true, false, true, "cape-1", "ours", true));
        assertFalse(BrowseScreen.canUnwear(false, true, true, "cape-1", "ours", true));

        // Enabled when wearing is known.
        assertTrue(BrowseScreen.canUnwear(false, false, true, null, LabyGallery.SOURCE, false));

        // Enabled when equippedGalleryId is locally recorded, even on LabyMod.
        assertTrue(BrowseScreen.canUnwear(false, false, false, "cape-1", LabyGallery.SOURCE, true));
        assertTrue(BrowseScreen.canUnwear(false, false, false, "cape-1", LabyGallery.SOURCE, false));

        // Enabled on cape-service sources when online and in a world, even before wearing lookup runs.
        assertTrue(BrowseScreen.canUnwear(false, false, false, null, CatalogClient.FEATURED, true));
        assertTrue(BrowseScreen.canUnwear(false, false, false, null, "ours", true));

        // Disabled on cape-service sources when out of world with no known worn cape.
        assertFalse(BrowseScreen.canUnwear(false, false, false, null, "ours", false));

        // Disabled on LabyMod when no worn cape is known locally or remotely.
        assertFalse(BrowseScreen.canUnwear(false, false, false, null, LabyGallery.SOURCE, true));
    }

    @Test void activeServiceHostFallsBackCleanly() {
        assertEquals("api.emilioschwaiger.com", CapeBrowserScreen.activeServiceHost("https://api.emilioschwaiger.com"));
        assertEquals("capes.example.org", CapeBrowserScreen.activeServiceHost("https://capes.example.org/"));
        assertEquals("capes.example.org:8443", CapeBrowserScreen.activeServiceHost("https://capes.example.org:8443"));
        assertFalse(CapeBrowserScreen.activeServiceHost("not-a-url").isEmpty());
        assertFalse(CapeBrowserScreen.activeServiceHost("").isEmpty());
    }

    @Test void offlineHelpCopyDisclosesHostsAndMojangSignInTrigger() throws Exception {
        try (var stream = BrowseOfflineDisclosureTest.class.getResourceAsStream("/assets/quarkos_capes/lang/en_us.json")) {
            assertNotNull(stream);
            Map<String, Object> lang = JsonValues.object(JsonValues.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            String raw = assertInstanceOf(String.class, lang.get("text.quarkos_capes.site.offline_help"));
            String formatted = raw.formatted("api.emilioschwaiger.com");

            assertTrue(formatted.contains("laby.net"), formatted);
            assertTrue(formatted.contains("texture.laby.net"), formatted);
            assertTrue(formatted.contains("api.emilioschwaiger.com"), formatted);
            assertTrue(formatted.contains("sessionserver.mojang.com"), formatted);
            assertTrue(formatted.contains("Wear"), formatted);
            assertTrue(formatted.contains("Unwear"), formatted);
            assertTrue(formatted.contains("Link"), formatted);
            assertTrue(formatted.contains("Publish"), formatted);
        }
    }

    @Test void offlinePromptLayoutFitsWithoutOverflowAtCompactAndStandardSizes() throws Exception {
        String formatted;
        try (var stream = BrowseOfflineDisclosureTest.class.getResourceAsStream("/assets/quarkos_capes/lang/en_us.json")) {
            assertNotNull(stream);
            Map<String, Object> lang = JsonValues.object(JsonValues.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            formatted = ((String) lang.get("text.quarkos_capes.site.offline_help")).formatted("api.emilioschwaiger.com");
        }

        // Standard and compact Minecraft GUI dimensions: 1280x720@2, 1280x720@3, 960x720@3, 854x480@2.
        int[][] sizes = {
                {640, 360},
                {427, 240},
                {320, 240},
                {285, 160}
        };
        for (int[] size : sizes) {
            Rect frame = CapeGridLayout.frame(size[0], size[1]);
            int top = frame.y() + (frame.width() >= 512 ? 54 : 78);
            Rect body = CapeGridLayout.gridPanel(frame, top, frame.bottom() - 35, 0);
            List<String> wrapped = CapeText.wrap(formatted, Math.max(1, body.width() - 16), s -> s.length() * 6);
            CapeBrowserScreen.OfflineLayout layout = CapeBrowserScreen.layoutOffline(body, wrapped, CapeTheme.CONTROL);

            assertTrue(layout.topY() >= body.y() + 3, "heading above body top for " + size[0] + "x" + size[1]);
            assertTrue(layout.buttonY() >= body.y() + 3, "button above body top for " + size[0] + "x" + size[1]);
            assertTrue(layout.buttonY() + CapeTheme.CONTROL <= body.bottom() - 3, "button overflows body bottom for " + size[0] + "x" + size[1]);
            if (!layout.lines().isEmpty()) {
                int lastLineBottom = layout.topY() + 12 + (layout.lines().size() - 1) * 11 + 9;
                assertTrue(lastLineBottom < layout.buttonY(), "detail text overlaps Go online button for " + size[0] + "x" + size[1]);
            }
            // At 320x240 and larger, all wrapped host disclosure lines must remain visible.
            if (size[1] >= 240) {
                assertEquals(wrapped.size(), layout.lines().size(), "all disclosure lines should fit at " + size[0] + "x" + size[1]);
            }
        }
    }
}
