package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.bson.BsonDocument;

/** A recipe can mark its product with the id of the only step that can continue it.
 * The receiving recipe opts in with the same marker on its first ingredient. */
public final class AssemblySteps {
    private static final String NEXT = "KineticAssemblyNext";
    private AssemblySteps() {}

    @Nullable
    private static String step(@Nullable BsonDocument data) {
        if (data == null || !data.containsKey(NEXT)) return null;
        var value = data.get(NEXT);
        return value.isString() ? value.asString().getValue() : "";
    }

    public static boolean ready(CraftingRecipe recipe, ItemStack work) {
        if (ItemStack.isEmpty(work)) return false;
        String required = step(recipe.getInput()[0].getMetadata());
        String next = step(work.getMetadata());
        return required == null ? next == null : recipe.getId().equals(required) && required.equals(next);
    }

    /** The ordinary one-input cache is keyed by item id. A marked part can visit the same press twice. */
    @Nullable
    public static CraftingRecipe pressing(String machine, @Nullable ItemStack work) {
        if (ItemStack.isEmpty(work)) return null;
        var id = step(work.getMetadata());
        if (id == null) {
            var normal = MachineRecipes.find(machine, work);
            return normal != null && ready(normal, work) ? normal : null;
        }
        for (var job : MachineRecipes.of(machine)) {
            if (id.equals(job.getId()) && job.getInput().length == 1
                    && work.getItemId().equals(job.getInput()[0].getItemId()) && ready(job, work)) return job;
        }
        return null;
    }

    /** Keep stack counts and all recipe metadata. The visible description is never trusted as progress. */
    public static ItemStack label(ItemStack item) {
        if (ItemStack.isEmpty(item) || step(item.getMetadata()) == null) return item;
        var lines = new ArrayList<String>();
        if (!SequencedAssembly.describe(item, lines) || lines.size() < 2) return item;
        var tooltip = new ItemDisplayMetadata(Message.raw(SequencedAssembly.name(item.getItemId())),
            Message.raw(String.join("\n", lines)));
        return item.withMetadata(ItemDisplayMetadata.KEYED_CODEC, tooltip);
    }

    public static List<ItemStack> label(List<ItemStack> items) {
        for (var item : items) {
            if (!ItemStack.isEmpty(item) && step(item.getMetadata()) != null) {
                return items.stream().map(AssemblySteps::label).toList();
            }
        }
        return items;
    }
}
