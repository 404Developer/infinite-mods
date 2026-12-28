package com.hytaleinfinite.selftest;

import java.util.Map;
import org.bson.BsonDocument;

/** Inspect the native label in the pack, or the texture for packs using bitmapFont. */
final class GlyphText {
    private static final boolean BITMAP = Boolean.getBoolean("infinite.glyph.bitmapFont");
    private static final String PROPERTY = BITMAP ? ".Background" : ".TextSpans";
    private GlyphText() {}

    static String read(Map<String,String> frame, String id) {
        return frame.getOrDefault(id + PROPERTY, "");
    }

    static boolean cell(String id, String selector, String data, int code) {
        return (id + PROPERTY).equals(selector) && matches(data, code);
    }

    static boolean printed(Map<String,String> frame, int pos, int code) {
        return matches(read(frame, "#Letter" + pos), code);
    }

    static boolean matches(String data, int code) {
        if (BITMAP) return data.contains("Font/" + code + ".png");
        String expected = switch (code) {
            case 3 -> "♥";
            case 9 -> "○";
            case 10 -> "◙";
            case 13 -> "↵";
            case 26 -> "→";
            case 32 -> "";
            case 129 -> "🬀";
            case 149 -> "▌";
            default -> Character.toString(code);
        };
        if (data.isEmpty()) return false;
        // The packet can escape a supplementary character as a UTF-16 pair.
        var message = BsonDocument.parse(data).getDocument("0");
        return message.values().stream().anyMatch(v -> v.isString() && expected.equals(v.asString().getValue()));
    }
}
