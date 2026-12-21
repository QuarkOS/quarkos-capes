package dev.quarkos.capes.release;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that every HTTP/HTTPS host contacted by production code under
 * {@code src/main/java/dev/quarkos/capes/client/net/} is explicitly disclosed in {@code docs/PRIVACY.md}.
 */
class PrivacyHostParityTest {
    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://(\\[[0-9A-Fa-f:]+\\]|[A-Za-z0-9.-]+)(?::\\d+)?(?:/[^\\s\"'<>()\\]}]*|\\b)");
    private static final String NON_CONTACTED_METADATA_URL_PREFIX = "https://github.com/QuarkOS/quarkos-capes";

    private static final Set<String> EXPECTED_DISCLOSED_HOSTS = Set.of(
            "api.emilioschwaiger.com",
            "sessionserver.mojang.com",
            "dl.labymod.net",
            "laby.net",
            "texture.laby.net",
            "s.optifine.net",
            "api.minecraftcapes.net",
            "api.cosmetica.cc",
            "161.35.130.99"
    );

    @Test
    void everyProductionNetworkHostIsDocumentedInPrivacyMd() throws IOException {
        Path repoRoot = findRepoRoot();
        Path privacyDoc = repoRoot.resolve("docs/PRIVACY.md");
        Path netDir = repoRoot.resolve("src/main/java/dev/quarkos/capes/client/net");

        Set<String> documentedHosts = extractHosts(Files.readString(privacyDoc, StandardCharsets.UTF_8));
        for (String expected : EXPECTED_DISCLOSED_HOSTS) {
            assertTrue(documentedHosts.contains(expected),
                    "docs/PRIVACY.md must explicitly disclose production host: " + expected);
        }

        Map<String, Set<String>> sourceHosts = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(netDir)) {
            List<Path> javaFiles = files
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
            for (Path file : javaFiles) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String host : extractHosts(content)) {
                    sourceHosts.computeIfAbsent(host, ignored -> new LinkedHashSet<>())
                            .add(repoRoot.relativize(file).toString());
                }
            }
        }

        assertTrue(!sourceHosts.isEmpty(), "Expected to find production network hosts under " + netDir);

        List<String> undocumented = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : sourceHosts.entrySet()) {
            if (!documentedHosts.contains(entry.getKey())) {
                undocumented.add(entry.getKey() + " (in " + String.join(", ", entry.getValue()) + ")");
            }
        }
        assertTrue(undocumented.isEmpty(),
                "Undocumented production network host(s) missing from docs/PRIVACY.md: " + String.join("; ", undocumented));
    }

    private static Set<String> extractHosts(String text) {
        Set<String> hosts = new LinkedHashSet<>();
        Matcher matcher = URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String url = matcher.group(0);
            if (url.startsWith(NON_CONTACTED_METADATA_URL_PREFIX)) {
                continue;
            }
            String host = matcher.group(1)
                    .toLowerCase(Locale.ROOT)
                    .replaceFirst("^\\[", "")
                    .replaceFirst("]$", "")
                    .replaceAll("\\.+$", "");
            if (!host.isBlank() && (host.equals("localhost") || host.contains(":") || host.contains("."))) {
                hosts.add(host);
            }
        }
        return hosts;
    }

    private static Path findRepoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve("docs/PRIVACY.md"))
                    && Files.isDirectory(dir.resolve("src/main/java/dev/quarkos/capes/client/net"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Could not locate repository root containing docs/PRIVACY.md from " + Path.of("").toAbsolutePath());
    }
}
