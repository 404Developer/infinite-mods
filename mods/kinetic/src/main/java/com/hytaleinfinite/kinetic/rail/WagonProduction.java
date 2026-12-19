package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.energy.MountedEnergy;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.crafting.CraftingWall;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.logistics.MountedChutes;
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

    private record Face(long pos, CarriedProduction machine) {}
    private final List<Face> faces = new ArrayList<>();
    private final CraftingWall.Mounted wall = new CraftingWall.Mounted();
    private final List<Outlet> outlets = new ArrayList<>();
    private final List<Station> stations = new ArrayList<>();
    @Nullable private final MountedEnergy electrical;
    @Nullable private final MountedChutes chutes;
    private final WagonBody body;
    private final DriveRules rules;

    WagonProduction(World world, WagonBody body, RailWorkshopCargo cargo) {
        this.body = body;
        this.rules = DriveRules.current();
        var input = new ArrayList<KineticNetworks.MountedPart>();
        var pieces = new Long2ObjectOpenHashMap<Part>();
        var column = new ArrayList<MountedChutes.Segment>();
        var appliances = new ArrayList<MountedEnergy.Part>();
        var solid = new LongOpenHashSet();
        int index = 0;
        for (var part : body.parts()) {
            pieces.put(part.local(), part);
            var power = cargo.electrical(part);
            if (power != null) appliances.add(new MountedEnergy.Part(part.local(), part.rotation(), power));
            for (long p : body.shape(index++, cargo))
                solid.add(BlockPos.offset(part.local(), BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
            var machine = cargo.production(part);
            if (machine != null && machine.chute() != null) {
                var chute = machine.chute();
                column.add(new MountedChutes.Segment(part.local(), chute, chute.outlet().toWorld(RotationTuple.get(part.rotation()))));
            } else if (machine != null && machine.basin() == null) {
                input.add(new KineticNetworks.MountedPart(part.local(), part.id(), part.rotation(), machine.motor()));
            } else if (EnclosedDrives.transmission(BlockType.getAssetMap().getAsset(part.id()))) {
                String block = CoachFittings.shift(part.id()) ? CoachFittings.model(part, cargo.active(part)) : part.id();
                input.add(new KineticNetworks.MountedPart(part.local(), block, part.rotation(), null));
            }
        }
        for (var part : body.parts()) {
            if (CarriedProduction.BASIN.equals(part.id())) {
                var machine = cargo.production(part);
                if (machine != null && machine.basin() != null) outlets.add(outlet(part, machine, pieces, solid, cargo));
            }
        }
        electrical = appliances.isEmpty() ? null : new MountedEnergy(appliances);
        var speeds = KineticNetworks.of(world).mountedDrive(input);
        chutes = column.isEmpty() ? null : new MountedChutes(column, new MountedChutes.Connections() {
            @Override public boolean clear(long pos) { return !solid.contains(pos); }
            @Override public boolean powered(long pos) { return cargo.powered(pos); }

            @Override public float fan(long pos, Direction front) {
                var target = pieces.get(pos);
                if (target == null || !CarriedProduction.FAN.equals(target.id())) return 0;
                var fan = KineticBlock.of(BlockType.getAssetMap().getAsset(target.id()));
                return fan != null && fan.front(RotationTuple.get(target.rotation())) == front ? speeds.get(pos) : 0;
            }

            @Override @Nullable public ItemPort port(long pos, Direction inlet) {
                var target = pieces.get(pos);
                // Links to other chutes go through the timed path, not a second inventory transfer.
                return target == null || CarriedProduction.isChute(target.id()) ? null : destination(target, inlet, cargo);
            }
        });
        for (var piece : input) {
            long pos = piece.position();
            float rpm = speeds.get(pos);
            if (piece.source() != null || CarriedProduction.FAN.equals(piece.block())) continue;
            var head = cargo.production(pieces.get(pos));
            if (head == null || head.crank() != null) continue;
            var face = head.crafter();
            if (face != null) {
                var front = MechanicalCrafters.front(RotationTuple.get(piece.rotation()));
                var arrow = face.arrow().direction(front);
                var target = pieces.get(BlockPos.offset(pos, arrow));
                wall.add(pos, face, front, rpm, destination(target, arrow.opposite(), cargo));
                faces.add(new Face(pos, head));
                continue;
            }
            if (rpm == 0) continue;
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
        if (!faces.isEmpty()) {
            int i = 0;
            for (var part : body.parts()) {
                int slot = i++;
                var table = cargo.bench(part);
                if (table == null) continue;
                var type = BlockType.getAssetMap().getAsset(part.id());
                var bench = table.installed();
                if (type == null || type.getBench() == null || bench == null) continue;
                for (long p : body.shape(slot, cargo)) {
                    long cell = BlockPos.offset(part.local(), BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
                    wall.install(cell, type.getBench().getId(), bench);
                }
            }
        }
    }

    @Nullable private static ItemPort destination(@Nullable Part target, Direction side, RailWorkshopCargo cargo) {
        if (target == null || BlockMotion.activeStorage(target.id()) != null) return null;
        var inlet = side.toLocal(RotationTuple.get(target.rotation()));
        var power = cargo.electrical(target);
        if (power != null) return power.items(inlet);
        var machine = cargo.production(target);
        if (machine != null && machine.crafter() != null) return machine.crafter().port(inlet);
        if (machine != null && machine.chute() != null) return machine.chute().port(inlet);
        if (machine != null && machine.basin() != null) return machine.basin().port(inlet);
        if (machine != null && machine.mill() != null) return machine.mill().port(inlet);
        var hold = cargo.hold(target);
        return hold == null ? null : hold.port(inlet);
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
            ItemPort items = destination(target, face.opposite(), cargo);
            List<FluidPort> liquid = List.of();
            var lower = target == null ? null : cargo.production(target);
            var power = target == null ? null : cargo.electrical(target);
            var hold = target == null ? null : cargo.hold(target);
            if (lower != null && lower.basin() != null) {
                var inlet = face.opposite().toLocal(RotationTuple.get(target.rotation()));
                liquid = lower.basin().fluidPorts(inlet);
            } else if (power != null) {
                var inlet = power.fluid(face.opposite().toLocal(RotationTuple.get(target.rotation())));
                if (inlet != null) liquid = List.of(inlet);
            } else if (hold != null && BlockMotion.activeStorage(target.id()) == null) {
                var valve = hold.fluidPort(null);
                if (valve != null) liquid = List.of(valve);
            }
            return new Outlet(basin, local, items, liquid);
        }
        machine.display(posts, null);
        return new Outlet(basin, basin.route().dy == 0 ? basin.route() : null, null, List.of());
    }

    @Nullable ItemDisplays.Shown sample(long local) { return wall.sample(local); }

    boolean current(WagonBody wagon) { return body == wagon && rules == DriveRules.current(); }

    boolean advance(World world, long origin, RailWorkshopCargo cargo) {
        boolean changed = chutes != null && chutes.advance();
        if (!faces.isEmpty()) {
            for (var face : faces) changed |= face.machine.signal(cargo.powered(face.pos));
            changed |= wall.advance(world, origin);
        }
        float seconds = 1f / Math.max(1, world.getTps());
        if (electrical != null) changed |= electrical.advance(seconds, cargo::powered);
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
