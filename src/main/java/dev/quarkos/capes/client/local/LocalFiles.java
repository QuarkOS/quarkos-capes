package dev.quarkos.capes.client.local;

//? if forge {
/*import net.minecraftforge.fml.loading.FMLPaths;
*///?} else if neoforge {
/*import net.neoforged.fml.loading.FMLPaths;
*///?} else {
import net.fabricmc.loader.api.FabricLoader;
//?}

import java.io.IOException;
import java.nio.file.Path;

public final class LocalFiles {
    private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "quarkos-capes-save");
        thread.setDaemon(true); return thread;
    });
    private static volatile LocalSnapshot last;
    private static final java.util.concurrent.atomic.AtomicBoolean DIRTY = new java.util.concurrent.atomic.AtomicBoolean();
    private static LocalSnapshot pending;
    private static boolean writing;
    private static boolean wasSettings;
    private static long loadGeneration;
    private static final java.util.List<java.util.function.Consumer<Boolean>> CALLBACKS = new java.util.ArrayList<>();

    private LocalFiles() {
    }

    public static void markDirty() {
        DIRTY.set(true);
    }

    public static boolean isDirty() {
        return DIRTY.get();
    }

    public static Path configDir() {
        //? if forge || neoforge {
        /*return FMLPaths.CONFIGDIR.get();
        *///?} else {
        return FabricLoader.getInstance().getConfigDir();
        //?}
    }

    public static Path config() {
        return configDir().resolve("quarkos_capes.json");
    }

    public static Path folder() {
        return configDir().resolve("quarkos_capes");
    }

    public static void load() {
        synchronized (LocalFiles.class) {
            loadGeneration++;
        }
        last = null;
        DIRTY.set(false);
        ClientSettings.load(config());
        OwnerCape.set(OwnerCape.load(folder().resolve("local.png"), folder().resolve("local.json")));
    }

    public static void loadAsync(java.util.function.Consumer<Boolean> done) {
        loadAsync(config(), folder(), task -> net.minecraft.client.Minecraft.getInstance().execute(task), done);
    }

    public static void loadAsync(Path config, Path folder, java.util.concurrent.Executor clientExecutor, java.util.function.Consumer<Boolean> done) {
        long ticket;
        synchronized (LocalFiles.class) {
            ticket = ++loadGeneration;
        }
        WRITER.execute(() -> {
            ClientSettings loadedSettings = ClientSettings.read(config);
            OwnerCape loadedCape = OwnerCape.load(folder.resolve("local.png"), folder.resolve("local.json"));
            clientExecutor.execute(() -> {
                boolean current;
                synchronized (LocalFiles.class) {
                    current = ticket == loadGeneration;
                }
                if (current) {
                    last = null;
                    DIRTY.set(false);
                    ClientSettings.set(loadedSettings);
                    OwnerCape.set(loadedCape);
                }
                if (done != null) {
                    done.accept(current);
                }
            });
        });
    }

    private static LocalSnapshot snapshot() {
        return new LocalSnapshot(ClientSettings.get().json(), dev.quarkos.capes.sim.JsonValues.write(OwnerCape.get().meta()), OwnerCape.get().png);
    }

    public static void autosave(boolean settings) {
        autosave(settings, null, null, null);
    }

    public static void autosave(boolean settings, Path config, Path folder, java.util.concurrent.Executor clientExecutor) {
        if (Boolean.getBoolean("quarkos_capes.harness")) return;
        if (!settings && !wasSettings) return;
        wasSettings = settings;
        if (!DIRTY.getAndSet(false)) return;
        LocalSnapshot captured = snapshot();
        if (!captured.equals(last)) {
            last = captured;
            if (config == null || folder == null) {
                enqueue(captured, null);
            } else {
                enqueue(captured, config, folder, clientExecutor, null);
            }
        }
    }

    public static void saveAsync(java.util.function.Consumer<Boolean> done) {
        DIRTY.set(false);
        LocalSnapshot captured = snapshot();
        last = captured;
        enqueue(captured, done);
    }

    public static void saveAsync(Path config, Path folder, java.util.concurrent.Executor clientExecutor, java.util.function.Consumer<Boolean> done) {
        DIRTY.set(false);
        LocalSnapshot captured = snapshot();
        last = captured;
        enqueue(captured, config, folder, clientExecutor, done);
    }

    private static void enqueue(LocalSnapshot captured, java.util.function.Consumer<Boolean> done) {
        enqueue(captured, config(), folder(), task -> net.minecraft.client.Minecraft.getInstance().execute(task), done);
    }

    private static synchronized void enqueue(LocalSnapshot captured, Path config, Path folder,
                                             java.util.concurrent.Executor clientExecutor,
                                             java.util.function.Consumer<Boolean> done) {
        loadGeneration++;
        pending = captured;
        if (done != null) {
            if (CALLBACKS.size() >= 64) { done.accept(false); return; }
            CALLBACKS.add(done);
        }
        if (writing) return;
        writing = true;
        WRITER.execute(() -> drain(config, folder, clientExecutor));
    }

    private static void drain(Path config, Path folder, java.util.concurrent.Executor clientExecutor) {
        while (true) {
            LocalSnapshot captured;
            java.util.List<java.util.function.Consumer<Boolean>> callbacks;
            synchronized (LocalFiles.class) {
                captured = pending;
                if (captured == null) { writing = false; return; }
                pending = null;
                callbacks = java.util.List.copyOf(CALLBACKS); CALLBACKS.clear();
            }
            boolean ok;
            try { captured.write(config, folder); ok = true; }
            catch (IOException failure) { ok = false; }
            boolean success = ok;
            if (!success) {
                last = null;
                DIRTY.set(true); // Retry a failed autosave on the next settings tick.
            }
            if (!callbacks.isEmpty() && clientExecutor != null) {
                clientExecutor.execute(() -> callbacks.forEach(done -> done.accept(success)));
            }
        }
    }

    public static void save() throws IOException {
        synchronized (LocalFiles.class) {
            loadGeneration++;
        }
        DIRTY.set(false);
        ClientSettings.get().save(config());
        OwnerCape.get().save(folder().resolve("local.png"), folder().resolve("local.json"));
    }
}
