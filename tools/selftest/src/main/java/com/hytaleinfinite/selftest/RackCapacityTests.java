package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Measure installed sockets on complete machines. Each leaf must lead to the intended controller. */
record RackCapacityTests(SelfTest test, World world, int x, int z) {
    private record Plan(String name, int extensions, int ceiling) {}
    private static final List<Plan> PLANS = List.of(
        new Plan("Pulverizer", 2, 9), new Plan("Grinder", 7, 33), new Plan("Assembler", 7, 31),
        new Plan("Foundry", 7, 30), new Plan("Powered_Furnace", 7, 30), new Plan("Centrifuge", 7, 30),
        new Plan("Industrial_Chiller", 7, 29), new Plan("Large_Generator", 7, 30),
        new Plan("Bio_Generator", 7, 30), new Plan("Lava_Generator", 7, 30),
        new Plan("High_Capacity_Battery", 3, 14), new Plan("Large_Battery", 7, 36),
        new Plan("Drone_Station", 7, 30), new Plan("Mining_Laser", 7, 29),
        new Plan("Block_Breaker", 7, 32), new Plan("Block_Placer", 3, 13), new Plan("Fertilizer", 1, 5),
        new Plan("Module_Splicer", 7, 30));

    int schedule() {
        int ready = 7 * world.getTps() + 25;
        for (int i = 0; i < PLANS.size(); i++) {
            var rig = new Rig(PLANS.get(i), x + 4 + 15 * (i % 2), 292 + 10 * (i / 8), z + 4 + 7 * (i / 2 % 4));
            test.step(2, rig::place);
            test.step(10, rig::assemble);
            test.step(ready, rig::extend);
            test.step(ready + 4, rig::mount);
            test.step(ready + 12, rig::verify);
            test.step(ready + 18, rig::disconnect);
            test.step(ready + 25, rig::cleanup);
        }
        return ready + 30;
    }

    private final class Rig {
        final Plan plan;
        final int a, y, b;
        final long base;
        final List<Long> spine = new ArrayList<>();
        final List<Long> leaves = new ArrayList<>();
        final List<ItemPort> cached = new ArrayList<>();
        final List<Long> parts = new ArrayList<>();
        long capacity;

        Rig(Plan plan, int a, int y, int b) {
            this.plan = plan;
            this.a = a;
            this.y = y;
            this.b = b;
            base = BlockPos.pack(a, y, b);
        }

        void place() { test.place(a, y, b, "Circuitry_" + plan.name, UP); }

        void assemble() {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()),
                    Cores.tier(part.part()) > 0 ? "Circuitry_Core_Prism" : part.part(), UP);
            }
        }

        boolean fit(long pos, Direction side, String id) {
            int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
            return Blocks.isClear(Blocks.type(world, bx, by, bz))
                && ModulePlacement.support(world, bx, by, bz, id, side) == side
                && Blocks.place(world, bx, by, bz, id, ModulePlacement.rotation(side));
        }

        long capacity() {
            var power = EnergyLookup.find(world, a, y, b, null);
            return power == null ? -1 : power.getCapacity();
        }

        void extend() {
            if (!test.expect(Assemblies.isReady(world, a, y, b), plan.name + " complete for the rack trial")) return;
            capacity = capacity();
            parts.add(base);
            long edge = base;
            for (var part : Assemblies.parts(world, base)) {
                parts.add(part);
                if (BlockPos.x(part) > BlockPos.x(edge)) edge = part;
            }
            for (int i = 0; i < plan.extensions(); i++) {
                edge = BlockPos.offset(edge, EAST);
                if (!fit(edge, WEST, i == 0 ? "Circuitry_Bank_Module" : "Circuitry_Extender_Module")) break;
                spine.add(edge);
            }
            test.expect(spine.size() == plan.extensions(), plan.name + " accepts " + plan.extensions()
                + " serial extenders, fitted " + spine.size() + " at grade " + Cores.quality(world, a, y, b));
        }

        void mount() {
            // The free end and the four long sides supply 4*n+1 leaves. Use body sockets for the rest.
            for (long support : spine.reversed()) {
                for (Direction face : List.of(NORTH, SOUTH, DOWN, UP, EAST)) leaf(support, face);
            }
            for (long part : parts) {
                for (Direction face : Direction.ALL) leaf(part, face);
            }
            test.expect(leaves.size() == plan.ceiling, plan.name + " offers " + plan.ceiling
                + " physically distinct Inventory Module mounts, fitted " + leaves.size());
        }

        void leaf(long support, Direction face) {
            if (leaves.size() >= plan.ceiling) return;
            long pos = BlockPos.offset(support, face);
            if (fit(pos, face.opposite(), InventoryModule.ID)) leaves.add(pos);
        }

        void verify() {
            for (var pos : leaves) {
                int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
                var mount = MachineModule.at(world, bx, by, bz);
                var host = mount == null ? null : mount.slots(world, bx, by, bz, true, null);
                var port = ItemLookup.find(world, bx, by, bz, null);
                if (host != null && host.base() == base && port != null && port.storageBase(pos) == base) cached.add(port);
            }
            var processor = PoweredMachines.at(world, a, y, b);
            test.expect(cached.size() == plan.ceiling && (processor == null || processor.moduleLimit() == plan.ceiling
                && processor.slotsUsed() == plan.ceiling && !processor.canFit(InventoryModule.ID)),
                plan.name + " has " + cached.size() + " live ports on the intended host out of " + plan.ceiling
                    + (processor == null ? "" : ", " + processor.slotsUsed() + "/" + processor.moduleLimit() + " in use"));
            test.expect(capacity >= 0 && capacity() == capacity + 2_500_000,
                plan.name + " includes one physical bank on the extended rack, from " + capacity + " to " + capacity());
        }

        void remove(long pos) { test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "air", UP); }

        void disconnect() {
            if (spine.isEmpty()) return;
            remove(spine.getFirst());
            test.expect(!cached.isEmpty() && !cached.getFirst().canInsert() && !cached.getFirst().canExtract(),
                plan.name + " disconnecting the root invalidates the far-end port immediately");
            for (long pos : leaves) remove(pos);
            for (long pos : spine.reversed()) if (pos != spine.getFirst()) remove(pos);
        }

        void cleanup() {
            test.expect(capacity() == capacity, plan.name + " gets back its original capacity after taking the rack down");
            for (long pos : parts.reversed()) remove(pos);
        }
    }
}
