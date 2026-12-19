package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/** The number of completed passes travels with the workpiece. */
public final class DriveAssembly {
    public static final String GROUP = "Kinetic_Assembly_Precision_Drive";
    public static final String RETURN = "Kinetic_Rework_Precision_Drive";
    public static final String UNFINISHED = "Kinetic_Unfinished_Drive";
    public static final String FINISHED = "Kinetic_Precision_Drive";
    public static final List<String> PARTS = List.of("Kinetic_Cogwheel", "Kinetic_Shaft",
        "Kinetic_Brass_Ferrule", "Kinetic_Plate_Brass");
    private static final String CORE = "Kinetic_Drive_Core";
    private static final String DISC = "Kinetic_Toothed_Disc";
    private static final String PROGRESS = "KineticDrivePasses";

    private DriveAssembly() {}

    public static int passes() { return KineticSettings.current().precisionPasses(); }
    public static int yieldPercent() { return KineticSettings.current().precisionYieldPercent(); }

    public static int completed(@Nullable ItemStack work) {
        if (ItemStack.isEmpty(work)) return 0;
        String id = work.getItemId();
        if (!CORE.equals(id) && !DISC.equals(id) && !UNFINISHED.equals(id)) return 0;
        // Old discs and cores are legitimate first-pass work. Corrupt progress cannot skip a pass.
        try {
            Integer count = work.getFromMetadataOrNull(PROGRESS, Codec.INTEGER);
            if (count != null && count > 0 && count < 16) return count;
        } catch (RuntimeException invalid) {
            return 0;
        }
        return 0;
    }

    private static ItemStack marked(String id, int count) {
        return marked(new ItemStack(id, 1), count);
    }

    private static ItemStack marked(ItemStack stack, int count) {
        String id = stack.getItemId();
        // Keep initial discs and cores stackable with older plain workpieces.
        if (count <= 0) return stack;
        var marked = stack.withMetadata(PROGRESS, Codec.INTEGER, count);
        int total = passes();
        int done = Math.min(count, total);
        String next = UNFINISHED.equals(id) ? "Apply a Cogwheel with a Deployer"
            : DISC.equals(id) ? "Apply a Shaft with a Deployer" : "Press to complete this pass";
        String description = progress(marked) + "\n[" + "=".repeat(done) + ".".repeat(total - done) + "]  "
            + done + " complete\nNext · " + next;
        return marked.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw(SequencedAssembly.name(id)), Message.raw(description)));
    }

    static ItemStack apply(ItemStack work, ItemStack result) {
        return DISC.equals(result.getItemId()) || CORE.equals(result.getItemId())
            ? marked(result, completed(work)) : result;
    }

    public static boolean press(CraftingRecipe recipe, @Nullable ItemStack work) {
        return !ItemStack.isEmpty(work) && CORE.equals(work.getItemId()) && recipe.getId().equals(GROUP + "_03")
            && recipe.getInput().length == 1 && recipe.getInput()[0].getQuantity() == 1
            && recipe.getPrimaryOutput() != null && FINISHED.equals(recipe.getPrimaryOutput().getItemId());
    }

    public static String progress(ItemStack work) {
        int count = passes();
        return "Pass " + Math.min(count, completed(work) + 1) + " of " + count
            + " · " + yieldPercent() + "% drive on final press";
    }

    /** Four equally weighted recoveries share the probability remaining after the finished drive. */
    public static String outcome(int roll) {
        if (roll < 0 || roll >= 100 * PARTS.size()) throw new IllegalArgumentException("Invalid drive roll");
        return roll < yieldPercent() * PARTS.size() ? FINISHED : PARTS.get(roll % PARTS.size());
    }

    public static ItemStack pressed(ItemStack work) {
        int done = completed(work) + 1;
        if (done < passes()) return marked(UNFINISHED, done);
        int roll = ThreadLocalRandom.current().nextInt(100 * PARTS.size());
        return new ItemStack(outcome(roll), 1);
    }

    /** Simulations never roll. A player cannot bias the draw by leaving room only for one result. */
    public static boolean make(Worktop top, boolean simulate) {
        ItemStack work = top.held();
        if (ItemStack.isEmpty(work) || !CORE.equals(work.getItemId())) return false;
        int done = completed(work) + 1;
        if (done < passes()) return top.make(1, List.of(marked(UNFINISHED, done)), simulate);
        if (yieldPercent() > 0 && !top.make(1, List.of(new ItemStack(FINISHED, 1)), true)) return false;
        if (yieldPercent() < 100) {
            for (var part : PARTS) if (!top.make(1, List.of(new ItemStack(part, 1)), true)) return false;
        }
        return simulate || top.make(1, List.of(pressed(work)), false);
    }
}
