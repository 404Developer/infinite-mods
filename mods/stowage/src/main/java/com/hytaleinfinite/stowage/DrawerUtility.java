package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** Persistent, opt-in settings for one dedicated utility socket. Directions are world faces. */
final class DrawerUtility {
    enum Type {
        Collector, Pusher, Puller, Signal, Overflow, Provider, Spring, Drip, Obsidian;

        String id() { return "Stowage_Drawer_" + name(); }
        static Type of(String id) {
            if (id == null || !id.startsWith("Stowage_Drawer_")) return null;
            for (var t : values()) if (t.id().equals(id)) return t;
            return null;
        }
        boolean manual() { return this == Overflow || this == Provider; }
        boolean timed() { return !manual() && this != Signal; }
        boolean fits(boolean liquid, boolean compact) {
            return switch (this) {
                case Spring, Drip -> liquid;
                case Obsidian -> !liquid && !compact;
                case Overflow, Provider, Collector -> !liquid;
                default -> true;
            };
        }
    }

    private static final List<Integer> RATES = List.of(10, 30, 100);
    static final BuilderCodec<DrawerUtility> CODEC = BuilderCodec.builder(DrawerUtility.class, DrawerUtility::new)
        .append(new KeyedCodec<>("Part", Codec.STRING), (u, v) -> u.type = Type.of(v), u -> u.type == null ? null : u.type.id()).add()
        .append(new KeyedCodec<>("Side", Codec.INTEGER), (u, v) -> u.side = v, u -> u.side).add()
        .append(new KeyedCodec<>("Cell", Codec.INTEGER), (u, v) -> u.cell = v, u -> u.cell).add()
        .append(new KeyedCodec<>("Interval", Codec.INTEGER), (u, v) -> u.rate = v, u -> u.rate).add()
        .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN), (u, v) -> u.enabled = v, u -> u.enabled).add()
        .build();

    private Type type;
    private int side = Direction.UP.ordinal();
    private int cell;
    private int rate = 30;
    private boolean enabled;

    private DrawerUtility() {}
    DrawerUtility(Type type) { this.type = type; }

    Type type() { return type; }
    Direction face() { return Direction.ALL[side]; }
    int cell() { return cell; }
    int rate() { return rate; }
    boolean enabled() { return enabled; }
    boolean due(long tick) { return enabled && type.timed() && tick % rate == 0; }
    boolean signal() { return enabled && type == Type.Signal; }

    boolean valid(int cells, boolean liquid, boolean compact) {
        return type != null && type.fits(liquid, compact) && (!enabled || !type.manual())
            && cell >= 0 && cell < cells && RATES.contains(rate) && side >= 0 && side < Direction.ALL.length;
    }

    DrawerUtility change(String action, int cells) {
        var copy = new DrawerUtility(type);
        copy.cell = action.equals("UtilityCell") ? (cell + 1) % cells : cell;
        copy.side = action.equals("UtilityFace") ? (side + 1) % Direction.ALL.length : side;
        copy.rate = action.equals("UtilityRate") ? RATES.get((RATES.indexOf(rate) + 1) % RATES.size()) : rate;
        copy.enabled = action.equals("UtilityRun") ? !enabled : enabled;
        return copy;
    }
}
