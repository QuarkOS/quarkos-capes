package dev.quarkos.capes.sim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Validates the cube model carried beside a cape. Unknown fields are rejected. */
public final class CapeModelJson {
    public static final int MAX_BYTES = 16 * 1024;
    public static final int MAX_CUBES = 64;

    private static final Set<String> CUBE_FIELDS = Set.of("x", "y", "z", "w", "h", "d", "u", "v");

    public record Cube(int x, int y, int z, int w, int h, int d, int u, int v) {
    }

    public static final class Invalid extends IllegalArgumentException {
        public Invalid(String message) {
            super(message);
        }
    }

    private CapeModelJson() {
    }

    public static List<Cube> parse(String json, int frameWidth, int frameHeight) {
        if (json == null) {
            throw new Invalid("model is missing");
        }
        if (utf8Bytes(json) > MAX_BYTES) {
            throw new Invalid("model exceeds 16 KiB");
        }
        JsonElement parsed;
        try {
            parsed = JsonValues.parseElement(json);
        } catch (JsonValues.Bad bad) {
            throw new Invalid(bad.getMessage());
        }
        if (parsed == null || !parsed.isJsonObject()) {
            throw new Invalid("expected an object");
        }
        JsonObject root = parsed.getAsJsonObject();
        if (root.size() != 1 || !root.has("cubes")) {
            throw new Invalid("model has an unknown field");
        }
        JsonElement cubesValue = root.get("cubes");
        if (cubesValue == null || !cubesValue.isJsonArray()) {
            throw new Invalid("cubes must be an array");
        }
        JsonArray cubes = cubesValue.getAsJsonArray();
        if (cubes.size() > MAX_CUBES) {
            throw new Invalid("too many cubes");
        }
        List<Cube> out = new ArrayList<>(cubes.size());
        for (JsonElement item : cubes) {
            out.add(cube(item, frameWidth, frameHeight));
        }
        return List.copyOf(out);
    }

    private static int utf8Bytes(String text) {
        int bytes = 0;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c <= 0x7F) {
                bytes++;
            } else if (c <= 0x7FF) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < len && Character.isLowSurrogate(text.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else if (Character.isSurrogate(c)) {
                bytes++;
            } else {
                bytes += 3;
            }
            if (bytes > MAX_BYTES) {
                return bytes;
            }
        }
        return bytes;
    }

    private static Cube cube(JsonElement item, int frameWidth, int frameHeight) {
        if (item == null || !item.isJsonObject()) {
            throw new Invalid("expected an object");
        }
        JsonObject map = item.getAsJsonObject();
        for (String key : map.keySet()) {
            if (!CUBE_FIELDS.contains(key)) {
                throw new Invalid("cube has an unknown field");
            }
        }
        if (map.size() != CUBE_FIELDS.size()) {
            throw new Invalid("cube is missing a field");
        }
        int x = integer(map.get("x"), "x", -32, 32);
        int y = integer(map.get("y"), "y", -32, 32);
        int z = integer(map.get("z"), "z", -32, 32);
        int w = integer(map.get("w"), "w", 1, 32);
        int h = integer(map.get("h"), "h", 1, 32);
        int d = integer(map.get("d"), "d", 1, 32);
        int u = integer(map.get("u"), "u", 0, Math.max(0, frameWidth - 1));
        int v = integer(map.get("v"), "v", 0, Math.max(0, frameHeight - 1));
        return new Cube(x, y, z, w, h, d, u, v);
    }

    private static int integer(JsonElement value, String name, int min, int max) {
        if (value == null || !value.isJsonPrimitive()) {
            throw new Invalid(name + " must be an integer");
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            throw new Invalid(name + " must be an integer");
        }
        String raw = primitive.getAsString();
        if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
            throw new Invalid(name + " must be an integer");
        }
        long number;
        try {
            number = primitive.getAsLong();
        } catch (NumberFormatException invalid) {
            throw new Invalid(name + " must be an integer");
        }
        if (number < min || number > max) {
            throw new Invalid(name + " is out of range");
        }
        return (int) number;
    }
}
