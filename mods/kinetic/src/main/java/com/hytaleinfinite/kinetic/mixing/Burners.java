package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Burners, each tick: each burns down what's in it, and shows how hot it burns. */
public final class Burners {
    /** The states of a burner that burns: low, as usual, and fiercely. Out, it's in its first. */
    public static final String FADING = "Fading";
    public static final String LIT = "Lit";
    public static final String HOT = "Hot";

    private static ComponentType<ChunkStore, Burner> type;

    private final BlockTracker burners;

    public Burners(@Nonnull ComponentType<ChunkStore, Burner> componentType, @Nonnull BlockTracker burners) {
        type = componentType;
        this.burners = burners;
    }

    /** The burner at a block, or null if there's none. */
    @Nullable
    public static Burner at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Match the installed burner definition, including custom fierce fuels. */
    public static boolean fuel(ItemStack stack) {
        var burner = Blocks.template(BlockType.getAssetMap().getAsset("Kinetic_Burner"), type);
        return burner != null && burner.burns(stack);
    }

    /** How hot the block heats what's over it: as its burner burns, or not at all if it isn't one. */
    @Nonnull
    public static Burner.Heat heat(@Nonnull World world, int x, int y, int z) {
        Burner burner = at(world, x, y, z);
        return burner == null ? Burner.Heat.COLD : burner.heat();
    }

    public void tick(@Nonnull World world) {
        long[] positions = burners.positions(world);
        if (positions.length == 0) {
            return;
        }
        float seconds = 1f / Math.max(1, world.getTps());
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Burner burner = at(world, x, y, z);
            if (burner == null) {
                continue;
            }
            if (!burner.fixed() && burner.fuel() != Burner.Fuel.NONE) {
                burner.burn(seconds);
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, state(burner.heat()));
        }
    }

    private static String state(Burner.Heat heat) {
        return switch (heat) {
            case COLD -> Blocks.DEFAULT_STATE;
            case FADING -> FADING;
            case LIT -> LIT;
            case HOT -> HOT;
        };
    }

    /**
     * Feeds the burner at a block one of what's held, if it burns and there's room. Returns how many
     * went in: one, or none.
     */
    public static int use(@Nonnull World world, int x, int y, int z, @Nullable ItemStack held) {
        Burner burner = at(world, x, y, z);
        if (burner == null || !burner.feed(held, false)) {
            return 0;
        }
        BlockEntities.markChanged(world, x, y, z);
        Blocks.setState(world, x, y, z, state(burner.heat()));
        return 1;
    }

    /** Only a Creative player can pin heat. Automated feeds never switch modes. */
    public static boolean creativeHeat(World world, int x, int y, int z, @Nullable Player player, @Nullable ItemStack held) {
        if (!world.isInThread() || player == null || player.getGameMode() != GameMode.Creative
            || ItemStack.isEmpty(held) || !"Kinetic_Ember_Cake".equals(held.getItemId())) return false;
        var burner = at(world, x, y, z);
        if (burner == null) return false;
        burner.cycleHeat();
        BlockEntities.markChanged(world, x, y, z);
        Blocks.setState(world, x, y, z, state(burner.heat()));
        return true;
    }

    public static boolean cycleIntake(World world, int x, int y, int z) {
        if (!world.isInThread()) return false;
        Burner burner = at(world, x, y, z);
        if (burner == null) return false;
        burner.nextIntake();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** What the probe says of a burner. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Burner burner = at(world, x, y, z);
        if (burner == null) {
            return;
        }
        if (burner.fixed()) {
            lines.add("Creative heat · " + switch (burner.heat()) {
                case COLD -> "Out";
                case FADING -> "Low";
                case LIT -> "Lit";
                case HOT -> "Fierce";
            });
            lines.add("Fuel paused · use Ember Cake in Creative to cycle");
            return;
        }
        int left = (int) Math.ceil(burner.left());
        switch (burner.fuel()) {
            case NONE -> lines.add("Out: feed it fuel");
            case REGULAR -> lines.add((burner.heat() == Burner.Heat.FADING ? "Burning low: " : "Burning: ") + time(left) + " left");
            case FIERCE -> lines.add("Burning fiercely: " + time(left) + " left, then " + time((int) burner.afterFierce()) + " as usual");
        }
        lines.add("Automatic refill · " + burner.intake() + " · wrench to change");
    }

    /** Seconds as minutes and seconds: 4:05. */
    static String time(int seconds) {
        return seconds / 60 + ":" + String.format("%02d", seconds % 60);
    }
}
