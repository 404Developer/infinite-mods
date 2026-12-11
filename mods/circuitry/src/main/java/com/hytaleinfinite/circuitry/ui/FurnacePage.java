package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Circuitry_Powered_Furnace": the screen a powered furnace opens when used. It has a slot for what
 * it's to smelt, one for what it has smelted, and a coil between them that glows as that's done.
 */
public final class FurnacePage extends EnergyScreen<PoweredMachine> {
    public static final String ID = "Circuitry_Powered_Furnace";
    /** How many parts its coil is in, from left to right. */
    private static final int COIL = 8;

    private FurnacePage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, PoweredMachines::at);
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no powered machine. */
    @Nullable
    public static FurnacePage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, PoweredMachines::at, (world, pos) -> new FurnacePage(player, world, pos));
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        PoweredMachine furnace = block();
        return List.of(new Slot("Input", furnace.input(), (short) 0, furnace::takes), Slot.output("Output", furnace.output(), 0));
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        showRate(view, "#In", block().inPerTick());
        showRate(view, "#Used", block().usedPerTick());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        PoweredMachine furnace = block();
        showLit(view, "#Coil", COIL, (int) Math.ceil(furnace.progressShare() * COIL));
        view.text("#Status", status(furnace));
    }

    private String status(PoweredMachine furnace) {
        return switch (furnace.status()) {
            case IDLE -> words("furnace.empty");
            case TOO_FEW -> words("furnace.tooFew").replace("{count}", Integer.toString(furnace.worksOn()));
            case FULL -> words("furnace.full");
            case NO_ENERGY -> words("furnace.noEnergy");
            case WORKING -> words("furnace.working").replace("{seconds}", Integer.toString((int) Math.ceil(furnace.secondsLeft())));
        };
    }
}
