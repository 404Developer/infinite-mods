package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Circuitry_Pulverizer": the screen a pulverizer opens when used. Between its slots are its
 * rollers, which draw down a lump of ore as something's ground.
 */
public final class PulverizerPage extends MachinePage {
    public static final String ID = "Circuitry_Pulverizer";
    /** How many pictures there are of its rollers at work on one thing. */
    private static final int GRINDS = 24;

    private PulverizerPage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, "pulverizer", false);
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no powered machine. */
    @Nullable
    public static PulverizerPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, PoweredMachines::at, (world, pos) -> new PulverizerPage(player, world, pos));
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        PoweredMachine pulverizer = block();
        showOne(view, "#Grind", GRINDS, (int) Math.ceil(pulverizer.progressShare() * GRINDS));
        view.visible("#Lamps", pulverizer.isLit());
    }
}
