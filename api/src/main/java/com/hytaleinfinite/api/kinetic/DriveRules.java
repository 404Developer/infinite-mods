package com.hytaleinfinite.api.kinetic;

import java.util.HashMap;
import java.util.Map;

/** One immutable set of server rules shared by source controls, network solving and instruments. */
public record DriveRules(int maxRpm, int moderateRpm, int fastRpm, boolean stressEnabled, int networkLimit,
                         Map<String, Double> impacts, Map<String, Double> capacities,
                         int soundRange, int soundGroups) {
    private static volatile DriveRules active = new DriveRules(256, 30, 100, true, 0, Map.of(), Map.of());

    public DriveRules(int maxRpm, int moderateRpm, int fastRpm, boolean stressEnabled, int networkLimit,
                      Map<String, Double> impacts, Map<String, Double> capacities) {
        this(maxRpm, moderateRpm, fastRpm, stressEnabled, networkLimit, impacts, capacities,
            (int) KineticSounds.RANGE, KineticSounds.PER_PLAYER);
    }

    public DriveRules {
        maxRpm = Math.clamp(maxRpm, 1, 1024);
        moderateRpm = Math.clamp(moderateRpm, 1, 1023);
        fastRpm = Math.clamp(fastRpm, moderateRpm + 1, 1024);
        networkLimit = Math.clamp(networkLimit, 0, 1_000_000);
        soundRange = Math.clamp(soundRange, 0, 32);
        soundGroups = Math.clamp(soundGroups, 1, 16);
        impacts = sanitize(impacts);
        capacities = sanitize(capacities);
    }

    private static Map<String, Double> sanitize(Map<String, Double> overrides) {
        if (overrides == null || overrides.isEmpty()) return Map.of();
        Map<String, Double> values = new HashMap<>();
        overrides.forEach((key, value) -> {
            if (key != null && !key.isBlank() && value != null && Double.isFinite(value)
                    && value >= 0 && value <= 1_000_000) values.put(key, value);
        });
        return Map.copyOf(values);
    }

    public static DriveRules current() { return active; }

    /** Set during server startup before the worlds and their sources are loaded. */
    public static void install(DriveRules rules) { active = java.util.Objects.requireNonNull(rules); }

    public enum Tier {
        NONE("", ""), SLOW("Slow", "#88e49f"), MODERATE("Moderate", "#6ad9ff"), FAST("Fast", "#ffc15d");

        private final String label;
        private final String colour;

        Tier(String label, String colour) {
            this.label = label;
            this.colour = colour;
        }

        public String label() { return label; }
        public String colour() { return colour; }
    }

    public Tier tier(float speed) {
        float rpm = Math.abs(speed);
        return rpm >= fastRpm ? Tier.FAST : rpm >= moderateRpm ? Tier.MODERATE : rpm >= 1 ? Tier.SLOW : Tier.NONE;
    }

    public boolean overLimit(int count) { return networkLimit > 0 && count > networkLimit; }

    public float impact(String id, float base) {
        if (!stressEnabled) return 0;
        var value = impacts.get(id);
        return value == null ? base : value.floatValue();
    }

    public float capacity(String id, float base) {
        var value = capacities.get(id);
        return value == null ? base : value.floatValue();
    }
}
