package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
import com.hytaleinfinite.kinetic.rail.WagonBody.Part;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Resolve the workshop in the local coordinates of a rigid wagon, independent of the terrain below. */
final class WagonProduction {
    private record Station(long pos, CarriedProduction head, @Nullable Basin basin, @Nullable Burner burner,
                           KineticBlock drive, float rpm) {}

    private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    private record Outlet(Basin basin, @Nullable Direction way, @Nullable ItemPort items, List<FluidPort> liquid) {}

    private final List<Outlet> outlets = new ArrayList<>();
    private final List<Station> stations = new ArrayList<>();
    private final WagonBody body;
    private final DriveRules rules;

    WagonProduction(World world, WagonBody body, RailWorkshopCargo cargo) {
        this.body = body;
        this.rules = DriveRules.current();
        var input = new ArrayList<KineticNetworks.MountedPart>();
        var pieces = new Long2ObjectOpenHashMap<Part>();
        var solid = new LongOpenHashSet();
        int index = 0;
        for (var part : body.parts()) {
            pieces.put(part.local(), part);
            for (long p : body.shape(index++, cargo))
                solid.add(BlockPos.offset(part.local(), BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
            var machine = cargo.production(part);
            if (machine != null && machine.basin() == null) {
                input.add(new KineticNetworks.MountedPart(part.local(), part.id(), part.rotation(), machine.motor()));
            } else if (EnclosedDrives.transmission(BlockType.getAssetMap().getAsset(part.id()))) {
                input.add(new KineticNetworks.MountedPart(part.local(), part.id(), part.rotation(), null));
            }
        }
        for (var part : body.parts()) {
            if (CarriedProduction.BASIN.equals(part.id())) {
                var machine = cargo.production(part);
                if (machine != null && machine.basin() != null) outlets.add(outlet(part, machine, pieces, solid, cargo));
            }
        }
        var speeds = KineticNetworks.of(world).mountedDrive(input);
        for (var piece : input) {
            long pos = piece.position();
            float rpm = speeds.get(pos);
            if (rpm == 0 || piece.source() != null) continue;
            var head = cargo.production(pieces.get(pos));
            if (head == null || head.crank() != null) continue;
            var drive = KineticBlock.of(BlockType.getAssetMap().getAsset(piece.block()));
            if (drive == null) continue;
            if (head.mill() != null) {
                stations.add(new Station(pos, head, null, null, drive, rpm));
                continue;
            }
            if (solid.contains(BlockPos.offset(pos, Direction.DOWN))) continue;
            var bowl = pieces.get(BlockPos.offset(pos, 0, -2, 0));
            var lower = bowl == null ? null : cargo.production(bowl);
            if (lower == null || lower.basin() == null) continue;
            var heater = pieces.get(BlockPos.offset(bowl.local(), Direction.DOWN));
            stations.add(new Station(pos, head, lower.basin(), heater == null ? null : cargo.burner(heater), drive, rpm));
        }
    }

    private static Outlet outlet(Part part, CarriedProduction machine, Long2ObjectOpenHashMap<Part> pieces,
                                 LongOpenHashSet solid, RailWorkshopCargo cargo) {
        var basin = machine.basin();
        var turn = RotationTuple.get(part.rotation());
        var route = basin.route().toWorld(turn);
        long pos = part.local();
        var head = pieces.get(BlockPos.offset(pos, 0, 2, 0));
        boolean posts = head != null && !solid.contains(BlockPos.offset(pos, Direction.UP))
            && (CarriedProduction.MIXER.equals(head.id()) || CarriedProduction.PRESS.equals(head.id()));
        for (var face : SIDES) {
            if (route != Direction.UP && route != face) continue;
            long mouth = BlockPos.offset(pos, face);
            if (solid.contains(mouth)) continue;
            var target = pieces.get(BlockPos.offset(mouth, Direction.DOWN));
            if (route == Direction.UP && (target == null || !CarriedProduction.BASIN.equals(target.id())
                    && !"Kinetic_Depot".equals(target.id()))) continue;
            var local = face.toLocal(turn);
            machine.display(posts, local);
            ItemPort items = null;
            List<FluidPort> liquid = List.of();
            var lower = target == null ? null : cargo.production(target);
            var hold = target == null ? null : cargo.hold(target);
            if (lower != null && lower.basin() != null) {
                var inlet = face.opposite().toLocal(RotationTuple.get(target.rotation()));
                items = lower.basin().port(inlet);
                liquid = lower.basin().fluidPorts(inlet);
            } else if (lower != null && lower.mill() != null) {
                items = lower.mill().port(null);
            } else if (hold != null) {
                items = hold.port(null);
                var valve = hold.fluidPort(null);
                if (valve != null) liquid = List.of(valve);
            }
            return new Outlet(basin, local, items, liquid);
        }
        machine.display(posts, null);
        return new Outlet(basin, basin.route().dy == 0 ? basin.route() : null, null, List.of());
    }

    boolean current(WagonBody wagon) { return body == wagon && rules == DriveRules.current(); }

    boolean advance(World world, RailWorkshopCargo cargo) {
        boolean changed = false;
        float seconds = 1f / Math.max(1, world.getTps());
        for (var outlet : outlets) changed |= outlet.basin.deliver(outlet.way, outlet.items, outlet.liquid);
        for (var station : stations) {
            if (cargo.powered(station.pos) || station.basin != null && cargo.powered(BlockPos.offset(station.pos, 0, -2, 0)))
                continue;
            changed |= station.head.advance(station.basin, station.burner, station.drive, station.rpm, seconds,
                (world.getTick() + station.pos) % 5 == 0);
        }
        return changed;
    }
}
