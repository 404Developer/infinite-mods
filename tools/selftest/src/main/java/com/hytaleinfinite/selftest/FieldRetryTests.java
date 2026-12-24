package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A blocked square should keep its contents and payment, without monopolizing a whole plot. */
final class FieldRetryTests {
    private static final String STONE = "Rock_Stone", COBBLE = "Rock_Stone_Cobble", BASALT = "Rock_Basalt";
    private static final int FULL = 2, LATE = 8, DENY = 14, BUILD = 20, POLICY = 26;
    private static final List<Integer> SITES = List.of(FULL, LATE, DENY, BUILD, POLICY);
    private static volatile FieldRetryTests active;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int cancelled;

    FieldRetryTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    static void veto(World world, PlaceBlockEvent event) {
        var trial = active;
        if (trial == null || world != trial.world) return;
        var at = event.getTargetBlock();
        if (at != null && at.x == trial.x + BUILD - 1 && at.y == trial.y && at.z == trial.z + 3) {
            trial.cancelled++;
            event.setCancelled(true);
        }
    }

    void run(PretendPlayer owner, Runnable next) {
        for (int i : SITES) {
            String id = i == BUILD ? FieldMachines.PLACER : FieldMachines.BREAKER;
            owner.stand(x + i + .5, y, z - 1.5);
            test.expect(owner.place(new ItemStack(id), new Vector3i(x + i, y, z), RotationTuple.NONE),
                "install the three-wide field head at " + i);
            if (i == BUILD) {
                for (int j = -1; j <= 0; j++) test.place(x + i + j, y - 1, z + 3, STONE, UP);
            } else {
                test.place(x + i - 1, y, z + 1, i == DENY || i == POLICY ? STONE : BASALT, UP);
                test.place(x + i, y, z + 1, STONE, UP);
                test.place(x + i - 1, y, z + 2, STONE, UP);
            }
        }
        test.later(7, () -> {
            for (int i : SITES) for (var part : Assemblies.of(world).missing(x + i, y, z)) {
                long pos = part.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.part(), UP);
            }
        });
        test.later(7 * world.getTps() + 20, () -> start(owner.ref().getUuid(), next));
    }

    private FieldMachine head(int i) { return FieldMachines.at(world, x + i, y, z); }
    private BlockType cell(int i, int depth) { return Blocks.type(world, x + i, y, z + depth); }

    private int count(int i) {
        return Containers.stacks(head(i).output()).stream().filter(s -> COBBLE.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void limit(int i) {
        var m = head(i);
        for (short slot = 0; slot < m.outputSlots(); slot++) {
            m.output().setItemStackForSlot(slot, new ItemStack(COBBLE), false);
        }
    }

    private void start(UUID owner, Runnable next) {
        for (int i : SITES) {
            var m = head(i);
            if (!test.expect(m != null && Assemblies.isReady(world, x + i, y, z), "complete retry rig " + i)) {
                next.run();
                return;
            }
            m.cycleSize();
            if (i == BUILD) {
                m.input().setItemStackForSlot((short) 0, new ItemStack(STONE, 2));
                m.setEnergy(800);
            } else {
                if (m.crops()) m.toggleCrops();
                m.cycleMode();
                m.setEnergy(10_480);
            }
        }
        active = this;
        var veto = BreakGuard.protect(world, new Vector3i(x + DENY - 1, y, z + 1));
        // The claim permits the survey and refuses only the last replan of this one square.
        var policy = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
            && c.x() == x + POLICY - 1 && c.y() == y && c.z() == z + 1
            && owner.equals(c.builder()) && head(POLICY).progressShare() >= .99
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        limit(FULL);
        int rate = world.getTps();
        test.later(rate, () -> {
            test.expect(head(LATE).working() && head(LATE).progressShare() > 0 && head(LATE).getAmount() == 10_480,
                "reserve the first dig before a late inventory fill");
            limit(LATE);
        });
        test.later(7 * rate, () -> {
            active = null;
            veto.close();
            policy.close();
            test.expect(STONE.equals(cell(POLICY - 1, 1).getId()) && STONE.equals(cell(POLICY - 1, 2).getId())
                    && cell(POLICY, 1) == BlockType.EMPTY && head(POLICY).getAmount() == 5240 && count(POLICY) == 1,
                "a late policy veto leaves other columns available without spending the blocked job");
            for (int i : List.of(FULL, LATE)) {
                test.expect(BASALT.equals(cell(i - 1, 1).getId()) && cell(i, 1) == BlockType.EMPTY
                        && STONE.equals(cell(i - 1, 2).getId()) && head(i).getAmount() == 5240 && count(i) == 5,
                    "a blocked " + (i == FULL ? "initial" : "late") + " drop leaves room for a compatible lane"
                        + " status " + head(i).status() + " charge " + head(i).getAmount() + " cobble " + count(i));
                head(i).output().clear();
            }
            test.expect(veto.denied() > 0 && owner.equals(veto.actor()) && STONE.equals(cell(DENY - 1, 1).getId())
                    && STONE.equals(cell(DENY - 1, 2).getId()) && cell(DENY, 1) == BlockType.EMPTY
                    && head(DENY).getAmount() == 5240 && count(DENY) == 1,
                "a native dig veto holds its column, without blocking the adjacent permitted cut");
            var supply = head(BUILD).input().getItemStack((short) 0);
            test.expect(cancelled > 0 && cell(BUILD - 1, 3) == BlockType.EMPTY && STONE.equals(cell(BUILD, 3).getId())
                    && head(BUILD).getAmount() == 400 && new ItemStack(STONE).equals(supply),
                "a vetoed placement leaves the next supported site available for one item and payment");
        });
        test.later(11 * rate, () -> {
            for (int i : List.of(FULL, LATE, DENY, POLICY)) {
                test.expect(cell(i - 1, 1) == BlockType.EMPTY && cell(i, 1) == BlockType.EMPTY
                        && STONE.equals(cell(i - 1, 2).getId()) && head(i).getAmount() == 0
                        && (i == DENY || i == POLICY ? count(i) == 2 : !head(i).output().isEmpty()),
                    "retry the released square once without tunnelling through its neighbour at " + i);
            }
            test.expect(STONE.equals(cell(BUILD - 1, 3).getId()) && STONE.equals(cell(BUILD, 3).getId())
                    && head(BUILD).getAmount() == 0 && head(BUILD).input().isEmpty(),
                "one remaining block pays for the released placement exactly once");
            next.run();
        });
    }
}
