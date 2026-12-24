package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import java.util.UUID;
import org.joml.Vector3i;

/** Reuse the offline builder's assembled head after its first Dig stroke. */
record BreakerControlTests(SelfTest test, World world, int x, int y, int z) {
    private FieldMachine machine() { return FieldMachines.at(world, x, y, z); }

    private FieldMachine saved(boolean old) {
        var doc = FieldMachine.CODEC.encode(machine(), new ExtraInfo()).asDocument();
        if (old) {
            doc.remove("Uproot");
            doc.remove("ClearLiquids");
        }
        return FieldMachine.CODEC.decode(doc, new ExtraInfo());
    }

    void run(PretendPlayer player, UUID owner, Runnable next) {
        var breaker = machine();
        breaker.output().clear();
        player.stand(x + .5, y, z - 1.5);
        player.open(FieldPage.breaker(player.ref(), world, new Vector3i(x, y, z)));
        test.later(7, () -> {
            test.expect(breaker.digDepth() == 1 && !breaker.clearLiquids() && "Keep liquid".equals(player.text("Liquids #Caption"))
                && !player.seen().contains("#Uproot"), "Dig starts in Keep liquid and hides the crop control");
            player.click("Uproot");
            player.click("Liquids");
        });
        test.later(15, () -> {
            test.expect(breaker.clearLiquids() && breaker.clone().clearLiquids() && saved(false).clearLiquids()
                    && !saved(true).clearLiquids() && "Clear liquid".equals(player.text("Liquids #Caption")),
                "opt into Clear liquid on a live head while legacy Dig saves preserve liquids");
            test.expect(Fluids.set(world, x, y, z + 1, "Water_Source", 8), "place a standalone water source in Dig range");
            var veto = BreakGuard.protect(world, new Vector3i(x, y, z + 1));
            breaker.setEnergy(5240);
            int gap = world.getTps() * 4;
            test.later(gap, () -> {
                veto.close();
                test.expect(veto.denied() > 0 && owner.equals(veto.actor()) && breaker.getAmount() == 5240
                        && Fluids.isWater(Fluids.fluid(world, x, y, z + 1)),
                    "an offline builder's native break veto protects a fluid-only cell");
            });
            test.later(gap * 2, () -> {
                test.expect(Fluids.fluid(world, x, y, z + 1) == null && breaker.output().isEmpty()
                        && breaker.getAmount() == 0 && "Rock_Stone".equals(Blocks.type(world, x, y - 1, z + 1).getId()),
                    "a permitted fluid-only stroke clears one source and creates no item or deeper cut");
                breaker.toggleCrops();
                test.later(8, () -> harvest(player, next));
            });
        });
    }

    private void harvest(PretendPlayer player, Runnable next) {
        var breaker = machine();
        test.expect("Pick ripe".equals(player.text("Uproot #Caption")) && !breaker.uproot() && !breaker.clearLiquids()
                && !player.seen().contains("#Liquids"), "Crops starts on Pick ripe even after a hidden control click");
        player.click("Uproot");
        test.place(x, y - 1, z + 1, "Soil_Dirt_Tilled", Direction.UP);
        test.place(x, y, z + 1, "Plant_Crop_Wheat_Block_Eternal", Direction.UP);
        test.later(8, () -> {
            test.expect(breaker.uproot() && breaker.clone().uproot() && saved(false).uproot() && !saved(true).uproot()
                    && "Uproot".equals(player.text("Uproot #Caption")), "Uproot persists and older gardens default to picking");
            player.dismiss();
            test.expect(Blocks.setState(world, x, y, z + 1, "StageFinal"), "prepare the last whole wheat crop");
            for (short i = 0; i < breaker.outputSlots(); i++) breaker.output().setItemStackForSlot(i, new ItemStack("Rock_Stone"));
            breaker.setEnergy(5240);
        });
        test.later(24, () -> {
            test.expect(breaker.status() == FieldMachine.Status.FULL && breaker.getAmount() == 5240
                    && "StageFinal".equals(Blocks.state(world, x, y, z + 1)),
                "the tray must fit all possible whole-plant drops before the crop is touched");
            breaker.output().clear();
        });
        test.later(24 + 4 * world.getTps(), () -> {
            var items = Containers.stacks(breaker.output());
            int wheat = items.stream().filter(s -> "Plant_Crop_Wheat_Item".equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
            test.expect(Blocks.type(world, x, y, z + 1) == BlockType.EMPTY && Blocks.type(world, x, y + 1, z + 1) == BlockType.EMPTY
                    && breaker.getAmount() == 0 && wheat >= 1 && wheat <= 2 && items.size() == 3
                    && items.contains(new ItemStack("Plant_Seeds_Wheat_Eternal")),
                "Uproot takes the root and stalk, paying once for one native break table including the perennial seed " + items);
            next.run();
        });
    }
}
