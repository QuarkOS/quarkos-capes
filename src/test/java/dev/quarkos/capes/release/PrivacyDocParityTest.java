package dev.quarkos.capes.release;

import dev.quarkos.capes.client.net.NetworkHosts;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ensures every external host in {@link NetworkHosts} and every shipped networking source file
 * under {@code client/net/} is documented in {@code docs/PRIVACY.md}, and that no shipped
 * networking class hardcodes external host URLs outside {@link NetworkHosts}.
 */
class PrivacyDocParityTest {
    /** Dev-only networking classes stripped from release jars. */
    private static final Set<String> DEV_ONLY_NET_FILES = Set.of(
            "LabyBrowse.java",
            "LabyCatalog.java"
    );

    /** Non-endpoint project URL embedded in the HTTP User-Agent header. */
    private static final Set<String> ALLOWED_NON_ENDPOINT_URLS = Set.of(
            "https://github.com/QuarkOS/quarkos-capes"
    );

    private static final Pattern STRING_LITERAL_URL = Pattern.compile("\"([^\"]*https?://[^\"\\s]+[^\"]*)\"");
    private static final Pattern URL_TOKEN = Pattern.compile("https?://[^\"\\s)]+");

    @Test
    void everyManifestHostIsDocumentedInPrivacyDoc() throws IOException {
        Path root = repoRoot();
        String privacy = Files.readString(root.resolve("docs/PRIVACY.md"), StandardCharsets.UTF_8);

        List<String> missing = new ArrayList<>();
        for (String host : NetworkHosts.HOSTS) {
            if (!privacy.contains(host)) {
                missing.add(host);
            }
        }
        assertTrue(missing.isEmpty(),
                "Undocumented network host(s) in docs/PRIVACY.md (from NetworkHosts.HOSTS): " + missing);
    }

    @Test
    void everyShippedNetworkingFileIsDocumentedInPrivacyDoc() throws IOException {
        Path root = repoRoot();
        String privacy = Files.readString(root.resolve("docs/PRIVACY.md"), StandardCharsets.UTF_8);
        Path netDir = root.resolve("src/main/java/dev/quarkos/capes/client/net");

        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.list(netDir)) {
            List<Path> javaFiles = files
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
            assertTrue(!javaFiles.isEmpty(), "Expected networking source files under " + netDir);
            for (Path file : javaFiles) {
                String fileName = file.getFileName().toString();
                if (DEV_ONLY_NET_FILES.contains(fileName)) {
                    continue;
                }
                String className = fileName.substring(0, fileName.length() - ".java".length());
                if (!privacy.contains(className)) {
                    missing.add(fileName);
                }
            }
        }
        assertTrue(missing.isEmpty(),
                "Undocumented networking source file(s) in docs/PRIVACY.md: " + missing);
    }

    @Test
    void noShippedNetworkingFileHardcodesHostOutsideManifest() throws IOException {
        Path root = repoRoot();
        Path netDir = root.resolve("src/main/java/dev/quarkos/capes/client/net");

        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(netDir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".java")).sorted().toList()) {
                String fileName = file.getFileName().toString();
                if ("NetworkHosts.java".equals(fileName) || DEV_ONLY_NET_FILES.contains(fileName)) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).trim();
                    if (line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) {
                        continue;
                    }
                    Matcher literal = STRING_LITERAL_URL.matcher(line);
                    while (literal.find()) {
                        Matcher url = URL_TOKEN.matcher(literal.group(1));
                        while (url.find()) {
                            String found = url.group();
                            if (!ALLOWED_NON_ENDPOINT_URLS.contains(found)) {
                                violations.add(fileName + ":" + (i + 1) + " -> " + found);
                            }
                        }
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "Hardcoded external URL(s) found outside NetworkHosts.java: " + violations);
    }

    @Test
    void privacyDocCoversKeyEndpointsAndBehavior() throws IOException {
        Path root = repoRoot();
        String privacy = Files.readString(root.resolve("docs/PRIVACY.md"), StandardCharsets.UTF_8);

        for (String expected : List.of(
                NetworkHosts.SERVICE_HEALTH_PATH,
                NetworkHosts.SERVICE_CAPES_BATCH_PREFIX,
                "POST /v1/gallery/{id}/report",
                "cape_url",
                "cloak.texture"
        )) {
            assertTrue(privacy.contains(expected),
                    "docs/PRIVACY.md must document: " + expected);
        }
    }

    @Test
    void storeListingsDocumentDirectLabyNetBrowsing() throws IOException {
        Path root = repoRoot();
        for (String rel : List.of("docs/store/modrinth.md", "docs/store/curseforge.md")) {
            String doc = Files.readString(root.resolve(rel), StandardCharsets.UTF_8);
            assertTrue(doc.contains("laby.net"), rel + " must mention direct laby.net browsing");
            assertTrue(doc.contains("texture.laby.net"), rel + " must mention direct texture.laby.net previews");
        }
    }

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("docs/PRIVACY.md"))
                    && Files.isDirectory(current.resolve("src/main/java/dev/quarkos/capes/client/net"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root containing docs/PRIVACY.md from "
                + Path.of("").toAbsolutePath());
    }
}
