package dev.quarkos.capes.client.net;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CapeHttpSessionTest {
    @Test void cachedBearerMatchesOnlySameBasePlayerAndUnexpired() {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        String base = "https://api.emilioschwaiger.com";
        var session = new CapeHttp.CachedSession("tok_123", base, alice, 10_000L);

        assertEquals("tok_123", CapeHttp.validBearer(session, base, alice, 9_999L));
        assertNull(CapeHttp.validBearer(session, base, alice, 10_000L));
        assertNull(CapeHttp.validBearer(session, base, alice, 15_000L));
        assertNull(CapeHttp.validBearer(session, base, bob, 5_000L));
        assertNull(CapeHttp.validBearer(session, "https://other.example.com", alice, 5_000L));
        assertNull(CapeHttp.validBearer(null, base, alice, 5_000L));
        assertNull(CapeHttp.validBearer(new CapeHttp.CachedSession(null, base, alice, 10_000L), base, alice, 5_000L));
    }

    @Test void serviceUrlHostExtractsHostAndExplicitPort() {
        assertEquals("api.emilioschwaiger.com", ServiceUrl.host("https://api.emilioschwaiger.com"));
        assertEquals("api.emilioschwaiger.com", ServiceUrl.host("https://api.emilioschwaiger.com/"));
        assertEquals("capes.example.com:8443", ServiceUrl.host("https://capes.example.com:8443/v1"));
        assertEquals("127.0.0.1:8787", ServiceUrl.host("http://127.0.0.1:8787"));
        assertEquals("", ServiceUrl.host(null));
        assertEquals("", ServiceUrl.host(""));
        assertEquals("", ServiceUrl.host("not a url"));
    }
}
