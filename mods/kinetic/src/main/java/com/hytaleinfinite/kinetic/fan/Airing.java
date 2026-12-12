package com.hytaleinfinite.kinetic.fan;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Treatment;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What air blown through something does to what it blows over, and to whoever stands in it: blown
 * through water it washes things, by the washing recipes; through fire, a lit campfire or a burning
 * brazier it cooks them, as a campfire does; through lava it smelts them, as a furnace does, and
 * burns away what won't smelt. Past that, the air shows what it carries: wet with water, dark with
 * smoke, glowing with heat; and what it treats puffs over it, a splash, white smoke or dark.
 */
enum Airing implements Treatment {
    WASHING("Kinetic_Washing", "Kinetic_Washing", "Kinetic_Fan_Wash", 0.5, 0.5, "Kinetic_Fan_Washing_"),
    SMOKING("Kinetic_Smoking", "Campfire", "Kinetic_Fan_Smoke", 0.25, 0, "Kinetic_Fan_Cooking_"),
    BLASTING("Kinetic_Blasting", "Furnace", "Kinetic_Fan_Blast", 0.25, 0, "Kinetic_Fan_Smelting_");

    /** Ticks it takes to treat up to {@link #PER} of a thing: seven and a half seconds. */
    static final int TICKS = 225;
    /** How many of a thing take {@link #TICKS}: each as many again takes as long again. */
    static final int PER = 16;
    /** The game's campfire, which cooks what's blown through it while it burns. */
    static final String CAMPFIRE = "Bench_Campfire";
    /** The campfire's states while it burns. */
    static final Set<String> LIT = Set.of("Processing", "ProcessCompleted");
    /** The game's fire that's put down as a block, not poured. */
    static final String FIRE_BLOCK = "Deco_Fire";
    /** What the names of the game's braziers have in them: they burn while their fire's sound plays. */
    static final String BRAZIER = "Brazier";
    /** What fire and lava do to those who stand in them, and how long it lasts. */
    static final String BURN = "Burn";
    static final String LAVA_BURN = "Lava_Burn";

    private final String id;
    /** The bench whose recipes say what it makes of things. */
    final String bench;
    /** The particles that rise from a thing while it's treated. */
    final String puff;
    /** How far over a thing it puffs, in blocks; and how far round, side to side. */
    final double puffHeight;
    final double puffSpread;
    /**
     * The wisps of air past what it's come through, as {@code Kinetic_Fan_Washing_East_Fast}: one
     * for each way it can go, at each pace.
     */
    final String wisp;

    Airing(String id, String bench, String puff, double puffHeight, double puffSpread, String wisp) {
        this.id = id;
        this.bench = bench;
        this.puff = puff;
        this.puffHeight = puffHeight;
        this.puffSpread = puffSpread;
        this.wisp = wisp;
    }

    /**
     * What air blown through a block does: by the fluid in it, water, lava or fire; or by the fire
     * put down there, or a lit campfire or a burning brazier. Null for nothing.
     */
    @Nullable
    static Airing at(@Nonnull World world, int x, int y, int z) {
        Fluid fluid = Fluids.fluid(world, x, y, z);
        String id = fluid == null ? null : fluid.getId();
        if (id != null) {
            if (id.startsWith("Water")) {
                return WASHING;
            }
            if (id.startsWith("Lava")) {
                return BLASTING;
            }
            if (id.contains("Fire")) {
                return SMOKING;
            }
        }
        BlockType now = Blocks.type(world, x, y, z);
        BlockType type = Blocks.withoutState(now);
        if (now == null || type == null) {
            return null;
        }
        String block = type.getId();
        if (FIRE_BLOCK.equals(block)
            || CAMPFIRE.equals(block) && LIT.contains(Blocks.state(world, x, y, z))
            || block.contains(BRAZIER) && now.getAmbientSoundEventId() != null) {
            return SMOKING;
        }
        return null;
    }

    @Override
    @Nonnull
    public String id() {
        return id;
    }

    /** Its recipe for a stack, or null if it has none. */
    @Nullable
    CraftingRecipe recipe(@Nonnull ItemStack stack) {
        return MachineRecipes.find(bench, stack);
    }

    @Override
    public boolean treats(@Nonnull ItemStack stack) {
        return this == BLASTING || recipe(stack) != null;
    }

    /**
     * What its recipe makes of the whole stack, as many times over as there's enough of it for; with
     * what's left over as it was. Lava burns away what it has no recipe for.
     */
    @Override
    @Nonnull
    public List<ItemStack> result(@Nonnull ItemStack stack) {
        CraftingRecipe recipe = recipe(stack);
        if (recipe == null) {
            return List.of();
        }
        MaterialQuantity[] input = recipe.getInput();
        int needed = Math.max(1, input.length == 0 ? 1 : input[0].getQuantity());
        int times = stack.getQuantity() / needed;
        List<ItemStack> made = new ArrayList<>();
        if (times > 0) {
            for (ItemStack each : CraftingManager.getOutputItemStacks(recipe)) {
                int max = Math.max(1, each.getItem().getMaxStack());
                for (int left = each.getQuantity() * times; left > 0; left -= max) {
                    made.add(each.withQuantity(Math.min(left, max)));
                }
            }
        }
        int rest = stack.getQuantity() - times * needed;
        if (rest > 0) {
            made.add(stack.withQuantity(rest));
        }
        return made;
    }

    @Override
    public int ticks(@Nonnull ItemStack stack) {
        return TICKS * ((stack.getQuantity() - 1) / PER + 1) + 1;
    }

    /** What it does to a player or creature standing in it: fire and lava set them burning, and water puts them out. */
    void affect(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        EffectControllerComponent effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        if (effects == null) {
            return;
        }
        switch (this) {
            case WASHING -> {
                for (String burn : List.of(BURN, LAVA_BURN)) {
                    int index = EntityEffect.getAssetMap().getIndex(burn);
                    if (index != Integer.MIN_VALUE && effects.getActiveEffects().containsKey(index)) {
                        effects.removeEffect(ref, index, store);
                    }
                }
            }
            case SMOKING, BLASTING -> {
                EntityEffect burn = EntityEffect.getAssetMap().getAsset(this == SMOKING ? BURN : LAVA_BURN);
                if (burn != null) {
                    effects.addEffect(ref, burn, store);
                }
            }
        }
    }
}
