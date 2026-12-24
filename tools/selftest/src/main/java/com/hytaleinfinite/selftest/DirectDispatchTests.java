package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.monitor.MachineReader;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.signals.LeverInteraction;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.transmission.Transmission.STATION;

/** One receiving station loses its sender, the other is picked up in flight with an empty battery. */
record DirectDispatchTests(SelfTest test, World world, int x, int y, int z) {
    private static final String ITEM = "Ingredient_Bar_Iron";
    private static final int[] PADS = {3, 10, 17, 24};

    void schedule() {
        test.step(0, this::clear);
        test.step(4, () -> { for (int dx : PADS) test.place(x + dx, y, z, STATION, UP); });
        test.step(12, this::frame);
        int link = 3 * world.getTps() + 58;
        test.step(link, this::link);
        int start = link + 2 * world.getTps() + 8;
        test.step(start, this::fill);
        test.step(start + 7, this::release);
        test.step(start + 7 + world.getTps(), this::commit);
        test.step(start + 16 + world.getTps(), () -> replace(24, 0, 5));
        test.step(start + 26 + world.getTps(), () -> restored(24, 0, 743));
        int end = start + 6 * world.getTps();
        test.step(end, this::obstruction);
        test.step(end + 6, this::collect);
        test.step(end + 16, () -> replace(10, 207, 0));
        test.step(end + 26, () -> {
            restored(10, 207, 700);
            clear();
        });
    }

    private void clear() {
        for (int dx = 0; dx <= 27; dx++) for (int dz = -3; dz <= 3; dz++) for (int h = 3; h >= -2; h--) {
            Blocks.place(world, x + dx, y + h, z + dz, "air", UP);
        }
    }

    private void frame() {
        for (int dx : PADS) for (var part : Assemblies.of(world).missing(x + dx, y, z)) {
            test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
        }
    }

    private long pos(int dx) { return BlockPos.pack(x + dx, y, z); }
    private DroneStation pad(int dx) { return Transmission.at(world, x + dx, y, z); }

    private void link() {
        test.place(x + 13, y, z + 2, FieldMachines.PLACER, UP);
        test.place(x + 10, y - 1, z + 1, "Rock_Stone", UP);
        test.place(x + 10, y, z + 1, "Signals_Lever", UP);
        test.place(x + 3, y, z + 1, "Circuitry_Machine_Reader", NORTH);
        for (int dx : PADS) {
            test.expect(Blocks.place(world, x + dx, y - 1, z, "Circuitry_Fluid_Module", ModulePlacement.rotation(UP)),
                "fit a fluid module at direct dock " + dx);
        }
        for (int dx : new int[]{3, 17}) {
            test.expect(Transmission.link(world, pos(dx), pos(dx + 7)), "link the direct route from dock " + dx);
        }
    }

    private void fill() {
        var reader = MachineReader.at(world, x + 3, y, z + 1);
        if (test.expect(reader != null, "a physical reader mounts on the departure pad")) {
            for (int i = 0; i < SignalReadings.Kind.values().length && reader.mode() != SignalReadings.Kind.PROGRESS; i++) {
                reader.cycle(world, x + 3, y, z + 1);
            }
            test.expect(reader.mode() == SignalReadings.Kind.PROGRESS && reader.mode().ordinal() == 5,
                "progress is selectable without changing older measurement ordinals");
        }
        for (int dx : PADS) {
            var pad = pad(dx);
            var bottom = ItemLookup.find(world, x + dx, y, z, DOWN);
            var top = ItemLookup.find(world, x + dx, y, z, UP);
            test.expect(pad.stowed() && pad.fluidEnabled() && !pad.direct() && !pad.allFaces()
                    && !bottom.canInsert() && !top.canExtract(), "split faces and paired flights remain the default");
            pad.allFaces(true);
            pad.direct(true);
            for (var face : Direction.ALL) {
                var items = ItemLookup.find(world, x + dx, y, z, face);
                var tanks = FluidLookup.findAll(world, x + dx, y, z, face);
                test.expect(items.canInsert() && items.canExtract() && tanks.size() == 2
                        && tanks.getFirst().canExtract() && tanks.getLast().canInsert(),
                    "all faces allows both directions for items and liquids at " + dx + " on " + face);
            }
            var inlet = FluidLookup.find(world, x + dx, y, z, DOWN);
            pad.allFaces(false);
            test.expect(inlet != null && inlet.insert("Lava", 1, false) == 0 && !top.canExtract() && !bottom.canInsert(),
                "old connections respect the restored split faces");
            pad.allFaces(true);
            if (dx == 3 || dx == 17) {
                var queue = dx == 3 ? pad.slotPort((short) 14, true) : bottom;
                test.expect(queue.insert(new ItemStack(ITEM, 5), false) == 5 && inlet.insert("Water", 743, false) == 743
                        && pad.insert(pad.cost(), false) == pad.cost(), "load mixed freight through the last slot or the lower face");
            } else {
                test.expect(inlet.insert("Lava", 17, false) == 17, "a separate departure tank stays intact on landing");
                pad.output().setItemStackForSlot((short) 1, new ItemStack("Ingredient_Stick"));
            }
        }
    }

    private void release() {
        for (int dx : new int[]{3, 17}) {
            var source = pad(dx);
            test.expect(source.getAmount() == source.cost() && !source.input().isEmpty() && !source.carrying()
                    && !pad(dx + 7).landing(), "a blocked destination cannot claim or charge a direct load");
            pad(dx + 7).output().clear();
        }
    }

    private void commit() {
        for (int dx : new int[]{3, 17}) {
            var source = pad(dx);
            var dest = pad(dx + 7);
            test.expect(source.contents().isEmpty() && source.getAmount() == 0 && source.sendTank().amount() == 0
                    && dest.landing() && dest.cargoCount() == 5 && dest.fluidCargo() == 743 && dest.output().isEmpty(),
                "only the receiving station owns the paid shipment before touchdown");
            var a = SignalReadings.read(world, x + dx, y, z, SignalReadings.Kind.PROGRESS);
            var b = SignalReadings.read(world, x + dx + 7, y, z, SignalReadings.Kind.PROGRESS);
            var liquid = SignalReadings.read(world, x + dx + 7, y, z, SignalReadings.Kind.FLUID);
            test.expect(liquid != null && liquid.amount() == 17 && liquid.capacity() == 2 * DroneStation.VOLUME,
                "only the waiting dispatch liquid counts before the paid arrival is available");
            test.expect(a != null && a.level() > 1 && a.level() < 15 && a.equals(b)
                    && SignalReadings.read(world, x + dx, y, z, SignalReadings.Kind.ACTIVITY).level() == 15,
                "both progress readers agree and the independent activity channel remains high");
            var clone = dest.clone();
            var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(dest, new ExtraInfo()), new ExtraInfo());
            for (var copy : new DroneStation[]{clone, saved}) {
                test.expect(copy.landing() && copy.progress() == dest.progress() && copy.duration() == dest.duration()
                    && copy.allFaces() && copy.direct() && copy.cargoCount() == 5 && copy.fluidCargo() == 743
                    && copy.slotPort((short) (dx == 3 ? 14 : 0), false).extract(5, s -> true, false) == null,
                    "the committed load, travel clock and both choices survive save and clone");
            }
        }
        test.expect(CabinGlueTests.reload(world, pos(10), ChunkStore.REGISTRY.getData().getComponentType(DroneStation.ID), null),
            "reload the live destination in flight");
        var reader = SignalOutputs.source(Blocks.type(world, x + 3, y, z + 1));
        test.expect(reader != null && reader.sample(world, x + 3, y, z + 1).level() == (int) (pad(10).progress() * 15),
            "the mounted reader powers its outer face proportionally to flight progress");
        test.place(x + 3, y, z, "air", UP);
        pad(10).output().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"));
        test.expect(LeverInteraction.use(world, x + 10, y, z + 1), "hold the independent landing from the destination");
        test.later(5, () -> {
            float held = pad(10).progress();
            test.later(6, () -> {
                test.expect(pad(10).status() == DroneStation.Status.PAUSED && held == pad(10).progress(),
                    "the receiver signal freezes the saved flight without the sender present");
                test.expect(LeverInteraction.use(world, x + 10, y, z + 1), "resume the independent landing");
            });
        });
        remove(24);
    }

    private void obstruction() {
        var pad = pad(10);
        test.expect(!pad.linked() && pad.landing() && pad.status() == DroneStation.Status.FULL && pad.progress() == 1
                && pad.cargoCount() == 5 && pad.takeTank().amount() == 0
                && "Ingredient_Stick".equals(pad.output().getItemStack((short) 0).getItemId()),
            "with the sender gone the arrival waits intact behind an occupied outlet");
        test.expect(pad.slotPort((short) 14, false).extract(5, s -> true, false) == null
                && pad.slotPort((short) 0, false).extract(1, s -> true, false) != null,
            "unblock the landing through a selected slot without gaining access to the incoming cargo");
    }

    private void collect() {
        var items = ItemLookup.find(world, x + 10, y, z, UP);
        var take = FluidLookup.find(world, x + 10, y, z, UP);
        var liquid = SignalReadings.read(world, x + 10, y, z, SignalReadings.Kind.FLUID);
        test.expect(liquid != null && liquid.amount() == 760
                && new ItemStack(ITEM, 5).equals(pad(10).slotPort((short) 14, false).extract(10, s -> true, true))
                && pad(10).slotPort((short) 0, false).extract(1, s -> true, false) == null,
            "direct handoff preserves a sparse last slot and both liquid readings through the live reload");
        var load = items.extract(10, item -> ITEM.equals(item.getItemId()), false);
        test.expect(load != null && load.getQuantity() == 5 && items.extract(1, item -> true, false) == null
                && take != null && take.extract("Water", 43, false) == 43 && take.amount() == 700 && !pad(10).landing()
                && pad(17).contents().isEmpty() && pad(17).sendTank().amount() == 0,
            "collect once from above after a save, obstruction and sender removal, without refunding either sender");
        pad(10).insert(207, false);
        remove(10);
    }

    private void remove(int dx) {
        EnergyDropTests.floor(world, x + dx, y - 2, z);
        var block = Blocks.type(world, x + dx, y, z);
        var drops = block.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(x + dx, y, z), block, 0, drops.getQuantity(), drops.getItemId(),
            drops.getDropListId(), 0, Blocks.sectionRef(world, x + dx, y, z),
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
        EnergyDropTests.inspect(test, world, x + dx, y, z, STATION, dx == 10 ? 207L : 0L);
    }

    @SuppressWarnings("deprecation")
    private void replace(int dx, int energy, int scattered) {
        var items = new SimpleItemContainer((short) 32);
        DroppedItems.collect(world, new Vector3d(x + dx - 2, y - 20, z - 2),
            new Vector3d(x + dx + 3, y + 4, z + 3), ContainerPort.of(items));
        var drops = Containers.stacks(items);
        var stations = drops.stream().filter(s -> STATION.equals(s.getItemId())).toList();
        if (!test.expect(stations.size() == 1 && ItemEnergy.get(stations.getFirst()) == energy
                && drops.stream().filter(s -> ITEM.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == scattered,
            "one dropped station holds " + energy + " E and scatters only its actual items")) return;
        var stack = stations.getFirst();
        ItemMetadataValidation.requireValid(stack.getMetadata());
        var placer = FieldMachines.at(world, x + 13, y, z + 2);
        test.expect(placer != null && !placer.takes(stack) && placer.port(UP).insert(stack, true) == 0,
            "the Placer refuses a stored station instead of losing its payload");
        KeepEnergy.place(world, new PlaceBlockEvent(null, stack, new Vector3i(x + dx, y, z), RotationTuple.NONE));
        test.place(x + dx, y, z, STATION, UP);
    }

    private void restored(int dx, int energy, int water) {
        var pad = pad(dx);
        test.expect(pad != null && pad.contents().isEmpty() && !pad.landing() && !pad.carrying() && pad.getAmount() == energy
                && pad.sendTank().amount() == 17 && "Lava".equals(pad.sendTank().fluid())
                && pad.takeTank().amount() == water && "Water".equals(pad.takeTank().fluid()),
            "replacing a station with " + energy + " E keeps both liquids but no second copy of scattered items");
    }
}
