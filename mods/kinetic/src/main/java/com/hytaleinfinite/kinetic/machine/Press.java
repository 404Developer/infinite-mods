package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** "KineticPress": presses what lies under it, one at a time, with its ram; see {@link Presses}. */
public final class Press implements Component<ChunkStore>, BlockConfigSync.Configurable<Press> {
    public static final String ID = "KineticPress";

    public static final BuilderCodec<Press> CODEC = BuilderCodec.builder(Press.class, Press::new)
        .documentation("Presses what lies under it while it turns.")
        .append(new KeyedCodec<>("Recipes", Codec.STRING), (p, v) -> p.recipes = v, p -> p.recipes)
        .documentation("The machine whose recipes it follows: those with a bench requirement of this id.")
        .add()
        .build();

    private String recipes = "Kinetic_Press";
    /** Whether its ram is on its way down at something. */
    boolean falling;
    /** Chosen before the ram falls. A changed basin must never turn this into a ground hit. */
    @Nullable
    Mixes.Mix compacting;

    public Press() {}

    private Press(Press other) {
        copySettingsFrom(other);
        falling = other.falling;
        compacting = other.compacting;
    }

    @Override
    public void copySettingsFrom(@Nonnull Press template) {
        recipes = template.recipes;
    }

    /** What it makes of a thing, if it does of any number; or null. */
    @Nullable
    CraftingRecipe recipe(@Nullable ItemStack stack) {
        return AssemblySteps.pressing(recipes, stack);
    }

    /** How many of a thing it presses at a time. */
    static int needed(@Nonnull CraftingRecipe recipe) {
        return Math.max(1, recipe.getInput()[0].getQuantity());
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Press(this);
    }
}
