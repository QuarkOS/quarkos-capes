package dev.quarkos.capes.release;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseArchivePolicyTest {
    private static final String SERVICE = "https://capes.quarkos.dev";
    private static final List<String> CATALOG_BANNED = List.of(
            "LabyCatalog", "LabyBrowse", "LabyWear", "LabyCompare", "ClientHarness$LabyFrame"
    );

    @TempDir
    Path tempDir;

    private File writeArchive(String name, Map<String, byte[]> extraEntries) throws IOException {
        File archive = tempDir.resolve(name).toFile();
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("quarkos_capes-service.properties", ("serviceUrl=" + SERVICE + "\n").getBytes(StandardCharsets.UTF_8));
        for (String notice : ReleaseArchivePolicy.REQUIRED_NOTICES) {
            entries.put("META-INF/licenses/" + notice, "license".getBytes(StandardCharsets.UTF_8));
        }
        entries.put("dev/quarkos/capes/QuarkosCapes.class", "clean bytecode".getBytes(StandardCharsets.ISO_8859_1));
        entries.putAll(extraEntries);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(archive))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return archive;
    }

    @Test
    void acceptsCleanReleaseArchive() throws IOException {
        File archive = writeArchive("clean.jar", Map.of());
        assertDoesNotThrow(() -> ReleaseArchivePolicy.verify(archive, SERVICE, false, true, false, CATALOG_BANNED));
    }

    @Test
    void rejectsNonReleaseBuild() throws IOException {
        File archive = writeArchive("non-release.jar", Map.of());
        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(archive, SERVICE, false, false, false, CATALOG_BANNED)
        );
        assertTrue(error.getMessage().contains("-Prelease=true"), error.getMessage());
    }

    @Test
    void rejectsHarnessClassEntry() throws IOException {
        File archive = writeArchive("harness-entry.jar", Map.of(
                "dev/quarkos/capes/client/harness/ClientHarness.class", "stub".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(archive, SERVICE, false, true, false, CATALOG_BANNED)
        );
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(archive, SERVICE, false, true, true, CATALOG_BANNED)
        );
    }

    @Test
    void rejectsStoreCaptureEntryAndBytecodeReference() throws IOException {
        File entryArchive = writeArchive("store-capture-entry.jar", Map.of(
                "dev/quarkos/capes/client/StoreCapture.class", "stub".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(entryArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );

        File refArchive = writeArchive("store-capture-ref.jar", Map.of(
                "dev/quarkos/capes/QuarkosCapes.class", "Ldev/quarkos/capes/client/harness/StoreCapture;".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(refArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );
    }

    @Test
    void rejectsProdSmokeEntryAndBytecodeReference() throws IOException {
        File entryArchive = writeArchive("prod-smoke-entry.jar", Map.of(
                "dev/quarkos/capes/client/ProdSmoke.class", "stub".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(entryArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );

        File refArchive = writeArchive("prod-smoke-ref.jar", Map.of(
                "dev/quarkos/capes/QuarkosCapes.class", "Ldev/quarkos/capes/client/harness/ProdSmoke;".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(refArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );
    }

    @Test
    void rejectsHarnessAuthBytecodeReference() throws IOException {
        File refArchive = writeArchive("harness-auth-ref.jar", Map.of(
                "dev/quarkos/capes/client/net/CapeHttp.class", "HarnessAuth".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(refArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );
    }

    @Test
    void rejectsHarnessPackageBytecodeReference() throws IOException {
        File refArchive = writeArchive("harness-pkg-ref.jar", Map.of(
                "dev/quarkos/capes/client/mixin/CapeMixinPlugin.class",
                "dev/quarkos/capes/client/harness/HarnessMixins".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(refArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );
    }

    @Test
    void rejectsDeveloperCatalogWhenNotDevCatalog() throws IOException {
        File catalogArchive = writeArchive("laby-catalog.jar", Map.of(
                "dev/quarkos/capes/client/net/LabyCatalog.class", "stub".getBytes(StandardCharsets.ISO_8859_1)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(catalogArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );

        File langArchive = writeArchive("laby-lang.jar", Map.of(
                "assets/quarkos_capes/lang/en_us.json", "{\"text.quarkos_capes.laby.title\":\"x\"}".getBytes(StandardCharsets.UTF_8)
        ));
        assertThrows(
                IllegalStateException.class,
                () -> ReleaseArchivePolicy.verify(langArchive, SERVICE, false, true, false, CATALOG_BANNED)
        );
    }
}
