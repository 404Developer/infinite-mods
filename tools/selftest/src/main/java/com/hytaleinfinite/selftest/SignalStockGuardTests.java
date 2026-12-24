package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A resting picture alone cannot certify a device, its supports or its internal slots. */
final class SignalStockGuardTests {
    private static final String STONE = "Rock_Stone", TUBE = "Signals_Item_Tube", DROP = "Signals_Dropper";
    private static final String DEVICE = "Signals_Utility_Dispenser", PLATE = "Signals_Heavy_Weighted_Pressure_Plate";
    private final SelfTest test;
    private final World world;
    private final Rig wall, nozzle, sideways, denied, late, bare, above, moving;
    private final Rig full, returns, program, sample, cargo, closed, turns, delay;
    private final Rig operation, filtered, pressed, manual, powered, dark, adjacent, deniedCut;
    private final Rig foreign, marked, unbound, generated, reloaded, rewired, blocked, pulse;
    private final List<Rig> fresh, guarded;

    SignalStockGuardTests(ConstructionCatalogueTests plot) {
        world = plot.world();
        test = plot.test();
        wall = plot.new Rig(4, "Signals_Diode", 236);
        nozzle = plot.new Rig(5, DROP, 236);
        sideways = plot.new Rig(6, PLATE, 236);
        denied = plot.new Rig(7, DEVICE, 236);
        late = plot.new Rig(8, "Signals_Loading_Tube", 236);
        bare = plot.new Rig(9, "Signals_AND", 236);
        above = plot.new Rig(10, "Signals_Pressure_Plate", 236);
        moving = plot.new Rig(11, DROP, 236);
        fresh = List.of(wall, nozzle, sideways, denied, late, bare, above, moving);
        full = plot.new Rig(12, DROP, 236);
        returns = plot.new Rig(13, DEVICE, 236);
        program = plot.new Rig(14, DEVICE, 236);
        sample = plot.new Rig(15, "Signals_Filter_Tube", 236);
        cargo = plot.new Rig(16, TUBE, 236);
        closed = plot.new Rig(17, "Signals_Item_Tube_Pink", 236);
        turns = plot.new Rig(18, "Signals_Distributor", 236);
        delay = plot.new Rig(19, "Signals_Repeater", 236);
        operation = plot.new Rig(0, "Signals_Bundled_Gate", 246);
        filtered = plot.new Rig(1, PLATE, 246);
        pressed = plot.new Rig(2, "Signals_Light_Weighted_Pressure_Plate", 246);
        manual = plot.new Rig(3, "Signals_Gate", 246);
        powered = plot.new Rig(4, "Signals_Trapdoor", 246);
        dark = plot.new Rig(5, "Signals_Data_Register", 246);
        adjacent = plot.new Rig(6, "Signals_Loading_Tube", 246);
        deniedCut = plot.new Rig(7, "Signals_Comparator", 246);
        foreign = plot.new Rig(8, DEVICE, 246);
        marked = plot.new Rig(9, TUBE, 246);
        unbound = plot.new Rig(10, "Signals_Pressure_Plate", 246);
        generated = plot.new Rig(11, DROP, 246);
        reloaded = plot.new Rig(12, DEVICE, 246);
        rewired = plot.new Rig(13, "Signals_Comparator", 246);
        blocked = plot.new Rig(14, "Signals_Toggle_Gate", 246);
        pulse = plot.new Rig(15, DEVICE, 246);
        guarded = List.of(full, returns, program, sample, cargo, closed, turns, delay, operation, filtered, pressed,
            manual, powered, dark, adjacent, deniedCut, foreign, marked, unbound, generated, reloaded, rewired, blocked, pulse);
    }

    private static Vector3i at(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private ItemContainer slots(Rig r) { return BlockMotion.activeStorage(r.id).slots(world, r.px, r.py, r.pz); }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    void run(PretendPlayer visitor, Runnable next) {
        fresh.forEach(r -> r.build(visitor));
        guarded.forEach(r -> r.build(visitor, r != unbound));
        for (var r : List.of(wall, nozzle, sideways, bare)) test.place(r.px, r.py - 1, r.pz, "air", Direction.UP);
        for (var r : List.of(wall, nozzle, sideways)) test.place(r.px, r.py, r.pz + 1, STONE, Direction.UP);
        test.place(moving.px + 1, moving.py, moving.pz, TUBE, Direction.UP);
        test.later(6, () -> {
            fresh.forEach(Rig::frame);
            guarded.forEach(Rig::frame);
        });
        test.when(() -> fresh.stream().allMatch(Rig::ready) && guarded.stream().allMatch(Rig::ready),
            8 * world.getTps(), () -> install(visitor, next));
    }

    private void install(PretendPlayer visitor, Runnable next) {
        for (var r : guarded) {
            if (r == generated) test.place(r.px, r.py, r.pz, r.id, Direction.UP);
            else test.expect(visitor.place(new ItemStack(r.id), at(r), RotationTuple.NONE),
                "builder fits " + r.id + " in protected lane " + r.px + "/" + r.pz);
        }
        test.place(powered.px + 1, powered.py, powered.pz, "Signals_Constant", Direction.UP);
        test.place(dark.px + 1, dark.py - 1, dark.pz, STONE, Direction.UP);
        test.place(dark.px + 1, dark.py, dark.pz, "Signals_Wire", Direction.UP);
        test.place(adjacent.px + 1, adjacent.py, adjacent.pz, DROP, Direction.UP);
        DroppedItems.drop(world, above.px + .5, above.py + .2, above.pz + .5, new ItemStack(STONE));
        DroppedItems.drop(world, pressed.px + .5, pressed.py + .2, pressed.pz + .5, new ItemStack(STONE));
        var claim = new AtomicBoolean();
        var race = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.PLACER.equals(c.action())) return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE && c.x() == denied.px
                    && c.z() == denied.pz && c.y() == denied.py - 1) {
                claim.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.PLACE && c.x() == late.px && c.z() == late.pz
                    && c.y() == late.py && late.placer().progressShare() > .9 && race.compareAndSet(false, true))
                test.place(late.px + 1, late.py, late.pz, TUBE, Direction.UP);
            return MachinePermissions.Decision.PASS;
        });
        for (var r : fresh) {
            var input = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            test.expect(input != null && input.insert(new ItemStack(r.id), false) == 1, "stage fresh isolated " + r.id);
            r.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(claim.get() && race.get(), "a denied pad and a newly connected tube both interrupt placement");
            for (var r : List.of(sideways, denied, late, bare, above, moving)) {
                test.expect(type(r) == BlockType.EMPTY && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))) && (r == above || clean(r)),
                    "leave unsupported, loaded, connected or denied stock untouched at " + r.px + "/" + r.pz + " " + r.id);
                r.placer().setEnergy(0);
            }
            for (var r : List.of(wall, nozzle)) {
                var pose = Blocks.rotation(world, r.px, r.py, r.pz);
                test.expect(r.id.equals(type(r).getId()) && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                        && Direction.DOWN.toWorld(pose) == Direction.SOUTH && Direction.SOUTH.toWorld(pose) == Direction.UP,
                    "direct " + r.id + " away from the only dry wall");
            }
            exercise(visitor, next);
        });
    }

    private <T extends Component<ChunkStore>> void edit(Rig r, ComponentType<ChunkStore, T> type, String field, BsonValue value) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode(ref.getStore().getComponent(ref, type), new ExtraInfo()).asDocument();
        saved.put(field, value);
        ref.getStore().replaceComponent(ref, type, codec.decode(saved, new ExtraInfo()));
    }

    private boolean move(Rig r, Direction face) {
        long pad = BlockPos.offset(pos(r), face);
        return BlockMotion.move(world, Map.of(pad, BlockPos.offset(pad, face)), 0);
    }

    private void exercise(PretendPlayer visitor, Runnable next) {
        var registry = ChunkStore.REGISTRY.getData();
        var tube = registry.getComponentType("InfiniteTube");
        var logic = registry.getComponentType("InfiniteSignalLogic");
        var sensor = registry.getComponentType("InfiniteSignalSensor");
        var stack = new ItemStack(STONE, 3);
        slots(full).setItemStackForSlot((short) 8, stack);
        slots(returns).setItemStackForSlot((short) 8, stack);
        test.expect(BlockMotion.restoreStorageSetting(world, pos(program), 2), "change the empty dispenser's program");
        edit(sample, tube, "Sample", ItemStack.CODEC.encode(stack.withQuantity(1), new ExtraInfo()));
        edit(cargo, tube, "Cargo", ItemStack.CODEC.encode(stack.withQuantity(1), new ExtraInfo()));
        edit(closed, tube, "Closed", new BsonInt32(1));
        edit(turns, tube, "Turns", new BsonInt32(9));
        edit(delay, logic, "Delay", new BsonInt32(3));
        edit(operation, logic, "Operation", new BsonInt32(2));
        edit(filtered, sensor, "Filter", new BsonString(STONE));
        test.expect(Blocks.setState(world, manual.px, manual.py, manual.pz, "Manual"), "the hand-operated gate opens");
        var stamp = BlockModule.getBlockEntity(world, foreign.px, foreign.py, foreign.pz);
        stamp.getStore().putComponent(stamp, PlacedByInteractionComponent.getComponentType(),
            new PlacedByInteractionComponent(new UUID(0, 603)));
        var ref = BlockModule.getBlockEntity(world, marked.px, marked.py, marked.pz);
        ref.getStore().ensureAndGetComponent(ref, LaserEndpoint.getComponentType());
        var output = blocked.breaker().output();
        for (short i = 0; i < output.getCapacity(); i++) output.setItemStackForSlot(i, stack);
        test.expect(!move(wall, Direction.SOUTH) && !move(filtered, Direction.DOWN) && !move(deniedCut, Direction.DOWN),
            "movement cannot detach the wall diode, weighted plate or comparator");
        var claim = new AtomicBoolean();
        var late = new AtomicBoolean();
        var pending = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.BREAKER.equals(c.action())) return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE && c.x() == deniedCut.px && c.z() == deniedCut.pz
                    && c.y() == deniedCut.py - 1 && deniedCut.breaker().progressShare() > .9) {
                claim.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.BREAK && c.y() == rewired.py) {
                if (c.z() == rewired.pz && c.x() == rewired.px && rewired.breaker().progressShare() > .9 && late.compareAndSet(false, true))
                    edit(rewired, logic, "Boundary", new BsonInt32(1 << 9));
                if (c.z() == pulse.pz && c.x() == pulse.px && pulse.breaker().progressShare() > .9 && pending.compareAndSet(false, true))
                    BlockMotion.restoreStorageSetting(world, pos(pulse), 16);
            }
            return MachinePermissions.Decision.PASS;
        });
        var event = BreakGuard.observe(world, at(reloaded), () -> slots(reloaded).setItemStackForSlot((short) 0, stack));
        guarded.forEach(r -> r.breaker().setEnergy(5240));
        for (var r : List.of(wall, nozzle)) r.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            policy.close();
            event.close();
            test.expect(claim.get() && late.get() && pending.get() && visitor.ref().getUuid().equals(event.actor()),
                "a backing claim, section boundary, queued pulse and late inventory change all reach final contact");
            test.expect("Open".equals(Blocks.state(world, powered.px, powered.py, powered.pz))
                    && Blocks.state(world, pressed.px, pressed.py, pressed.pz).startsWith("Level"),
                "the live hatch and weighted plate retain power");
            var items = SignalReadings.read(world, cargo.px, cargo.py, cargo.pz, SignalReadings.Kind.ITEMS);
            test.expect(items != null && items.amount() == 1 && stack.equals(slots(full).getItemStack((short) 8))
                    && stack.equals(slots(returns).getItemStack((short) 8)) && stack.equals(slots(reloaded).getItemStack((short) 0))
                    && BlockMotion.storageSetting(world, pos(program)) == 2,
                "the tube payload, last tray slots, new supply and empty device's program all survive");
            for (var r : guarded) {
                test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.breaker().getAmount() == 5240
                        && (r == blocked ? Containers.stacks(output).size() == output.getCapacity() : r.breaker().output().isEmpty())
                        && (r == pressed || clean(r)), "keep configured, active or protected " + r.id + " at " + r.px + "/" + r.pz);
                r.breaker().setEnergy(0);
            }
            for (var r : List.of(wall, nozzle))
                test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                        && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))) && clean(r),
                    "recover one wall-mounted " + r.id);
            test.expect(move(wall, Direction.SOUTH), "the former diode backing is free after recovery");
            next.run();
        });
    }
}
