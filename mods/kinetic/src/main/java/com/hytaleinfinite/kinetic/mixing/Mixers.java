package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.Bits;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Mixers, each tick. A mixer that turns fast enough, over a basin two blocks under it (with the
 * block between them clear) that holds enough for one of its recipes, as hot as that needs, lowers
 * its head into the basin; mixes for a while, the less the faster it turns; makes the recipe; and
 * keeps on while the basin holds enough for it again, or raises its head. Its head goes down and
 * up as fast as it turns: see {@link KineticNetworks#lower}.
 */
public final class Mixers {
    /** How often each idle mixer looks for something to mix, in ticks. They take turns. */
    static final int LOOK_EVERY = 5;
    /** How often a mixing mixer throws up bits of what it mixes, in ticks. */
    static final int BITS_EVERY = 3;
    /** Of how many of the kinds of thing in its basin at most, each time. */
    static final int BITS_KINDS = 3;
    /** How high over the bottom of its basin it throws them up from, in blocks. */
    static final double BITS_FROM = 0.75;
    private static final String BITS = "Kinetic_Mixing";

    private static ComponentType<ChunkStore, Mixer> type;

    private final BlockTracker mixers;

    public Mixers(@Nonnull ComponentType<ChunkStore, Mixer> componentType, @Nonnull BlockTracker mixers) {
        type = componentType;
        this.mixers = mixers;
    }

    /** The mixer at a block, or null if there's none. */
    @Nullable
    public static Mixer at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** The recipes of a newly placed mixer, including valid borrowed batches and measured liquids. */
    public static List<Mixes.Mix> recipes() {
        var block = BlockType.getAssetMap().getAsset("Kinetic_Mixer");
        var mixer = type == null || block == null ? null : Blocks.template(block, type);
        return mixer == null ? List.of() : Mixes.of(mixer);
    }

    public void tick(@Nonnull World world) {
        long[] positions = mixers.positions(world);
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        float seconds = 1f / Math.max(1, world.getTps());
        long tick = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Mixer mixer = at(world, x, y, z);
            if (mixer != null) {
                boolean lookNow = Math.floorMod(tick + (pos ^ (pos >>> 32)), LOOK_EVERY) == 0;
                mix(world, x, y, z, mixer, networks, seconds, lookNow);
            }
        }
    }

    private static void mix(World world, int x, int y, int z, Mixer mixer, KineticNetworks networks, float seconds, boolean lookNow) {
        KineticNetworks.Dip dip = networks.dip(x, y, z);
        if (dip == null) {
            mixer.mixing = null;
            return;
        }
        float speed = Math.abs(networks.speed(x, y, z));
        Basin basin = basinUnder(world, x, y, z);
        MachineRecipes.Heat heat = Burners.heat(world, x, y - 3, z).forRecipes();
        switch (dip) {
            case UP -> {
                mixer.mixing = null;
                mixer.left = -1;
                if (lookNow && speed >= mixer.leastSpeed() && basin != null && basin.hasInputs()
                        && basin.isPoured() && !Basins.paused(world, x, y - 2, z)) {
                    Mixes.Mix mix = Mixes.find(Mixes.of(mixer), basin, heat);
                    if (mix != null && networks.lower(x, y, z)) {
                        mixer.mixing = mix;
                    }
                }
            }
            case LOWERING -> {
                if (basin == null) {
                    networks.raise(x, y, z);
                }
            }
            case DOWN -> {
                if (mixer.mixing == null && basin != null) {
                    mixer.mixing = Mixes.find(Mixes.of(mixer), basin, heat);
                }
                if (basin == null || mixer.mixing == null || !Mixes.ready(mixer.mixing, basin)) {
                    mixer.mixing = null;
                    mixer.clearBatch();
                    BlockEntities.markChanged(world, x, y, z);
                    networks.raise(x, y, z);
                    return;
                }
                if (speed == 0 || speed < mixer.leastSpeed() || !heat.suffices(mixer.mixing.heat())
                        || Basins.paused(world, x, y - 2, z)) {
                    return; // Keep unfinished work while waiting for heat, rotation or a signal to clear.
                }
                basin.turn = (basin.turn + networks.speed(x, y, z) * seconds * Math.PI / 60) % (2 * Math.PI);
                KineticSounds.of(world).working(x, y, z);
                if (++mixer.sinceBits >= BITS_EVERY) {
                    mixer.sinceBits = 0;
                    throwBits(world, x, y - 2, z, basin);
                }
                boolean complete = mixer.stir(speed, seconds);
                BlockEntities.markChanged(world, x, y, z);
                if (!complete) return;
                Mixes.Mix mix = mixer.mixing;
                mixer.clearBatch();
                if (Mixes.make(mix, basin, heat)) {
                    BlockEntities.markChanged(world, x, y - 2, z);
                }
                // The same again, if there's enough for it; otherwise up it comes.
                if (!Mixes.matches(mix, basin, heat)) {
                    mixer.mixing = null;
                    networks.raise(x, y, z);
                }
            }
            case RAISING -> mixer.mixing = null;
        }
    }

    /** The basin two blocks under a mixer, with the block between them clear; or null. */
    @Nullable
    static Basin basinUnder(World world, int x, int y, int z) {
        return Blocks.isClear(Blocks.type(world, x, y - 1, z)) ? Basins.at(world, x, y - 2, z) : null;
    }

    /** Throws up bits of each kind of thing in a basin, as it's stirred: of a few, if it holds more. */
    private static void throwBits(World world, int x, int y, int z, Basin basin) {
        List<ItemStack> held = new ArrayList<>(basin.inputs());
        held.removeIf(stack -> ItemStack.isEmpty(stack));
        Vector3d at = new Vector3d(x + 0.5, y + BITS_FROM, z + 0.5);
        var near = Bits.near(world, at);
        if (near.isEmpty()) {
            return;
        }
        BasinSurface.splash(world, at, basin, near);
        Collections.shuffle(held, ThreadLocalRandom.current());
        for (ItemStack stack : held.subList(0, Math.min(BITS_KINDS, held.size()))) {
            Bits.spawn(world, BITS, at, stack);
        }
    }

    /** What the probe says of a mixer. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Mixer mixer = at(world, x, y, z);
        if (mixer == null) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        float speed = Math.abs(networks.speed(x, y, z));
        if (!Blocks.isClear(Blocks.type(world, x, y - 1, z))) {
            lines.add("Blocked: the block under it has to be clear");
            return;
        }
        Basin basin = Basins.at(world, x, y - 2, z);
        if (basin == null) {
            lines.add("No basin two blocks under it");
            return;
        }
        if (Basins.paused(world, x, y - 2, z)) {
            lines.add("Paused by signal");
            if (mixer.progress() > 0) lines.add("Batch held · " + Math.round(100 * mixer.progress()) + "%");
            return;
        }
        if (speed < mixer.leastSpeed()) {
            lines.add("Too slow to mix: it needs " + Format.number(mixer.leastSpeed()) + " RPM");
            return;
        }
        MachineRecipes.Heat heat = Burners.heat(world, x, y - 3, z).forRecipes();
        if (mixer.mixing != null && Mixes.matches(mixer.mixing, basin, heat)) {
            lines.add("Mixing: " + mixer.mixing.describe());
            if (mixer.left > 0) {
                lines.add(Format.number(mixer.left) + " s left");
            }
        } else {
            lines.add(Mixes.status(mixer.mixing == null ? Mixes.of(mixer) : List.of(mixer.mixing), basin, heat, false));
        }
    }
}
