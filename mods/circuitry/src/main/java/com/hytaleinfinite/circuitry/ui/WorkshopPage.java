package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The grinder and assembler each show one pass of their head as a job progresses. */
public final class WorkshopPage extends MachinePage {
    public static final String GRINDER = "Circuitry_Grinder";
    public static final String ASSEMBLER = "Circuitry_Assembler";
    private static final int FRAMES = 16;

    private WorkshopPage(PlayerRef player, World world, Vector3i pos, String layout, String texts) {
        super(player, world, pos, layout, texts);
    }

    @Nullable
    public static WorkshopPage grinder(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, GRINDER, "grinder");
    }

    @Nullable
    public static WorkshopPage assembler(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, ASSEMBLER, "assembler");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        showOne(view, "#Pass", FRAMES, (int) Math.ceil(block().progressShare() * FRAMES));
    }
}
