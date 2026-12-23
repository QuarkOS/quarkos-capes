package dev.quarkos.capes;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.local.LocalFiles;
import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.client.screen.CapeBoard;
import dev.quarkos.capes.client.screen.SettingsEdits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SettingsEditsTest {
    @Test void browseGoOnlineSurvivesReturningRenderingAndSaving() {
        AtomicBoolean offlineEntry = new AtomicBoolean(true);
        AtomicBoolean offlineSetting = new AtomicBoolean(true);
        AtomicInteger writes = new AtomicInteger();
        SettingsEdits edits = new SettingsEdits();
        edits.track(offlineEntry::get, value -> { offlineSetting.set(value); writes.incrementAndGet(); });
        offlineSetting.set(false);
        edits.apply();
        edits.apply();
        assertFalse(offlineSetting.get());
        assertEquals(0, writes.get());
    }

    @Test void appliedEditsAreNotReplayedOverLaterExternalChanges() {
        AtomicReference<String> entry = new AtomicReference<>("flat");
        AtomicReference<String> setting = new AtomicReference<>("flat");
        SettingsEdits edits = new SettingsEdits();
        edits.track(entry::get, setting::set);
        entry.set("frames");
        edits.apply();
        assertEquals("frames", setting.get());
        setting.set("model"); // Sample Equip / Wear / Unwear / harness replaces the cape.
        edits.apply();
        assertEquals("model", setting.get());
        entry.set("flat"); // A later explicit edit, including back to the initial value, still applies.
        edits.apply();
        assertEquals("flat", setting.get());
    }

    @Test void changingOneFieldPreservesOtherExternallyChangedFields() {
        record Physics(int gravity, int height) { }
        AtomicReference<Physics> setting = new AtomicReference<>(new Physics(25, 6));
        AtomicInteger gravityEntry = new AtomicInteger(25);
        AtomicInteger heightEntry = new AtomicInteger(6);
        SettingsEdits edits = new SettingsEdits();
        edits.track(gravityEntry::get, value -> setting.set(new Physics(value, setting.get().height())));
        edits.track(heightEntry::get, value -> setting.set(new Physics(setting.get().gravity(), value)));
        setting.set(new Physics(25, 12));
        gravityEntry.set(18);
        edits.apply();
        assertEquals(new Physics(18, 12), setting.get());
    }

    @Test void unchangedStringsUseValueEqualityAndFreshScreensStartClean() {
        AtomicReference<String> entry = new AtomicReference<>("https://service.org");
        AtomicInteger writes = new AtomicInteger();
        SettingsEdits edits = new SettingsEdits();
        edits.track(entry::get, value -> writes.incrementAndGet());
        entry.set(new String("https://service.org"));
        edits.apply();
        assertEquals(0, writes.get());
        entry.set("https://other.org");
        SettingsEdits fresh = new SettingsEdits();
        fresh.track(entry::get, value -> writes.incrementAndGet());
        fresh.apply();
        assertEquals(0, writes.get());
    }

    @Test void ownerCapeMetaCachesParsedModelUntilModelJsonChanges() {
        OwnerCape cape = OwnerCape.sampleCloak();
        Object firstModel = cape.meta().get("model");
        assertNotNull(firstModel);
        assertSame(firstModel, cape.meta().get("model"));

        cape.modelJson = "{\"cubes\":[]}";
        Object updatedModel = cape.meta().get("model");
        assertNotSame(firstModel, updatedModel);
        assertSame(updatedModel, cape.meta().get("model"));
    }

    @Test void localFilesAutosaveSkipsWhenCleanAndRetriesAfterFailedWrite(@TempDir Path tempDir) throws Exception {
        ClientSettings prevSettings = ClientSettings.get();
        OwnerCape prevCape = OwnerCape.get();
        try {
            ClientSettings.set(new ClientSettings());
            OwnerCape.set(OwnerCape.sampleBands());

            Path config = tempDir.resolve("quarkos_capes.json");
            Path folder = tempDir.resolve("quarkos_capes");
            // Clear dirty flag via an async load barrier on empty dir.
            CountDownLatch initLatch = new CountDownLatch(1);
            LocalFiles.loadAsync(config, folder, Runnable::run, ok -> initLatch.countDown());
            assertTrue(initLatch.await(5, TimeUnit.SECONDS));
            assertFalse(LocalFiles.isDirty());

            // Clean autosave should skip writing to disk.
            LocalFiles.autosave(true, config, folder, Runnable::run);
            CountDownLatch cleanBarrier = new CountDownLatch(1);
            LocalFiles.loadAsync(config, folder, Runnable::run, ok -> cleanBarrier.countDown());
            assertTrue(cleanBarrier.await(5, TimeUnit.SECONDS));
            assertFalse(Files.exists(config));

            // Mutating a setting via CapeBoard marks dirty and triggers write on autosave.
            CapeBoard.gravity(17);
            assertTrue(LocalFiles.isDirty());
            LocalFiles.autosave(true, config, folder, Runnable::run);
            assertFalse(LocalFiles.isDirty());
            CountDownLatch writeBarrier = new CountDownLatch(1);
            LocalFiles.loadAsync(config, folder, Runnable::run, ok -> writeBarrier.countDown());
            assertTrue(writeBarrier.await(5, TimeUnit.SECONDS));
            assertTrue(Files.isRegularFile(config));
            assertEquals(17, ClientSettings.read(config).cloth.gravity());

            // Failing async write re-marks dirty so the next autosave tick retries.
            Path badConfig = tempDir.resolve("blocked-dir");
            Files.createDirectories(badConfig);
            Files.writeString(badConfig.resolve("keep"), "non-empty");
            CapeBoard.gravity(21);
            assertTrue(LocalFiles.isDirty());
            CountDownLatch failLatch = new CountDownLatch(1);
            AtomicBoolean failResult = new AtomicBoolean(true);
            LocalFiles.saveAsync(badConfig, folder, Runnable::run, ok -> {
                failResult.set(ok);
                failLatch.countDown();
            });
            assertTrue(failLatch.await(5, TimeUnit.SECONDS));
            assertFalse(failResult.get());
            assertTrue(LocalFiles.isDirty());
        } finally {
            ClientSettings.set(prevSettings);
            OwnerCape.set(prevCape);
        }
    }

    @Test void localFilesLoadAsyncSerializesAfterQueuedWriteAndDropsSupersededLoad(@TempDir Path tempDir) throws Exception {
        ClientSettings prevSettings = ClientSettings.get();
        OwnerCape prevCape = OwnerCape.get();
        try {
            Path config = tempDir.resolve("quarkos_capes.json");
            Path folder = tempDir.resolve("quarkos_capes");

            ClientSettings.set(new ClientSettings());
            OwnerCape.set(OwnerCape.sampleSlide());
            CapeBoard.gravity(14);
            CountDownLatch saveLatch = new CountDownLatch(1);
            LocalFiles.saveAsync(config, folder, Runnable::run, ok -> saveLatch.countDown());

            // Mutate in-memory state immediately, then queue loadAsync without waiting for saveAsync.
            CapeBoard.gravity(30);
            OwnerCape.set(OwnerCape.sampleBands());

            CountDownLatch loadLatch = new CountDownLatch(1);
            AtomicBoolean loadApplied = new AtomicBoolean();
            LocalFiles.loadAsync(config, folder, Runnable::run, ok -> {
                loadApplied.set(ok);
                loadLatch.countDown();
            });
            assertTrue(saveLatch.await(5, TimeUnit.SECONDS));
            assertTrue(loadLatch.await(5, TimeUnit.SECONDS));
            assertTrue(loadApplied.get());
            assertEquals(14, ClientSettings.get().cloth.gravity());
            assertEquals("frames", OwnerCape.get().style);

            // Superseded loadAsync (overlapping click) does not apply stale callback.
            List<Runnable> deferredClientTasks = new ArrayList<>();
            CountDownLatch firstReadDone = new CountDownLatch(1);
            AtomicBoolean firstApplied = new AtomicBoolean(true);
            LocalFiles.loadAsync(config, folder, task -> {
                deferredClientTasks.add(task);
                firstReadDone.countDown();
            }, firstApplied::set);
            assertTrue(firstReadDone.await(5, TimeUnit.SECONDS));

            // A newer loadAsync supersedes the first before its client callback runs.
            CountDownLatch secondDone = new CountDownLatch(1);
            AtomicBoolean secondApplied = new AtomicBoolean(false);
            LocalFiles.loadAsync(config, folder, Runnable::run, ok -> {
                secondApplied.set(ok);
                secondDone.countDown();
            });
            assertTrue(secondDone.await(5, TimeUnit.SECONDS));
            assertTrue(secondApplied.get());

            CapeBoard.gravity(28);
            deferredClientTasks.forEach(Runnable::run);
            assertFalse(firstApplied.get());
            assertEquals(28, ClientSettings.get().cloth.gravity());
        } finally {
            ClientSettings.set(prevSettings);
            OwnerCape.set(prevCape);
        }
    }
}
