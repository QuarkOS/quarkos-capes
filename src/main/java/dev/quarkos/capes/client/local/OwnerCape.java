package dev.quarkos.capes.client.local;

import dev.quarkos.capes.sim.CapeGeometry;
import dev.quarkos.capes.sim.CapeModelJson;
import dev.quarkos.capes.sim.JsonValues;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The cape this client is wearing. Gallery equips copy into this record and do not publish. */
public final class OwnerCape {
    private static OwnerCape current = sampleBands();

    public String style = "flat";
    public boolean animateFrames;
    public int frameCount = 1;
    public int frameWidth = 64;
    public int frameHeight = 32;
    public int[] frameDelayMs = new int[] {100};
    public String modelJson;
    public byte[] png = new byte[0];

    private String compiledModelJson;
    private int compiledFrameWidth;
    private int compiledFrameHeight;
    private List<CapeGeometry.Quad> compiledQuads;

    public List<CapeGeometry.Quad> modelQuads() {
        String json = modelJson;
        int width = frameWidth;
        int height = frameHeight;
        if (json == null) {
            compiledModelJson = null;
            compiledFrameWidth = width;
            compiledFrameHeight = height;
            compiledQuads = List.of();
            return List.of();
        }
        List<CapeGeometry.Quad> cached = compiledQuads;
        if (cached != null
                && compiledFrameWidth == width
                && compiledFrameHeight == height
                && Objects.equals(compiledModelJson, json)) {
            return cached;
        }
        List<CapeGeometry.Quad> quads = CapeGeometry.compileModel(json, width, height);
        compiledModelJson = json;
        compiledFrameWidth = width;
        compiledFrameHeight = height;
        compiledQuads = quads;
        return quads;
    }

    public static OwnerCape get() {
        return current;
    }

    public static void set(OwnerCape cape) {
        current = cape;
    }

    public OwnerCape copy() {
        OwnerCape copy = new OwnerCape();
        copy.style = style;
        copy.animateFrames = animateFrames;
        copy.frameCount = frameCount;
        copy.frameWidth = frameWidth;
        copy.frameHeight = frameHeight;
        copy.frameDelayMs = frameDelayMs.clone();
        copy.modelJson = modelJson;
        copy.png = png.clone();
        if (compiledQuads != null
                && compiledFrameWidth == frameWidth
                && compiledFrameHeight == frameHeight
                && Objects.equals(compiledModelJson, modelJson)) {
            copy.compiledModelJson = compiledModelJson;
            copy.compiledFrameWidth = compiledFrameWidth;
            copy.compiledFrameHeight = compiledFrameHeight;
            copy.compiledQuads = compiledQuads;
        }
        return copy;
    }

    public static OwnerCape sampleBands() {
        return fromSample("flat", false, Samples.bands(), null);
    }

    public static OwnerCape sampleSlide() {
        OwnerCape cape = fromSample("frames", true, Samples.slide(), null);
        cape.frameCount = 4;
        cape.frameWidth = 64;
        cape.frameHeight = 32;
        cape.frameDelayMs = new int[] {100, 100, 100, 100};
        return cape;
    }

    public static OwnerCape sampleCloak() {
        return fromSample("model", false, Samples.cloakPng(), Samples.cloak());
    }

    public void save(Path pngFile, Path jsonFile) throws IOException {
        Files.createDirectories(pngFile.getParent());
        Files.write(pngFile, png);
        Files.writeString(jsonFile, JsonValues.write(meta()));
    }

    public static OwnerCape load(Path pngFile, Path jsonFile) {
        if (!Files.isRegularFile(pngFile) || !Files.isRegularFile(jsonFile)) {
            return sampleBands();
        }
        try {
            OwnerCape cape = new OwnerCape();
            try (var input = Files.newInputStream(pngFile)) {
                cape.png = input.readNBytes(dev.quarkos.capes.sim.ImageLimits.MAX_BYTES + 1);
                if (cape.png.length != 0 && !dev.quarkos.capes.sim.ImageLimits.png(cape.png)) return sampleBands();
            }
            String json;
            try (var input = Files.newInputStream(jsonFile)) {
                byte[] bytes = input.readNBytes(8 * 1024 * 1024 + 1);
                if (bytes.length > 8 * 1024 * 1024) return sampleBands();
                json = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            }
            Map<String, Object> root = JsonValues.object(JsonValues.parse(json));
            if (cape.png.length == 0) {
                return Long.valueOf(1L).equals(root.get("api")) && "flat".equals(root.get("style")) ? cape : sampleBands();
            }
            cape.style = root.get("style") instanceof String s ? s : "flat";
            cape.animateFrames = root.get("animateFrames") instanceof Boolean b && b;
            cape.frameCount = root.get("frameCount") instanceof Long n ? Math.clamp(n, 1, 256) : 1;
            cape.frameWidth = root.get("frameWidth") instanceof Long n ? n.intValue() : 64;
            cape.frameHeight = root.get("frameHeight") instanceof Long n ? n.intValue() : 32;
            cape.frameDelayMs = delays(root.get("frameDelayMs"), cape.frameCount);
            if (root.get("model") instanceof Map<?, ?>) {
                cape.modelJson = JsonValues.write(root.get("model"));
            }
            if ("model".equals(cape.style) && cape.modelJson != null) {
                var cubes = CapeModelJson.parse(cape.modelJson, cape.frameWidth, cape.frameHeight);
                cape.compiledModelJson = cape.modelJson;
                cape.compiledFrameWidth = cape.frameWidth;
                cape.compiledFrameHeight = cape.frameHeight;
                cape.compiledQuads = List.copyOf(CapeGeometry.cubes(cubes, 0, 1, cape.frameWidth, cape.frameHeight, false));
            }
            return cape;
        } catch (RuntimeException | IOException ignored) {
            return sampleBands();
        }
    }

    public Map<String, Object> meta() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("api", 1);
        root.put("style", style);
        root.put("animateFrames", animateFrames);
        root.put("frameCount", frameCount);
        root.put("frameWidth", frameWidth);
        root.put("frameHeight", frameHeight);
        root.put("frameDelayMs", frameDelayMs);
        if ("model".equals(style) && modelJson != null) {
            root.put("model", JsonValues.parse(modelJson));
        } else {
            root.put("model", null);
        }
        return root;
    }

    private static OwnerCape fromSample(String style, boolean animate, byte[] png, String model) {
        OwnerCape cape = new OwnerCape();
        cape.style = style;
        cape.animateFrames = animate;
        cape.png = png;
        cape.modelJson = model;
        if ("model".equals(style) && model != null) {
            cape.modelQuads();
        }
        if (png == Samples.slide()) {
            cape.frameCount = 4;
        }
        return cape;
    }

    private static int[] delays(Object value, int count) {
        int n = Math.max(1, count);
        int[] delays = new int[n];
        Arrays.fill(delays, 100);
        if (value instanceof List<?> list) {
            for (int i = 0; i < Math.min(n, list.size()); i++) {
                if (list.get(i) instanceof Long number) {
                    delays[i] = number.intValue();
                }
            }
        }
        return delays;
    }
}
