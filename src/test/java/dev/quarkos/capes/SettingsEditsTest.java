package dev.quarkos.capes;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.screen.SettingsEdits;
import dev.quarkos.capes.sim.WaveCloth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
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

    @Test void deferredEditsLeaveLocalOnlyAndBaseUrlUnchangedUntilSave() {
        AtomicInteger gravityEntry = new AtomicInteger(25);
        AtomicBoolean localOnlyEntry = new AtomicBoolean(true);
        AtomicReference<String> baseUrlEntry = new AtomicReference<>("https://capes.example");

        AtomicInteger gravitySetting = new AtomicInteger(25);
        AtomicBoolean localOnlySetting = new AtomicBoolean(true);
        AtomicReference<String> baseUrlSetting = new AtomicReference<>("https://capes.example");

        SettingsEdits live = new SettingsEdits();
        SettingsEdits deferred = new SettingsEdits();
        live.track(gravityEntry::get, gravitySetting::set);
        deferred.track(localOnlyEntry::get, localOnlySetting::set);
        deferred.track(baseUrlEntry::get, baseUrlSetting::set);

        gravityEntry.set(14);
        localOnlyEntry.set(false);
        baseUrlEntry.set("https://custom.example");

        // Tick / Back to Wardrobe only applies live preview edits.
        live.apply();
        live.apply();
        assertEquals(14, gravitySetting.get());
        assertTrue(localOnlySetting.get());
        assertEquals("https://capes.example", baseUrlSetting.get());

        // Explicit Save applies deferred network edits.
        deferred.apply();
        assertFalse(localOnlySetting.get());
        assertEquals("https://custom.example", baseUrlSetting.get());
    }

    @Test void discardRestoresSavedLocalOnlyWithoutOverwritingDisk(@TempDir Path dir) throws IOException {
        Path backup = dir.resolve("backup.json");
        ClientSettings.get().save(backup);
        try {
            Path config = dir.resolve("quarkos_capes.json");
            ClientSettings initial = new ClientSettings();
            initial.localOnly = true;
            initial.baseUrl = "https://capes.example";
            initial.cloth = WaveCloth.Settings.defaults();
            initial.save(config);
            ClientSettings.load(config);

            String savedJson = Files.readString(config);
            FileTime savedTime = Files.getLastModifiedTime(config);

            AtomicInteger gravityEntry = new AtomicInteger(ClientSettings.get().cloth.gravity());
            AtomicBoolean localOnlyEntry = new AtomicBoolean(ClientSettings.get().localOnly);
            AtomicReference<String> baseUrlEntry = new AtomicReference<>(ClientSettings.get().baseUrl);

            SettingsEdits live = new SettingsEdits();
            SettingsEdits deferred = new SettingsEdits();
            live.track(gravityEntry::get, value -> {
                WaveCloth.Settings cloth = ClientSettings.get().cloth;
                ClientSettings.get().cloth = new WaveCloth.Settings(
                        cloth.movement(), cloth.mesh(), cloth.wind(), value,
                        cloth.heightMultiplier(), cloth.straveMultiplier(), cloth.computeGravityVector()).clamped();
            });
            deferred.track(localOnlyEntry::get, value -> ClientSettings.get().localOnly = value);
            deferred.track(baseUrlEntry::get, value -> ClientSettings.get().baseUrl = value);

            // Simulate toggling Offline off, editing URL, and dragging a physics slider while screen ticks.
            gravityEntry.set(12);
            localOnlyEntry.set(false);
            baseUrlEntry.set("https://other.example");
            live.apply();

            assertEquals(12, ClientSettings.get().cloth.gravity());
            assertTrue(ClientSettings.get().localOnly);
            assertEquals("https://capes.example", ClientSettings.get().baseUrl);

            // Discard reloads from disk without ever calling deferred.apply() or writing disk.
            ClientSettings.load(config);
            assertTrue(ClientSettings.get().localOnly);
            assertEquals("https://capes.example", ClientSettings.get().baseUrl);
            assertEquals(WaveCloth.Settings.defaults().gravity(), ClientSettings.get().cloth.gravity());
            assertEquals(savedJson, Files.readString(config));
            assertEquals(savedTime, Files.getLastModifiedTime(config));
        } finally {
            ClientSettings.load(backup);
        }
    }

    @Test void externalGoOnlinePreservedWhenDeferredEditsSave() {
        AtomicBoolean localOnlyEntry = new AtomicBoolean(true);
        AtomicReference<String> baseUrlEntry = new AtomicReference<>("https://capes.example");

        AtomicBoolean localOnlySetting = new AtomicBoolean(true);
        AtomicReference<String> baseUrlSetting = new AtomicReference<>("https://capes.example");

        SettingsEdits deferred = new SettingsEdits();
        deferred.track(localOnlyEntry::get, localOnlySetting::set);
        deferred.track(baseUrlEntry::get, baseUrlSetting::set);

        // User opens Browse and clicks Go online while settings screen exists as a parent.
        localOnlySetting.set(false);
        // User edits baseUrl in settings without touching localOnly, then saves.
        baseUrlEntry.set("https://updated.example");
        deferred.apply();

        assertFalse(localOnlySetting.get());
        assertEquals("https://updated.example", baseUrlSetting.get());
    }
}
