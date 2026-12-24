package com.hytaleinfinite.circuitry.duct;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A local operator station. Timed modes save seconds remaining, never wall clock timestamps. */
public final class ControlStation implements Component<ChunkStore> {
    public static final String ID = "Circuitry_Industrial_Switch";
    private static final String[] MODES = {"Maintained", "One second", "Five seconds", "Repeat every three seconds", "Four seconds"};
    private static final int[] LEVELS = {15, 1, 5, 10};
    private static ComponentType<ChunkStore, ControlStation> type;
    public static final BuilderCodec<ControlStation> CODEC = BuilderCodec.builder(ControlStation.class, ControlStation::new)
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (s, n) -> s.mode = Math.clamp(n, 0, MODES.length - 1), s -> s.mode)
        .documentation("Maintained, one second, five seconds, repeat or four seconds.").add()
        .append(new KeyedCodec<>("Level", Codec.INTEGER), (s, n) -> s.level = Math.clamp(n, 0, 3), s -> s.level)
        .documentation("Index of the output strength.").add()
        .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN), (s, b) -> s.enabled = b, s -> s.enabled)
        .documentation("Whether the station is running.").add()
        .append(new KeyedCodec<>("Remaining", Codec.DOUBLE), (s, v) -> s.remaining = Math.clamp(v, 0, 5), s -> s.remaining)
        .documentation("Seconds left in this interval.").add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (s, v) -> s.owner = v, s -> s.owner)
        .documentation("Only this player can operate a secured station.").add().build();

    private int mode;
    private int level;
    private double remaining;
    private boolean enabled;
    @Nullable private UUID owner;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(ControlStation.class, "CircuitryStation", CODEC);
        SignalOutputs.register(ID, (world, x, y, z) -> {
            var station = at(world, pack(x, y, z));
            return new SignalOutputs.Output(station == null ? 0 : station.output(), null);
        });
    }

    static void start(JavaPlugin plugin) {
        var tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            for (long p : tracker.positions(world)) {
                if (!IndustrialDucts.awake(world, p)) continue;
                var station = at(world, p);
                if (station == null) continue;
                if (station.enabled && station.mode != 0) {
                    station.advance(1.0 / world.getTps());
                    BlockEntities.markChanged(world, x(p), y(p), z(p));
                }
                station.draw(world, p);
            }
        });
    }

    @Nullable
    public static ControlStation at(World w, long p) {
        return BlockEntities.get(type, w, x(p), y(p), z(p));
    }

    public int output() { return enabled && (mode != 3 || remaining > 2 + 1e-8) ? LEVELS[level] : 0; }
    public boolean secured() { return owner != null; }

    void advance(double dt) {
        remaining -= dt;
        if (remaining > 1e-8) return;
        if (mode == 3) remaining = 3;
        else {
            enabled = false;
            remaining = 0;
        }
    }

    private void draw(World w, long p) {
        String state = output() > 0 ? (secured() ? "LockedOn" : "On") :
            secured() ? "Locked" : enabled ? "Armed" : Blocks.DEFAULT_STATE;
        if (!state.equals(Blocks.state(w, x(p), y(p), z(p)))) Blocks.setState(w, x(p), y(p), z(p), state);
    }

    public static String adjust(World world, long p, UUID actor, boolean wrench, boolean crouch) {
        if (!world.isInThread() || actor == null || !IndustrialDucts.awake(world, p)
                || !ID.equals(IndustrialDucts.id(world, p))) return "unavailable";
        var s = at(world, p);
        if (s == null) return "unavailable";
        String result = s.press(actor, wrench, crouch);
        if (!"denied".equals(result)) {
            BlockEntities.markChanged(world, x(p), y(p), z(p));
            s.draw(world, p);
        }
        return result;
    }

    String press(UUID actor, boolean wrench, boolean crouch) {
        if (owner != null && !owner.equals(actor)) return "denied";
        if (wrench && crouch) {
            owner = owner == null ? actor : null;
            return owner == null ? "public" : "private";
        }
        if (wrench) {
            mode = (mode + 1) % MODES.length;
            enabled = false;
            remaining = 0;
            return "switch" + mode;
        }
        if (crouch) {
            level = (level + 1) % LEVELS.length;
            return "level" + LEVELS[level];
        }
        enabled = !enabled;
        remaining = !enabled ? 0 : switch (mode) {
            case 1 -> 1;
            case 2 -> 5;
            case 3 -> 3;
            case 4 -> 4;
            default -> 0;
        };
        return enabled ? "switchOn" : "switchOff";
    }

    static void inspect(World w, long p, List<String> lines) {
        var s = at(w, p);
        if (s == null) return;
        lines.add(MODES[s.mode] + " · " + (s.secured() ? "Owner only" : "Public"));
        lines.add("Output " + s.output() + " · setting " + LEVELS[s.level] + (s.enabled ? " · running" : " · idle"));
        lines.add("F toggles · crouch + F sets strength · Wrench changes program");
        lines.add("Crouch + Wrench to secure or release");
    }

    @Override
    public ControlStation clone() {
        var copy = new ControlStation();
        copy.mode = mode;
        copy.level = level;
        copy.owner = owner;
        copy.enabled = enabled;
        copy.remaining = remaining;
        return copy;
    }
}
