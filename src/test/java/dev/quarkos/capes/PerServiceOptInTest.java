package dev.quarkos.capes;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.net.CapeHttp;
import dev.quarkos.capes.client.net.CatalogClient;
import dev.quarkos.capes.client.net.LabyGallery;
import dev.quarkos.capes.client.net.LabySource;
import dev.quarkos.capes.client.net.SiteApi;
import dev.quarkos.capes.client.screen.CapeBoard;
import dev.quarkos.capes.sim.JsonValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PerServiceOptInTest {
    @AfterEach
    void resetSettings() throws Exception {
        Path missing = Files.createTempDirectory("quarkos-reset").resolve("missing.json");
        ClientSettings.load(missing);
    }

    @Test
    void freshInstallDefaultsKeepAllOutboundServicesAndShowOthersOff() throws Exception {
        ClientSettings fresh = new ClientSettings();
        assertTrue(fresh.localOnly);
        assertFalse(fresh.showOthers);
        assertFalse(fresh.enableCapeService);
        assertFalse(fresh.enableOptifine);
        assertFalse(fresh.enableLabyMod);
        assertFalse(fresh.enableMinecraftCapesMod);
        assertFalse(fresh.enableCosmetica);
        assertFalse(fresh.enableCloaksPlus);
        assertFalse(fresh.capeServiceEnabled());
        assertFalse(fresh.labyModEnabled());

        Path missing = Files.createTempDirectory("quarkos-fresh").resolve("missing.json");
        ClientSettings.load(missing);
        ClientSettings loaded = ClientSettings.get();
        assertTrue(loaded.localOnly);
        assertFalse(loaded.showOthers);
        assertFalse(loaded.enableCapeService);
        assertFalse(loaded.enableLabyMod);
    }

    @Test
    void legacyOnlineConfigMigratesEnableCapeServiceAndPreservesShowOthers() throws Exception {
        Path dir = Files.createTempDirectory("quarkos-migration");

        Path legacyOnlineShowOthersTrue = dir.resolve("legacy-online-true.json");
        Files.writeString(legacyOnlineShowOthersTrue, "{\"localOnly\":false,\"showOthers\":true}");
        ClientSettings.load(legacyOnlineShowOthersTrue);
        assertFalse(ClientSettings.get().localOnly);
        assertTrue(ClientSettings.get().enableCapeService);
        assertTrue(ClientSettings.get().showOthers);
        assertTrue(ClientSettings.get().capeServiceEnabled());

        Path legacyOnlineShowOthersFalse = dir.resolve("legacy-online-false.json");
        Files.writeString(legacyOnlineShowOthersFalse, "{\"localOnly\":false,\"showOthers\":false}");
        ClientSettings.load(legacyOnlineShowOthersFalse);
        assertFalse(ClientSettings.get().localOnly);
        assertTrue(ClientSettings.get().enableCapeService);
        assertFalse(ClientSettings.get().showOthers);

        Path legacyOnlineMissingShowOthers = dir.resolve("legacy-online-missing-show.json");
        Files.writeString(legacyOnlineMissingShowOthers, "{\"localOnly\":false}");
        ClientSettings.load(legacyOnlineMissingShowOthers);
        assertFalse(ClientSettings.get().localOnly);
        assertTrue(ClientSettings.get().enableCapeService);
        assertFalse(ClientSettings.get().showOthers);

        Path legacyOffline = dir.resolve("legacy-offline.json");
        Files.writeString(legacyOffline, "{\"localOnly\":true}");
        ClientSettings.load(legacyOffline);
        assertTrue(ClientSettings.get().localOnly);
        assertFalse(ClientSettings.get().enableCapeService);
        assertFalse(ClientSettings.get().showOthers);

        Path explicitServiceOff = dir.resolve("explicit-service-off.json");
        Files.writeString(explicitServiceOff, "{\"localOnly\":false,\"enableCapeService\":false,\"showOthers\":true,\"enableOptifine\":true}");
        ClientSettings.load(explicitServiceOff);
        assertFalse(ClientSettings.get().localOnly);
        assertFalse(ClientSettings.get().enableCapeService);
        assertTrue(ClientSettings.get().showOthers);
        assertTrue(ClientSettings.get().enableOptifine);
        assertFalse(ClientSettings.get().capeServiceEnabled());
    }

    @Test
    void enableCapeServicePersistsAndBoardTogglesIt() throws Exception {
        Path file = Files.createTempDirectory("quarkos-persist").resolve("quarkos_capes.json");
        CapeBoard.localOnly(false);
        CapeBoard.capeService(true);
        CapeBoard.showOthers(true);
        assertTrue(ClientSettings.get().enableCapeService);
        assertTrue(ClientSettings.get().capeServiceEnabled());
        ClientSettings.get().save(file);

        String raw = Files.readString(file);
        assertTrue(raw.contains("\"enableCapeService\":true"));
        assertTrue(raw.contains("\"showOthers\":true"));

        CapeBoard.capeService(false);
        assertFalse(ClientSettings.get().enableCapeService);
        ClientSettings.load(file);
        assertTrue(ClientSettings.get().enableCapeService);
        assertTrue(ClientSettings.get().showOthers);
    }

    @Test
    void labyGalleryAndExchangeSendZeroRequestsWhenEnableLabyModIsOff() throws Exception {
        ClientSettings settings = ClientSettings.get();
        settings.localOnly = false;
        settings.enableLabyMod = false;
        settings.enableCapeService = true;

        int before = CapeHttp.sent;
        AtomicReference<String> pageError = new AtomicReference<>();
        AtomicBoolean pageOk = new AtomicBoolean();
        LabyGallery.page(new CatalogClient.Query(LabyGallery.SOURCE, "", "", "popular", "", "", "", 20),
                page -> pageOk.set(true), pageError::set);
        assertFalse(pageOk.get());
        assertNotNull(pageError.get());

        CatalogClient.Item cloak = new CatalogClient.Item(
                LabyGallery.SOURCE, "cloak:a0c8e54d8f03aaa9f1ba58190b75ef4a", "cloak", "Test", "",
                "flat", false, 1, 64, 32, new int[] {100},
                LabyGallery.TEXTURE + "a0c8e54d8f03aaa9f1ba58190b75ef4a.png", "", null, false);
        AtomicReference<String> imageError = new AtomicReference<>();
        AtomicBoolean imageOk = new AtomicBoolean();
        LabyGallery.image(cloak, png -> imageOk.set(true), imageError::set);
        assertFalse(imageOk.get());
        assertNotNull(imageError.get());

        LabySource.Hit hit = CapeHttp.labyExchange(LabyGallery.SEARCH);
        assertEquals(0, hit.status());
        assertEquals(0, hit.body().length);
        assertEquals(before, CapeHttp.sent);
    }

    @Test
    void capeServiceCallsSendZeroRequestsWhenEnableCapeServiceIsOff() {
        ClientSettings settings = ClientSettings.get();
        settings.localOnly = false;
        settings.enableCapeService = false;
        settings.enableLabyMod = true;
        settings.showOthers = true;
        settings.enableOptifine = true;

        int before = CapeHttp.sent;
        assertNull(CapeHttp.serviceIssue());
        CapeHttp.checkService();

        AtomicReference<String> siteError = new AtomicReference<>();
        SiteApi.page(new CatalogClient.Query(CatalogClient.FEATURED, "", "", "popular", "", "", "", 20),
                page -> fail("SiteApi.page must not succeed when enableCapeService is false"),
                siteError::set);
        assertNotNull(siteError.get());

        AtomicReference<String> imageError = new AtomicReference<>();
        CatalogClient.Item item = new CatalogClient.Item(
                "ours", "sample", "cape", "Sample", "", "flat", false, 1, 64, 32,
                new int[] {100}, settings.baseUrl + "/v1/capes/sample/asset", "", null, false);
        SiteApi.image(item, png -> fail("SiteApi.image must not succeed when enableCapeService is false"), imageError::set);
        assertNotNull(imageError.get());

        AtomicReference<String> galleryError = new AtomicReference<>();
        CapeHttp.gallery("", "", 20, "", page -> fail("CapeHttp.gallery must not succeed"), galleryError::set);
        assertNotNull(galleryError.get());

        AtomicReference<String> openError = new AtomicReference<>();
        CapeHttp.open("sample", opened -> fail("CapeHttp.open must not succeed"), openError::set);
        assertNotNull(openError.get());

        AtomicReference<String> publishStatus = new AtomicReference<>();
        CapeHttp.publish(publishStatus::set);
        assertNotNull(publishStatus.get());

        AtomicReference<String> unpublishStatus = new AtomicReference<>();
        CapeHttp.unpublish(unpublishStatus::set);
        assertNotNull(unpublishStatus.get());

        AtomicReference<String> reportStatus = new AtomicReference<>();
        CapeHttp.report("sample", reportStatus::set);
        assertNotNull(reportStatus.get());

        CatalogClient.Failure failure = assertThrows(CatalogClient.Failure.class,
                () -> CapeHttp.siteExchange("GET", settings.baseUrl + "/v1/catalog", null, null, null));
        assertEquals("service_disabled", failure.key);

        assertEquals(before, CapeHttp.sent);
    }

    @Test
    void englishLangFileContainsPerServiceOptInKeys() throws Exception {
        try (var stream = PerServiceOptInTest.class.getResourceAsStream("/assets/quarkos_capes/lang/en_us.json")) {
            assertNotNull(stream);
            Map<String, Object> lang = JsonValues.object(JsonValues.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            for (String key : new String[] {
                    "text.quarkos_capes.toggle.cape_service",
                    "text.quarkos_capes.tooltip.cape_service",
                    "text.quarkos_capes.status.service_disabled",
                    "text.quarkos_capes.site.service_disabled",
                    "text.quarkos_capes.site.labymod_disabled",
                    "text.quarkos_capes.site.labymod_off_title",
                    "text.quarkos_capes.site.service_off_title",
                    "text.quarkos_capes.site.labymod_opt_in_hosts",
                    "text.quarkos_capes.site.service_opt_in_host",
                    "text.quarkos_capes.site.polling_stays_off",
                    "text.quarkos_capes.site.enable_labymod",
                    "text.quarkos_capes.site.enable_service"
            }) {
                assertTrue(lang.get(key) instanceof String s && !s.isBlank(), "missing lang key " + key);
            }
        }
    }
}
