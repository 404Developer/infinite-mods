package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PipeConnections;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.signals.Tube.Kind;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The transport clock runs after the signal network, on each world's own thread. */
public final class Tubes {
    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    private static final WorldCache<Tubes> WORLDS = new WorldCache<>();
    private final LongArrayList ready = new LongArrayList();
    private final LongArrayList visible = new LongArrayList();
    private final Long2LongOpenHashMap waiting = new Long2LongOpenHashMap();
    private long step;

    private Tubes() {}

    static void setup(JavaPlugin plugin) {
        Tube.type = plugin.getChunkStoreRegistry().registerComponent(Tube.class, "InfiniteTube", Tube.CODEC);
        PipeConnections.register(Tube.type, PipeConnections.Kind.ITEM, (world, x, y, z, face) -> {
            var tube = Tube.at(world, x, y, z);
            if (tube == null || tube.store()) return false;
            return tube.junction() ? tube.open(face) : tube.output(world, pack(x, y, z)).axis() == face.axis();
        });
        plugin.getCodecRegistry(Interaction.CODEC).register(TubeInteraction.ID, TubeInteraction.class, TubeInteraction.CODEC);
        WrenchInteraction.register(TubeInteraction::wrench);
        ItemLookup.registerProvider(TubePort::lookup);
        BlockMotion.registerStorage("Signals_Dropper", 9, new TubeDevices.Carriage());
        for (String id : List.of("Signals_Hopper", "Signals_Dropper", "Signals_Loading_Tube")) {
            SignalInputs.register(id, TubeDevices::signal);
        }
        for (String id : List.of("Signals_Item_Tube", "Signals_Filter_Tube", "Signals_Loading_Tube",
                "Signals_Distributor", "Signals_Hopper", "Signals_Dropper")) {
            SignalReadings.register(id, Tubes::read);
        }
        for (int i = 1; i < Tube.COLORS.length; i++) {
            SignalReadings.register("Signals_Item_Tube_" + Tube.COLORS[i], Tubes::read);
        }
        Inspector.register(Tubes::inspect);
    }

    static java.util.function.Consumer<World> systems(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(Tube.type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Tube.type, Tube::contents) {});
        plugin.getEntityStoreRegistry().registerSystem(new TubePlacement());
        plugin.getEntityStoreRegistry().registerSystem(new HopperDrops());
        return world -> WORLDS.computeIfAbsent(world, ignored -> new Tubes()).tick(world, tracker);
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
    }

    private void tick(World world, BlockTracker tracker) {
        long now = SignalNetwork.of(world).stepCount();
        if (now == step) {
            return;
        }
        long[] positions = tracker.positions(world);
        if (positions.length == 0) {
            if (!visible.isEmpty()) {
                DISPLAYS.keep(world, positions);
                visible.clear();
            }
            step = now;
            return;
        }
        Arrays.sort(positions);
        while (step < now) {
            step++;
            advance(world, positions);
        }
        draw(world, positions);
    }

    /** All parcels age first, then cross joints, then empty loaders refill. Direction never adds a tick. */
    private void advance(World world, long[] positions) {
        ready.clear();
        waiting.clear();
        for (long pos : positions) {
            Tube tube = Tube.at(world, pos);
            if (tube == null || tube.locked() || tube.cargo == null || tube.retry > 0 && --tube.retry > 0) {
                continue;
            }
            if (tube.progress < Tube.CENTER) {
                tube.progress++;
            } else if (tube.progress < Tube.TRAVEL && !tube.route.isEmpty()) {
                tube.progress++;
            }
            if (tube.progress >= Tube.CENTER && (tube.route.isEmpty()
                    || tube.progress == Tube.CENTER && !TubeRoutes.forward(world, pos, tube, true))) {
                tube.progress = Tube.CENTER;
                tube.route = TubeRoutes.find(world, pos, tube, tube.entry, tube.origin, tube.cargo);
                tube.blocked = tube.route.isEmpty();
                if (tube.blocked) {
                    tube.retry = 4;
                }
            }
            if (tube.progress == Tube.TRAVEL) {
                ready.add(pos);
            }
            changed(world, pos);
        }
        for (int i = 0; i < ready.size(); i++) {
            handOff(world, ready.getLong(i));
        }
        // Competing flows or a newly blocked destination. Retry from the center without losing the item.
        for (int i = 0; i < ready.size(); i++) {
            long pos = ready.getLong(i);
            Tube tube = Tube.at(world, pos);
            if (tube != null && tube.progress == Tube.TRAVEL) {
                tube.route = "";
                tube.progress = Tube.CENTER;
                tube.blocked = true;
            }
        }
        for (long pos : positions) {
            Tube tube = Tube.at(world, pos);
            if (tube == null || tube.locked() || tube.cargo != null || tube.retry > 0 && --tube.retry > 0) {
                continue;
            }
            if (tube.kind == Kind.LOADER) {
                TubeDevices.load(world, pos, tube);
            } else if (tube.kind == Kind.HOPPER) {
                TubeDevices.hopper(world, pos, tube);
            }
        }
    }

    /** A full line can advance together. Wake its immediate upstream neighbour as each owner vacates. */
    private void handOff(World world, long pos) {
        while (true) {
            Tube tube = Tube.at(world, pos);
            if (tube == null || tube.progress != Tube.TRAVEL || tube.route.isEmpty()) {
                return;
            }
            Direction exit = TubeRoutes.first(tube.route);
            if (!TubeRoutes.forward(world, pos, tube, false)) {
                waiting.putIfAbsent(offset(pos, exit), pos);
                return;
            }
            tube.delivered(exit);
            if (!waiting.containsKey(pos)) {
                return;
            }
            pos = waiting.remove(pos);
        }
    }

    private void draw(World world, long[] positions) {
        visible.clear();
        for (long pos : positions) {
            Tube tube = Tube.at(world, pos);
            if (tube == null) {
                continue;
            }
            if (tube.junction()) {
                if (tube.refresh-- <= 0) {
                    tube.refresh = 4;
                    tube.links = TubeRoutes.links(world, pos, tube);
                    Blocks.setState(world, x(pos), y(pos), z(pos), tube.links == 0 ? Blocks.DEFAULT_STATE : "Link" + tube.links);
                }
            } else {
                boolean on = switch (tube.kind) {
                    case LOADER -> tube.cargo != null && !tube.locked();
                    case FILTER -> tube.sample != null;
                    default -> tube.powered;
                };
                Blocks.setState(world, x(pos), y(pos), z(pos), on ? "On" : Blocks.DEFAULT_STATE);
            }
            if (tube.cargo != null) {
                Direction toward = tube.progress <= Tube.CENTER || tube.route.isEmpty()
                    ? tube.entry : TubeRoutes.first(tube.route);
                double distance = Math.abs(tube.progress - Tube.CENTER) / (double) Tube.TRAVEL;
                Vector3d at = new Vector3d(x(pos) + .5 + distance * toward.dx, y(pos) + .38 + distance * toward.dy,
                    z(pos) + .5 + distance * toward.dz);
                DISPLAYS.show(world, pos, new ItemDisplays.Shown(tube.cargo, at, 0, .58f));
                visible.add(pos);
            }
        }
        DISPLAYS.keep(world, visible.toLongArray());
    }

    /** The real, non-pickup representation currently visible in this bore. */
    public static boolean showing(World world, int x, int y, int z, String id) {
        return DISPLAYS.shown(world, x, y, z).stream().anyMatch(s -> !ItemStack.isEmpty(s) && id.equals(s.getItemId()));
    }

    @Nullable
    private static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        Tube tube = Tube.at(world, x, y, z);
        if (tube == null) {
            return null;
        }
        if (kind == SignalReadings.Kind.ITEMS) {
            return tube.store() ? SignalReadings.inventory(tube.inventory())
                : new SignalReadings.Reading(kind, tube.cargo == null ? 0 : 1, 1);
        }
        if (kind == SignalReadings.Kind.ACTIVITY) {
            boolean active = !tube.locked() && !tube.blocked && (tube.cargo != null || tube.cooldown > 0
                || tube.kind == Kind.DROPPER && tube.powered);
            return new SignalReadings.Reading(kind, active ? 1 : 0, 1);
        }
        return null;
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        Tube tube = Tube.at(world, x, y, z);
        if (tube == null) {
            return;
        }
        long pos = pack(x, y, z);
        if (tube.junction()) {
            String label = tube.kind == Kind.DISTRIBUTOR ? "Round robin" : tube.colorName() + " tube";
            lines.add(label + " · " + Integer.bitCount(TubeRoutes.links(world, pos, tube)) + " connected · "
                + Integer.bitCount(tube.closed) + " closed");
            lines.add("Wrench an end to close or reopen it");
        } else {
            Direction out = tube.output(world, pos);
            boolean sideways = tube.kind == Kind.HOPPER && out.dy == 0;
            lines.add("In " + (sideways ? "up and " : "") + name(out.opposite()) + " · Out " + name(out));
            lines.add(switch (tube.kind) {
                case FILTER -> tube.sample == null ? "All items · F sets an example" : "Allow " + Format.items(tube.sample) + " · F empty to clear";
                case LOADER -> "Automatic · F sends one item";
                case HOPPER -> "One every 0.4 s · F adds or takes a stack";
                default -> "One per rising edge · F adds or takes a stack";
            });
        }
        if (tube.locked()) {
            lines.add("Locked by a signal");
        } else if (tube.blocked) {
            lines.add("No open route · Check outlets and filters");
        }
        if (tube.store()) {
            var contents = tube.contents();
            lines.add("Slots " + contents.size() + " / " + tube.inventory().getCapacity());
            for (ItemStack stack : contents) {
                lines.add(Format.items(stack));
            }
        } else if (tube.cargo != null) {
            lines.add(Format.items(tube.cargo) + (tube.route.isEmpty() ? "" : " to " + name(TubeRoutes.first(tube.route))));
        } else if (tube.junction()) {
            lines.add("Empty · 2 blocks per second");
        }
    }

    private static String name(Direction d) {
        return d.name().toLowerCase(Locale.ROOT);
    }
}
