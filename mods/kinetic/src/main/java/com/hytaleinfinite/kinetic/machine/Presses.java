package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import com.hytaleinfinite.kinetic.assembly.DriveAssembly;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.BasinSurface;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Presses, each tick. A press that turns brings its ram down when there's something under it to
 * press: in a basin, on a depot (or any {@link Worktop}) two blocks below it, or lying on the ground in the
 * block below it. Each stroke presses one thing, the faster the faster it turns: see
 * {@link KineticBlock#stroke()}. The block below it must be clear, for its ram to reach through.
 */
public final class Presses {
    /** How far through its stroke a press's ram comes down on what's under it. */
    public static final float HIT = 0.5f;
    /** How often each press with no worktop under it looks for something on the ground, in ticks. They take turns. */
    static final int LOOK_EVERY = 5;
    private static final String SOUND = "SFX_Kinetic_Press";
    private static final String PARTICLES = "Kinetic_Press";

    private static ComponentType<ChunkStore, Press> type;

    private final BlockTracker presses;

    public Presses(@Nonnull ComponentType<ChunkStore, Press> componentType, @Nonnull BlockTracker presses) {
        type = componentType;
        this.presses = presses;
    }

    /** The press at a block, or null if there's none. */
    @Nullable
    public static Press at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void tick(@Nonnull World world) {
        long[] positions = presses.positions(world);
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        long tick = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Press press = at(world, x, y, z);
            if (press == null) {
                continue;
            }
            float stroke = networks.stroke(x, y, z);
            boolean atRest = stroke < 0;
            // A stroke so quick that it's over within a tick has hit too.
            if (press.falling && (atRest || stroke >= HIT)) {
                press.falling = false;
                if (networks.speed(x, y, z) != 0 && SignalInputs.level(world, x, y, z) == 0) {
                    hit(world, x, y, z, press);
                }
                press.compacting = null;
            }
            boolean lookNow = Math.floorMod(tick + (pos ^ (pos >>> 32)), LOOK_EVERY) == 0;
            if (work(world, x, y, z, press, networks, atRest, lookNow)) {
                press.falling = true;
            }
        }
    }

    /** Starts a press's stroke, if it's at rest with something under it to press. Returns whether it did. */
    private static boolean work(World world, int x, int y, int z, Press press, KineticNetworks networks, boolean atRest, boolean lookNow) {
        if (!isClearUnder(world, x, y, z)) {
            return false;
        }
        boolean running = atRest && networks.speed(x, y, z) != 0 && SignalInputs.level(world, x, y, z) == 0;
        Basin basin = Basins.at(world, x, y - 2, z);
        if (basin != null) {
            if (!running || !lookNow || SignalInputs.level(world, x, y - 2, z) > 0) {
                return false;
            }
            var heat = Burners.heat(world, x, y - 3, z).forRecipes();
            var mix = Mixes.find(Mixes.compacting(), basin, heat);
            if (mix == null || !networks.strike(x, y, z)) {
                return false;
            }
            press.compacting = mix;
            return true;
        }
        Worktop top = ItemLookup.worktop(world, x, y - 2, z);
        if (top == null) {
            return running && lookNow
                && pressLying(world, x, y, z, press, true) && networks.strike(x, y, z);
        }
        CraftingRecipe recipe = press.recipe(top.held());
        if (recipe == null) {
            return false;
        }
        boolean starts = running
            && make(top, recipe, true) && networks.strike(x, y, z);
        top.claim(starts);
        return starts;
    }

    private static boolean make(Worktop top, CraftingRecipe recipe, boolean simulate) {
        if (DriveAssembly.press(recipe, top.held())) return DriveAssembly.make(top, simulate);
        int cost = Press.needed(recipe);
        var output = AssemblySteps.label(CraftingManager.getOutputItemStacks(recipe));
        if (!KineticSettings.current().bulkPressing()) return top.make(cost, output, simulate);
        int high = ProcessingBatch.jobs(recipe, top.held(), cost, 9);
        if (high < 1) return false;
        var made = ProcessingBatch.pressed(output, high);
        if (top.make(high * cost, made, true)) return simulate || top.make(high * cost, made, false);
        // A partially full depot can still make a smaller batch without spilling.
        int low = 0;
        while (low + 1 < high) {
            int mid = (low + high) / 2;
            if (top.make(mid * cost, ProcessingBatch.pressed(output, mid), true)) low = mid;
            else high = mid;
        }
        return low > 0 && (simulate || top.make(low * cost, ProcessingBatch.pressed(output, low), false));
    }

    /** A press's ram comes down on what's under it. */
    private static void hit(World world, int x, int y, int z, Press press) {
        boolean pressed = false;
        double under = y - 1; // how high what it comes down on is
        if (press.compacting != null) {
            Basin basin = Basins.at(world, x, y - 2, z);
            if (basin == null || !isClearUnder(world, x, y, z) || SignalInputs.level(world, x, y - 2, z) > 0) {
                return;
            }
            under -= 0.2;
            var heat = Burners.heat(world, x, y - 3, z).forRecipes();
            if (Mixes.make(press.compacting, basin, heat)) {
                pressed = true;
                BlockEntities.markChanged(world, x, y - 2, z);
                BasinSurface.splash(world, x, y - 2, z, basin);
            }
        } else if (isClearUnder(world, x, y, z) && Basins.at(world, x, y - 2, z) == null) {
            Worktop top = ItemLookup.worktop(world, x, y - 2, z);
            if (top != null) {
                under -= 0.2;
                CraftingRecipe recipe = press.recipe(top.held());
                pressed = recipe != null && make(top, recipe, false);
            } else {
                pressed = pressLying(world, x, y, z, press, false);
            }
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(SOUND, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + 0.5, under, z + 0.5, store);
        }
        if (pressed) {
            ParticleUtil.spawnParticleEffect(PARTICLES, new Vector3d(x + 0.5, under + 0.1, z + 0.5), store);
        }
    }

    /** Whether the block under a press is clear, for its ram to reach through. */
    private static boolean isClearUnder(World world, int x, int y, int z) {
        return Blocks.isClear(Blocks.type(world, x, y - 1, z));
    }

    /**
     * Presses something lying in the block under a press, if there's anything there that it can;
     * or if it's asked to simulate, just says whether there is.
     */
    private static boolean pressLying(World world, int x, int y, int z, Press press, boolean simulate) {
        Lying lying = new Lying(press, simulate);
        DroppedItems.collect(world, new Vector3d(x + 0.1, y - 1, z + 0.1), new Vector3d(x + 0.9, y - 0.4, z + 0.9), lying);
        if (lying.recipe == null) {
            return false;
        }
        if (!simulate) {
            var outputs = DriveAssembly.press(lying.recipe, lying.input) ? List.of(DriveAssembly.pressed(lying.input))
                : ProcessingBatch.pressed(AssemblySteps.label(CraftingManager.getOutputItemStacks(lying.recipe)), lying.jobs);
            for (ItemStack made : outputs) {
                DroppedItems.drop(world, x + 0.5, y - 0.9, z + 0.5, made);
            }
        }
        return true;
    }

    /** Takes as many as a press needs of the first thing it's given that the press can press; none, if it's asked to simulate. */
    private static final class Lying implements ItemPort {
        private final Press press;
        private final boolean simulate;
        @Nullable
        private CraftingRecipe recipe;
        private ItemStack input;
        private int jobs = 1;

        private Lying(Press press, boolean simulate) {
            this.press = press;
            this.simulate = simulate;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulated) {
            CraftingRecipe found = recipe == null ? press.recipe(stack) : null;
            if (found == null || stack.getQuantity() < Press.needed(found)) {
                return 0;
            }
            recipe = found;
            input = stack;
            if (KineticSettings.current().bulkPressing() && !DriveAssembly.press(found, stack)) {
                jobs = ProcessingBatch.jobs(found, stack, Press.needed(found), 9);
            }
            return simulate ? 0 : jobs * Press.needed(found);
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulated) {
            return null;
        }
    }

    /** What the probe says of a press. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Press press = at(world, x, y, z);
        if (press == null) {
            return;
        }
        if (!isClearUnder(world, x, y, z)) {
            lines.add("Blocked: the block under it has to be clear");
            return;
        }
        Basin basin = Basins.at(world, x, y - 2, z);
        if (SignalInputs.level(world, x, y, z) > 0 || basin != null && SignalInputs.level(world, x, y - 2, z) > 0) {
            lines.add("Paused by signal");
            return;
        }
        if (basin != null) {
            var heat = Burners.heat(world, x, y - 3, z).forRecipes();
            if (KineticNetworks.of(world).speed(x, y, z) == 0) {
                lines.add("Connect a turning shaft to compact");
            }
            lines.add(press.compacting == null ? Mixes.status(Mixes.compacting(), basin, heat, true)
                : "Compacting: " + press.compacting.describe());
            return;
        }
        Worktop top = ItemLookup.worktop(world, x, y - 2, z);
        ItemStack held = top == null ? null : top.held();
        CraftingRecipe recipe = press.recipe(held);
        if (recipe == null) {
            lines.add(top == null ? "No depot or basin two blocks under it" : "Nothing to press");
            return;
        }
        if (DriveAssembly.press(recipe, held)) lines.add(DriveAssembly.progress(held));
        boolean full = !make(top, recipe, true)
            && held.getQuantity() >= Press.needed(recipe);
        boolean turning = KineticNetworks.of(world).speed(x, y, z) != 0;
        lines.add((full ? "No room on the depot, with more to press: " : turning ? "Pressing: " : "To press: ") + Format.items(held));
    }
}
