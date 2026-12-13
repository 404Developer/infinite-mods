package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each display shows a complete machine cycle over the course of the current recipe. */
public final class WorkshopPage extends MachinePage {
    public static final String GRINDER = "Circuitry_Grinder";
    public static final String ASSEMBLER = "Circuitry_Assembler";
    public static final String FOUNDRY = "Circuitry_Foundry";
    public static final String CENTRIFUGE = "Circuitry_Centrifuge";
    private static final int FRAMES = 16;

    private WorkshopPage(PlayerRef player, World world, Vector3i pos, String layout, String texts) {
        super(player, world, pos, layout, texts, ASSEMBLER.equals(layout) || FOUNDRY.equals(layout));
    }

    @Nullable
    public static WorkshopPage grinder(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, GRINDER, "grinder");
    }

    @Nullable
    public static WorkshopPage assembler(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, ASSEMBLER, "assembler");
    }

    @Nullable
    public static WorkshopPage foundry(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, FOUNDRY, "foundry");
    }

    @Nullable
    public static WorkshopPage centrifuge(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, CENTRIFUGE, "centrifuge");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        showOne(view, "#Pass", FRAMES, (int) Math.ceil(block().progressShare() * FRAMES));
    }
}
