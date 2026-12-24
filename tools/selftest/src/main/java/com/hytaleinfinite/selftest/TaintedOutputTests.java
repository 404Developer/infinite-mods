package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Reuse the third-fraction machine while it still holds acid. Ore normally leaves lava. */
record TaintedOutputTests(SelfTest test, World world, int x, int y, int z) {
    private FluidProcessor machine() { return FluidProcessors.at(world, x, y, z); }

    int schedule(int start, @Nullable PretendPlayer visitor) {
        test.step(start, () -> {
            var p = machine();
            test.expect(!new FluidProcessor().toggleSolidsOnly() && p.select("extractIron")
                    && p.port(UP).insert(new ItemStack("Ore_Iron"), false) == 1
                    && p.inlet().insert("SheolFire", 250, false) == 250,
                "only a Tainted Refinery may opt out of collecting the lava from ore");
            var old = FluidProcessor.CODEC.encode(p, new ExtraInfo()).asDocument();
            old.remove("SolidsOnly");
            var legacy = FluidProcessor.CODEC.decode(old, new ExtraInfo());
            test.expect(!legacy.solidsOnly() && legacy.fraction() == 2
                    && legacy.yields(legacy.recipe()).getFirst().fluid().equals("Lava"),
                "third-fraction saves from before Solids only still keep the last available liquid");
            p.setEnergy(64);
            if (visitor != null) {
                visitor.stand(x + .5, y, z + 1.5);
                visitor.open(ProcessingPage.refinery(visitor.ref(), world, new Vector3i(x, y, z)));
            }
        });
        test.step(start + 6, () -> {
            var p = machine();
            test.expect(!p.solidsOnly() && p.status() == FluidProcessor.Status.FULL && p.getAmount() == 64
                    && p.inlet().amount() == 250 && p.outlet(0).amount() == 750,
                "an incompatible byproduct blocks the unmodified refinery before payment");
            if (visitor != null) visitor.click("Plans");
        });
        test.step(start + 12, () -> {
            if (visitor == null) machine().toggleSolidsOnly();
            else {
                test.expect(visitor.text("SolidsText").contains("Off") && visitor.text("Batch").contains("Lava"),
                    "Recipes shows the default collection setting and the forecast liquid");
                visitor.click("Solids");
            }
        });
        test.step(start + 18, () -> {
            var p = machine();
            var saved = FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(p, new ExtraInfo()), new ExtraInfo());
            test.expect(p.solidsOnly() && p.fraction() == 2 && saved.solidsOnly() && saved.fraction() == 2
                    && p.clone().solidsOnly() && p.progressShare() > 0 && !p.toggleSolidsOnly()
                    && saved.yields(saved.recipe()).isEmpty(),
                "the opt-in survives copying and saving, keeps fraction three and locks during paid work");
            if (visitor != null) test.expect(visitor.text("SolidsText").contains("On") && visitor.text("Notes").contains("Discards")
                    && visitor.text("Batch").contains("Solids only") && !visitor.text("Batch").contains("Lava"),
                "the active forecast and warning identify discarded liquid");
            p.setEnergy(500_000_000L);
        });
        test.step(start + 23, () -> {
            var p = machine();
            test.expect(p.input().isEmpty() && p.inlet().amount() == 0
                    && new ItemStack("Circuitry_Concentrate_Iron", 6).equals(p.output().getItemStack((short) 0))
                    && p.outlet(0).amount() == 750 && p.outlet(0).fluid().equals("SulfuricAcid"),
                "the full solid yield is paid once while existing acid remains untouched");
            test.expect(p.select("fractionate") && p.inlet().insert("CrudeOil", 1000, false) == 1000,
                "select a liquid-only job without disabling Solids only");
            p.setEnergy(500_000_000L);
        });
        test.step(start + 29, () -> {
            var p = machine();
            test.expect(p.solidsOnly() && p.inlet().amount() == 0 && p.outlet(0).amount() == 1500
                    && p.outlet(0).fluid().equals("SulfuricAcid"),
                "liquid-only jobs keep producing the actual selected third fraction");
            if (visitor == null) p.toggleSolidsOnly();
            else visitor.click("Solids");
        });
        test.step(start + 35, () -> {
            var p = machine();
            test.expect(!p.solidsOnly() && p.fraction() == 2, "turn Solids only off without changing fraction three");
            if (visitor != null) visitor.click(BlockScreen.CLOSE);
        });
        return start + 40;
    }
}
