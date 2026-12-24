package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Physical crop beds, owner-bound events, real output capacity and a marked plot. */
record LaserCropTests(SelfTest test, World world, int x, int y, int z) {
    private static final String WHEAT = "Plant_Crop_Wheat_Block", ETERNAL = WHEAT + "_Eternal";
    private static final String GRAIN = "Plant_Crop_Wheat_Item", SEED = "Plant_Seeds_Wheat";
    private static final String ESSENCE = "Ingredient_Life_Essence", STICK = "Ingredient_Stick";
    private static final String HARVEST = "Circuitry_Harvest_Module", YIELD = "Circuitry_Yield_Module";
    private static final int YOUNG = 2, WAIT = 6, BONUS = 10, FULL = 14, VETO = 18, PLOT = 22;
    private static final int CLAIM = 26, STALE = 30, ONCE = 34, REVOKE = 38, BACKPRESSURE = 42;
    private static final int BERRY = 46;
    private static final List<Integer> RIGS = List.of(YOUNG, WAIT, BONUS, FULL, VETO, PLOT, CLAIM, STALE, ONCE, REVOKE, BACKPRESSURE, BERRY);

    private int col(int rig) { return x + rig % 24; }
    private int row(int rig) { return z + (rig < 24 ? 3 : 15); }
    private int level(int rig) { return rig == PLOT ? y - 1 : y; }
    private MiningMachine laser(int rig) { return MiningMachines.at(world, col(rig), y, row(rig)); }
    private Vector3i bed(int rig) { return new Vector3i(col(rig), level(rig), row(rig) + 4); }
    private BlockType crop(int rig) { return Blocks.type(world, col(rig), level(rig), row(rig) + 4); }
    private String state(int rig) { return Blocks.state(world, col(rig), level(rig), row(rig) + 4); }
    private long price(int rig) { return MiningMachine.laserCost(crop(rig).getId()); }

    private void stage(int rig, String state) {
        test.expect(Blocks.setState(world, col(rig), level(rig), row(rig) + 4, state)
                && state.equals(state(rig)), "prepare " + state + " at laser crop bed " + rig);
    }

    private void start(PretendPlayer visitor, int rig) {
        visitor.stand(col(rig) + .5, y + 1, row(rig) - 1.5);
        if (rig == WAIT) test.expect(QuarryWork.configure(world, col(rig), y, row(rig), visitor.ref(), QuarryWork.Action.REPEAT),
            "set a filtered crop row to Repeat");
        test.expect(QuarryWork.configure(world, col(rig), y, row(rig), visitor.ref(), QuarryWork.Action.START),
            "the nearby operator arms laser crop bed " + rig);
        laser(rig).setEnergy(price(rig));
    }

    void run(PretendPlayer visitor, Runnable next) {
        for (int rig : RIGS) {
            test.place(col(rig), y, row(rig), MiningMachines.LASER, Direction.UP);
            test.place(col(rig), level(rig) - 1, row(rig) + 4, "Soil_Dirt", Direction.UP);
            test.place(col(rig), level(rig), row(rig) + 4, rig == BERRY ? "Plant_Crop_Berry_Block"
                : rig == YOUNG || rig == BONUS ? WHEAT : ETERNAL, Direction.UP);
        }
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                if (Math.max(Math.abs(a), Math.abs(b)) == 2)
                    test.place(col(PLOT) + a, y, row(PLOT) + 4 + b, WorkArea.MARKER, Direction.UP);
            }
        }
        test.place(col(PLOT) - 1, y - 2, row(PLOT) + 4, "Soil_Dirt", Direction.UP);
        test.place(col(PLOT) - 1, y - 1, row(PLOT) + 4, WHEAT, Direction.UP);
        test.place(col(PLOT) + 1, y - 5, row(PLOT) + 4, "Soil_Dirt", Direction.UP);
        test.place(col(PLOT) + 1, y - 4, row(PLOT) + 4, ETERNAL, Direction.UP);
        test.later(6, () -> {
            for (int rig : RIGS) {
                test.place(col(rig), y, row(rig) + 1, Cores.FRAME, Direction.UP);
                stage(rig, rig == YOUNG || rig == WAIT || rig == ONCE ? "Stage1" : "StageFinal");
            }
            Blocks.setState(world, col(PLOT) - 1, y - 1, row(PLOT) + 4, "Stage1");
            Blocks.setState(world, col(PLOT) + 1, y - 4, row(PLOT) + 4, "StageFinal");
        });
        test.later(15, () -> {
            for (int rig : List.of(WAIT, BONUS, PLOT, ONCE)) {
                test.expect(Blocks.place(world, col(rig), y, row(rig) - 1, rig == BONUS ? YIELD : HARVEST,
                    ModulePlacement.rotation(Direction.SOUTH)), "mount the crop fitting for row " + rig);
            }
        });
        test.later(4 * world.getTps() + 16, () -> operate(visitor,
            () -> new LaserFlowerTests(test, world, x, y + 6, z).run(visitor, next)));
    }

    private void fill(int rig) {
        laser(rig).output().setItemStackForSlot((short) 0, new ItemStack(STICK));
        laser(rig).output().setItemStackForSlot((short) 1, new ItemStack(STICK));
    }

    private int count(int rig, String id) {
        return Containers.stacks(laser(rig).output()).stream().filter(item -> id.equals(item.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private String detail(int rig) {
        var laser = laser(rig);
        return " · " + laser.status() + " · " + laser.getAmount() + " E · " + state(rig)
            + " · " + Containers.stacks(laser.output());
    }

    private void operate(PretendPlayer visitor, Runnable next) {
        var owner = visitor.ref().getUuid();
        var veto = BreakGuard.protect(world, bed(VETO));
        var claimed = new AtomicBoolean();
        var root = new AtomicBoolean();
        var head = new AtomicBoolean();
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.x() == col(PLOT) && contact.z() == row(PLOT) + 4
                    && owner.equals(contact.builder()) && contact.kind() == MachinePermissions.Kind.BREAK) {
                if (contact.y() == y - 1) root.set(true);
                if (contact.y() == y) head.set(true);
            }
            if (contact.world() != world || contact.kind() != MachinePermissions.Kind.BREAK
                    || !MiningMachines.LASER.equals(contact.action()) || contact.x() != col(CLAIM)
                    || contact.z() != row(CLAIM) + 4) return MachinePermissions.Decision.PASS;
            claimed.set(owner.equals(contact.builder()) && contact.target() == crop(CLAIM) && GRAIN.equals(contact.product()));
            return MachinePermissions.Decision.DENY;
        });
        fill(FULL);
        for (int rig : List.of(YOUNG, WAIT, BONUS, FULL, VETO, PLOT, CLAIM, ONCE, BERRY)) start(visitor, rig);
        long cropCost = price(PLOT);
        laser(PLOT).setEnergy(2 * cropCost);
        test.later(3 * world.getTps(), () -> {
            policy.close();
            veto.close();
            test.expect(crop(YOUNG) == BlockType.EMPTY && count(YOUNG, SEED) == 1 && count(YOUNG, GRAIN) == 0
                    && laser(YOUNG).getAmount() == 0,
                "an unfiltered beam uses the young crop's native seed drop once" + detail(YOUNG));
            test.expect(laser(WAIT).spareYoung() && laser(WAIT).running() && laser(WAIT).getAmount() == price(WAIT)
                    && laser(WAIT).status() == MiningMachine.Status.GROWING && "Stage1".equals(state(WAIT))
                    && laser(WAIT).output().isEmpty(), "Repeat waits for maturity without spending energy" + detail(WAIT));
            test.expect(!laser(ONCE).running() && laser(ONCE).status() == MiningMachine.Status.GROWING
                    && laser(ONCE).getAmount() == price(ONCE) && "Stage1".equals(state(ONCE))
                    && laser(ONCE).output().isEmpty(), "one pass leaves the immature crop untouched" + detail(ONCE));
            test.expect(crop(BONUS) == BlockType.EMPTY && count(BONUS, GRAIN) >= 2 && count(BONUS, GRAIN) <= 3
                    && count(BONUS, ESSENCE) >= 3 && count(BONUS, ESSENCE) <= 5 && laser(BONUS).getAmount() == 0,
                "Yield adds one to each produce stack without creating a second crop" + detail(BONUS));
            test.expect(laser(FULL).status() == MiningMachine.Status.FULL && "StageFinal".equals(state(FULL))
                    && laser(FULL).getAmount() == price(FULL) && count(FULL, STICK) == 2 && count(FULL, GRAIN) == 0,
                "one free slot cannot reserve two distinct crop products" + detail(FULL));
            test.expect(laser(PLOT).locked() && count(PLOT, GRAIN) >= 1 && count(PLOT, ESSENCE) >= 1
                    && laser(PLOT).getAmount() == cropCost && "Stage1".equals(state(PLOT))
                    && "Stage1".equals(Blocks.state(world, col(PLOT) - 1, y - 1, row(PLOT) + 4)),
                "a filtered marked plot skips an immature neighbour and restarts perennial wheat" + detail(PLOT));
            test.expect(root.get() && head.get()
                    && "StageFinal".equals(Blocks.state(world, col(PLOT) + 1, y - 4, row(PLOT) + 4)),
                "both stalk cells require permission and a head inside the survey cannot authorize a root below the floor"
                    + " · root=" + root.get() + " head=" + head.get());
            test.expect(Blocks.DEFAULT_STATE.equals(state(BERRY)) && crop(BERRY) != BlockType.EMPTY
                    && count(BERRY, "Plant_Fruit_Berries_Red") > 0 && laser(BERRY).getAmount() == 0,
                "a berry bush with a default after-harvest stage returns to its own living base" + detail(BERRY));
            test.expect(veto.denied() == 1 && owner.equals(veto.actor()) && untouched(VETO),
                "an owner's native break listener can veto harvesting" + detail(VETO));
            test.expect(claimed.get() && untouched(CLAIM), "a claim veto receives the crop, owner and harvest product" + detail(CLAIM));

            laser(FULL).toggleVoid(ESSENCE);
            stage(WAIT, "StageFinal");
            laser(WAIT).setEnergy(price(WAIT));
            var stale = BreakGuard.observe(world, bed(STALE), () -> stage(STALE, "Stage1"));
            start(visitor, STALE);
            test.later(4 * world.getTps(), () -> {
                stale.close();
                var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, col(WAIT), y, row(WAIT) + 4);
                test.expect(plant != null && "Harvested".equals(plant.getCurrentStageSet()) && plant.getGeneration() == 1
                        && "Stage1".equals(state(WAIT)) && laser(WAIT).getAmount() == 0
                        && count(WAIT, GRAIN) >= 1 && count(WAIT, GRAIN) <= 2 && count(WAIT, ESSENCE) >= 1,
                    "the waiting laser harvests once and resumes the crop's shorter regrowth cycle" + detail(WAIT));
                test.expect(count(FULL, GRAIN) >= 1 && count(FULL, ESSENCE) == 0 && count(FULL, STICK) == 2
                        && laser(FULL).getAmount() == 0 && "Stage1".equals(state(FULL)),
                    "voiding only essence frees the exact required space" + detail(FULL));
                test.expect(owner.equals(stale.actor()) && "Stage1".equals(state(STALE))
                        && laser(STALE).getAmount() > 0 && laser(STALE).output().isEmpty(),
                    "a replacement during the break callback cannot yield the original harvest" + detail(STALE));
                race(visitor, next);
            });
        });
    }

    private boolean untouched(int rig) {
        return "StageFinal".equals(state(rig)) && laser(rig).getAmount() == price(rig) && laser(rig).output().isEmpty();
    }

    private void race(PretendPlayer visitor, Runnable next) {
        // Reuse the denied beds. The second upper-stalk check is after the native break
        // event. A policy can change the payer or the optical path and still return PASS.
        var drains = new int[2];
        var changed = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.kind() == MachinePermissions.Kind.BREAK
                    && MiningMachines.LASER.equals(contact.action()) && contact.y() == y + 1) {
                if (contact.x() == col(VETO) && contact.z() == row(VETO) + 4 && ++drains[0] == 2)
                    laser(VETO).setEnergy(0);
                if (contact.x() == col(CLAIM) && contact.z() == row(CLAIM) + 4 && ++drains[1] == 2)
                    test.place(col(CLAIM), y, row(CLAIM) + 2, "Rock_Stone", Direction.UP);
            }
            return MachinePermissions.Decision.PASS;
        });
        start(visitor, VETO);
        start(visitor, CLAIM);
        var revoked = new AtomicBoolean();
        var policy = MachinePermissions.register(contact -> contact.world() == world && contact.x() == col(REVOKE)
            && contact.z() == row(REVOKE) + 4 && revoked.get() ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        var claim = BreakGuard.observe(world, bed(REVOKE), () -> revoked.set(true));
        start(visitor, REVOKE);
        test.later(2 * world.getTps(), () -> {
            changed.close();
            test.expect(drains[0] >= 2 && !laser(VETO).running() && laser(VETO).getAmount() == 0
                    && "StageFinal".equals(state(VETO)) && laser(VETO).output().isEmpty(),
                "draining power in the final stalk policy cannot award grain or go negative" + detail(VETO));
            test.expect(drains[1] >= 2 && !laser(CLAIM).running() && untouched(CLAIM)
                    && "Rock_Stone".equals(Blocks.type(world, col(CLAIM), y, row(CLAIM) + 2).getId()),
                "a new barrier in the final stalk policy blocks the harvest" + detail(CLAIM));
            policy.close();
            claim.close();
            test.expect(revoked.get() && untouched(REVOKE), "a permission revoked during the event is final" + detail(REVOKE));
            var late = BreakGuard.observe(world, bed(BACKPRESSURE), () -> fill(BACKPRESSURE));
            start(visitor, BACKPRESSURE);
            test.later(2 * world.getTps(), () -> {
                late.close();
                test.expect("StageFinal".equals(state(BACKPRESSURE)) && laser(BACKPRESSURE).getAmount() == price(BACKPRESSURE)
                        && count(BACKPRESSURE, STICK) == 2 && count(BACKPRESSURE, GRAIN) == 0,
                    "late output pressure leaves the standing crop and reserve intact" + detail(BACKPRESSURE));
                var ground = DroppedItems.within(world, new Vector3d(x, y - 6, z), new Vector3d(x + 26, y + 3, z + 26));
                test.expect(ground.stream().noneMatch(ref -> {
                    var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
                    return item != null && !ItemStack.isEmpty(item.getItemStack())
                        && List.of(SEED, GRAIN, ESSENCE, "Plant_Fruit_Berries_Red").contains(item.getItemStack().getItemId());
                }), "no harvest is duplicated on the ground alongside the paid trays");
                if (laser(WAIT).running()) {
                    visitor.stand(col(WAIT) + .5, y + 1, row(WAIT) - 1.5);
                    QuarryWork.configure(world, col(WAIT), y, row(WAIT), visitor.ref(), QuarryWork.Action.STOP);
                }
                next.run();
            });
        });
    }
}
