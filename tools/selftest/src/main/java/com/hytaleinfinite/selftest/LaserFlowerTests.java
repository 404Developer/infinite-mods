package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.selftest.ConstructionSeedTests.Seed;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

/** Some farm clocks end by replacing their root with another registered block. */
record LaserFlowerTests(SelfTest test, World world, int x, int y, int z) {
    void run(PretendPlayer visitor, Runnable next) {
        var beds = new ArrayList<Bed>();
        for (var seed : ConstructionSeedTests.crops()) {
            if ("Soil_Dirt_Crystal".equals(seed.floor()) || "Plant_Seeds_Sunflower".equals(seed.item()))
                beds.add(new Bed(beds.size(), seed));
        }
        for (String id : List.of("Plant_Sunflower_Block", "Plant_Lavender_Block", "Plant_Lavender_Stage_0"))
            beds.add(new Bed(beds.size(), new Seed(id, id, "Soil_Dirt")));
        test.expect(beds.size() == 13, "exercise every root that flowers into a separate crop block");
        beds.forEach(bed -> bed.build(visitor));
        int rate = world.getTps();
        test.later(6, () -> beds.forEach(bed -> test.place(bed.px, y, bed.pz + 1, Cores.FRAME, Direction.UP)));
        test.later(15, () -> beds.forEach(Bed::plant));
        test.later(15 + 4 * rate, () -> beds.forEach(bed -> bed.start(visitor)));
        test.later(15 + 7 * rate, () -> beds.forEach(Bed::grow));
        test.later(15 + 16 * rate, () -> {
            beds.forEach(Bed::paid);
            next.run();
        });
    }

    private final class Bed {
        final int px, pz;
        final Seed seed;
        final String flower;
        Bed(int i, Seed seed) {
            this.seed = seed;
            px = x + 3 + 5 * (i % 5);
            pz = z + 2 + 8 * (i / 5);
            flower = seed.planted().contains("Sunflower") ? "Plant_Flower_Tall_Yellow"
                : seed.planted().contains("Lavender") ? "Plant_Flower_Tall_Purple" : seed.planted().replace("_Block", "");
        }
        BlockType crop() { return Blocks.type(world, px, y, pz + 4); }
        MiningMachine laser() { return MiningMachines.at(world, px, y, pz); }

        void build(PretendPlayer player) {
            test.place(px, y, pz, MiningMachines.LASER, Direction.UP);
            test.place(px, y - 1, pz + 4, seed.floor(), Direction.UP);
            if ("Plant_Crop_Health3".equals(flower)) {
                for (int i = 0; i < 2; i++) test.place(px + 1, y + i, pz + 4, "Rock_Stone", Direction.UP);
            }
            player.stand(px - 1.5, y + 1, pz + 2.5);
            test.expect(player.place(new ItemStack(FieldMachines.PLACER), new Vector3i(px, y, pz + 5), FieldCropTests.face(0, -1))
                    && player.place(new ItemStack(FieldMachines.FERTILIZER), new Vector3i(px - 1, y, pz + 4), FieldCropTests.face(1, 0)),
                "install a planter and feeder for " + seed.item());
        }

        void plant() {
            var port = ItemLookup.find(world, px, y, pz + 5, Direction.UP);
            test.expect(port != null && port.insert(new ItemStack(seed.item()), false) == 1
                    && Blocks.place(world, px, y, pz - 1, "Circuitry_Harvest_Module", ModulePlacement.rotation(Direction.SOUTH)),
                "supply one " + seed.item() + " beside a Harvest lens");
            FieldMachines.at(world, px, y, pz + 5).setEnergy(400);
        }

        void start(PretendPlayer player) {
            player.stand(px + .5, y + 1, pz - 1.5);
            test.expect(seed.planted().equals(Blocks.withoutState(crop()).getId())
                    && FieldMachines.at(world, px, y, pz + 5).getAmount() == 0,
                "pay once for " + seed.item() + ", got " + crop().getId());
            test.expect(QuarryWork.configure(world, px, y, pz, player.ref(), QuarryWork.Action.REPEAT)
                    && QuarryWork.configure(world, px, y, pz, player.ref(), QuarryWork.Action.START),
                "arm a repeating Harvest laser over " + seed.item() + ", repeat=" + laser().repeat() + ", filter=" + laser().spareYoung());
            laser().setEnergy(MiningMachine.laserCost(flower));
        }

        void grow() {
            var m = laser();
            test.expect(m.running() && m.status() == MiningMachine.Status.GROWING && m.output().isEmpty()
                    && m.getAmount() == MiningMachine.laserCost(flower) && seed.planted().equals(Blocks.withoutState(crop()).getId()),
                "Repeat waits for " + seed.item() + " without cutting or paying, got " + crop().getId() + " " + m.status());
            var feeder = FieldMachines.at(world, px - 1, y, pz + 4);
            feeder.inlet().insert("MineralSlurry", 4000, false);
            feeder.setEnergy(60_000);
        }

        void paid() {
            var m = laser();
            var stacks = Containers.stacks(m.output());
            test.expect(crop() == BlockType.EMPTY && m.getAmount() == 0 && stacks.equals(List.of(new ItemStack(flower))),
                "the waiting laser picks one " + flower + " from " + seed.item() + ", got " + crop().getId() + " "
                    + m.status() + " " + m.getAmount() + " E and " + stacks);
        }
    }
}
