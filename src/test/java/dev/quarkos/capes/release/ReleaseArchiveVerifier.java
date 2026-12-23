package dev.quarkos.capes.release;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Verifies built mod jars for release policy compliance.
 * Uses only standard JDK 21 APIs so {@code gradle/release.gradle.kts} can compile and load it
 * alongside {@link ReleaseServicePolicy} without external classpath dependencies.
 */
public final class ReleaseArchiveVerifier {
    public static final List<String> REQUIRED_LICENSES = List.of(
            "NOTICE",
            "Apache-2.0.txt",
            "Cloth-Config-LGPL-3.0.md",
            "GPL-3.0.txt",
            "OkHttp-PublicSuffix-NOTICE.txt",
            "MPL-2.0.txt"
    );

    public static final List<String> DEFAULT_BANNED_CATALOG = List.of(
            "LabyCatalog",
            "LabyBrowse",
            "LabyWear",
            "LabyCompare",
            "ClientHarness$LabyFrame"
    );

    private static final String SERVICE_PROPERTIES = "quarkos_capes-service.properties";
    private static final String MIXINS_JSON = "quarkos_capes.mixins.json";
    private static final String DEV_FLAGS_CLASS = "dev/quarkos/capes/DevFlags.class";
    private static final String HARNESS_PREFIX = "dev/quarkos/capes/client/harness/";
    private static final String LABY_LANG_PREFIX = "text.quarkos_capes.laby.";
    private static final List<String> MIXIN_LIST_KEYS = List.of("mixins", "client", "server");

    private ReleaseArchiveVerifier() {
    }

    public static void verify(
            Path archive,
            String expectedService,
            boolean allowLocalService,
            boolean devCatalog,
            boolean releaseBuild,
            List<String> bannedCatalogTokens
    ) throws IOException {
        String archiveName = archive.getFileName().toString();
        List<String> banned = bannedCatalogTokens == null ? DEFAULT_BANNED_CATALOG : bannedCatalogTokens;

        try (ZipFile zip = new ZipFile(archive.toFile())) {
            verifyServiceProperties(zip, archiveName, expectedService, allowLocalService);
            verifyLicenseNotices(zip, archiveName);

            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();

                if (isModuleInfo(entryName)) {
                    throw new IllegalStateException("module-info.class found in " + archiveName + ": " + entryName);
                }

                if (releaseBuild) {
                    if (entryName.startsWith(HARNESS_PREFIX)) {
                        throw new IllegalStateException("Developer harness entry found in release archive "
                                + archiveName + ": " + entryName);
                    }
                    if (isShotMixinClass(entryName)) {
                        throw new IllegalStateException("Developer shot mixin class found in release archive "
                                + archiveName + ": " + entryName);
                    }
                }

                byte[] bytes;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }

                if (!devCatalog) {
                    String latin1 = new String(bytes, StandardCharsets.ISO_8859_1);
                    if (containsBannedCatalog(entryName, latin1, banned)) {
                        throw new IllegalStateException("Developer catalog found in " + archiveName + ": " + entryName);
                    }
                }

                if (entryName.endsWith(".jar")) {
                    scanNestedJar(archiveName, entryName, bytes);
                }
            }

            if (releaseBuild) {
                verifyMixinsJson(zip, archiveName);
                verifyDevFlags(zip, archiveName);
            }
        }
    }

    static boolean isModuleInfo(String name) {
        return "module-info.class".equals(name) || name.endsWith("/module-info.class");
    }

    private static boolean isShotMixinClass(String entryName) {
        if (!entryName.endsWith(".class")) {
            return false;
        }
        String simple = entryName.substring(entryName.lastIndexOf('/') + 1, entryName.length() - ".class".length());
        return "ShotCameraMixin".equals(simple)
                || simple.startsWith("ShotCameraMixin$")
                || "ShotSkinMixin".equals(simple)
                || simple.startsWith("ShotSkinMixin$");
    }

    private static boolean isForbiddenShotMixinName(String mixinName) {
        return "ShotCameraMixin".equals(mixinName)
                || "ShotSkinMixin".equals(mixinName)
                || mixinName.endsWith(".ShotCameraMixin")
                || mixinName.endsWith(".ShotSkinMixin");
    }

    private static boolean containsBannedCatalog(String entryName, String data, List<String> banned) {
        for (String token : banned) {
            if (entryName.contains(token) || data.contains(token)) {
                return true;
            }
        }
        return data.contains(LABY_LANG_PREFIX);
    }

    private static void verifyServiceProperties(
            ZipFile zip,
            String archiveName,
            String expectedService,
            boolean allowLocalService
    ) throws IOException {
        ZipEntry serviceEntry = zip.getEntry(SERVICE_PROPERTIES);
        if (serviceEntry == null) {
            throw new IllegalStateException("Missing service default in " + archiveName);
        }
        Properties properties = new Properties();
        try (InputStreamReader reader = new InputStreamReader(zip.getInputStream(serviceEntry), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        String actualService = properties.getProperty("serviceUrl", "");
        if (!actualService.equals(expectedService)) {
            throw new IllegalStateException("Stale service default in " + archiveName + ": " + actualService);
        }
        ReleaseServicePolicy.validate(actualService, allowLocalService);
    }

    private static void verifyLicenseNotices(ZipFile zip, String archiveName) {
        for (String notice : REQUIRED_LICENSES) {
            if (zip.getEntry("META-INF/licenses/" + notice) == null) {
                throw new IllegalStateException("Missing " + notice + " in " + archiveName);
            }
        }
    }

    private static void scanNestedJar(String archiveName, String nestedPath, byte[] jarBytes) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jarBytes))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                String fullPath = nestedPath + "!/" + entryName;
                if (isModuleInfo(entryName)) {
                    throw new IllegalStateException("module-info.class found in " + archiveName + ": " + fullPath);
                }
                if (entryName.endsWith(".jar")) {
                    byte[] nestedBytes = in.readAllBytes();
                    scanNestedJar(archiveName, fullPath, nestedBytes);
                }
            }
        }
    }

    private static void verifyMixinsJson(ZipFile zip, String archiveName) throws IOException {
        ZipEntry mixinsEntry = zip.getEntry(MIXINS_JSON);
        if (mixinsEntry == null) {
            throw new IllegalStateException("Missing " + MIXINS_JSON + " in release archive " + archiveName);
        }
        String jsonText;
        try (InputStream in = zip.getInputStream(mixinsEntry)) {
            jsonText = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Object parsed;
        try {
            parsed = new JsonParser(jsonText).parse();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Invalid " + MIXINS_JSON + " in " + archiveName + ": " + e.getMessage(), e);
        }
        if (!(parsed instanceof Map<?, ?> root)) {
            throw new IllegalStateException("Invalid " + MIXINS_JSON + " in " + archiveName + ": expected JSON object");
        }
        for (String key : MIXIN_LIST_KEYS) {
            Object value = root.get(key);
            if (!(value instanceof List<?> list)) {
                continue;
            }
            for (Object item : list) {
                if (item instanceof String mixinName && isForbiddenShotMixinName(mixinName)) {
                    throw new IllegalStateException("Developer shot mixin '" + mixinName + "' found in "
                            + MIXINS_JSON + " of release archive " + archiveName);
                }
            }
        }
    }

    private static void verifyDevFlags(ZipFile zip, String archiveName) throws IOException {
        ZipEntry devFlagsEntry = zip.getEntry(DEV_FLAGS_CLASS);
        if (devFlagsEntry == null) {
            throw new IllegalStateException("Missing " + DEV_FLAGS_CLASS + " in release archive " + archiveName);
        }
        byte[] classBytes;
        try (InputStream in = zip.getInputStream(devFlagsEntry)) {
            classBytes = in.readAllBytes();
        }
        Map<String, Boolean> constants = readBooleanStaticConstants(classBytes, archiveName);
        assertFalseFlag(constants, "HARNESS", archiveName);
        assertFalseFlag(constants, "CATALOG", archiveName);
    }

    private static void assertFalseFlag(Map<String, Boolean> constants, String name, String archiveName) {
        Boolean value = constants.get(name);
        if (value == null) {
            throw new IllegalStateException("Missing boolean constant DevFlags." + name + " in release archive " + archiveName);
        }
        if (value) {
            throw new IllegalStateException("DevFlags." + name + " must be false in release archive " + archiveName);
        }
    }

    private static Map<String, Boolean> readBooleanStaticConstants(byte[] classBytes, String archiveName) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes))) {
            int magic = in.readInt();
            if (magic != 0xCAFEBABE) {
                throw new IllegalStateException("Invalid class file " + DEV_FLAGS_CLASS + " in " + archiveName);
            }
            in.readUnsignedShort(); // minor_version
            in.readUnsignedShort(); // major_version

            int cpCount = in.readUnsignedShort();
            Object[] cp = new Object[cpCount];
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> cp[i] = in.readUTF(); // CONSTANT_Utf8
                    case 3 -> cp[i] = in.readInt(); // CONSTANT_Integer
                    case 4 -> in.readInt(); // CONSTANT_Float
                    case 5, 6 -> { // CONSTANT_Long, CONSTANT_Double
                        in.readLong();
                        i++;
                    }
                    case 7, 8, 16, 19, 20 -> in.readUnsignedShort(); // Class, String, MethodType, Module, Package
                    case 9, 10, 11, 12, 17, 18 -> in.readInt(); // Fieldref, Methodref, InterfaceMethodref, NameAndType, Dynamic, InvokeDynamic
                    case 15 -> { // CONSTANT_MethodHandle
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    default -> throw new IllegalStateException(
                            "Unsupported constant pool tag " + tag + " in " + DEV_FLAGS_CLASS + " of " + archiveName);
                }
            }

            in.readUnsignedShort(); // access_flags
            in.readUnsignedShort(); // this_class
            in.readUnsignedShort(); // super_class

            int interfacesCount = in.readUnsignedShort();
            in.skipNBytes((long) interfacesCount * 2L);

            int fieldsCount = in.readUnsignedShort();
            Map<String, Boolean> constants = new HashMap<>();
            for (int i = 0; i < fieldsCount; i++) {
                int accessFlags = in.readUnsignedShort();
                int nameIndex = in.readUnsignedShort();
                int descriptorIndex = in.readUnsignedShort();
                int attributesCount = in.readUnsignedShort();

                String fieldName = (nameIndex > 0 && nameIndex < cpCount && cp[nameIndex] instanceof String s) ? s : null;
                String descriptor = (descriptorIndex > 0 && descriptorIndex < cpCount && cp[descriptorIndex] instanceof String s) ? s : null;
                boolean isStatic = (accessFlags & 0x0008) != 0;

                for (int j = 0; j < attributesCount; j++) {
                    int attrNameIndex = in.readUnsignedShort();
                    int attrLength = in.readInt();
                    String attrName = (attrNameIndex > 0 && attrNameIndex < cpCount && cp[attrNameIndex] instanceof String s) ? s : null;
                    if (isStatic && "ConstantValue".equals(attrName) && attrLength == 2
                            && "Z".equals(descriptor) && fieldName != null) {
                        int constIndex = in.readUnsignedShort();
                        if (constIndex > 0 && constIndex < cpCount && cp[constIndex] instanceof Integer val) {
                            constants.put(fieldName, val != 0);
                        }
                    } else {
                        in.skipNBytes(Integer.toUnsignedLong(attrLength));
                    }
                }
            }
            return constants;
        }
    }

    /**
     * Minimal RFC 8259 JSON parser using only JDK standard library types.
     */
    private static final class JsonParser {
        private final String input;
        private int pos;

        JsonParser(String input) {
            this.input = input;
        }

        Object parse() {
            skipWhitespace();
            Object value = parseValue();
            skipWhitespace();
            if (pos != input.length()) {
                throw new IllegalArgumentException("Unexpected trailing character at offset " + pos);
            }
            return value;
        }

        private Object parseValue() {
            skipWhitespace();
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON");
            }
            char ch = input.charAt(pos);
            return switch (ch) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> {
                    if (ch == '-' || (ch >= '0' && ch <= '9')) {
                        yield parseNumber();
                    }
                    throw new IllegalArgumentException("Unexpected character '" + ch + "' at offset " + pos);
                }
            };
        }

        private Map<String, Object> parseObject() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expect(':');
                Object value = parseValue();
                map.put(key, value);
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek('}')) {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' at offset " + pos);
                }
            }
        }

        private List<Object> parseArray() {
            expect('[');
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek(']')) {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' at offset " + pos);
                }
            }
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                char ch = input.charAt(pos++);
                if (ch == '"') {
                    return sb.toString();
                }
                if (ch == '\\') {
                    if (pos >= input.length()) {
                        throw new IllegalArgumentException("Unterminated escape sequence");
                    }
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > input.length()) {
                                throw new IllegalArgumentException("Invalid unicode escape at offset " + pos);
                            }
                            String hex = input.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("Invalid escape '\\" + esc + "' at offset " + pos);
                    }
                } else {
                    sb.append(ch);
                }
            }
            throw new IllegalArgumentException("Unterminated string literal");
        }

        private Object parseLiteral(String literal, Object value) {
            if (!input.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Expected '" + literal + "' at offset " + pos);
            }
            pos += literal.length();
            return value;
        }

        private String parseNumber() {
            int start = pos;
            if (peek('-')) {
                pos++;
            }
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            if (peek('.')) {
                pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            if (peek('e') || peek('E')) {
                pos++;
                if (peek('+') || peek('-')) {
                    pos++;
                }
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            return input.substring(start, pos);
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                char ch = input.charAt(pos);
                if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private boolean peek(char expected) {
            return pos < input.length() && input.charAt(pos) == expected;
        }

        private void expect(char expected) {
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' at offset " + pos);
            }
            pos++;
        }
    }
}
