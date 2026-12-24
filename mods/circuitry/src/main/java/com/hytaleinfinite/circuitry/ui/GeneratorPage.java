package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Circuitry_Fuel_Generator": the screen a fuel generator opens when used. It has a slot for fuel,
 * and a flame that burns down with it, and shows the energy that makes.
 */
public final class GeneratorPage extends EnergyScreen<Generator> {
    public static final String ID = "Circuitry_Fuel_Generator";
    /** How many parts its flame is in, from the bottom up. */
    private static final int FLAME = 8;

    private GeneratorPage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, 6, connected(world, block, Generators::at));
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no generator. */
    @Nullable
    public static GeneratorPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, Generators::at, (world, pos) -> new GeneratorPage(player, world, pos));
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        return List.of(new Slot("Fuel", block().fuel(), (short) 0, stack -> Generator.burnTime(stack) > 0));
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        showRate(view, "#Made", block().madePerTick());
        showRate(view, "#Out", block().outPerTick());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        Generator generator = block();
        showTop(view, generator.burning() > 0 && !generator.isFull() ? driveFrame() : 0);
        showLit(view, "#Flame", FLAME, (int) Math.ceil(generator.burningShare() * FLAME));
        view.text("#Status", status(generator));
    }

    private String status(Generator generator) {
        if (generator.isFull()) {
            return words("generator.full");
        }
        if (generator.burning() > 0) {
            return words("generator.burning").replace("{seconds}", Integer.toString((int) Math.ceil(generator.burning())));
        }
        return words("generator.empty");
    }
}
