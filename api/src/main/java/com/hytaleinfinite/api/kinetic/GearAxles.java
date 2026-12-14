package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;

/** Axial sockets on a gear. Its teeth engage independently of the sockets. */
public enum GearAxles {
    FIXED("", true, true),
    CLOSED("", false, false),
    FRONT("AxleFront", true, false),
    BACK("AxleBack", false, true),
    BOTH("AxleBoth", true, true);

    private static final Set<String> ADJUSTABLE = new HashSet<>();
    private final String variant;
    private final boolean front;
    private final boolean back;

    GearAxles(String variant, boolean front, boolean back) {
        this.variant = variant;
        this.front = front;
        this.back = back;
    }

    /** Opt into independent sockets. Supply the three axle variants in both spin directions. */
    public static void register(String block) {
        ADJUSTABLE.add(block);
    }

    public static GearAxles of(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        if (base == null || !ADJUSTABLE.contains(base.getId())) {
            return FIXED;
        }
        return switch (type.getCurrentInteractionState()) {
            case "AxleFront", "ReverseAxleFront" -> FRONT;
            case "AxleBack", "ReverseAxleBack" -> BACK;
            case "AxleBoth", "ReverseAxleBoth" -> BOTH;
            case null, default -> CLOSED;
        };
    }

    public boolean allows(boolean atFront) {
        return atFront ? front : back;
    }

    public GearAxles toggle(boolean atFront) {
        return switch (this) {
            case FIXED -> FIXED;
            case CLOSED -> atFront ? FRONT : BACK;
            case BOTH -> atFront ? BACK : FRONT;
            case FRONT -> atFront ? CLOSED : BOTH;
            case BACK -> atFront ? BOTH : CLOSED;
        };
    }

    public String variant() {
        return variant;
    }
}
