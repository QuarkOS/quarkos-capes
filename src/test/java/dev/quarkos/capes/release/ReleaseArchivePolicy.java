package dev.quarkos.capes.release;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Verifies release jars for release-mode enforcement, service URL policy, bundled notices,
 * and absence of harness/automation/developer-catalog classes and bytecode references.
 * {@code gradle/release.gradle.kts} loads this class so unit tests and Gradle checks cannot drift.
 */
public final class ReleaseArchivePolicy {
    public static final List<String> REQUIRED_NOTICES = List.of(
            "NOTICE",
            "Apache-2.0.txt",
            "Cloth-Config-LGPL-3.0.md",
            "GPL-3.0.txt",
            "OkHttp-PublicSuffix-NOTICE.txt",
            "MPL-2.0.txt"
    );

    public static final List<String> BANNED_HARNESS_MARKERS = List.of(
            "dev/quarkos/capes/client/harness/",
            "StoreCapture",
            "ProdSmoke",
            "HarnessAuth"
    );

    private ReleaseArchivePolicy() {
    }

    public static void verify(
            File archive,
            String expectedService,
            boolean localAllowed,
            boolean releaseBuild,
            boolean devCatalog,
            List<String> bannedCatalog
    ) throws IOException {
        if (!releaseBuild) {
            throw new IllegalStateException(
                    "verifyReleaseJar requires a release build (-Prelease=true or releaseAll)");
        }
        try (ZipFile zip = new ZipFile(archive)) {
            ZipEntry serviceEntry = zip.getEntry("quarkos_capes-service.properties");
            if (serviceEntry == null) {
                throw new IllegalStateException("Missing service default in " + archive.getName());
            }
            Properties properties = new Properties();
            try (InputStreamReader reader = new InputStreamReader(zip.getInputStream(serviceEntry), StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            String actualService = properties.getProperty("serviceUrl", "");
            if (!actualService.equals(expectedService)) {
                throw new IllegalStateException("Stale service default in " + archive.getName() + ": " + actualService);
            }
            ReleaseServicePolicy.validate(actualService, localAllowed);
            for (String notice : REQUIRED_NOTICES) {
                if (zip.getEntry("META-INF/licenses/" + notice) == null) {
                    throw new IllegalStateException("Missing " + notice + " in " + archive.getName());
                }
            }
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                String data;
                try (var input = zip.getInputStream(entry)) {
                    data = new String(input.readAllBytes(), StandardCharsets.ISO_8859_1);
                }
                for (String marker : BANNED_HARNESS_MARKERS) {
                    if (name.contains(marker) || data.contains(marker)) {
                        throw new IllegalStateException(
                                "Harness or automation reference (" + marker + ") found in " + archive.getName() + ": " + name);
                    }
                }
                if (!devCatalog) {
                    for (String banned : bannedCatalog) {
                        if (name.contains(banned) || data.contains(banned)) {
                            throw new IllegalStateException(
                                    "Developer catalog found in " + archive.getName() + ": " + name);
                        }
                    }
                    if (data.contains("text.quarkos_capes.laby.")) {
                        throw new IllegalStateException(
                                "Developer catalog found in " + archive.getName() + ": " + name);
                    }
                }
            }
        }
    }
}
