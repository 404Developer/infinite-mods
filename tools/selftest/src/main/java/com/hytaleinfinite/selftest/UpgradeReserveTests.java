package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Fit real loaded Hearts, save, remove the fittings and move each controller by its natural drop. */
record UpgradeReserveTests(SelfTest test, World world, int x, int y, int z) {
    private static final String LARGE = "Circuitry_Large_Generator";
    private static final String BANK = "Circuitry_Bank_Module";

    void schedule() {
        new Rig(x + 3, MiningMachines.LASER, MiningMachine.ID, 4_520_000, 4024).schedule();
        new Rig(x + 10, FieldMachines.PLACER, FieldMachine.ID, 5_000_000, 53_000).schedule();
        new Rig(x + 17, LARGE, Generator.ID, 5_500_000, 3_000).schedule();
        new Rig(x + 24, Transmission.STATION, DroneStation.ID, 64_532_768, 73_000).schedule();
    }

    private final class Rig {
        final int bx;
        final String id, component;
        final long capacity, rate;
        final List<Long> plugs = new ArrayList<>();
        Long bank;

        Rig(int bx, String id, String component, long capacity, long rate) {
            this.bx = bx;
            this.id = id;
            this.component = component;
            this.capacity = capacity;
            this.rate = rate;
        }

        void schedule() {
            test.step(0, this::clear);
            test.step(4, () -> place(ItemEnergy.with(new ItemStack(id), capacity - rate, capacity)));
            test.step(12, () -> {
                for (var part : Assemblies.of(world).missing(bx, y, z)) {
                    test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
                }
            });
            int ready = 3 * world.getTps() + 58;
            test.step(ready, this::fit);
            test.step(ready + 5, this::load);
            test.step(ready + 15, this::charge);
            test.step(ready + 21, this::unfit);
            test.step(ready + 28, this::remove);
            int pickup = ready + 28 + world.getTps();
            test.step(pickup, this::replace);
            test.step(pickup + 11, () -> {
                test.expect(machine() != null && machine().getAmount() == capacity && machine().insert(1, true) == 0,
                    id + " re-placed without its fittings retains all charge and rejects extra power");
                clear();
            });
        }

        void clear() {
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int h = 4; h >= -3; h--) {
                Blocks.place(world, bx + dx, y + h, z + dz, "air", UP);
            }
        }

        EnergyStorage machine() {
            return switch (id) {
                case MiningMachines.LASER -> MiningMachines.at(world, bx, y, z);
                case FieldMachines.PLACER -> FieldMachines.at(world, bx, y, z);
                case LARGE -> Generators.at(world, bx, y, z);
                default -> Transmission.at(world, bx, y, z);
            };
        }

        void place(ItemStack stack) {
            KeepEnergy.place(world, new PlaceBlockEvent(null, stack, new Vector3i(bx, y, z), RotationTuple.NONE));
            test.place(bx, y, z, id, UP);
        }

        void fit() {
            test.expect(Assemblies.isReady(world, bx, y, z) && machine().getAmount() == capacity - rate && machine().insert(1, true) == 0,
                id + " accepts carried energy before the rack is present");
            int count = id.equals(Transmission.STATION) ? 2 : 1;
            for (Direction face : Direction.ALL) {
                int a = bx + face.dx, b = y + face.dy, c = z + face.dz;
                if (!Blocks.isClear(Blocks.type(world, a, b, c))) continue;
                if (Blocks.place(world, a, b, c, "Circuitry_Heart_Module", ModulePlacement.rotation(face.opposite()))) {
                    plugs.add(BlockPos.pack(a, b, c));
                    if (plugs.size() == count) break;
                }
            }
            test.expect(plugs.size() == count, id + " has room for its Hearts");
            // Both exposed controller faces of a Drone Station already hold Hearts.
            long origin = BlockPos.pack(bx, y, z);
            tryBank(origin);
            for (long part : Assemblies.parts(world, origin)) if (bank == null) tryBank(part);
            test.expect(bank != null, id + " accepts a Power Bank Extender alongside its Hearts");
        }

        void tryBank(long support) {
            for (Direction face : Direction.ALL) {
                long pos = BlockPos.offset(support, face);
                int a = BlockPos.x(pos), b = BlockPos.y(pos), c = BlockPos.z(pos);
                if (Blocks.isClear(Blocks.type(world, a, b, c))
                        && ModulePlacement.support(world, a, b, c, BANK, face.opposite()) == face.opposite()
                        && Blocks.place(world, a, b, c, BANK, ModulePlacement.rotation(face.opposite()))) {
                    bank = pos;
                    return;
                }
            }
        }

        void load() {
            for (int i = 0; i < plugs.size(); i++) {
                int count = plugs.size() == 1 ? 1 : i == 0 ? 29 : 2;
                var data = new BsonDocument("Heart", BsonBoolean.TRUE)
                    .append("Fittings", new BsonString(String.join(",", Collections.nCopies(count, Batteries.CAPACITOR))));
                test.expect(CabinGlueTests.reload(world, plugs.get(i), ChunkStore.REGISTRY.getData().getComponentType("CircuitryModule"), data),
                    id + " loads a Heart with " + count + " capacitor fittings");
            }
        }

        void charge() {
            var device = machine();
            if (device instanceof Generator generator) {
                var out = EnergyLookup.find(world, bx, y, z, UP);
                test.expect(generator.canInsert() && out != null && !out.canInsert() && out.insert(1, false) == 0
                        && out.extract(20_000, true) == 7_096 && BlockSides.setEnergy(world, bx, y, z, UP, SideMode.IMPORT),
                    "the Bank and Capacitor keep default generator faces export-only at 7,096 E/t");
                device = EnergyLookup.find(world, bx, y, z, UP);
                test.expect(device != null && device.canInsert() && !device.canExtract() && device.extract(1, false) == 0,
                    "a generator face set to import can charge through fitted transfer bonuses");
            }
            long available = device.insert(Long.MAX_VALUE, true);
            test.expect(device.getCapacity() == capacity && available == rate
                    && device.insert(Long.MAX_VALUE, false) == rate && device.getAmount() == capacity,
                id + " combines capacitor and Power Bank Extender bonuses to storage and transfer, got "
                    + device.getAmount() + " / " + device.getCapacity() + " E at " + available + " E/t");
            if (machine() instanceof Generator generator) {
                test.expect(generator.extract(20_000, false) == 7_096 && device.insert(1, false) == 0
                        && generator.getAmount() == capacity - 7_096 && BlockSides.setEnergy(world, bx, y, z, UP, SideMode.EXPORT),
                    "the generator retains its output allowance after charging and shares one inlet budget");
                generator.setEnergy(capacity);
            }
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(bx, y, z), ChunkStore.REGISTRY.getData().getComponentType(component), null)
                && machine().getAmount() == capacity, id + " reloads fully charged before its rack is scanned");
        }

        void unfit() {
            for (long plug : plugs) test.place(BlockPos.x(plug), BlockPos.y(plug), BlockPos.z(plug), "air", UP);
            if (bank != null) test.place(BlockPos.x(bank), BlockPos.y(bank), BlockPos.z(bank), "air", UP);
            // These test rigs float at y=234. Keep the real drops nearby until they can be collected.
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                int top = Math.abs(dx) == 3 || Math.abs(dz) == 3 ? 2 : -3;
                for (int h = -3; h <= top; h++) Blocks.place(world, bx + dx, y + h, z + dz, "Rock_Stone", UP);
            }
        }

        void remove() {
            test.expect(machine().getAmount() == capacity && machine().insert(1, true) == 0, id + " retains charge after unmounting");
            if (machine() instanceof Generator generator) {
                test.expect(!generator.canInsert() && generator.extract(20_000, true) == 4_096,
                    "unmounting closes generator input and restores the original output limit");
            }
            var block = Blocks.type(world, bx, y, z);
            var drops = block.getGathering().getBreaking();
            BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(bx, y, z), block, 0, drops.getQuantity(), drops.getItemId(),
                drops.getDropListId(), 0, Blocks.sectionRef(world, bx, y, z),
                world.getEntityStore().getStore(), world.getChunkStore().getStore());
        }

        void replace() {
            var items = new SimpleItemContainer((short) 48);
            DroppedItems.collect(world, new Vector3d(bx - 2, y - 3, z - 2), new Vector3d(bx + 3, y + 4, z + 3), ContainerPort.of(items));
            var found = Containers.stacks(items).stream().filter(s -> id.equals(s.getItemId())).toList();
            if (test.expect(found.size() == 1 && found.getFirst().getQuantity() == 1 && ItemEnergy.get(found.getFirst()) == capacity,
                    id + " drops once with all stored energy, got " + found.stream().map(ItemEnergy::get).toList())) place(found.getFirst());
        }
    }
}
