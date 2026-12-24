package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3i;

record FieldFixtureTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<Integer> HOSTS = List.of(3, 9, 15, 21, 26);
    private static final String CHEST = "Furniture_Crude_Chest_Small", STONE = "Rock_Stone";
    private static final String BENCH = "Bench_WorkBench", COBBLE = "Rock_Stone_Cobble";
    private static final int PLACE = 5, DIG = 14, BEAM = 21;

    void run(PretendPlayer visitor, Runnable next) {
        for (int dx : HOSTS) {
            if (dx == 9) {
                install(visitor, dx, PLACE, FieldMachines.PLACER);
                install(visitor, dx, DIG, FieldMachines.BREAKER);
            } else {
                put(dx, PLACE, FieldMachines.PLACER);
                put(dx, DIG, FieldMachines.BREAKER);
            }
            for (int row : List.of(PLACE, DIG)) {
                for (int ix = dx - 1; ix <= dx + 1; ix++) {
                    test.place(x + ix, y - 1, z + row + 1, STONE, Direction.UP);
                }
            }
            put(dx, DIG + 1, dx == 9 ? BENCH : dx == 21 ? STONE : CHEST);
        }
        for (int dx : List.of(6, 12)) {
            put(dx, PLACE, FieldMachines.PLACER);
            test.place(x + dx, y - 1, z + PLACE + 1, STONE, Direction.UP);
        }
        put(20, PLACE + 1, STONE);
        put(3, BEAM, MiningMachines.LASER);
        put(3, BEAM + 4, STONE);
        for (int dx : List.of(2, 3, 4)) for (int dz = BEAM + 2; dz <= BEAM + 5; dz++) {
            test.place(x + dx, y - 1, z + dz, STONE, Direction.UP);
        }
        test.later(6, () -> {
            for (int dx : HOSTS) for (int row : List.of(PLACE, DIG, BEAM)) {
                if (row == BEAM && dx != 3) continue;
                for (var part : Assemblies.of(world).missing(x + dx, y, z + row)) {
                    test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
                }
            }
        });
        test.when(() -> Assemblies.isReady(world, x + 3, y, z + BEAM), 6 * world.getTps(), () -> supply(visitor, next));
    }

    private void install(PretendPlayer visitor, int dx, int row, String id) {
        var pos = new Vector3i(x + dx, y, z + row);
        visitor.stand(pos.x + .5, pos.y, pos.z - 1.5);
        test.expect(visitor.place(new ItemStack(id), pos, RotationTuple.NONE),
            "a player installs the " + id + " before leaving the work area");
    }

    private void put(int dx, int dz, String id) { test.place(x + dx, y, z + dz, id, Direction.UP); }
    private FieldMachine head(int dx, int row) { return FieldMachines.at(world, x + dx, y, z + row); }
    private boolean is(int dx, int dz, String id) {
        var block = Blocks.withoutState(Blocks.type(world, x + dx, y, z + dz));
        return block != null && id.equals(block.getId());
    }

    private void supply(PretendPlayer visitor, Runnable next) {
        var placeClaim = new AtomicBoolean();
        var breakClaim = new AtomicBoolean();
        var guard = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.y() == y && contact.x() == x + 8
                    && (contact.z() == z + PLACE + 1 || contact.z() == z + DIG + 1)) {
                if (visitor.ref().getUuid().equals(contact.builder())) {
                    if (contact.kind() == MachinePermissions.Kind.BREAK) breakClaim.set(true);
                    if (contact.kind() == MachinePermissions.Kind.PLACE) placeClaim.set(true);
                }
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var tank = PortableTank.unpack(new ItemStack(PortableTank.LARGE));
        tank.insert("Diesel", 13_457, false);
        var packed = tank.packed();
        var unknown = new ItemStack(CHEST).withMetadata("UnrecognizedData", Codec.STRING, "retain");
        test.expect(!head(3, PLACE).takes(unknown), "the Placer refuses an unmapped payload without spending it");
        var box = new CarryCase();
        var silver = new ItemStack("Ore_Silver", 7).withMetadata("Batch", Codec.STRING, "mine-42");
        box.items().setItemStackForSlot((short) 11, silver);
        var shelf = new BulkStore();
        shelf.insert(new ItemStack("Ore_Iron", 16), false);
        shelf.toggleLock(null);
        for (int dx : List.of(6, 12)) {
            var stock = dx == 6 ? box.packed() : shelf.packed();
            var port = ItemLookup.find(world, x + dx, y, z + PLACE, Direction.UP);
            test.expect(port != null && port.insert(stock, false) == 1, "load a packed " + stock.getItemId());
            head(dx, PLACE).setEnergy(400);
        }
        var saved = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x + 15, y, z + DIG + 1);
        saved.getItemContainer().setItemStackForSlot((short) 7, new ItemStack("Ore_Silver", 2));
        // Contain the water once the stone disappears. The next test uses the sky below this lane.
        put(20, DIG + 1, STONE);
        put(22, DIG + 1, STONE);
        put(21, DIG + 2, STONE);
        for (int dz = BEAM + 2; dz <= BEAM + 5; dz++) {
            put(2, dz, STONE);
            put(4, dz, STONE);
        }
        put(3, BEAM + 5, STONE);
        test.expect(Fluids.set(world, x + 21, y, z + DIG + 1, "Water_Source", 8)
            && Fluids.set(world, x + 3, y, z + BEAM + 3, "Water_Source", 8)
            && Fluids.set(world, x + 3, y, z + BEAM + 4, "Water_Source", 8), "wet targets and a submerged laser path");
        for (int dx : HOSTS) {
            var offered = dx == 15 ? packed : new ItemStack(dx == 9 || dx == 21 ? BENCH : CHEST);
            var port = ItemLookup.find(world, x + dx, y, z + PLACE, Direction.UP);
            test.expect(port != null && port.insert(offered, false) == 1, "accept a safe fixture at " + dx + " " + offered.getItemId());
            head(dx, PLACE).setEnergy(400);
            var breaker = head(dx, DIG);
            if (breaker.crops()) breaker.toggleCrops();
            breaker.cycleMode();
            breaker.setEnergy(5240);
        }
        var laser = MiningMachines.at(world, x + 3, y, z + BEAM);
        visitor.stand(x + 3.5, y + 1, z + BEAM - 1.5);
        laser.setEnergy(MiningMachine.laserCost(STONE));
        test.expect(QuarryWork.configure(world, x + 3, y, z + BEAM, visitor.ref(), QuarryWork.Action.START),
            "start a submerged straight laser, built " + Assemblies.isReady(world, x + 3, y, z + BEAM)
                + ", missing " + Assemblies.of(world).missing(x + 3, y, z + BEAM) + ", status " + laser.status());
        visitor.stand(x + 26.5, y, z + PLACE + 1.5);
        test.later(world.getTps() * 2, () -> {
            test.expect(is(3, PLACE + 1, CHEST) && head(3, PLACE).input().isEmpty() && head(3, PLACE).getAmount() == 0
                && BlockEntities.get(ItemContainerBlock.getComponentType(), world, x + 3, y, z + PLACE + 1) != null,
                "a Placer installs a functional empty chest for one item and one charge");
            var placedBox = CarryCase.at(world, x + 6, y, z + PLACE + 1);
            var placedShelf = BulkStore.at(world, x + 12, y, z + PLACE + 1);
            test.expect(placedBox != null && silver.equals(placedBox.items().getItemStack((short) 11))
                && box.packed().equals(placedBox.packed()) && head(6, PLACE).input().isEmpty() && head(6, PLACE).getAmount() == 0,
                "the Carry Case keeps empty slots, quantities and item metadata");
            test.expect(placedShelf != null && placedShelf.count() == 16 && placedShelf.locked()
                && shelf.packed().equals(placedShelf.packed()) && head(12, PLACE).input().isEmpty() && head(12, PLACE).getAmount() == 0,
                "the Bulk Store keeps its type lock, sample and count");
            var installed = PortableTank.at(world, x + 15, y, z + PLACE + 1);
            test.expect(installed != null && installed.amount() == 13_457 && packed.equals(installed.packed())
                && head(15, PLACE).input().isEmpty() && head(15, PLACE).getAmount() == 0,
                "a packed tank restores all liquid, its label, and the correct shell size");
            test.expect(placeClaim.get() && breakClaim.get() && is(9, PLACE + 1, BlockType.EMPTY_KEY) && head(9, PLACE).getAmount() == 400
                && !head(9, PLACE).input().isEmpty() && is(9, DIG + 1, BENCH) && head(9, DIG).getAmount() == 5240,
                "claims see the builder on the second cell and veto both workbench placement and removal");
            test.expect(is(20, PLACE + 1, STONE) && is(21, PLACE + 1, BlockType.EMPTY_KEY)
                && !head(21, PLACE).input().isEmpty() && head(21, PLACE).getAmount() == 400,
                "an occupied filler cell prevents overwriting a block");
            test.expect(is(26, PLACE + 1, BlockType.EMPTY_KEY) && head(26, PLACE).getAmount() == 400,
                "a player in the target cell prevents a chest from being installed");
            visitor.stand(x + .5, y, z + 9.5);
            put(20, PLACE + 1, "air");
            guard.close();
            var late = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x + 26, y, z + DIG + 1);
            if (late != null) late.getItemContainer().setItemStackForSlot((short) 0, new ItemStack("Ore_Iron"));
            withdrawSupport(() -> verify(laser, visitor, next));
        });
    }

    private void withdrawSupport(Runnable next) {
        int sx = x + 20, sy = y - 1, sz = z + PLACE + 1;
        var arm = head(21, PLACE);
        var removed = new AtomicBoolean();
        var guard = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.USE && c.x() == sx && c.y() == sy && c.z() == sz
                    && arm.input().isEmpty() && removed.compareAndSet(false, true)) {
                test.place(sx, sy, sz, "air", Direction.UP);
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(2 * world.getTps(), () -> {
            guard.close();
            test.expect(removed.get() && is(20, PLACE + 1, BlockType.EMPTY_KEY) && is(21, PLACE + 1, BlockType.EMPTY_KEY)
                    && arm.getAmount() == 400 && new ItemStack(BENCH).equals(arm.input().getItemStack((short) 0)),
                "a missing second workbench support during payment refunds the stock and holds all 400 E");
            if (removed.get()) test.place(sx, sy, sz, STONE, Direction.UP);
            test.later(2 * world.getTps(), next);
        });
    }

    private void verify(MiningMachine laser, PretendPlayer visitor, Runnable next) {
        for (int dx : List.of(9, 21)) {
            test.expect(is(dx, PLACE + 1, BENCH) && Blocks.base(world, x + dx - 1, y, z + PLACE + 1)
                    == BlockPos.pack(x + dx, y, z + PLACE + 1) && head(dx, PLACE).getAmount() == 0,
                "safe workbench placement fills both model cells after clearance at " + dx + " status " + head(dx, PLACE).status());
        }
        test.expect(is(26, PLACE + 1, CHEST) && head(26, PLACE).input().isEmpty(), "a cleared player space can be used");
        for (int dx : List.of(3, 9, 21)) {
            var head = head(dx, DIG);
            var drops = Containers.stacks(head.output());
            String expected = dx == 3 ? CHEST : dx == 9 ? BENCH : COBBLE;
            test.expect(is(dx, DIG + 1, BlockType.EMPTY_KEY) && head.getAmount() == 0 && drops.size() == 1
                && expected.equals(drops.getFirst().getItemId()) && drops.getFirst().getQuantity() == 1,
                "a safe Dig stroke returns one " + expected + " at " + dx + " got " + head.status() + " " + drops);
        }
        test.expect(is(8, DIG + 1, BlockType.EMPTY_KEY), "both workbench cells are released");
        for (int dx : List.of(15, 26)) {
            var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x + dx, y, z + DIG + 1);
            test.expect(is(dx, DIG + 1, CHEST) && box != null && !box.getItemContainer().isEmpty()
                && head(dx, DIG).getAmount() == 5240 && head(dx, DIG).output().isEmpty(),
                "preserve occupied storage including a deposit made mid-stroke at " + dx);
        }
        test.expect(Fluids.isWater(Fluids.fluid(world, x + 21, y, z + DIG + 1)) && laser.getAmount() == 0
            && is(3, BEAM + 4, BlockType.EMPTY_KEY) && Fluids.isWater(Fluids.fluid(world, x + 3, y, z + BEAM + 4))
            && Containers.stacks(laser.output()).size() == 1, "both wet cuts preserve water and deliver the block products, got "
                + Fluids.level(world, x + 21, y, z + DIG + 1) + "/" + Fluids.level(world, x + 3, y, z + BEAM + 4)
                + " and " + laser.status() + " " + laser.getAmount());
        new MachineFixtureTests(test, world, x, 288, z).run(visitor,
            () -> new HandFixtureTests(test, world, x, 311, z).run(visitor,
                () -> new CeilingFixtureTests(test, world, x, 176, z).run(visitor,
                    () -> new PressurePlateTests(test, world, x, 307, z).run(visitor,
                        () -> new ConstructionCatalogueTests(test, world, x + 64, z).run(visitor, next)))));
    }
}
