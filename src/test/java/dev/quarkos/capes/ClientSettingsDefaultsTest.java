package dev.quarkos.capes;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.net.CapeCalls;
import dev.quarkos.capes.sim.JsonValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies privacy-safe ClientSettings defaults across fresh instances, missing files,
 * corrupt files, and serialized JSON.
 */
class ClientSettingsDefaultsTest {
    @TempDir
    Path tempDir;

    @AfterEach
    void resetSettings() {
        ClientSettings.load(tempDir.resolve("reset.json"));
    }

    @Test
    void freshInstanceDefaultsToOfflineWithAllOptionalProvidersDisabled() {
        assertPrivacyDefaults(new ClientSettings());
    }

    @Test
    void missingConfigFileResetsToPrivacyDefaults() {
        enableEverythingOnCurrent();
        ClientSettings.load(tempDir.resolve("does-not-exist.json"));
        assertPrivacyDefaults(ClientSettings.get());
    }

    @Test
    void corruptConfigFilesFallBackToPrivacyDefaults() throws Exception {
        String[] corruptPayloads = new String[] {
                "",
                "{not valid json",
                "[]",
                "\"plain string\"",
                "{\"localOnly\": \"false\", \"enableOptifine\": 1, \"enableLabyMod\": \"true\"}"
        };
        for (int i = 0; i < corruptPayloads.length; i++) {
            enableEverythingOnCurrent();
            Path file = tempDir.resolve("corrupt-" + i + ".json");
            Files.writeString(file, corruptPayloads[i]);
            ClientSettings.load(file);
            assertPrivacyDefaults(ClientSettings.get());
        }
    }

    @Test
    void serializedDefaultJsonPreservesOfflineAndDisabledProviders() throws Exception {
        ClientSettings fresh = new ClientSettings();
        Map<String, Object> root = JsonValues.object(JsonValues.parse(fresh.json()));

        assertEquals(Boolean.TRUE, root.get("localOnly"));
        assertEquals(Boolean.FALSE, root.get("enableOptifine"));
        assertEquals(Boolean.FALSE, root.get("enableLabyMod"));
        assertEquals(Boolean.FALSE, root.get("enableMinecraftCapesMod"));
        assertEquals(Boolean.FALSE, root.get("enableCosmetica"));
        assertEquals(Boolean.FALSE, root.get("enableCloaksPlus"));

        Path file = tempDir.resolve("defaults.json");
        fresh.save(file);
        enableEverythingOnCurrent();
        ClientSettings.load(file);
        assertPrivacyDefaults(ClientSettings.get());
    }

    private static void enableEverythingOnCurrent() {
        ClientSettings current = ClientSettings.get();
        current.localOnly = false;
        current.enableOptifine = true;
        current.enableLabyMod = true;
        current.enableMinecraftCapesMod = true;
        current.enableCosmetica = true;
        current.enableCloaksPlus = true;
    }

    private static void assertPrivacyDefaults(ClientSettings settings) {
        assertTrue(settings.localOnly, "localOnly must default to true");
        assertFalse(settings.enableOptifine, "enableOptifine must default to false");
        assertFalse(settings.enableLabyMod, "enableLabyMod must default to false");
        assertFalse(settings.enableMinecraftCapesMod, "enableMinecraftCapesMod must default to false");
        assertFalse(settings.enableCosmetica, "enableCosmetica must default to false");
        assertFalse(settings.enableCloaksPlus, "enableCloaksPlus must default to false");
        for (String provider : CapeCalls.PROVIDERS) {
            assertFalse(settings.providerEnabled(provider), "provider must default to disabled: " + provider);
        }
    }
}
