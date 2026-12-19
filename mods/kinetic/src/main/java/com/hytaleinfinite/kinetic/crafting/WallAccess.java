package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.builtin.adventure.memories.MemoriesPlugin;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A product sample can teach the outlet a known recipe. An upgrade still has to be installed. */
record WallAccess(World world, long pos, MechanicalCrafter outlet, @Nullable CraftingWall.Mounted deck) {
    WallAccess(World world, long pos, MechanicalCrafter outlet) { this(world, pos, outlet, null); }

    record Rule(String lesson, int memories, List<BenchRequirement> benches, String hint) {
        boolean open() { return hint.isEmpty(); }
    }

    static Rule rule(CraftingRecipe recipe) {
        String lesson = recipe.isKnowledgeRequired() ? recipe.getId() : "";
        int memories = recipe.getRequiredMemoriesLevel();
        var options = Arrays.stream(recipe.getBenchRequirement()).filter(b -> b.type == BenchType.Crafting).toList();
        if (options.stream().anyMatch(b -> b.requiredTierLevel <= 1 && !augmented(b)
                && !recipe.isRestrictedByBenchTierLevel(b.id, 1))) options = List.of();
        String hint = options.isEmpty() ? "" : "At outlet · " + options.stream()
            .map(b -> b.id.replace('_', ' ') + (b.requiredTierLevel > 1 ? " tier " + b.requiredTierLevel : "")
                + (augmented(b) ? " with " + String.join(" + ", b.requiredAugmentTags).replace("goblin_lab_", "").replace('_', ' ') : ""))
            .collect(Collectors.joining(" or "));
        if (memories > 1) hint = join("Memories level " + memories, hint);
        if (!lesson.isEmpty()) hint = join("Learn recipe · teach with crouch + F", hint);
        return new Rule(lesson, memories, options, hint);
    }

    private static String join(String first, String next) {
        return next.isEmpty() ? first : first + " · " + next;
    }

    private static boolean augmented(BenchRequirement bench) {
        return bench.requiredAugmentTags != null && bench.requiredAugmentTags.length > 0;
    }

    boolean allows(Rule rule) {
        if (rule.open()) return true;
        if (!rule.lesson.isEmpty() && !outlet.lessons.contains(rule.lesson)) return false;
        if (rule.memories > 1) {
            var memories = MemoriesPlugin.get();
            if (memories == null || memories.getMemoriesLevel(world.getGameplayConfig()) < rule.memories) return false;
        }
        if (rule.benches.isEmpty()) return true;
        for (var side : Direction.ALL) {
            String id;
            BenchBlock installed;
            if (deck == null) {
                long base = Blocks.origin(world, x(pos) + side.dx, y(pos) + side.dy, z(pos) + side.dz);
                var type = Blocks.withoutState(Blocks.type(world, x(base), y(base), z(base)));
                if (type == null || type.getBench() == null) continue;
                id = type.getBench().getId();
                installed = BlockEntities.get(BenchBlock.getComponentType(), world, x(base), y(base), z(base));
            } else {
                var table = deck.table(offset(pos, side));
                if (table == null) continue;
                id = table.id();
                installed = table.bench();
            }
            if (installed == null) continue;
            for (var need : rule.benches) {
                if (!id.equals(need.id) || installed.getTierLevel() < need.requiredTierLevel) continue;
                var grants = installed.getGrantedAugmentTags();
                if (!augmented(need) || grants != null && grants.containsAll(Arrays.asList(need.requiredAugmentTags))) return true;
            }
        }
        return false;
    }
}
