package dev.quarkos.capes.client.net;

import dev.quarkos.capes.client.harness.HarnessAuth;
import dev.quarkos.capes.client.local.ClientSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises live HTTP entry points in CapeHttp, SiteApi, and LabyGallery under default
 * offline settings via CapeHttp's package-private OkHttp interceptor hook.
 */
class RuntimeOfflinePrivacyTest {
    private static final UUID PLAYER_ID = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String LABY_HASH = "0123456789abcdef0123456789abcdef";

    @TempDir
    Path tempDir;

    private List<String> intercepted;
    private String previousHarnessProperty;

    @BeforeEach
    void setUp() {
        previousHarnessProperty = System.getProperty("quarkos_capes.harness");
        System.clearProperty("quarkos_capes.harness");
        ClientSettings.load(tempDir.resolve("missing.json"));
        CapeHttp.sent = 0;
        intercepted = new CopyOnWriteArrayList<>();
        CapeHttp.setTestInterceptor(chain -> {
            String request = chain.request().method() + " " + chain.request().url();
            intercepted.add(request);
            throw new IOException("Blocked outbound HTTP attempt in offline test: " + request);
        });
    }

    @AfterEach
    void tearDown() {
        CapeHttp.setTestInterceptor(null);
        ClientSettings.load(tempDir.resolve("reset.json"));
        CapeHttp.retryService();
        if (previousHarnessProperty == null) {
            System.clearProperty("quarkos_capes.harness");
        } else {
            System.setProperty("quarkos_capes.harness", previousHarnessProperty);
        }
    }

    @Test
    void defaultOfflineSettingsBlockEveryLiveNetworkEntryPoint() throws Exception {
        ClientSettings defaults = ClientSettings.get();
        assertTrue(defaults.localOnly, "default ClientSettings must start in offline mode");
        String base = defaults.baseUrl.replaceAll("/+$", "");

        // 1. CapeHttp.checkService
        CapeHttp.checkService();

        // 2. CapeHttp.siteExchange
        CatalogClient.Failure siteFailure = assertThrows(CatalogClient.Failure.class,
                () -> CapeHttp.siteExchange("GET", base + "/v1/catalog", null, null, null));
        assertEquals("offline", siteFailure.key);

        // 3. CapeHttp.siteImage
        CatalogClient.Failure imageFailure = assertThrows(CatalogClient.Failure.class,
                () -> CapeHttp.siteImage(base, base + "/v1/capes/" + PLAYER_ID + "/asset"));
        assertEquals("offline", imageFailure.key);

        // 4. CapeHttp.labyExchange
        LabySource.Hit hit = CapeHttp.labyExchange(LabyGallery.SEARCH + "?order=most_used&size=20&offset=0");
        assertEquals(0, hit.status());
        assertEquals(0, hit.body().length);

        // 5. CapeHttp.gallery
        AtomicBoolean galleryOk = new AtomicBoolean();
        AtomicReference<String> galleryFail = new AtomicReference<>();
        CapeHttp.gallery("cape", "flat", 12, "", page -> galleryOk.set(true), galleryFail::set);
        assertFalse(galleryOk.get());
        assertNotNull(galleryFail.get());

        // 6. CapeHttp.open
        AtomicBoolean openOk = new AtomicBoolean();
        AtomicReference<String> openFail = new AtomicReference<>();
        CapeHttp.open("gallery-id", opened -> openOk.set(true), openFail::set);
        assertFalse(openOk.get());
        assertNotNull(openFail.get());

        // 7. CapeHttp.publish
        AtomicReference<String> publishStatus = new AtomicReference<>();
        CapeHttp.publish(publishStatus::set);
        assertNotNull(publishStatus.get());

        // 8. CapeHttp.unpublish
        AtomicReference<String> unpublishStatus = new AtomicReference<>();
        CapeHttp.unpublish(unpublishStatus::set);
        assertNotNull(unpublishStatus.get());

        // 9. CapeHttp.report
        AtomicReference<String> reportStatus = new AtomicReference<>();
        CapeHttp.report("gallery-id", reportStatus::set);
        assertNotNull(reportStatus.get());

        // 10. SiteApi.work
        AtomicBoolean workExecuted = new AtomicBoolean();
        AtomicBoolean workOk = new AtomicBoolean();
        AtomicReference<String> workFail = new AtomicReference<>();
        SiteApi.work(() -> {
            workExecuted.set(true);
            return CapeHttp.siteExchange("GET", base + "/v1/catalog", null, null, null);
        }, ok -> workOk.set(true), workFail::set);
        assertFalse(workExecuted.get());
        assertFalse(workOk.get());
        assertNotNull(workFail.get());

        // 11. SiteApi.image
        CatalogClient.Item siteItem = new CatalogClient.Item(
                "ours", "cape-1", "cape", "Cape", "Author", "flat",
                false, 1, 64, 32, new int[] {100},
                base + "/v1/capes/" + PLAYER_ID + "/asset", "", null, false);
        AtomicBoolean siteImageOk = new AtomicBoolean();
        AtomicReference<String> siteImageFail = new AtomicReference<>();
        SiteApi.image(siteItem, png -> siteImageOk.set(true), siteImageFail::set);
        assertFalse(siteImageOk.get());
        assertNotNull(siteImageFail.get());

        // 12. LabyGallery.page
        CatalogClient.Query query = new CatalogClient.Query(
                LabyGallery.SOURCE, "cloak", "star", "popular", "flat", "", "", 20);
        AtomicBoolean labyPageOk = new AtomicBoolean();
        AtomicReference<String> labyPageFail = new AtomicReference<>();
        LabyGallery.page(query, page -> labyPageOk.set(true), labyPageFail::set);
        assertFalse(labyPageOk.get());
        assertNotNull(labyPageFail.get());

        // 13. LabyGallery.image
        CatalogClient.Item labyItem = new CatalogClient.Item(
                LabyGallery.SOURCE, "cloak:" + LABY_HASH, "cloak", "Cloak", "", "flat",
                false, 1, 64, 32, new int[] {100},
                LabyGallery.TEXTURE + LABY_HASH + ".png", "", null, false);
        AtomicBoolean labyImageOk = new AtomicBoolean();
        AtomicReference<String> labyImageFail = new AtomicReference<>();
        LabyGallery.image(labyItem, png -> labyImageOk.set(true), labyImageFail::set);
        assertFalse(labyImageOk.get());
        assertNotNull(labyImageFail.get());

        drainWorkerPools();

        assertEquals(0, CapeHttp.sent, "CapeHttp.sent must remain 0 in offline mode");
        assertTrue(intercepted.isEmpty(), "Mock transport must receive 0 calls, but saw: " + intercepted);
    }

    @Test
    void loginRejectsDevAndInvalidTokensWhenHarnessModeIsOff() throws Exception {
        ClientSettings settings = ClientSettings.get();
        settings.localOnly = false;
        settings.baseUrl = "https://api.emilioschwaiger.com";
        System.setProperty("quarkos_capes.harness", "false");

        String devToken = HarnessAuth.bearer(HarnessAuth.offlineUuid("CapeA"), "0123456789abcdef");
        assertTrue(devToken.startsWith("dev1."));

        assertFalse(CapeHttp.login("CapeA", PLAYER_ID, devToken));
        assertFalse(CapeHttp.login("CapeA", PLAYER_ID, null));
        assertFalse(CapeHttp.login("CapeA", PLAYER_ID, ""));
        assertFalse(CapeHttp.login("CapeA", PLAYER_ID, "0"));

        assertEquals(0, CapeHttp.sent, "Rejected tokens must never send outbound HTTP requests");
        assertTrue(intercepted.isEmpty(), "Mock transport must receive 0 calls for rejected tokens: " + intercepted);
    }

    @Test
    void loginStaysOfflineWhenLocalOnlyIsEnabledEvenWithRealToken() throws Exception {
        ClientSettings settings = ClientSettings.get();
        assertTrue(settings.localOnly);

        assertFalse(CapeHttp.login("CapeA", PLAYER_ID, "real-mojang-access-token"));
        assertEquals(0, CapeHttp.sent);
        assertTrue(intercepted.isEmpty(), "Offline login must not reach transport: " + intercepted);
    }

    @Test
    void loginReachesTransportOnlyForRealSessionTokenWhenOnlineAndNeverSendsDevAuthorization() {
        ClientSettings settings = ClientSettings.get();
        settings.localOnly = false;
        settings.baseUrl = "https://api.emilioschwaiger.com";
        System.setProperty("quarkos_capes.harness", "false");

        List<String> authHeaders = new CopyOnWriteArrayList<>();
        CapeHttp.setTestInterceptor(chain -> {
            String request = chain.request().method() + " " + chain.request().url();
            intercepted.add(request);
            String auth = chain.request().header("Authorization");
            if (auth != null) {
                authHeaders.add(auth);
            }
            throw new IOException("Intercepted online login probe: " + request);
        });

        assertThrows(CatalogClient.Failure.class,
                () -> CapeHttp.login("CapeA", PLAYER_ID, "real-mojang-access-token"));
        assertFalse(intercepted.isEmpty(), "Online login with a real session token should reach transport");
        assertTrue(authHeaders.stream().noneMatch(header -> header.contains("dev1.")),
                "Production login must never send a dev1. Authorization header: " + authHeaders);
    }

    private static void drainWorkerPools() throws InterruptedException {
        CountDownLatch execLatch = new CountDownLatch(1);
        assertTrue(CapeHttp.execute(execLatch::countDown));
        assertTrue(execLatch.await(5, TimeUnit.SECONDS), "Timed out draining CapeHttp service pool");

        CountDownLatch downloadLatch = new CountDownLatch(2);
        assertTrue(CapeHttp.download(downloadLatch::countDown));
        assertTrue(CapeHttp.download(downloadLatch::countDown));
        assertTrue(downloadLatch.await(5, TimeUnit.SECONDS), "Timed out draining CapeHttp download pool");
    }
}
