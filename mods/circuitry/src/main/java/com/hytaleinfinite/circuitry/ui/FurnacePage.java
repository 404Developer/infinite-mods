package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.Collection;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Circuitry_Powered_Furnace": the screen a powered furnace opens when used. Between its slots is a
 * coil that glows more and more as something's smelted.
 */
public final class FurnacePage extends MachinePage {
    public static final String ID = "Circuitry_Powered_Furnace";
    /** How many parts its coil is in, from left to right. */
    private static final int COIL = 8;

    private FurnacePage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, "furnace", false);
    }

    /** The screen of a block, or null if it's no powered machine. */
    @Nullable
    public static FurnacePage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return PoweredMachines.at(world, block.x, block.y, block.z) == null ? null : new FurnacePage(player, world, block);
    }

    @Override
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("Program");
        return buttons;
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("Program".equals(button)) {
            if (block().cycleProgram()) BlockEntities.markChanged(world, x, y, z);
        } else super.click(button);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        view.text("#ProgramText", words(block().selective() ? "furnace.kenolite" : "furnace.aqua"));
        showLit(view, "#Coil", COIL, (int) Math.ceil(block().progressShare() * COIL));
    }
}
