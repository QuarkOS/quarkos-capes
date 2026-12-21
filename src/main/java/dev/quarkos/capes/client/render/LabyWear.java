package dev.quarkos.capes.client.render;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.net.LabyCatalog;
import net.minecraft.client.Minecraft;

/** Local preview of one catalog texture. Absent unless the dev catalog flag is on. */
public final class LabyWear {
    static final String KEY = "laby-catalog";
    private static volatile long generation;

    private LabyWear() {
    }

    public static boolean showing() {
        ClientSettings settings = ClientSettings.get();
        return LabyCatalog.enabled()
                && settings.enableLabyMod
                && !settings.localOnly
                && CapeTextures.get(KEY) != null;
    }

    public static void wear(byte[] png) {
        if (!LabyCatalog.enabled() || png == null || png.length == 0) {
            return;
        }
        long ticket = ++generation;
        CapeTextures.cancel(KEY);
        if (!dev.quarkos.capes.sim.ImageLimits.png(png)) {
            clear();
            return;
        }
        CapeTextures.prepareAsync(() -> {
            if (ticket != generation || !LabyCatalog.enabled()) {
                return;
            }
            CapeTextures.PreparedImage prepared = CapeTextures.prepare(png, true, false, true);
            if (prepared == null) {
                Minecraft.getInstance().execute(() -> {
                    if (ticket == generation) {
                        CapeTextures.clear(KEY);
                    }
                });
                return;
            }
            CapeTextures.enqueue(
                    KEY,
                    prepared,
                    CapeTextures.Priority.HIGH,
                    () -> ticket == generation && LabyCatalog.enabled(),
                    null,
                    null
            );
        });
    }

    public static void clear() {
        generation++;
        CapeTextures.clear(KEY);
    }

    public static CapeBook.Choice choice() {
        CapeTextures.Image image = CapeTextures.get(KEY);
        if (image == null) {
            return new CapeBook.Choice(CapeBook.Kind.NONE, null, false, 1, 64, 32, new int[] {100}, false, null);
        }
        return CapeBook.vanillaBox(KEY, image);
    }
}
