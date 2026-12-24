package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.SplicerRack;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Pack real mounted parts. Exercise a second, independent fitting on the same machine and each edge of a signal. */
record SplicerRackTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SPEED = "Circuitry_Speed_Module", BANK = "Circuitry_Bank_Module";
    private static final String YIELD = "Circuitry_Yield_Module", CORE = "Circuitry_Heart_Module";
    private static final long COST = 50_000_000;

    int schedule() {
        var user = new PretendPlayer(187);
        boolean tour = "industry".equals(System.getProperty("infinite.test"));
        int ready = world.getTps() * 8 + 24;
        if (tour) test.step(12, () -> {
            user.join();
            test.when(user::hasJoined, world.getTps() * 6, () -> user.keepUp(true));
        });
        int i = 0;
        for (var face : List.of(NORTH, EAST, SOUTH, WEST)) {
            var rig = new Rig(x + 8 + i % 2 * 15, z + 8 + i / 2 * 15, face);
            test.step(2, rig::place);
            test.step(12, rig::build);
            test.step(ready, rig::mount);
            int next = ready + 15 + 64 * i++;
            if (tour) rig.visit(user, next);
            test.step(next + 61, rig::cleanup);
        }
        if (tour) {
            var wide = new Rig(x + 16, z + 16, SOUTH);
            test.step(3, wide::place);
            test.step(13, wide::build);
            test.step(ready + 272, () -> wide.maximum(user));
            test.step(ready + 279, wide::recover);
            test.step(ready + 284, wide::cleanup);
        }
        return ready + 285;
    }

    private final class Rig {
        final int a, b;
        final Direction facing;
        final long base;
        long bank, first, second, other;
        Direction rear;
        final List<Long> clear = new ArrayList<>();

        Rig(int a, int b, Direction facing) {
            this.a = a;
            this.b = b;
            this.facing = facing;
            base = BlockPos.pack(a, y, b);
        }

        PoweredMachine machine() { return PoweredMachines.at(world, a, y, b); }

        void place() {
            var turn = SignalPlacement.along(facing.dx, facing.dz);
            rear = NORTH.toWorld(turn);
            clear.add(base);
            test.expect(Blocks.place(world, a, y, b, PoweredMachine.SPLICER, turn), "turn Splicer towards " + facing);
        }

        void build() {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                clear.add(part.pos());
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        }

        long mount(long support, Direction out, String id) {
            long pos = BlockPos.offset(support, out);
            int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
            var side = out.opposite();
            test.expect(ModulePlacement.support(world, bx, by, bz, id, side) == side,
                "a mounted Splicer accepts " + id + " on the " + out + " side");
            test.expect(Blocks.place(world, bx, by, bz, id, ModulePlacement.rotation(side)), "fit " + id);
            clear.add(pos);
            return pos;
        }

        void mount() {
            var power = EnergyLookup.find(world, a, y, b, null);
            test.expect(power != null && power.getCapacity() == COST && power.insert(COST, true) == COST / 60
                && power.getAmount() == 0, "a bare Splicer stores a full 50 M E press with an 833,333 E feed " + facing);
            bank = mount(base, rear, BANK);
            first = mount(bank, UP, SPEED);
            second = mount(bank, rear, YIELD);
            other = mount(base, rear.opposite(), SPEED);
        }

        boolean exists(long pos) {
            return !Blocks.isClear(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        }

        boolean intact(long energy) {
            return exists(bank) && exists(first) && exists(second) && exists(other)
                && machine().getAmount() == energy && machine().output().isEmpty();
        }

        boolean collected(String... expected) {
            var port = ItemLookup.find(world, a, y, b, DOWN);
            var stack = port == null ? null : port.outputsOnly().extract(1, s -> CORE.equals(s.getItemId()), false);
            if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1) return false;
            var saved = stack.getFromMetadataOrNull("CircuitryFittings", Codec.STRING);
            return saved != null && java.util.Arrays.stream(saved.split(",")).sorted().toList()
                .equals(java.util.Arrays.stream(expected).sorted().toList())
                && Boolean.TRUE.equals(stack.getFromMetadataOrNull("CircuitryIntegrated", Codec.BOOLEAN))
                && machine().output().isEmpty();
        }

        void visit(PretendPlayer user, int start) {
            test.step(start, () -> {
                if (!test.expect(user.hasJoined(), "connect the rack operator")) return;
                user.stand(a + .5, y + 2, b + .5);
                machine().setEnergy(COST - 1);
                user.open(WorkshopPage.splicer(user.ref(), world, new Vector3i(a, y, b)));
            });
            test.step(start + 5, () -> {
                test.expect(user.hasPage() && user.slots("RackPreview").equals(List.of("1 " + CORE))
                    && user.text("InputModeText").contains("3"), "the real screen previews a three-part rear rack " + facing);
                user.click("Press");
            });
            test.step(start + 9, () -> {
                test.expect(intact(COST - 1), "a mounted press cannot start one unit short");
                machine().setEnergy(COST + 234);
                var denial = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
                        && user.ref().getUuid().equals(c.builder()) && BlockPos.pack(c.x(), c.y(), c.z()) == second
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                user.click("Press");
                test.later(3, () -> denial.close());
            });
            test.step(start + 13, () -> {
                test.expect(intact(COST + 234), "a denied last leaf leaves the entire rack in place");
                CanisterTests.FORBID.set(new Vector3i(BlockPos.x(first), BlockPos.y(first), BlockPos.z(first)));
                user.click("Press");
            });
            test.step(start + 17, () -> {
                CanisterTests.FORBID.remove();
                test.expect(intact(COST + 234), "a native use veto on an inner fitting also cancels the job");
                user.click("Press");
            });
            test.step(start + 22, () -> {
                test.expect(!exists(bank) && !exists(first) && !exists(second) && exists(other)
                    && machine().getAmount() == 234, "the paid press only consumes the rear branch");
                if (exists(bank)) { user.click(BlockScreen.CLOSE); return; }
                mount(base, rear, SPEED);
                machine().setEnergy(COST);
                user.click("Signal");
            });
            test.step(start + 26, () -> signal(true));
            test.step(start + 30, () -> {
                test.expect(exists(bank) && machine().getAmount() == COST && collected(BANK, SPEED, YIELD),
                    "a full result tray blocks the pulse and returns only a complete Heart by automation");
                test.expect(CabinGlueTests.reload(world, base, ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID), null),
                    "reload the Splicer with a live signal");
            });
            test.step(start + 36, () -> {
                test.expect(exists(bank) && machine().getAmount() == COST && machine().output().isEmpty(),
                    "pulling the output and reloading cannot retrigger a steady signal");
                signal(false);
            });
            test.step(start + 41, () -> signal(true));
            test.step(start + 48, () -> {
                test.expect(!exists(bank) && exists(other) && machine().getAmount() == 0 && collected(SPEED),
                    "a fresh rising edge makes exactly one second Heart after reload " + facing);
                signal(false);
                if (user.hasPage()) user.click(BlockScreen.CLOSE);
            });
        }

        private final List<String> expected = new ArrayList<>();

        void maximum(PretendPlayer user) {
            user.stand(a + .5, y + 2, b + .5);
            machine().setEnergy(COST);
            long support = base;
            for (int j = 0; j < 7; j++) {
                String brace = j == 0 ? BANK : "Circuitry_Extender_Module";
                support = mount(support, rear, brace);
                expected.add(brace);
                for (var face : List.of(UP, DOWN, EAST, WEST)) {
                    mount(support, face, SPEED);
                    expected.add(SPEED);
                }
            }
            long tip = mount(support, rear, YIELD);
            expected.add(YIELD);
            var first = SplicerRack.inspect(world, base, machine());
            if (!test.expect(first != null && first.count() == 36, "all 29 fittings plus seven supports in one preview")) return;
            var type = ChunkStore.REGISTRY.getData().getComponentType("CircuitryModule");
            test.expect(CabinGlueTests.reload(world, tip, type, null)
                    && !SplicerRack.press(world, base, machine(), first, user.ref()) && machine().getAmount() == COST
                    && machine().output().isEmpty() && exists(tip), "a replaced fitting invalidates the shown preview");
            var fresh = SplicerRack.inspect(world, base, machine());
            machine().installedBy(new java.util.UUID(0, 638));
            test.expect(!SplicerRack.press(world, base, machine(), fresh, user.ref())
                    && !SplicerRack.toggle(world, base, machine(), user.ref())
                    && machine().getAmount() == COST && machine().output().isEmpty(),
                "another player cannot consume the rack or authorize signal work");
            machine().installedBy(user.ref().getUuid());
            if (!test.expect(SplicerRack.press(world, base, machine(), fresh, user.ref()) && machine().getAmount() == 0
                    && !exists(tip) && !SplicerRack.press(world, base, machine(), fresh, user.ref()),
                "one paid 36-part press, no replay of the old preview")) return;
            var result = machine().port(DOWN).outputsOnly().extract(1, s -> CORE.equals(s.getItemId()), false);
            if (!test.expect(!ItemStack.isEmpty(result) && machine().output().isEmpty()
                    && result.getFromMetadataOrNull("CircuitryFittings", Codec.STRING).split(",").length == 36,
                "the real output contains all 36 ingredients")) return;
            var target = new Vector3i(a + rear.dx, y, b + rear.dz);
            test.expect(user.place(result, target, RotationTuple.NONE)
                    && CabinGlueTests.reload(world, BlockPos.offset(base, rear), type, null), "mount and reload a complete Heart");
        }

        void recover() {
            var press = machine();
            test.expect(press.slotsUsed() == 1 && press.speedModules() == 28 && press.yieldModules() == 1
                    && press.getCapacity() == COST + 2_500_000 && press.insert(COST, true) == COST / 60 + 1_000,
                "one socket after reload retains every fitting and the Bank bonus");
            var drops = new ArrayList<ItemStack>();
            test.expect(ScatterOnBreak.collect(world, BlockPos.offset(base, rear),
                    () -> BlockBreaking.shatter(world, a + rear.dx, y, b + rear.dz), drops::add)
                    && drops.stream().flatMap(s -> Collections.nCopies(s.getQuantity(), s.getItemId()).stream()).sorted().toList()
                        .equals(expected.stream().sorted().toList()),
                "breaking the reloaded Heart returns every support and ordinary fitting exactly once");
        }

        void signal(boolean on) { test.place(a, y + 1, b, on ? "Signals_Constant" : "air", UP); }

        void cleanup() {
            Collections.reverse(clear);
            for (long pos : clear) if (exists(pos)) test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "air", UP);
        }
    }
}
