package dev.quarkos.capes.client.screen;

import dev.quarkos.capes.client.McBridge;
import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.client.render.CapeTextures;
import dev.quarkos.capes.client.screen.ui.CapeGridLayout.Rect;
import dev.quarkos.capes.sim.StripFrames;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

/** Fits the outside face of one atlas frame into a card's texture well. */
final class CapeThumbs {
    static final List<String> SAMPLES = List.of("bands", "slide", "cloak");
    private static final int FACE_WIDTH = 10;
    private static final int FACE_HEIGHT = 16;

    private CapeThumbs() { }

    static OwnerCape sample(String id) {
        return switch (id) {
            case "slide" -> OwnerCape.sampleSlide();
            case "cloak" -> OwnerCape.sampleCloak();
            default -> OwnerCape.sampleBands();
        };
    }

    record Meta(boolean animateFrames, int frameCount, int frameWidth, int frameHeight, int[] frameDelayMs) {
        static Meta from(OwnerCape cape) {
            if (cape == null) return null;
            int count = Math.max(1, cape.frameCount);
            int[] delays = cape.frameDelayMs == null ? new int[] {100} : cape.frameDelayMs.clone();
            return new Meta(cape.animateFrames, count, cape.frameWidth, cape.frameHeight, delays);
        }
    }

    static boolean isVertical(int imageWidth, int imageHeight, Meta meta) {
        if (meta == null) return false;
        int frames = Math.max(1, meta.frameCount());
        if (frames <= 1 || imageHeight % frames != 0) return false;
        if (imageHeight / frames == meta.frameHeight() && imageWidth == meta.frameWidth()) return true;
        return meta.frameWidth() > 0 && meta.frameHeight() > 0
                && (long) imageHeight * meta.frameWidth() == (long) imageWidth * meta.frameHeight() * frames;
    }

    static int frameIndex(Meta meta, int frames, boolean animate, long nowMs) {
        if (meta == null || !animate || frames <= 1) return 0;
        return Math.floorMod(StripFrames.index(nowMs, meta.frameDelayMs()), frames);
    }

    static void draw(GuiGraphics graphics, Rect area, CapeTextures.Image image, OwnerCape cape) {
        draw(graphics, area, image, Meta.from(cape));
    }

    static void draw(GuiGraphics graphics, Rect area, CapeTextures.Image image, Meta meta) {
        if (meta == null) return;
        draw(graphics, area, image, meta, meta.animateFrames());
    }

    static void draw(GuiGraphics graphics, Rect area, CapeTextures.Image image, Meta meta, boolean animate) {
        if (image == null || meta == null) return;
        int scale = Math.min(area.width() / FACE_WIDTH, area.height() / FACE_HEIGHT);
        if (scale < 1) return;
        int frames = Math.max(1, meta.frameCount());
        int frameWidth = image.width(), frameHeight = image.height();
        boolean vertical = isVertical(image.width(), image.height(), meta);
        if (vertical) {
            frameHeight /= frames;
        } else if (frames > 1 && image.width() % frames == 0) {
            frameWidth /= frames;
        } else {
            frames = 1;
        }

        int frame = frameIndex(meta, frames, animate, System.currentTimeMillis());
        int width = FACE_WIDTH * scale;
        int height = FACE_HEIGHT * scale;
        McBridge.capeThumb(graphics, image.id(), area.centerX() - width / 2, area.centerY() - height / 2,
                width, height, image.width(), image.height(), frameWidth, frameHeight,
                vertical ? 0 : frame * frameWidth, vertical ? frame * frameHeight : 0);
    }
}
