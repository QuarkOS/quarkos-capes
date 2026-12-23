package dev.quarkos.capes.release;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseServicePolicyTest {
    @Test void releaseBuildDetectionMatchesGradleRules() {
        assertTrue(ReleaseServicePolicy.isReleaseBuild("true", List.of()));
        assertTrue(ReleaseServicePolicy.isReleaseBuild("false", List.of("releaseAll")));
        assertTrue(ReleaseServicePolicy.isReleaseBuild(null, List.of(":releaseAll")));
        assertFalse(ReleaseServicePolicy.isReleaseBuild(null, List.of(":1.21.11:test")));
        assertFalse(ReleaseServicePolicy.isReleaseBuild("false", List.of(":1.21.11:runClient", ":1.21.11:build")));
    }

    @Test void writeServiceDefaultEnforcesReleaseBuildAndAllowLocalGating() {
        // Release build without allowLocalService rejects local/documentation URLs and public HTTP, accepts public HTTPS.
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseServicePolicy.validateWriteServiceDefault("http://127.0.0.1:8787", true, false));
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseServicePolicy.validateWriteServiceDefault("https://capes.example.com", true, false));
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseServicePolicy.validateWriteServiceDefault("http://capes.quarkos.dev", true, false));
        assertDoesNotThrow(
                () -> ReleaseServicePolicy.validateWriteServiceDefault("https://capes.quarkos.dev", true, false));

        // Release build with explicit allowLocalService=true allows local URLs, still rejects public HTTP & malformed URLs.
        assertDoesNotThrow(
                () -> ReleaseServicePolicy.validateWriteServiceDefault("http://127.0.0.1:8787", true, true));
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseServicePolicy.validateWriteServiceDefault("http://capes.quarkos.dev", true, true));
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseServicePolicy.validateWriteServiceDefault("ftp://capes.quarkos.dev", true, true));

        // Non-release developer builds allow local URLs even when allowLocalService=false, still reject public HTTP.
        assertDoesNotThrow(
                () -> ReleaseServicePolicy.validateWriteServiceDefault("http://127.0.0.1:8787", false, false));
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseServicePolicy.validateWriteServiceDefault("http://capes.quarkos.dev", false, false));
    }
    @Test void localAndDocumentationHostsNeedTheExplicitOverride() {
        for (String blocked : new String[] {
                "http://127.0.0.1:8787",
                "http://127.0.0.1",
                "http://localhost:8787",
                "http://localhost",
                "https://api.localhost/capes",
                "http://[::1]:8787",
                "http://0.0.0.0:8787",
                "http://2130706433",
                "http://0x7f000001",
                "http://example.org/quarkos-capes",
                "https://capes.example.com",
                "http://capes.test",
                "http://capes.invalid",
                "http://printer.local",
                "http://10.0.08.1"
        }) {
            assertThrows(IllegalArgumentException.class, () -> ReleaseServicePolicy.validate(blocked, false), blocked);
            assertDoesNotThrow(() -> ReleaseServicePolicy.validate(blocked, true), blocked);
        }
    }

    @Test void aPublicHttpsOriginIsAcceptedWithoutTheOverride() {
        assertDoesNotThrow(() -> ReleaseServicePolicy.validate("https://capes.quarkos.dev", false));
        assertDoesNotThrow(() -> ReleaseServicePolicy.validate("https://capes.quarkos.dev:443/v1", false));
    }

    @Test void publicHttpOriginsAreRejectedEvenWhenLocalIsAllowed() {
        for (String blocked : new String[] {
                "http://capes.quarkos.dev",
                "http://capes.quarkos.dev:80/v1"
        }) {
            assertThrows(IllegalArgumentException.class, () -> ReleaseServicePolicy.validate(blocked, false), blocked);
            assertThrows(IllegalArgumentException.class, () -> ReleaseServicePolicy.validate(blocked, true), blocked);
        }
    }

    @Test void malformedUrlsAreRejectedEvenWhenLocalIsAllowed() {
        for (String blocked : new String[] {
                "",
                "capes.quarkos.dev",
                "ftp://capes.quarkos.dev",
                "https://user:pass@capes.quarkos.dev",
                "https://capes.quarkos.dev/capes?q=1",
                "https://capes.quarkos.dev/capes#top",
                "http://capes.quarkos.dev:0"
        }) {
            assertThrows(IllegalArgumentException.class, () -> ReleaseServicePolicy.validate(blocked, true), blocked);
        }
    }
}
