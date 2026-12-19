package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** One workpiece, one metered liquid, one product. Canister metadata denotes loose fluid. */
public final class SpoutRecipes {
    public static final String ID = "Kinetic_Spout";
    private SpoutRecipes() {}

    public record Pour(CraftingRecipe recipe, String work, String liquid, int amount) {
        public String label() { return amount + " mB of " + FluidContainers.name(liquid); }

        LiquidMeasure transfer() {
            return new LiquidMeasure(liquid, amount, AssemblySteps.label(recipe.getOutputs()[0].toItemStack()));
        }
    }

    private record Catalogue(List<CraftingRecipe> source, List<Pour> jobs) {}
    private static volatile Catalogue catalogue = new Catalogue(List.of(), List.of());

    public static List<Pour> all() {
        var source = MachineRecipes.of(ID);
        Catalogue current = catalogue;
        if (current.source == source) return current.jobs;
        var jobs = new ArrayList<Pour>();
        for (var recipe : source) {
            var in = recipe.getInput();
            var out = recipe.getOutputs();
            if (in == null || in.length != 2 || in[0].getQuantity() != 1 || in[0].getItemId() == null
                    || in[1].getQuantity() != 1 || in[1].getItemId() == null || in[1].getMetadata() == null
                    || out == null || out.length != 1 || out[0].getItemId() == null || out[0].getQuantity() != 1
                    || MachineRecipes.chance(out[0]) != 1) continue;
            var size = in[1].getMetadata().get("Millibuckets");
            if (size == null || !size.isNumber()) continue;
            double mb = size.asNumber().doubleValue();
            if (mb != Math.rint(mb) || mb <= 0 || mb > FluidContainers.VOLUME) continue;
            String liquid = FluidContainers.fluid(in[1].toItemStack());
            if (!liquid.isEmpty()) jobs.add(new Pour(recipe, in[0].getItemId(), liquid, (int) mb));
        }
        current = new Catalogue(source, List.copyOf(jobs));
        catalogue = current;
        return current.jobs;
    }

    @Nullable
    static Pour match(@Nullable ItemStack work, String liquid, boolean mud) {
        if (ItemStack.isEmpty(work)) return null;
        for (var job : all()) {
            if ("Soil_Dirt".equals(job.work()) && "Water".equals(job.liquid())) {
                String product = job.recipe.getOutputs()[0].getItemId();
                if ("Soil_Grass".equals(product) && mud || "Soil_Mud".equals(product) && !mud) continue;
            }
            if (work.getItemId().equals(job.work) && (liquid.isEmpty() || job.liquid.equals(liquid))
                    && AssemblySteps.ready(job.recipe, work)) return job;
        }
        return null;
    }
}
