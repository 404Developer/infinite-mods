package com.hytaleinfinite.circuitry.duct;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A driven inlet, straight casings, six-way junctions with folding panels and terminal grilles. */
public final class IndustrialDucts {
    public static final String FAN = "Circuitry_Duct_Fan";
    public static final String FRAME = "Circuitry_Duct_Frame";
    public static final String COVER = "Circuitry_Duct_Cover";
    public static final String SECTION = "Circuitry_Duct_Section";
    private static final ItemDisplays CARGO = new ItemDisplays();
    private static ComponentType<ChunkStore, DuctDrive> type;
    private static ComponentType<ChunkStore, Outlet> outletType;

    /** Track thin grilles so the collar retracts again if the last adjacent casing goes away. */
    public static final class Outlet implements Component<ChunkStore> {
        private static final BuilderCodec<Outlet> CODEC = BuilderCodec.builder(Outlet.class, Outlet::new)
            .documentation("Fits the grille to the next section. The shutter belongs to the block state.").build();
        private int wait;
        @Override public Outlet clone() { return new Outlet(); }
    }

    private IndustrialDucts() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(DuctDrive.class, "CircuitryDuctDrive", DuctDrive.CODEC);
        outletType = plugin.getChunkStoreRegistry().registerComponent(Outlet.class, "CircuitryDuctOutlet", Outlet.CODEC);
        CarriedComponent.register(FAN, type);
        CarriedComponent.register(COVER, outletType);
        plugin.getCodecRegistry(Interaction.CODEC).register(FixtureUse.ID, FixtureUse.class, FixtureUse.CODEC);
        WrenchInteraction.register(FixtureUse::wrench);
        Inspector.register(IndustrialDucts::inspect);
        SignalInputs.register(FAN);
        SignalReadings.register(FAN, (w, x, y, z, kind) -> {
            var d = at(w, pack(x, y, z));
            return d != null && (kind == SignalReadings.Kind.AUTO || kind == SignalReadings.Kind.ACTIVITY)
                ? new SignalReadings.Reading(SignalReadings.Kind.ACTIVITY, d.working() ? 1 : 0, 1) : null;
        });
        ControlStation.setup(plugin);
    }

    public static void start(JavaPlugin plugin) {
        var drives = new BlockTracker(type) {};
        var outlets = new BlockTracker(outletType) {};
        plugin.getChunkStoreRegistry().registerSystem(drives);
        plugin.getChunkStoreRegistry().registerSystem(outlets);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, DuctDrive::contents, true) {});
        plugin.getEntityStoreRegistry().registerSystem(new FixtureUse.Mount());
        WorldTicks.register(world -> {
            for (long pos : outlets.positions(world)) {
                var grille = BlockEntities.get(outletType, world, x(pos), y(pos), z(pos));
                if (grille == null || grille.wait-- > 0) continue;
                grille.wait = 8;
                if (!awake(world, pos) || !COVER.equals(id(world, pos))) continue;
                String state = Blocks.state(world, x(pos), y(pos), z(pos));
                String next = valve(connected(world, pos), state.endsWith("Shut"));
                if (!next.equals(state)) Blocks.setState(world, x(pos), y(pos), z(pos), next);
            }
            long[] fans = drives.positions(world);
            Arrays.sort(fans);
            var moving = new LongArrayList();
            for (long pos : fans) {
                var d = at(world, pos);
                if (d == null) continue;
                tick(world, pos, d);
                if (d.trip != null) {
                    CARGO.show(world, pos, d.trip.display());
                    moving.add(pos);
                }
            }
            CARGO.keep(world, moving.toLongArray());
        });
        ControlStation.start(plugin);
    }

    static boolean awake(World w, long p) {
        var ref = Blocks.sectionRef(w, x(p), y(p), z(p));
        return ref != null && ref.getStore().getComponent(ref, ChunkStore.REGISTRY.getNonTickingComponentType()) == null;
    }

    static String id(World w, long p) {
        var base = Blocks.withoutState(Blocks.type(w, x(p), y(p), z(p)));
        return base == null ? "" : base.getId();
    }

    static Direction rotated(World w, long p, Direction face) {
        return Direction.of(Blocks.rotate(Blocks.rotation(w, x(p), y(p), z(p)), face.dx, face.dy, face.dz));
    }

    static Direction outward(World w, long p, DuctDrive d) {
        return rotated(w, p, d.reverse ? Direction.DOWN : Direction.UP);
    }

    @Nullable
    public static DuctDrive at(World w, long p) {
        return BlockEntities.get(type, w, x(p), y(p), z(p));
    }

    public static boolean showing(World w, long p) {
        return CARGO.shown(w, x(p), y(p), z(p)).stream().anyMatch(s -> s != null);
    }

    private static boolean connected(World w, long p) {
        var axis = rotated(w, p, Direction.UP);
        return joins(w, offset(p, axis), axis) || joins(w, offset(p, axis.opposite()), axis);
    }

    private static boolean joins(World w, long p, Direction axis) {
        if (!awake(w, p)) return false;
        String neighbour = id(w, p);
        return FRAME.equals(neighbour) || (SECTION.equals(neighbour) || FAN.equals(neighbour) || COVER.equals(neighbour))
            && axis.axis() == rotated(w, p, Direction.UP).axis();
    }

    private static String valve(boolean connected, boolean shut) {
        if (connected) return shut ? "ConnectedShut" : "Connected";
        return shut ? "Shut" : Blocks.DEFAULT_STATE;
    }

    private static void tick(World w, long p, DuctDrive d) {
        d.delivered = false;
        if (!awake(w, p)) {
            d.trip = null;
            return;
        }
        boolean enabled = d.run == DuctDrive.Run.ALWAYS || d.run == DuctDrive.Run.SIGNAL
            && SignalInputs.level(w, x(p), y(p), z(p)) > 0;
        if (!enabled) {
            d.trip = null;
            d.rest = 0;
            d.status = d.run == DuctDrive.Run.SIGNAL ? "Waiting for signal" : "Stopped";
        } else if (d.trip != null) {
            if (d.trip.advance(w, d)) {
                d.trip = null;
                BlockEntities.markChanged(w, x(p), y(p), z(p));
            }
        } else if (d.rest > 0) {
            d.rest--;
        } else {
            d.trip = DuctRoute.plan(w, p, d);
            if (d.trip == null) d.rest = Math.max(1, w.getTps() / 3);
            else d.status = d.trip.description();
        }
        if (d.fitWait-- <= 0) {
            d.connected = connected(w, p);
            d.fitWait = 8;
        }
        String next = !enabled ? valve(d.connected, false) : d.working() ? "Working"
            : d.connected ? "ConnectedBlocked" : "Blocked";
        if (!next.equals(Blocks.state(w, x(p), y(p), z(p)))) Blocks.setState(w, x(p), y(p), z(p), next);
    }

    static int panels(String state) {
        return state.startsWith("Panels") ? Integer.parseInt(state.substring(6)) : 0;
    }

    /** The click is in world space. The mask travels with the rotated block. */
    public static String adjust(World w, long p, Direction face, boolean wrench, boolean crouch) {
        if (!w.isInThread() || !awake(w, p)) return "unavailable";
        String block = id(w, p);
        if (FAN.equals(block)) {
            var d = at(w, p);
            if (d == null) return "legacyFan";
            if (!wrench) {
                d.run = switch (d.run) {
                    case SIGNAL -> DuctDrive.Run.ALWAYS;
                    case ALWAYS -> DuctDrive.Run.STOP;
                    case STOP -> DuctDrive.Run.SIGNAL;
                };
            } else if (crouch) {
                d.reverse = !d.reverse;
            } else {
                if (d.spare != null || d.remainder > 0) return "buffer";
                d.load = switch (d.load) {
                    case ITEMS -> DuctDrive.Load.FLUID;
                    case FLUID -> DuctDrive.Load.POWER;
                    case POWER -> DuctDrive.Load.ITEMS;
                };
            }
            d.trip = null;
            d.delivered = false;
            d.rest = 0;
            BlockEntities.markChanged(w, x(p), y(p), z(p));
            if (!wrench) return d.run.name();
            return crouch ? (d.reverse ? "reverse" : "forward") : d.load.name();
        }
        if (!wrench) return null;
        String state = Blocks.state(w, x(p), y(p), z(p));
        if (FRAME.equals(block)) {
            int mask = panels(state);
            for (var local : Direction.ALL) {
                if (rotated(w, p, local) != face) continue;
                int panel = 1 << local.ordinal();
                int next = crouch ? 0 : mask ^ panel;
                if (!Blocks.setState(w, x(p), y(p), z(p), next == 0 ? Blocks.DEFAULT_STATE : "Panels" + next)) return "unavailable";
                return crouch ? "clear" : (next & panel) == 0 ? "exposed" : "lined";
            }
        } else if (COVER.equals(block) || SECTION.equals(block)) {
            boolean open = crouch || state.endsWith("Shut");
            if (!Blocks.setState(w, x(p), y(p), z(p), valve(state.startsWith("Connected"), !open))) return "unavailable";
            return open ? "open" : "shut";
        }
        return null;
    }

    private static void inspect(World w, int x, int y, int z, List<String> lines) {
        long p = pack(x, y, z);
        String block = id(w, p);
        if (ControlStation.ID.equals(block)) {
            ControlStation.inspect(w, p, lines);
        } else if (FAN.equals(block)) {
            var d = at(w, p);
            if (d == null) {
                lines.add("Refit this older fan to enable transport");
                return;
            }
            lines.add("Fan · " + d.load + " · " + d.run + " · toward " + outward(w, p, d));
            lines.add(d.status);
            if (d.spare != null || d.remainder > 0) lines.add("Remainder held for next delivery");
            lines.add("F changes run mode · Wrench selects cargo · crouch + Wrench reverses");
            lines.add("Draw from behind · finish with a grille and a receiving port");
        } else if (FRAME.equals(block)) {
            int mask = panels(Blocks.state(w, x, y, z));
            var closed = new StringBuilder();
            for (var local : Direction.ALL) {
                if ((mask & 1 << local.ordinal()) != 0) closed.append(' ').append(rotated(w, p, local));
            }
            lines.add(mask == 0 ? "Junction · all six ways open" : "Cladding · closed" + closed);
            lines.add("Wrench a face to fit a panel · crouch + Wrench clears all panels");
        } else if (COVER.equals(block) || SECTION.equals(block)) {
            var dir = rotated(w, p, Direction.UP);
            lines.add((COVER.equals(block) ? "Outlet" : "Straight duct") + " · " + dir + " / " + dir.opposite()
                + (Blocks.state(w, x, y, z).endsWith("Shut") ? " · Shut" : " · Open"));
            lines.add("Wrench toggles the shutter");
        }
    }
}
