package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.selftest.ConstructionSeedTests.Seed;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Each commercial seed gets its own powered Placer, Fertilizer and selective Breaker. */
record FieldCropTests(SelfTest test, World world, int x, int y, int z) {
    static RotationTuple face(int dx, int dz) {
        return Arrays.stream(RotationTuple.VALUES).filter(pose -> Blocks.rotate(pose, 0, 0, 1).x == dx
            && Blocks.rotate(pose, 0, 0, 1).z == dz && Blocks.rotate(pose, 0, 1, 0).y == 1).findFirst().orElseThrow();
    }

    void run(PretendPlayer player, Runnable next) {
        int rate = world.getTps();
        var rigs = new ArrayList<Rig>();
        for (Seed seed : ConstructionSeedTests.crops()) rigs.add(new Rig(rigs.size(), seed));
        test.expect(rigs.size() == 39, "exercise 14 annual and 14 perennial varieties, 9 crystal plants, Wild and Sunflower");
        rigs.forEach(rig -> rig.build(player));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.later(16, () -> rigs.forEach(Rig::equip));
        test.later(rate + 16, () -> {
            rigs.forEach(Rig::sow);
            var leaf = rigs.stream().filter(rig -> rig.seed.item().equals("Plant_Seeds_Health3")).findFirst().orElseThrow();
            test.later(rate, leaf::wall);
            test.later(3 * rate, () -> rigs.stream().filter(rig -> rig != leaf).forEach(rig -> rig.grow(false)));
            test.later(5 * rate, leaf::protectedGrowth);
            test.later(15 * rate, () -> {
                leaf.guardTop(player);
                rigs.forEach(rig -> rig.harvest(false));
            });
            test.later(19 * rate, () -> rigs.stream().filter(rig -> rig != leaf).forEach(rig -> rig.check(false)));
            test.later(23 * rate, () -> leaf.check(false));
            var perennials = rigs.stream().filter(Rig::perennial).toList();
            test.later(20 * rate, () -> perennials.forEach(rig -> rig.grow(true)));
            test.later(30 * rate, () -> perennials.forEach(rig -> rig.harvest(true)));
            test.later(34 * rate, () -> {
                perennials.forEach(rig -> rig.check(true));
                next.run();
            });
        });
    }

    private final class Rig {
        final int px, py, pz;
        final Seed seed;
        String product;
        Rig(int index, Seed seed) {
            px = x + 6 * (index % 4);
            py = y + 8 * (index / 16);
            pz = z + 6 * (index / 4 % 4);
            this.seed = seed;
        }
        BlockType crop() { return Blocks.type(world, px, py, pz); }
        FieldMachine breaker() { return FieldMachines.at(world, px, py, pz - 1); }
        FieldMachine feeder() { return FieldMachines.at(world, px - 1, py, pz); }
        boolean perennial() { return seed.planted().endsWith("_Eternal"); }
        String filter() {
            if (seed.floor().equals("Soil_Dirt_Crystal")) return seed.planted().replace("_Block", "");
            if (seed.item().equals("Plant_Seeds_Sunflower")) return "Plant_Flower_Tall_Yellow";
            return seed.planted().replace("_Eternal", "");
        }

        void device(PretendPlayer player, int dx, int dz, String id) {
            var p = new Vector3i(px + dx, py, pz + dz);
            var pose = face(-dx, -dz);
            test.expect(player.place(new ItemStack(id), p, pose), "install " + id + " at " + seed.item());
        }

        void build(PretendPlayer player) {
            test.place(px, py - 1, pz, seed.floor(), Direction.UP);
            device(player, 0, 1, FieldMachines.PLACER);
            device(player, 0, -1, FieldMachines.BREAKER);
            device(player, -1, 0, FieldMachines.FERTILIZER);
        }

        void frame() {
            for (int dx : List.of(-1, 1)) test.place(px + dx, py, pz - 1, "Circuitry_Machine_Frame", Direction.UP);
        }

        void equip() {
            test.expect(Blocks.place(world, px + 2, py, pz - 1, "Circuitry_Harvest_Module",
                ModulePlacement.rotation(Direction.WEST)), "attach Harvest for " + seed.item());
        }

        void sow() {
            var port = ItemLookup.find(world, px, py, pz + 1, Direction.UP);
            test.expect(port != null && port.insert(new ItemStack(seed.item()), false) == 1, "insert " + seed.item());
            FieldMachines.at(world, px, py, pz + 1).setEnergy(400);
        }

        void wall() {
            var head = FieldMachines.at(world, px, py, pz + 1);
            test.expect(head.getAmount() == 400 && !head.input().isEmpty() && crop() == BlockType.EMPTY,
                "the wall leaf waits for a full backing face without using nearby machines");
            test.place(px + 1, py, pz, "Rock_Stone", Direction.UP);
            int rate = world.getTps();
            test.later(rate, () -> {
                test.expect(head.getAmount() == 400 && !head.input().isEmpty() && crop() == BlockType.EMPTY,
                    "the two-high wall leaf waits for its upper support");
                var blocked = new boolean[1];
                var claim = MachinePermissions.register(c -> {
                    if (c.world() != world || c.x() != px + 1 || c.y() != py + 1 || c.z() != pz
                            || c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
                    blocked[0] = true;
                    return MachinePermissions.Decision.DENY;
                });
                test.place(px + 1, py + 1, pz, "Rock_Stone", Direction.UP);
                test.later(rate, () -> {
                    claim.close();
                    test.expect(blocked[0] && head.getAmount() == 400 && !head.input().isEmpty() && crop() == BlockType.EMPTY,
                        "a denied upper backing keeps the Health 3 seed and power");
                });
            });
        }

        void protectedGrowth() {
            var denied = new boolean[1];
            var claim = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != px + 1 || c.y() != py + 1 || c.z() != pz
                        || c.kind() != MachinePermissions.Kind.USE || !filter().equals(c.product())) {
                    return MachinePermissions.Decision.PASS;
                }
                denied[0] = true;
                return MachinePermissions.Decision.DENY;
            });
            grow(false);
            test.later(6 * world.getTps(), () -> {
                claim.close();
                test.expect(denied[0] && "Stage2".equals(Blocks.state(world, px, py, pz))
                        && feeder().getAmount() == 60_000 - 2 * 2640 && feeder().inlet().amount() == 3520,
                    "a vetoed upper support holds the last dose, power and second stage");
                restore();
            });
        }

        void guardTop(PretendPlayer player) {
            var guard = BreakGuard.protect(world, new Vector3i(px, py + 1, pz));
            test.later(4 * world.getTps(), () -> {
                guard.close();
                test.expect(guard.denied() > 0 && player.ref().getUuid().equals(guard.actor()) && filter().equals(crop().getId())
                        && breaker().getAmount() == 5240 && breaker().output().isEmpty(),
                    "a native break veto on the upper leaf keeps the lower leaf, tray and payment intact");
            });
        }

        void restore() {
            var ref = BlockModule.getBlockEntity(world, px, py, pz);
            var type = FarmingBlock.getComponentType();
            var plant = ref == null ? null : ref.getStore().getComponent(ref, type);
            if (!test.expect(plant != null, "a farm component survives " + seed.item() + " at " + crop().getId())) return;
            var saved = FarmingBlock.CODEC.encode(plant, new ExtraInfo());
            var restored = FarmingBlock.CODEC.decode(saved, new ExtraInfo());
            ref.getStore().putComponent(ref, type, restored);
            test.expect(ref.getStore().getComponent(ref, type) == restored
                    && saved.equals(FarmingBlock.CODEC.encode(restored, new ExtraInfo())),
                "restore the native plant codec for " + seed.item() + " at " + crop().getId());
        }

        void grow(boolean regrow) {
            var source = FieldMachines.at(world, px, py, pz + 1);
            test.expect(source.getAmount() == 0 && source.input().isEmpty() && seed.planted().equals(Blocks.withoutState(crop()).getId()),
                "start " + (regrow ? "regrowth " : "") + seed.item() + " from its paid bed, got " + crop().getId());
            restore();
            test.expect(HarvestCrops.select(world, px + 2, py, pz - 1, filter()), "select ripe " + filter());
            if (seed.item().equals("Plant_Seeds_Sunflower")) test.expect("Sunflower".equals(HarvestCrops.name(filter())),
                "the Sunflower filter uses the seed packet name");
            var tank = feeder().inlet();
            if (tank.amount() > 0) feeder().feedReturn().extract(tank.fluid(), tank.amount(), false);
            tank.insert(regrow ? "MineralSlurry" : "Water", 4000, false);
            feeder().setEnergy(60_000);
        }

        void harvest(boolean regrow) {
            int used = 4000 - feeder().inlet().amount();
            long spent = 60_000 - feeder().getAmount();
            feeder().setEnergy(0);
            boolean ripe = crop().getGathering() != null && crop().getGathering().isHarvestable();
            test.expect(ripe && used > 0 && used % FieldMachine.DOSE == 0 && spent == 2640L * (used / FieldMachine.DOSE),
                "mature " + seed.item() + " got " + crop().getId() + " after " + used + " mB and " + spent + " E");
            test.expect(HarvestCrops.matches(filter(), crop()), "filter sees " + seed.item() + " as " + filter());
            product = crop().getId();
            breaker().setEnergy(5240);
        }

        void check(boolean regrow) {
            var drops = Containers.stacks(breaker().output());
            boolean consumed = perennial() ? !crop().getId().equals(product) && seed.planted().equals(Blocks.withoutState(crop()).getId())
                : crop() == BlockType.EMPTY;
            boolean flower = seed.floor().equals("Soil_Dirt_Crystal") || seed.item().equals("Plant_Seeds_Sunflower");
            test.expect(consumed && !drops.isEmpty() && (!flower || drops.equals(List.of(new ItemStack(filter()))))
                    && breaker().getAmount() == 0
                    && DroppedItems.within(world, new Vector3d(px - 2, py - 2, pz - 2),
                        new Vector3d(px + 3, py + 3, pz + 3)).isEmpty(),
                (regrow ? "repeat " : "") + "pick " + seed.item() + " at " + crop().getId() + " with " + drops);
            breaker().output().clear();
        }
    }
}
