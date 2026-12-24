package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3i;

/** Strike bare devices once. A live port, a changed target or a revoked permission must keep its block and contents. */
record OpticalFixtureTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private enum Rig {
        TANK("Circuitry_Fluid_Tank", true), PIPE("Circuitry_Item_Pipe", true), FLUID("Circuitry_Fluid_Pipe", true),
        FILTER("Circuitry_Item_Filter", true), SPLITTER("Circuitry_Item_Splitter", true), FILLED("Circuitry_Fluid_Tank", false),
        SAMPLE("Circuitry_Item_Filter", false), CONNECTED("Circuitry_Item_Pipe", false), MOUNT("Circuitry_Item_Filter", false),
        FOREIGN("Circuitry_Item_Filter", false), MUTATION("Circuitry_Fluid_Tank", false), INCOMPLETE("Circuitry_Powered_Furnace", false),
        TABLE("Furniture_Crude_Table", true), BED("Furniture_Crude_Bed", true), FLOWER("Plant_Flower_Orchid_Blue", true),
        WEB("Deco_SpiderWeb", true), VETO("Furniture_Crude_Wardrobe", false), TORCH("Wood_Torch_Wall", true),
        HIGH("Furniture_Crude_Wardrobe", true), DENIED_BASE("Furniture_Crude_Wardrobe", false),
        SUPPLIED("Circuitry_Pulverizer", false);

        final String id;
        final boolean recover;
        Rig(String id, boolean recover) {
            this.id = id;
            this.recover = recover;
        }
        boolean received(List<ItemStack> drops) {
            return switch (this) {
                case WEB -> drops.isEmpty();
                case FLOWER -> drops.size() == 1 && "Plant_Petals_Blue".equals(drops.getFirst().getItemId())
                    && drops.getFirst().getQuantity() >= 2 && drops.getFirst().getQuantity() <= 4;
                default -> drops.equals(List.of(new ItemStack(this == TORCH ? "Furniture_Crude_Torch" : id)));
            };
        }
        boolean high() { return this == HIGH || this == DENIED_BASE; }
        boolean filter() { return id.equals("Circuitry_Item_Filter"); }
    }

    private int px(Rig rig) { return x + 2 + rig.ordinal() % 6 * 4; }
    private int py(Rig rig) { return y + rig.ordinal() / 6 * 12; }
    private Vector3i hit(Rig rig) { return new Vector3i(px(rig), py(rig) - (rig.high() ? 1 : 0), z + 5); }
    private MiningMachine lens(Rig rig) { return MiningMachines.at(world, px(rig), py(rig), z); }
    private FluidTank tank(Rig rig) { return FluidTank.at(world, px(rig), py(rig), z + 5); }
    private ItemFilter filter(Rig rig) { return ItemFilter.at(world, px(rig), py(rig), z + 5); }

    private static final String NODE = "Circuitry_Resource_Node_BlueCrystal";
    private MiningMachine drill() { return MiningMachines.at(world, x + 22, y + 36, z + 9); }

    void run(PretendPlayer owner, PretendPlayer other, Runnable next) {
        test.place(x + 22, y + 35, z + 8, NODE, Direction.DOWN);
        test.place(x + 22, y + 36, z + 9, MiningMachines.DRILL, Direction.UP);
        for (var rig : Rig.values()) {
            var pos = hit(rig);
            test.place(pos.x, py(rig), z, MiningMachines.LASER, Direction.UP);
            if (rig == Rig.TORCH) test.place(pos.x + 1, pos.y, pos.z, "Rock_Stone", Direction.UP);
            if (rig == Rig.TABLE || rig == Rig.VETO || rig == Rig.BED || rig.high()) {
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++)
                    if (a != 0 || b != 0) test.place(pos.x + a, pos.y - 1, pos.z + b, "Rock_Stone", Direction.UP);
            }
            if (rig.filter()) test.place(pos.x, pos.y - 2, pos.z, "Rock_Stone", Direction.UP);
            test.place(pos.x, pos.y - 1, pos.z, rig.filter() ? CHEST : "Rock_Stone", Direction.UP);
        }
        test.later(6, () -> {
            for (var part : Assemblies.of(world).missing(x + 22, y + 36, z + 9)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
            var down = RotationTuple.get(Blocks.rotationFacing(Direction.DOWN));
            for (var rig : Rig.values()) {
                var pos = hit(rig);
                test.place(pos.x, py(rig), z + 1, Cores.FRAME, Direction.UP);
                if (rig.filter()) {
                    var installer = rig == Rig.FOREIGN ? other : owner;
                    installer.stand(pos.x + .5, pos.y, pos.z - 1.5);
                    test.expect(installer.place(new ItemStack(rig.id), pos, down),
                        "attach the filter to the chest below " + rig);
                } else if (rig == Rig.TORCH) {
                    var turn = java.util.Arrays.stream(RotationTuple.VALUES)
                        .filter(r -> Blocks.rotate(r, 0, 1, 0).y == 1 && Blocks.rotate(r, 0, 0, -1).x == 1).findFirst().orElseThrow();
                    test.expect(Blocks.place(world, pos.x, pos.y, pos.z, rig.id, turn), "mount a torch on the east wall");
                } else {
                    test.place(pos.x, pos.y, pos.z, rig.id, Direction.UP);
                    if (rig == Rig.CONNECTED) test.place(pos.x + 1, pos.y, pos.z, rig.id, Direction.UP);
                }
            }
            other.stand(x + .5, y, z - 1.5);
            owner.stand(x + 1.5, y, z - 1.5);
        });
        test.later(2 * world.getTps(), () -> test.when(() -> java.util.Arrays.stream(Rig.values())
            .allMatch(rig -> Assemblies.isReady(world, px(rig), py(rig), z))
                && Assemblies.isReady(world, x + 22, y + 36, z + 9), 8 * world.getTps(), () -> start(owner, next)));
    }

    private void start(PretendPlayer owner, Runnable next) {
        test.expect(tank(Rig.FILLED).fluidPort(null).insert("Water", 1, false) == 1
                && filter(Rig.SAMPLE).remember(new ItemStack("Rock_Stone")),
            "one mB and a single filter sample are both real state");
        var use = new AtomicInteger();
        var mount = hit(Rig.MOUNT).add(0, -1, 0);
        var baseDenials = new AtomicInteger();
        var lower = hit(Rig.DENIED_BASE);
        var wardrobe = hit(Rig.VETO);
        long origin = BlockPos.pack(wardrobe.x, wardrobe.y, wardrobe.z);
        long part = java.util.Arrays.stream(Blocks.spaces(world, wardrobe.x, wardrobe.y, wardrobe.z))
            .filter(p -> p != origin).findFirst().orElseThrow();
        var denied = new AtomicInteger();
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() != world || !MiningMachines.LASER.equals(contact.action())) return MachinePermissions.Decision.PASS;
            if (contact.kind() == MachinePermissions.Kind.BREAK && BlockPos.pack(contact.x(), contact.y(), contact.z()) == part) {
                denied.incrementAndGet();
                return MachinePermissions.Decision.DENY;
            }
            if (contact.kind() == MachinePermissions.Kind.BREAK && contact.x() == lower.x && contact.y() == lower.y
                    && contact.z() == lower.z) {
                baseDenials.incrementAndGet();
                return MachinePermissions.Decision.DENY;
            }
            if (contact.kind() == MachinePermissions.Kind.USE && contact.x() == mount.x
                    && contact.y() == mount.y && contact.z() == mount.z) {
                if (owner.ref().getUuid().equals(contact.builder())) use.incrementAndGet();
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var event = BreakGuard.observe(world, hit(Rig.MUTATION), () -> tank(Rig.MUTATION).fluidPort(null).insert("Water", 1, false));
        for (var rig : Rig.values()) {
            var pos = hit(rig);
            var laser = lens(rig);
            owner.stand(pos.x + .5, pos.y, z - 1.5);
            if (rig == Rig.FILTER || rig == Rig.FOREIGN || rig == Rig.HIGH) {
                boolean aimed = QuarryWork.aim(world, owner.ref().getUuid(), laser, BlockPos.pack(pos.x, py(rig), z),
                    BlockPos.pack(pos.x, py(rig), pos.z));
                test.expect(aimed == rig.recover, "the Link Tool checks the contacted cell and its owner at " + rig);
            }
            laser.setEnergy(MiningMachine.laserCost(rig.id));
            test.expect(QuarryWork.configure(world, pos.x, py(rig), z, owner.ref(), QuarryWork.Action.START),
                "start a dedicated optical test at " + rig + " ready " + Assemblies.isReady(world, pos.x, py(rig), z)
                    + " frame " + Blocks.type(world, pos.x, py(rig), z + 1).getId() + " permitted " + laser.permits(owner.ref().getUuid())
                    + " " + laser.status());
        }
        // A delivery listener can stop the run or supply the next charge immediately.
        var beam = lens(Rig.TANK);
        var auger = drill();
        long[] seen = {-1, -1};
        float[] progress = {-1, -1};
        var stopped = new boolean[1];
        var pause = beam.output().registerChangeEvent(change -> {
            if (seen[0] >= 0 || beam.output().isEmpty()) return;
            seen[0] = beam.getAmount();
            progress[0] = beam.progressShare();
            owner.stand(px(Rig.TANK) + .5, py(Rig.TANK), z - 1.5);
            stopped[0] = QuarryWork.configure(world, px(Rig.TANK), py(Rig.TANK), z, owner.ref(), QuarryWork.Action.STOP);
            beam.setEnergy(0);
        });
        var refill = auger.output().registerChangeEvent(change -> {
            if (seen[1] >= 0 || auger.output().isEmpty()) return;
            seen[1] = auger.getAmount();
            progress[1] = auger.progressShare();
            auger.setEnergy(77);
        });
        auger.setEnergy(19 * 1024);
        test.later(world.getTps(), () -> {
            test.expect(auger.progressShare() == .95f && auger.output().isEmpty() && auger.getAmount() == 0,
                "hold exactly nineteen paid drill steps before the final charge");
            auger.setEnergy(1024);
        });
        test.later(5 * world.getTps(), () -> {
            pause.unregister();
            refill.unregister();
            test.expect(stopped[0] && seen[0] == 0 && progress[0] == 0 && beam.getAmount() == 0 && !beam.running()
                    && beam.progressShare() == 0 && !beam.working() && Containers.stacks(beam.output()).equals(List.of(new ItemStack(Rig.TANK.id))),
                "a stop upon collection keeps the laser idle with one paid item · " + seen[0] + " then " + beam.getAmount()
                    + " E, " + progress[0] + " then " + beam.progressShare() + " progress, " + beam.status());
            test.expect(seen[1] == 0 && progress[1] == 0 && auger.getAmount() == 77 && auger.progressShare() == 0
                    && Containers.stacks(auger.output()).equals(List.of(new ItemStack("Ingredient_Crystal_Blue")))
                    && NODE.equals(Blocks.type(world, x + 22, y + 35, z + 8).getId()),
                "a new drill deposit belongs to the next extraction · " + seen[1] + " then " + auger.getAmount()
                    + " E, " + progress[1] + " then " + auger.progressShare() + " progress, " + auger.status());
            event.close();
            policy.close();
            test.expect(denied.get() > 0 && Blocks.base(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part)) == origin,
                "a claim veto on another cell preserves the entire wardrobe");
            for (var rig : Rig.values()) {
                var pos = hit(rig);
                var laser = lens(rig);
                var type = Blocks.type(world, pos.x, pos.y, pos.z);
                var drops = Containers.stacks(laser.output());
                if (rig == Rig.SUPPLIED) {
                    var receiver = EnergyLookup.find(world, pos.x, pos.y, pos.z, null);
                    test.expect(laser.transmitting() && laser.getAmount() == 0 && drops.isEmpty() && receiver != null
                            && receiver.getAmount() == MiningMachine.laserCost(rig.id),
                        "an exposed power port receives energy and retains the whole Pulverizer");
                    continue;
                }
                test.expect(rig.recover
                        ? type == BlockType.EMPTY && rig.received(drops) && laser.getAmount() == 0
                        : rig.id.equals(Blocks.withoutState(type).getId()) && drops.isEmpty()
                            && laser.getAmount() == MiningMachine.laserCost(rig.id),
                    "optical contact " + rig + " got " + type.getId() + " " + laser.status() + " " + laser.getAmount() + " " + drops);
                if (rig.filter()) test.expect(CHEST.equals(Blocks.withoutState(Blocks.type(world, pos.x, pos.y - 1, pos.z)).getId()),
                    "the support survives " + rig);
            }
            test.expect(baseDenials.get() > 0 && Blocks.type(world, px(Rig.HIGH), py(Rig.HIGH), z + 5) == BlockType.EMPTY
                    && Blocks.base(world, lower.x, lower.y + 1, lower.z) == BlockPos.pack(lower.x, lower.y, lower.z),
                "an upper-cell hit recovers the entire model unless its base is protected");
            test.expect(use.get() > 0 && !filter(Rig.SAMPLE).samples().isEmpty(), "honor the support claim and retain the configured filter");
            test.expect(tank(Rig.FILLED).fluidPort(null).amount() == 1 && tank(Rig.MUTATION).fluidPort(null).amount() == 1,
                "recheck contents after the native break callback before removal and payment");
            next.run();
        });
    }
}
