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
    private static final Set<String> FITTABLE = new HashSet<>();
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

    /** Fitted covers use a state of the bare drive. A cover is decorative and never a second drop. */
    public static void registerCover(String block) { FITTABLE.add(block); }

    public static boolean fitted(@Nullable BlockType type) {
        if (type == null || !type.isState()) return false;
        String state = type.getCurrentInteractionState();
        return state != null && (state.startsWith("Fitted") || state.startsWith("ReverseFitted"))
            && FITTABLE.contains(Blocks.withoutState(type).getId());
    }

    public static GearAxles of(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        if (base == null || !ADJUSTABLE.contains(base.getId()) && (!fitted(type) || base.getBlockForState("FittedAxleBoth") == null)) {
            return FIXED;
        }
        return switch (type.getCurrentInteractionState()) {
            case "AxleFront", "ReverseAxleFront", "FittedAxleFront", "ReverseFittedAxleFront" -> FRONT;
            case "AxleBack", "ReverseAxleBack", "FittedAxleBack", "ReverseFittedAxleBack" -> BACK;
            case "AxleBoth", "ReverseAxleBoth", "FittedAxleBoth", "ReverseFittedAxleBoth" -> BOTH;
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
