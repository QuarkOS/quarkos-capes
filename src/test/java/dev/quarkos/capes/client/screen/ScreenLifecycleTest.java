package dev.quarkos.capes.client.screen;

import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.client.render.CapeTextures;
import dev.quarkos.capes.client.screen.ui.CapeGridLayout;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;

import static org.junit.jupiter.api.Assertions.*;

class ScreenLifecycleTest {
    @Test
    void browserArtDropsRawPngBytesAndPreservesFrameMetadata() throws Exception {
        OwnerCape cape = OwnerCape.sampleSlide();
        assertTrue(cape.png.length > 0);
        CapeThumbs.Meta meta = CapeThumbs.Meta.from(cape);
        assertNotNull(meta);
        assertEquals(cape.animateFrames, meta.animateFrames());
        assertEquals(cape.frameCount, meta.frameCount());
        assertEquals(cape.frameWidth, meta.frameWidth());
        assertEquals(cape.frameHeight, meta.frameHeight());
        assertArrayEquals(cape.frameDelayMs, meta.frameDelayMs());

        // Neither CapeThumbs.Meta nor CapeBrowserScreen.Art retains CapeTextures.Image, OwnerCape, or byte[].
        for (RecordComponent component : CapeThumbs.Meta.class.getRecordComponents()) {
            assertNotEquals(byte[].class, component.getType());
            assertNotEquals(OwnerCape.class, component.getType());
            assertNotEquals(CapeTextures.Image.class, component.getType());
        }
        Class<?> artClass = Class.forName("dev.quarkos.capes.client.screen.CapeBrowserScreen$Art");
        for (RecordComponent component : artClass.getRecordComponents()) {
            assertNotEquals(byte[].class, component.getType());
            assertNotEquals(OwnerCape.class, component.getType());
            assertNotEquals(CapeTextures.Image.class, component.getType());
        }
    }

    @Test
    void capeThumbsMetaReuseSupportsAnimationOverride() {
        OwnerCape slide = OwnerCape.sampleSlide();
        CapeThumbs.Meta meta = CapeThumbs.Meta.from(slide);
        assertNotNull(meta);
        assertTrue(meta.frameCount() > 1);

        long secondFrameTime = meta.frameDelayMs()[0] + 1L;
        assertNotEquals(0, CapeThumbs.frameIndex(meta, meta.frameCount(), true, secondFrameTime));
        assertEquals(0, CapeThumbs.frameIndex(meta, meta.frameCount(), false, secondFrameTime));

        CapeThumbs.Meta pausedMeta = new CapeThumbs.Meta(false, meta.frameCount(), meta.frameWidth(), meta.frameHeight(), meta.frameDelayMs());
        assertEquals(0, CapeThumbs.frameIndex(pausedMeta, pausedMeta.frameCount(), false, secondFrameTime));
        assertNotEquals(0, CapeThumbs.frameIndex(pausedMeta, pausedMeta.frameCount(), true, secondFrameTime));

        // 5-arg draw overload accepts cached Meta + explicit animate flag and safely no-ops on null image.
        CapeThumbs.draw(null, new CapeGridLayout.Rect(0, 0, 20, 32), null, pausedMeta, true);
    }

    @Test
    void verticalStripDetectionWorksForFullResAndDownscaledThumbnails() {
        CapeThumbs.Meta verticalMeta = new CapeThumbs.Meta(true, 4, 1024, 512, new int[] {100, 100, 100, 100});
        assertTrue(CapeThumbs.isVertical(1024, 2048, verticalMeta));
        assertTrue(CapeThumbs.isVertical(256, 512, verticalMeta));

        CapeThumbs.Meta horizontalMeta = new CapeThumbs.Meta(true, 4, 64, 32, new int[] {100, 100, 100, 100});
        assertFalse(CapeThumbs.isVertical(256, 32, horizontalMeta));
    }

    @Test
    void clothCapeScreenTickClearsStaticReferencesWhenClosed() throws Exception {
        Class<?> clothScreen;
        try {
            clothScreen = Class.forName("dev.quarkos.capes.client.screen.ClothCapeScreen");
        } catch (ClassNotFoundException ignored) {
            // ClothCapeScreen is excluded on Forge/NeoForge >= 1.21.2.
            return;
        }
        Field currentField = clothScreen.getDeclaredField("current");
        Field editsField = clothScreen.getDeclaredField("currentEdits");
        currentField.setAccessible(true);
        editsField.setAccessible(true);

        var tick = clothScreen.getDeclaredMethod("tick", net.minecraft.client.gui.screens.Screen.class);
        tick.setAccessible(true);

        currentField.set(null, null);
        editsField.set(null, new SettingsEdits());
        assertNotNull(editsField.get(null));

        // Ticking when screen != current clears static references.
        tick.invoke(null, new Object[] {null});
        assertNull(currentField.get(null));
        assertNull(editsField.get(null));
    }
}
