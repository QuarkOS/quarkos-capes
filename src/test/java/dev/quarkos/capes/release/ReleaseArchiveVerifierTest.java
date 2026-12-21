package dev.quarkos.capes.release;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseArchiveVerifierTest {
    private static final String SERVICE_URL = "https://capes.quarkos.dev";
    private static final String CLEAN_MIXINS_JSON = """
            {
              "required": true,
              "minVersion": "0.8",
              "package": "dev.quarkos.capes.client.mixin",
              "compatibilityLevel": "JAVA_21",
              "client": ["CapeLayerMixin", "CapeGuiMixin"]
            }
            """;

    @TempDir
    Path tempDir;

    @Test
    void validReleaseJarPasses() throws IOException {
        Map<String, byte[]> entries = baseReleaseEntries();
        entries.put("META-INF/jarjar/clean-dep.jar", zipBytes(Map.of(
                "com/example/Clean.class", new byte[] {1, 2, 3}
        )));
        Path jar = writeJar("valid-release.jar", entries);

        assertDoesNotThrow(() -> ReleaseArchiveVerifier.verify(
                jar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
    }

    @Test
    void validNonReleaseJarPassesWithDevCodePresent() throws IOException {
        Map<String, byte[]> entries = baseReleaseEntries();
        entries.put("dev/quarkos/capes/client/harness/ClientHarness.class", new byte[] {1, 2, 3});
        entries.put("dev/quarkos/capes/client/mixin/ShotCameraMixin.class", new byte[] {1, 2, 3});
        entries.put("dev/quarkos/capes/client/mixin/ShotSkinMixin.class", new byte[] {1, 2, 3});
        entries.put("quarkos_capes.mixins.json", """
                {
                  "required": true,
                  "package": "dev.quarkos.capes.client.mixin",
                  "client": ["CapeLayerMixin", "ShotCameraMixin", "ShotSkinMixin"]
                }
                """.getBytes(StandardCharsets.UTF_8));
        entries.put("dev/quarkos/capes/DevFlags.class", compileDevFlags(true, true));
        Path jar = writeJar("valid-dev.jar", entries);

        assertDoesNotThrow(() -> ReleaseArchiveVerifier.verify(
                jar, SERVICE_URL, false, false, false, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
    }

    @Test
    void rootAndMultiReleaseModuleInfoFailInReleaseAndNonRelease() throws IOException {
        for (String moduleInfoPath : List.of("module-info.class", "META-INF/versions/9/module-info.class")) {
            Map<String, byte[]> entries = baseReleaseEntries();
            entries.put(moduleInfoPath, new byte[] {0, 1, 2});
            Path jar = writeJar("root-module-info.jar", entries);

            for (boolean releaseBuild : new boolean[] {true, false}) {
                IllegalStateException ex = assertThrows(IllegalStateException.class,
                        () -> ReleaseArchiveVerifier.verify(
                                jar, SERVICE_URL, false, false, releaseBuild, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
                assertTrue(ex.getMessage().contains(moduleInfoPath), ex.getMessage());
            }
        }
    }

    @Test
    void nestedModuleInfoFailsWithExactNestedPath() throws IOException {
        Map<String, byte[]> entries = baseReleaseEntries();
        entries.put("META-INF/jarjar/okhttp-3.14.9.jar", zipBytes(Map.of(
                "okhttp3/OkHttpClient.class", new byte[] {1},
                "module-info.class", new byte[] {2}
        )));
        Path jar = writeJar("nested-module-info.jar", entries);

        for (boolean releaseBuild : new boolean[] {true, false}) {
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> ReleaseArchiveVerifier.verify(
                            jar, SERVICE_URL, false, false, releaseBuild, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
            assertTrue(ex.getMessage().contains("META-INF/jarjar/okhttp-3.14.9.jar!/module-info.class"), ex.getMessage());
        }

        Map<String, byte[]> deepEntries = baseReleaseEntries();
        byte[] innerJar = zipBytes(Map.of("META-INF/versions/9/module-info.class", new byte[] {3}));
        byte[] outerJar = zipBytes(Map.of("META-INF/jarjar/inner.jar", innerJar));
        deepEntries.put("META-INF/jarjar/outer.jar", outerJar);
        Path deepJar = writeJar("deep-nested-module-info.jar", deepEntries);

        IllegalStateException deepEx = assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        deepJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
        assertTrue(
                deepEx.getMessage().contains("META-INF/jarjar/outer.jar!/META-INF/jarjar/inner.jar!/META-INF/versions/9/module-info.class"),
                deepEx.getMessage());
    }

    @Test
    void harnessClassFailsInReleaseMode() throws IOException {
        Map<String, byte[]> entries = baseReleaseEntries();
        entries.put("dev/quarkos/capes/client/harness/SmokeHarness.class", new byte[] {1, 2, 3});
        Path jar = writeJar("harness-leak.jar", entries);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        jar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
        assertTrue(ex.getMessage().contains("dev/quarkos/capes/client/harness/SmokeHarness.class"), ex.getMessage());
    }

    @Test
    void shotMixinClassesFailInReleaseMode() throws IOException {
        for (String mixinClass : List.of(
                "dev/quarkos/capes/client/mixin/ShotCameraMixin.class",
                "dev/quarkos/capes/client/mixin/ShotSkinMixin.class",
                "dev/quarkos/capes/client/mixin/ShotCameraMixin$1.class"
        )) {
            Map<String, byte[]> entries = baseReleaseEntries();
            entries.put(mixinClass, new byte[] {1, 2, 3});
            Path jar = writeJar("shot-mixin-leak.jar", entries);

            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> ReleaseArchiveVerifier.verify(
                            jar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
            assertTrue(ex.getMessage().contains(mixinClass), ex.getMessage());
        }
    }

    @Test
    void mixinsJsonShotMixinLeakOrMissingFailsInReleaseMode() throws IOException {
        for (String json : List.of(
                "{\"client\": [\"CapeLayerMixin\", \"ShotCameraMixin\"]}",
                "{\"client\": [\"CapeLayerMixin\"], \"mixins\": [\"ShotSkinMixin\"]}"
        )) {
            Map<String, byte[]> entries = baseReleaseEntries();
            entries.put("quarkos_capes.mixins.json", json.getBytes(StandardCharsets.UTF_8));
            Path jar = writeJar("mixins-json-leak.jar", entries);

            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> ReleaseArchiveVerifier.verify(
                            jar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
            assertTrue(ex.getMessage().contains("quarkos_capes.mixins.json"), ex.getMessage());
        }

        Map<String, byte[]> missingMixins = baseReleaseEntries();
        missingMixins.remove("quarkos_capes.mixins.json");
        Path missingJar = writeJar("missing-mixins.jar", missingMixins);
        assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        missingJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
    }

    @Test
    void devFlagsTrueOrMissingFailsInReleaseMode() throws IOException {
        Map<String, byte[]> harnessTrue = baseReleaseEntries();
        harnessTrue.put("dev/quarkos/capes/DevFlags.class", compileDevFlags(true, false));
        Path harnessTrueJar = writeJar("devflags-harness-true.jar", harnessTrue);
        IllegalStateException harnessEx = assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        harnessTrueJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
        assertTrue(harnessEx.getMessage().contains("DevFlags.HARNESS"), harnessEx.getMessage());

        Map<String, byte[]> catalogTrue = baseReleaseEntries();
        catalogTrue.put("dev/quarkos/capes/DevFlags.class", compileDevFlags(false, true));
        Path catalogTrueJar = writeJar("devflags-catalog-true.jar", catalogTrue);
        IllegalStateException catalogEx = assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        catalogTrueJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
        assertTrue(catalogEx.getMessage().contains("DevFlags.CATALOG"), catalogEx.getMessage());

        Map<String, byte[]> missingDevFlags = baseReleaseEntries();
        missingDevFlags.remove("dev/quarkos/capes/DevFlags.class");
        Path missingJar = writeJar("devflags-missing.jar", missingDevFlags);
        assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        missingJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
    }

    @Test
    void existingServiceLicenseAndCatalogRulesAreEnforced() throws IOException {
        // Stale service URL
        Map<String, byte[]> staleService = baseReleaseEntries();
        staleService.put("quarkos_capes-service.properties",
                "serviceUrl=https://other.quarkos.dev\n".getBytes(StandardCharsets.UTF_8));
        Path staleJar = writeJar("stale-service.jar", staleService);
        assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        staleJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));

        // Local service URL rejected without override, allowed with override
        String localUrl = "http://127.0.0.1:8787";
        Map<String, byte[]> localService = baseReleaseEntries();
        localService.put("quarkos_capes-service.properties",
                ("serviceUrl=" + localUrl + "\n").getBytes(StandardCharsets.UTF_8));
        Path localJar = writeJar("local-service.jar", localService);
        assertThrows(IllegalArgumentException.class,
                () -> ReleaseArchiveVerifier.verify(
                        localJar, localUrl, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
        assertDoesNotThrow(() -> ReleaseArchiveVerifier.verify(
                localJar, localUrl, true, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));

        // Missing license notice
        Map<String, byte[]> missingLicense = baseReleaseEntries();
        missingLicense.remove("META-INF/licenses/MPL-2.0.txt");
        Path missingLicenseJar = writeJar("missing-license.jar", missingLicense);
        assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        missingLicenseJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));

        // Developer catalog lang string rejected when devCatalog=false, allowed when devCatalog=true
        Map<String, byte[]> catalogLeak = baseReleaseEntries();
        catalogLeak.put("assets/quarkos_capes/lang/en_us.json",
                "{\"text.quarkos_capes.laby.title\": \"Laby\"}".getBytes(StandardCharsets.UTF_8));
        Path catalogJar = writeJar("catalog-leak.jar", catalogLeak);
        assertThrows(IllegalStateException.class,
                () -> ReleaseArchiveVerifier.verify(
                        catalogJar, SERVICE_URL, false, false, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
        assertDoesNotThrow(() -> ReleaseArchiveVerifier.verify(
                catalogJar, SERVICE_URL, false, true, true, ReleaseArchiveVerifier.DEFAULT_BANNED_CATALOG));
    }

    private Map<String, byte[]> baseReleaseEntries() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("quarkos_capes-service.properties",
                ("serviceUrl=" + SERVICE_URL + "\n").getBytes(StandardCharsets.UTF_8));
        for (String notice : ReleaseArchiveVerifier.REQUIRED_LICENSES) {
            entries.put("META-INF/licenses/" + notice, (notice + "\n").getBytes(StandardCharsets.UTF_8));
        }
        entries.put("quarkos_capes.mixins.json", CLEAN_MIXINS_JSON.getBytes(StandardCharsets.UTF_8));
        entries.put("dev/quarkos/capes/DevFlags.class", compileDevFlags(false, false));
        entries.put("assets/quarkos_capes/lang/en_us.json",
                "{\"text.quarkos_capes.title\": \"Quark's Capes\"}".getBytes(StandardCharsets.UTF_8));
        return entries;
    }

    private Path writeJar(String fileName, Map<String, byte[]> entries) throws IOException {
        Path jar = tempDir.resolve(fileName);
        Files.write(jar, zipBytes(entries));
        return jar;
    }

    private static byte[] zipBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private byte[] compileDevFlags(boolean harness, boolean catalog) throws IOException {
        Path workDir = Files.createTempDirectory(tempDir, "devflags-");
        Path source = workDir.resolve("dev/quarkos/capes/DevFlags.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, """
                package dev.quarkos.capes;
                public final class DevFlags {
                    public static final boolean HARNESS = %s;
                    public static final boolean CATALOG = %s;
                    private DevFlags() {}
                }
                """.formatted(harness, catalog), StandardCharsets.UTF_8);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK javac is required for ReleaseArchiveVerifierTest");
        int result = compiler.run(null, null, null, "-proc:none", "-d", workDir.toString(), source.toString());
        assertTrue(result == 0, "Failed to compile synthetic DevFlags.java");
        return Files.readAllBytes(workDir.resolve("dev/quarkos/capes/DevFlags.class"));
    }
}
