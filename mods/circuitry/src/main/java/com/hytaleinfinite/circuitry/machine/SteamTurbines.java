package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The burner passes its work to the mounted boilers. Only a turbine can turn steam back into power. */
public final class SteamTurbines {
    public static final String TURBINE = "Circuitry_Steam_Turbine";
    public static final String BOILER = "Circuitry_Steam_Boiler";

    private static ComponentType<ChunkStore, SteamTurbine> type;
    private static ComponentType<ChunkStore, SteamBoiler> boilerType;

    private SteamTurbines() {}

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        type = registry.registerComponent(SteamTurbine.class, SteamTurbine.ID, SteamTurbine.CODEC);
        boilerType = registry.registerComponent(SteamBoiler.class, SteamBoiler.ID, SteamBoiler.CODEC);
        CarriedComponent.register(TURBINE, type);
        BlockMotion.registerFloorFitting(BOILER, (world, pos) -> CarriedComponent.capture(world, pos, boilerType, null));
        EnergyLookup.registerComponent(type);
        FluidLookup.registerComponent(type);
        FluidLookup.registerComponent(boilerType);
        SignalInputs.register(TURBINE);
        SignalInputs.register(BOILER);
        SignalReadings.register(TURBINE, (world, x, y, z, kind) -> {
            var rotor = direct(world, x, y, z);
            return rotor != null && kind == SignalReadings.Kind.ACTIVITY
                ? new SignalReadings.Reading(kind, rotor.working() ? 1 : 0, 1) : null;
        });
        SignalReadings.register(BOILER, (world, x, y, z, kind) -> {
            var jacket = boiler(world, x, y, z);
            return jacket != null && kind == SignalReadings.Kind.ACTIVITY
                ? new SignalReadings.Reading(kind, jacket.working() ? 1 : 0, 1) : null;
        });
        Inspector.register(SteamTurbines::inspect);
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(type, TURBINE, SteamTurbine::setEnergy) {});
        var turbines = new BlockTracker(type) {};
        var boilers = new BlockTracker(boilerType) {};
        registry.registerSystem(turbines);
        registry.registerSystem(boilers);
        WorldTicks.register(world -> {
            for (long pos : boilers.positions(world)) {
                updateBoiler(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
            run(world, turbines.positions(world));
        });
    }

    @Nullable
    static SteamTurbine direct(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    public static SteamTurbine at(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        return direct(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Nullable
    public static Vector3i controller(World world, int x, int y, int z) {
        long pos = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        return direct(world, bx, by, bz) == null ? null : new Vector3i(bx, by, bz);
    }

    @Nullable
    public static SteamBoiler boiler(World world, int x, int y, int z) {
        return boilerType == null ? null : BlockEntities.get(boilerType, world, x, y, z);
    }

    private static Direction outward(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
    }

    /** Read the actual mounting face before a burn, including the first tick after a reload. */
    @Nullable
    private static SteamBoiler mounted(World world, int x, int y, int z, Direction face) {
        var boiler = boiler(world, x, y, z);
        if (boiler == null || outward(world, x, y, z) != face) {
            return null;
        }
        boiler.connect(face.opposite(), SignalInputs.level(world, x, y, z) > 0);
        return boiler;
    }

    @Nullable
    static SteamBoiler.Jackets jackets(World world, int x, int y, int z, Direction face, boolean large) {
        var first = mounted(world, x + face.dx, y, z + face.dz, face);
        var second = large ? mounted(world, x - 3 * face.dx, y, z - 3 * face.dz, face.opposite())
            : mounted(world, x + face.dx, y + 1, z + face.dz, face);
        if (first == null) {
            return second == null ? null : new SteamBoiler.Jackets(second, null);
        }
        return new SteamBoiler.Jackets(first, second);
    }

    private static void updateBoiler(World world, int x, int y, int z) {
        var boiler = boiler(world, x, y, z);
        if (boiler == null) {
            return;
        }
        Direction support = outward(world, x, y, z).opposite();
        var host = Blocks.type(world, x + support.dx, y + support.dy, z + support.dz);
        if (Blocks.isClear(host)) {
            if (Blocks.place(world, x, y, z, "air", Direction.UP)) {
                DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(BOILER, 1));
            }
            return;
        }
        boolean attached = host != null && ModulePlacement.burner(world, x, y, z, support);
        boiler.connect(attached ? support : null, SignalInputs.level(world, x, y, z) > 0);
        if (boiler.update()) {
            BlockEntities.markChanged(world, x, y, z);
        }
        Blocks.setState(world, x, y, z, boiler.working() ? PoweredMachines.WORKING : Blocks.DEFAULT_STATE);
    }

    private record Rotor(long pos, Direction axle, SteamTurbine machine) {
        @Nullable
        Rotor neighbour(Long2ObjectOpenHashMap<Rotor> stations, Direction side) {
            var next = stations.get(BlockPos.offset(pos, side));
            return next != null && next.axle == axle ? next : null;
        }
    }

    /** Rebuild each shaft from its negative end. Signal stops, unloaded chunks and missing frames break the line. */
    private static void run(World world, long[] positions) {
        if (positions.length == 0) {
            return;
        }
        Arrays.sort(positions);
        var stations = new Long2ObjectOpenHashMap<Rotor>(positions.length);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var turbine = direct(world, x, y, z);
            if (turbine == null) {
                continue;
            }
            String idle = Assemblies.idleState(world, x, y, z);
            turbine.begin(world, pos, idle == null || SignalInputs.level(world, x, y, z) > 0);
            if (idle == null) {
                continue;
            }
            if (turbine.paused()) {
                Blocks.setState(world, x, y, z, idle);
                continue;
            }
            Direction axle = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 1, 0, 0));
            stations.put(pos, new Rotor(pos, axle, turbine));
        }
        for (var station : stations.values()) {
            if (station.neighbour(stations, station.axle.opposite()) != null) {
                continue;
            }
            var next = station;
            while (next != null) {
                var line = new ArrayList<SteamTurbine>();
                while (next != null && line.size() < SteamTurbine.LIMIT) {
                    line.add(next.machine);
                    next = next.neighbour(stations, station.axle);
                }
                SteamTurbine.spin(line);
            }
        }
        for (long pos : positions) {
            var station = stations.get(pos);
            if (station == null) {
                continue;
            }
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var turbine = station.machine;
            long sent = EnergyLookup.pushToNeighbours(world, x, y, z, turbine.available());
            if (sent > 0) {
                turbine.extract(sent, false);
            }
            if (sent > 0 || turbine.working()) {
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, turbine.working() ? PoweredMachines.WORKING : Assembly.BUILT);
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var jacket = boiler(world, x, y, z);
        if (jacket != null) {
            if (!jacket.attached()) {
                lines.add("Fit to a finished Bio, Lava or Large Generator");
            } else if (jacket.paused()) {
                lines.add("Paused by a signal");
            } else if (jacket.working()) {
                lines.add("Converting burner heat to " + jacket.madePerTick() + " mB of steam per tick");
            } else if (jacket.water().amount() == 0) {
                lines.add("Pipe water into the bottom or a side");
            } else if (jacket.steam().amount() == jacket.steam().capacity()) {
                lines.add("Drain steam from the top or the outward tap");
            } else {
                lines.add("Waiting for burner heat");
            }
            lines.add("Water " + volume(jacket.water()) + " · Steam " + volume(jacket.steam()));
            if (jacket.attached()) {
                lines.add("Steam exits above and outward. Water enters below and at the sides.");
            }
            return;
        }
        var rotor = direct(world, x, y, z);
        if (rotor == null || !Assemblies.isReady(world, x, y, z)) {
            return;
        }
        lines.add(switch (rotor.status()) {
            case PAUSED -> "Paused by a signal";
            case ENERGY_FULL -> "Connect an electrical load";
            case WATER_FULL -> "Drain water from underneath";
            case IDLE -> "Supply steam from above or a side";
            case WORKING -> Format.number(rotor.madePerTick()) + " E per tick · "
                + rotor.steamPerTick() + " mB of steam per tick · " + Math.round(100 * rotor.efficiency()) + "% efficiency";
        });
        lines.add("Steam " + volume(rotor.steam()) + " · Water " + volume(rotor.water()));
        lines.add("Linked turbines " + rotor.chainSize() + " / " + SteamTurbine.LIMIT + " · Best at 70% steam");
    }

    private static String volume(FluidPort tank) {
        return Format.number(tank.amount()) + " / " + Format.number(tank.capacity()) + " mB";
    }
}
