package dev.quarkos.capes.client.net;

import com.sun.net.httpserver.HttpServer;
import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.screen.CapeBoard;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OutboundGuardTest {
    private boolean prevLocalOnly;
    private String prevBaseUrl;
    private boolean prevOptifine;
    private boolean prevLabyMod;
    private boolean prevMinecraftCapes;
    private boolean prevCosmetica;

    @BeforeEach
    void saveSettings() {
        ClientSettings s = ClientSettings.get();
        prevLocalOnly = s.localOnly;
        prevBaseUrl = s.baseUrl;
        prevOptifine = s.enableOptifine;
        prevLabyMod = s.enableLabyMod;
        prevMinecraftCapes = s.enableMinecraftCapesMod;
        prevCosmetica = s.enableCosmetica;

        s.localOnly = true;
        s.baseUrl = CapeCalls.DEFAULT_SERVICE_URL;
        s.enableOptifine = false;
        s.enableLabyMod = false;
        s.enableMinecraftCapesMod = false;
        s.enableCosmetica = false;
    }

    @AfterEach
    void restoreSettings() {
        ClientSettings s = ClientSettings.get();
        s.localOnly = prevLocalOnly;
        s.baseUrl = prevBaseUrl;
        s.enableOptifine = prevOptifine;
        s.enableLabyMod = prevLabyMod;
        s.enableMinecraftCapesMod = prevMinecraftCapes;
        s.enableCosmetica = prevCosmetica;
    }

    @Test
    void localOnlyBlocksExchangeLabyHitAndRedirectHopsWithZeroConnections() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        AtomicInteger targetHits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/ping", ex -> {
                hits.incrementAndGet();
                byte[] ok = "ok".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, ok.length);
                ex.getResponseBody().write(ok);
                ex.close();
            });
            server.createContext("/redirect-go-offline", ex -> {
                hits.incrementAndGet();
                ClientSettings.get().localOnly = true;
                ex.getResponseHeaders().add("Location", "/target");
                ex.sendResponseHeaders(302, -1);
                ex.close();
            });
            server.createContext("/target", ex -> {
                targetHits.incrementAndGet();
                byte[] ok = "reached".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, ok.length);
                ex.getResponseBody().write(ok);
                ex.close();
            });
            server.start();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ClientSettings.get().baseUrl = base;
            ClientSettings.get().localOnly = true;

            int sentBefore = CapeHttp.sent;
            Request req = new Request.Builder().url(base + "/ping").get().build();
            assertThrows(OutboundGuard.OfflineException.class, () -> CapeHttp.exchange(req, false));
            assertThrows(OutboundGuard.OfflineException.class, () -> CapeHttp.exchange(req, true));
            assertThrows(OutboundGuard.OfflineException.class, () -> CapeHttp.labyHit(base + "/ping"));
            assertEquals(0, hits.get());
            assertEquals(sentBefore, CapeHttp.sent);

            // Turn online, hit a 302 whose handler flips localOnly = true before hop 2.
            ClientSettings.get().localOnly = false;
            Request redirectReq = new Request.Builder().url(base + "/redirect-go-offline").get().build();
            assertThrows(OutboundGuard.OfflineException.class, () -> CapeHttp.exchange(redirectReq, false));
            assertEquals(1, hits.get());
            assertEquals(0, targetHits.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void blocksUnallowlistedHostsSchemesCredentialsAndDisabledProviders() throws Exception {
        AtomicInteger evilHits = new AtomicInteger();
        HttpServer allowedServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        HttpServer evilServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            evilServer.createContext("/", ex -> {
                evilHits.incrementAndGet();
                ex.sendResponseHeaders(200, -1);
                ex.close();
            });
            evilServer.start();
            String evilBase = "http://127.0.0.1:" + evilServer.getAddress().getPort();

            allowedServer.createContext("/to-evil", ex -> {
                ex.getResponseHeaders().add("Location", evilBase + "/leak");
                ex.sendResponseHeaders(302, -1);
                ex.close();
            });
            allowedServer.createContext("/to-file", ex -> {
                ex.getResponseHeaders().add("Location", "file:///etc/passwd");
                ex.sendResponseHeaders(302, -1);
                ex.close();
            });
            allowedServer.createContext("/to-disabled-provider", ex -> {
                ex.getResponseHeaders().add("Location", "https://cdn.minecraftcapes.net/cape.png");
                ex.sendResponseHeaders(302, -1);
                ex.close();
            });
            allowedServer.createContext("/to-ok", ex -> {
                ex.getResponseHeaders().add("Location", "/ok");
                ex.sendResponseHeaders(302, -1);
                ex.close();
            });
            allowedServer.createContext("/loop", ex -> {
                ex.getResponseHeaders().add("Location", "/loop");
                ex.sendResponseHeaders(302, -1);
                ex.close();
            });
            allowedServer.createContext("/ok", ex -> {
                byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
                ex.close();
            });
            allowedServer.start();

            String allowedBase = "http://127.0.0.1:" + allowedServer.getAddress().getPort();
            ClientSettings s = ClientSettings.get();
            s.localOnly = false;
            s.baseUrl = allowedBase;

            // Direct requests to unallowlisted host, loopback on another port, disabled provider, or credentials.
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url(evilBase + "/leak").get().build(), false));
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url("https://evil.example/cape.png").get().build(), false));
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url("https://s.optifine.net/capes/Steve.png").get().build(), false));
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.labyHit("file:///etc/passwd"));

            // Credentials and bearer tokens must not leak in rejection messages.
            var credErr = assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder()
                            .url("https://user:secret-pass@evil.example/p?token=xyz")
                            .header("Authorization", "Bearer super-secret-bearer")
                            .get().build(), false));
            assertFalse(credErr.getMessage().contains("secret-pass"));
            assertFalse(credErr.getMessage().contains("super-secret-bearer"));
            assertFalse(credErr.getMessage().contains("xyz"));

            // 302 redirects to evil host, file scheme, or disabled provider are blocked before socket connect.
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url(allowedBase + "/to-evil").get().build(), false));
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url(allowedBase + "/to-file").get().build(), false));
            assertThrows(OutboundGuard.BlockedRequestException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url(allowedBase + "/to-disabled-provider").get().build(), false));
            assertEquals(0, evilHits.get());

            // Allowed same-origin GET redirect succeeds.
            var ok = CapeHttp.exchange(new Request.Builder().url(allowedBase + "/to-ok").get().build(), false);
            assertEquals("ok", ok.text());

            // Redirect loop is capped.
            assertThrows(IOException.class,
                    () -> CapeHttp.exchange(new Request.Builder().url(allowedBase + "/loop").get().build(), false));

            // PRIVATE_HTTP (noRedirects = true) and POST never follow redirects.
            var noRedir = CapeHttp.exchange(new Request.Builder().url(allowedBase + "/to-ok").get().build(), true);
            assertEquals(302, noRedir.status());
            var postNoRedir = CapeHttp.exchange(new Request.Builder().url(allowedBase + "/to-ok")
                    .post(RequestBody.create(null, new byte[0])).build(), false);
            assertEquals(302, postNoRedir.status());
        } finally {
            allowedServer.stop(0);
            evilServer.stop(0);
        }
    }

    @Test
    void stripsAuthorizationHeaderAcrossOrigins() {
        Request authed = new Request.Builder()
                .url("https://api.emilioschwaiger.com/v1/asset")
                .header("Authorization", "Bearer top-secret")
                .get()
                .build();
        Request sameOrigin = CapeHttp.nextRedirectRequest(authed, HttpUrl.get("https://api.emilioschwaiger.com/v1/asset2"));
        assertEquals("Bearer top-secret", sameOrigin.header("Authorization"));

        Request crossOrigin = CapeHttp.nextRedirectRequest(authed, HttpUrl.get("https://texture.laby.net/abc.png"));
        assertNull(crossOrigin.header("Authorization"));
    }

    @Test
    void dynamicAllowlistFollowsConfiguredServiceAndProviderToggles() {
        ClientSettings s = ClientSettings.get();
        s.baseUrl = "https://api.emilioschwaiger.com";

        // Always allowed when online: configured service, Mojang HTTPS, LabyMod HTTPS.
        assertTrue(OutboundGuard.isAllowedOutbound("https://api.emilioschwaiger.com/v1/health", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://sessionserver.mojang.com/session/minecraft/join", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://laby.net/api/v3/search/textures/cloak", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://texture.laby.net/abcd.png", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://dl.labymod.net/capes/uuid", s));

        // Non-HTTPS Mojang/LabyMod or non-default port rejected.
        assertFalse(OutboundGuard.isAllowedOutbound("http://sessionserver.mojang.com/session/minecraft/join", s));
        assertFalse(OutboundGuard.isAllowedOutbound("http://texture.laby.net/abcd.png", s));
        assertFalse(OutboundGuard.isAllowedOutbound("https://texture.laby.net:8443/abcd.png", s));

        // Loopback HTTP only allowed when configured as baseUrl.
        assertFalse(OutboundGuard.isAllowedOutbound("http://127.0.0.1:8787/v1/health", s));
        assertFalse(OutboundGuard.isAllowedOutbound("http://localhost:8787/v1/health", s));
        assertFalse(OutboundGuard.isAllowedOutbound("http://[::1]:8787/v1/health", s));
        for (String loopback : List.of("http://127.0.0.1:8787", "http://localhost:8787", "http://[::1]:8787")) {
            s.baseUrl = loopback;
            assertTrue(OutboundGuard.isAllowedOutbound(loopback + "/v1/health", s), loopback);
        }
        s.baseUrl = "https://api.emilioschwaiger.com";

        // Optional providers: disabled -> blocked; enabled -> allowed (HTTPS only); disabled again -> blocked.
        assertFalse(OutboundGuard.isAllowedOutbound("https://s.optifine.net/capes/Steve.png", s));
        s.enableOptifine = true;
        assertTrue(OutboundGuard.isAllowedOutbound("https://s.optifine.net/capes/Steve.png", s));
        assertFalse(OutboundGuard.isAllowedOutbound("http://s.optifine.net/capes/Steve.png", s));
        s.enableOptifine = false;
        assertFalse(OutboundGuard.isAllowedOutbound("https://s.optifine.net/capes/Steve.png", s));

        assertFalse(OutboundGuard.isAllowedOutbound("https://cdn.minecraftcapes.net/cape.png", s));
        s.enableMinecraftCapesMod = true;
        assertTrue(OutboundGuard.isAllowedOutbound("https://api.minecraftcapes.net/profile/abc", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://cdn.minecraftcapes.net/cape.png", s));
        assertFalse(OutboundGuard.isAllowedOutbound("http://cdn.minecraftcapes.net/cape.png", s));
        s.enableMinecraftCapesMod = false;
        assertFalse(OutboundGuard.isAllowedOutbound("https://cdn.minecraftcapes.net/cape.png", s));

        assertFalse(OutboundGuard.isAllowedOutbound("https://textures.cosmetica.cc/cloak.png", s));
        s.enableCosmetica = true;
        assertTrue(OutboundGuard.isAllowedOutbound("https://api.cosmetica.cc/users/abc/cape", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://textures.cosmetica.cc/cloak.png", s));
        assertTrue(OutboundGuard.isAllowedOutbound("https://cdn.cosmetica.cc/cloak.png", s));
        s.enableCosmetica = false;
        assertFalse(OutboundGuard.isAllowedOutbound("https://textures.cosmetica.cc/cloak.png", s));

        // Removed Cloaks+ host and insecure remote HTTP baseUrl are never allowed.
        assertFalse(OutboundGuard.isAllowedOutbound("http://161.35.130.99/capes/Steve.png", s));
        assertFalse(OutboundGuard.isAllowedOutbound("https://161.35.130.99/capes/Steve.png", s));
        s.baseUrl = "http://service.test";
        assertFalse(OutboundGuard.isAllowedOutbound("http://service.test/v1/health", s));
        s.baseUrl = "https://api.emilioschwaiger.com";
    }

    @Test
    void serviceResponseItemAndSiteImageRejectInvalidTextureUrls() {
        ClientSettings s = ClientSettings.get();
        s.baseUrl = "https://api.emilioschwaiger.com";
        s.localOnly = false;

        assertTrue(ServiceResponse.item(Map.of(
                "id", "cape1", "source", "ours",
                "textureUrl", "https://api.emilioschwaiger.com/v1/gallery/cape1/asset")));
        assertTrue(ServiceResponse.item(Map.of(
                "id", "cloak:1", "source", "labymod",
                "textureUrl", "https://texture.laby.net/a0c8e54d8f03aaa9f1ba58190b75ef4a.png")));

        for (String bad : List.of(
                "",
                "   ",
                "file:///etc/passwd",
                "ftp://texture.laby.net/a.png",
                "http://texture.laby.net/a.png",
                "https://user:pass@texture.laby.net/a.png",
                "https://user:pass@api.emilioschwaiger.com/v1/asset",
                "https://evil.example/cape.png",
                "https://cdn.minecraftcapes.net/cape.png",
                "not a url"
        )) {
            assertFalse(ServiceResponse.item(Map.of("id", "x", "source", "ours", "textureUrl", bad)), bad);
            var err = assertThrows(CatalogClient.Failure.class,
                    () -> CapeHttp.siteImage(s.baseUrl, bad), bad);
            assertEquals("image_error", err.key);
        }
    }

    @Test
    void providerDocsRejectsInvalidAndUnallowlistedUrls() {
        // Valid provider URLs
        var mc = ProviderDocs.read("minecraftcapes", "{\"cape_url\":\"https://cdn.minecraftcapes.net/abc.png\"}");
        assertNotNull(mc);
        assertEquals("https://cdn.minecraftcapes.net/abc.png", mc.url());

        var cos = ProviderDocs.read("cosmetica", "{\"cloak\":{\"texture\":\"https://textures.cosmetica.cc/abc.png\",\"frames\":2}}");
        assertNotNull(cos);
        assertEquals("https://textures.cosmetica.cc/abc.png", cos.url());
        assertTrue(cos.animated());
        assertEquals(2, cos.frames());

        // Invalid / unallowlisted URLs for minecraftcapes
        for (String bad : List.of(
                "",
                "   ",
                "http://cdn.minecraftcapes.net/abc.png",
                "file:///etc/passwd",
                "https://user:pass@cdn.minecraftcapes.net/abc.png",
                "https://evil.example/abc.png",
                "https://textures.cosmetica.cc/abc.png"
        )) {
            assertNull(ProviderDocs.read("minecraftcapes", "{\"cape_url\":\"" + bad + "\"}"), bad);
        }

        // Invalid / unallowlisted URLs for cosmetica
        for (String bad : List.of(
                "",
                "   ",
                "http://textures.cosmetica.cc/abc.png",
                "file:///etc/passwd",
                "https://user:pass@textures.cosmetica.cc/abc.png",
                "https://evil.example/abc.png",
                "https://cdn.minecraftcapes.net/abc.png"
        )) {
            assertNull(ProviderDocs.read("cosmetica", "{\"cloak\":{\"texture\":\"" + bad + "\"}}"), bad);
        }
    }

    @Test
    void togglingLocalOnlyCancelsActiveCallsOnBothClients() throws Exception {
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService serverPool = Executors.newFixedThreadPool(2);
        ExecutorService clientPool = Executors.newFixedThreadPool(2);
        try {
            server.setExecutor(serverPool);
            server.createContext("/hang", ex -> {
                entered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                try {
                    byte[] body = "late".getBytes(StandardCharsets.UTF_8);
                    ex.sendResponseHeaders(200, body.length);
                    ex.getResponseBody().write(body);
                } catch (IOException ignored) {
                } finally {
                    ex.close();
                }
            });
            server.start();

            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ClientSettings.get().baseUrl = base;
            ClientSettings.get().localOnly = false;

            Request publicReq = new Request.Builder().url(base + "/hang?client=http").get().build();
            Request privateReq = new Request.Builder().url(base + "/hang?client=private").get().build();

            Future<IOException> httpCall = clientPool.submit(() -> {
                try {
                    CapeHttp.exchange(publicReq, false);
                    return null;
                } catch (IOException e) {
                    return e;
                }
            });
            Future<IOException> privateCall = clientPool.submit(() -> {
                try {
                    CapeHttp.exchange(privateReq, true);
                    return null;
                } catch (IOException e) {
                    return e;
                }
            });

            assertTrue(entered.await(5, TimeUnit.SECONDS), "Both OkHttp calls should reach the local server");
            CapeBoard.localOnly(true);

            IOException httpErr = httpCall.get(3, TimeUnit.SECONDS);
            IOException privateErr = privateCall.get(3, TimeUnit.SECONDS);
            assertNotNull(httpErr, "HTTP client call should be canceled");
            assertNotNull(privateErr, "PRIVATE_HTTP client call should be canceled");
            assertTrue(ClientSettings.get().localOnly);
        } finally {
            release.countDown();
            server.stop(0);
            serverPool.shutdownNow();
            clientPool.shutdownNow();
        }
    }
}
