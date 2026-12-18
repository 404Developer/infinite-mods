package com.hytaleinfinite.kinetic.fan;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.RoleChangeSystem;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.Treatment;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.EmberCage;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What air blown through something does to what it blows over, and to whoever stands in it: blown
 * through water it washes things, by the washing recipes; through fire, a lit campfire or a burning
 * brazier it cooks them, as a campfire does; through lava it smelts them, as a furnace does, and
 * burns away what won't smelt. Past that, the air shows what it carries: wet with water, dark with
 * smoke, glowing with heat; and what it treats puffs over it, a splash, white smoke or dark.
 */
public enum Airing implements Treatment {
    WASHING("Kinetic_Washing", "Kinetic_Washing", "Kinetic_Fan_Wash", 0.5, 0.5, "Kinetic_Fan_Washing_"),
    SMOKING("Kinetic_Smoking", "Campfire", "Kinetic_Fan_Smoke", 0.25, 0, "Kinetic_Fan_Cooking_"),
    BLASTING("Kinetic_Blasting", "Furnace", "Kinetic_Fan_Blast", 0.25, 0, "Kinetic_Fan_Smelting_"),
    HAUNTING("Kinetic_Haunting", "Kinetic_Haunting", "Kinetic_Veil_Puff", 0.25, 0.2, "Kinetic_Veil_Wisp_");

    /** Each additional group costs the same processing time. */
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

    /** The sealed catalysts can stand directly in the stream without spilling into the workshop. */
    @Nullable
    static Airing screen(String block) {
        return switch (block) {
            case "Kinetic_Mist_Screen" -> WASHING;
            case "Kinetic_Ember_Screen" -> SMOKING;
            case "Kinetic_Kiln_Screen" -> BLASTING;
            case "Kinetic_Veil_Brazier" -> HAUNTING;
            default -> null;
        };
    }

    /**
     * What air blown through a block does: by the fluid in it, water, lava or fire; or by the fire
     * put down there, or a lit campfire or a burning brazier. Null for nothing.
     */
    @Nullable
    public static Airing at(@Nonnull World world, int x, int y, int z) {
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
        if (EmberCage.ID.equals(block)) {
            return switch (Blocks.state(world, x, y, z)) {
                case EmberCage.SMOKE -> SMOKING;
                case EmberCage.VEIL -> HAUNTING;
                default -> null;
            };
        }
        if ("Kinetic_Burner".equals(block)) {
            var burner = Burners.at(world, x, y, z);
            return burner == null ? null : burner.heat() == Burner.Heat.COLD ? SMOKING : BLASTING;
        }
        Airing catalyst = screen(block);
        if (catalyst != null) {
            return catalyst;
        }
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

    /** The same single-input choices the fan makes. A treatment overrides the borrowed bench. */
    public List<CraftingRecipe> recipes() {
        var choices = new ArrayList<CraftingRecipe>();
        for (String name : bench.equals(id) ? List.of(id) : List.of(id, bench)) {
            for (var entry : MachineRecipes.of(name)) {
                var input = entry.getInput();
                if (input == null || input.length != 1) continue;
                String item = input[0].getItemId();
                if (item == null || entry == recipe(new ItemStack(item))) choices.add(entry);
            }
        }
        return List.copyOf(choices);
    }

    /** Its recipe for a stack, or null if it has none. */
    @Nullable
    CraftingRecipe recipe(@Nonnull ItemStack stack) {
        CraftingRecipe own = MachineRecipes.find(id, stack);
        return own == null && !bench.equals(id) ? MachineRecipes.find(bench, stack) : own;
    }

    /** Withhold the treatment until there is a whole batch. The timer is keyed by item id,
     * so letting it expire with too few would leave it stopped when another of that item arrived. */
    @Nullable
    static Airing ready(@Nullable Airing airing, @Nonnull ItemStack stack) {
        if (airing == null || ItemStack.isEmpty(stack)) {
            return null;
        }
        CraftingRecipe recipe = airing.recipe(stack);
        return recipe != null && stack.getQuantity() < recipe.getInput()[0].getQuantity() ? null : airing;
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
            // A recipe removed midway through a batch must not consume the input.
            return this == BLASTING ? List.of() : List.of(stack);
        }
        MaterialQuantity[] input = recipe.getInput();
        int needed = Math.max(1, input.length == 0 ? 1 : input[0].getQuantity());
        int times = stack.getQuantity() / needed;
        List<ItemStack> made = new ArrayList<>();
        // Roll each batch independently. Compact byproducts before handing them to a depot,
        // so a stack of ore doesn't scatter a separate pile for every successful roll.
        for (int i = 0; i < times; i++) {
            for (ItemStack each : MachineRecipes.made(recipe, ThreadLocalRandom.current())) {
                add(made, each);
            }
        }
        int rest = stack.getQuantity() - times * needed;
        if (rest > 0) {
            made.add(stack.withQuantity(rest));
        }
        return made;
    }

    private static void add(List<ItemStack> made, ItemStack each) {
        int max = Math.max(1, each.getItem().getMaxStack());
        int left = each.getQuantity();
        for (int i = 0; i < made.size() && left > 0; i++) {
            ItemStack prior = made.get(i);
            if (prior.getQuantity() < max && each.isStackableWith(prior)) {
                int count = Math.min(left, max - prior.getQuantity());
                made.set(i, prior.withQuantity(prior.getQuantity() + count));
                left -= count;
            }
        }
        for (; left > 0; left -= max) {
            made.add(each.withQuantity(Math.min(left, max)));
        }
    }

    @Override
    public int ticks(@Nonnull ItemStack stack) {
        long groups = (Math.max(1, stack.getQuantity()) - 1) / PER + 1;
        return Math.clamp(KineticSettings.current().fanProcessingTicks() * groups + 1, 1, Integer.MAX_VALUE);
    }

    private static final Set<String> WATER_SENSITIVE = Set.of("Spirit_Ember", "Golem_Crystal_Flame",
        "Spirit_Frost", "Golem_Crystal_Frost");

    /** Keep the same entity throughout a change. Leave claimed creatures, riders and mounts alone. */
    private void creature(Store<EntityStore> store, Ref<EntityStore> ref) {
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc == null || npc.isDespawning() || npc.isReserved() || npc.getRoleName() == null
                || store.getComponent(ref, DeathComponent.getComponentType()) != null
                || store.getComponent(ref, Invulnerable.getComponentType()) != null
                || MountPlugin.getInstance() != null && (store.getComponent(ref, MountedByComponent.getComponentType()) != null
                    || store.getComponent(ref, MountedComponent.getComponentType()) != null)) return;
        var options = KineticSettings.current();
        if (this == WASHING && options.fanWaterDamage() > 0 && WATER_SENSITIVE.contains(npc.getRoleName())) {
            Creatures.hurt(store.getExternalData().getWorld(), ref, "Water", options.fanWaterDamage());
        } else if (this == HAUNTING && options.hauntWildHorses() && "Horse".equals(npc.getRoleName())) {
            var role = npc.getRole();
            var plugin = NPCPlugin.get();
            if (role == null || role.isRoleChangeRequested() || plugin == null || !plugin.hasRoleName("Horse_Skeleton")) return;
            RoleChangeSystem.requestRoleChange(ref, role, plugin.getIndex("Horse_Skeleton"), true, store);
        }
    }

    /** Effects on first contact and at the fan's regular contact interval. */
    void affect(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        EffectControllerComponent effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        if (effects == null) {
            return;
        }
        switch (this) {
            case HAUNTING -> {
                var chill = EntityEffect.getAssetMap().getAsset("Kinetic_Haunt");
                if (chill != null) effects.addEffect(ref, chill, store);
                creature(store, ref);
            }
            case WASHING -> {
                for (String burn : List.of(BURN, LAVA_BURN)) {
                    int index = EntityEffect.getAssetMap().getIndex(burn);
                    if (index != Integer.MIN_VALUE && effects.getActiveEffects().containsKey(index)) {
                        effects.removeEffect(ref, index, store);
                    }
                }
                creature(store, ref);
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
