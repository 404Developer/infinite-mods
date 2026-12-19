package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateTranslations;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PacketWatcher;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.HashMap;
import java.util.Map;

/** Refresh the stock tooltip sentences when the server sends its translations.
 * The server language table and custom text supplied by other packs stay intact. */
public final class DriveRatings {
    private static final String PREFIX = "kinetic.items.";
    private static final String END = ".description";
    private static PacketFilter listener;

    private DriveRatings() {}

    public static void start() {
        if (listener == null) listener = PacketAdapters.registerOutbound((PacketWatcher) (handler, packet) -> {
            if (packet instanceof UpdateTranslations update) apply(update, KineticSettings.current());
        });
    }

    public static void shutdown() {
        if (listener != null) PacketAdapters.deregisterOutbound(listener);
        listener = null;
    }

    public static void apply(UpdateTranslations update, KineticSettings settings) {
        if (update.type == UpdateType.Remove || update.translations == null) return;
        var rules = settings.driveRules();
        Map<String, String> output = null;
        for (var entry : update.translations.entrySet()) {
            String key = entry.getKey(), original = entry.getValue();
            if (original == null || !key.startsWith(PREFIX + "Kinetic_") || !key.endsWith(END)) continue;
            String id = key.substring(PREFIX.length(), key.length() - END.length());
            var part = KineticBlock.of(BlockType.getAssetMap().getAsset(id));
            if (part == null) continue;
            String changed = describe(settings, rules, part, id, original);
            if (changed.equals(original)) continue;
            if (output == null) output = new HashMap<>(update.translations);
            output.put(key, changed);
        }
        if (output != null) update.translations = output;
    }

    private static String load(float impact, int medium, int high) {
        if (impact == 0) return "Adds no shaft load.";
        String band = impact >= high ? "Heavy" : impact >= medium ? "Moderate" : "Light";
        return band + " load · " + Format.number(impact) + " SU per RPM.";
    }

    private static String describe(KineticSettings settings, DriveRules rules, KineticBlock part, String id, String text) {
        if (part.capacity() == 0) {
            String stock = load(part.impact(), 4, 8);
            if (!text.endsWith(stock)) return text;
            return text.substring(0, text.length() - stock.length()) + load(rules.impact(id, part.impact()),
                settings.mediumStressImpact(), settings.highStressImpact());
        }
        // Compare the total output at the same example speed that the player reads.
        int baseRpm = switch (id) {
            case "Kinetic_Hand_Crank", "Kinetic_Valve_Handle" -> 32;
            case "Kinetic_Large_Water_Wheel" -> 4;
            case "Kinetic_Water_Wheel" -> 8;
            case "Kinetic_Windmill_Bearing", "Kinetic_Creative_Motor" -> 16;
            case "Kinetic_Steam_Engine" -> 64;
            default -> 0;
        };
        if (baseRpm == 0) return text;
        int rpm = Math.min(rules.maxRpm(), "Kinetic_Windmill_Bearing".equals(id) ? settings.windmillMaxRpm() : baseRpm);
        boolean motor = "Kinetic_Creative_Motor".equals(id);
        boolean steam = "Kinetic_Steam_Engine".equals(id);
        String stock = "Supplies " + Format.number(part.capacity()) + " SU per RPM";
        if (steam) stock += " at full heat, up to 16,384 SU per level.";
        else stock += motor ? "." : example(part.capacity(), baseRpm);
        if (!text.contains(stock)) return text;
        float rate = rules.capacity(id, part.capacity());
        float output = rate * rpm;
        String band = output >= settings.highCapacity() ? "High" : output >= settings.mediumCapacity() ? "Moderate" : "Low";
        String revised = band + " capacity · " + Format.number(rate) + " SU per RPM" + example(rate, rpm);
        if (motor) text = text.replace("up to 256 RPM", "up to " + rules.maxRpm() + " RPM");
        if ("Kinetic_Windmill_Bearing".equals(id)) {
            text = text.replace("at least eight sails", "at least " + settings.minimumSails() + " sails")
                .replace("Each eight sails add 1 RPM up to 16.", "Gain 1 RPM per " + settings.sailsPerRpm()
                    + " sails up to " + rpm + " RPM.");
        }
        if (steam) {
            int passive = Math.min(16, rules.maxRpm());
            text = text.replace("gives 2,048 SU at 16 RPM.", "gives " + Format.number(rate * passive / 2)
                + " SU at " + passive + " RPM.");
            revised = "At full heat per level · " + revised;
        }
        return text.replace(stock, revised);
    }

    private static String example(float rate, int rpm) {
        return " · " + Format.number(rate * rpm) + " SU at " + rpm + " RPM.";
    }
}
