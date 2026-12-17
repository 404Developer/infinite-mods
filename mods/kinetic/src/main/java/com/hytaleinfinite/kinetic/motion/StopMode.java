package com.hytaleinfinite.kinetic.motion;

/** How a powered assembly is left when its shaft comes to rest. */
public enum StopMode {
    HOLD("Keep attached"), PLACE("Place at stops"), HOME("Place near start");

    private static final StopMode[] ORDER = values();
    private final String label;

    StopMode(String label) { this.label = label; }
    public String label() { return label; }
    public StopMode next() { return ORDER[(ordinal() + 1) % ORDER.length]; }
    public static StopMode read(String name) {
        for (var mode : ORDER) if (mode.name().equals(name)) return mode;
        return HOLD;
    }
}
