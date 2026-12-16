package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The console also opens on an incomplete path to help locate the first alignment problem. */
public final class AcceleratorPage extends FieldProcessPage<Accelerator> {
    public static final String ID = Accelerators.ID;
    private boolean backwards;

    private AcceleratorPage(PlayerRef player, World world, Vector3i pos, Accelerator loop) {
        super(player, world, pos, ID, loop, Accelerators::at, List.of("Run", "Stop", "Next", "Reverse"));
    }

    @Nullable
    public static AcceleratorPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, Accelerators::at, (world, pos) -> open(player, world, pos));
    }

    @Nullable
    public static AcceleratorPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        Accelerator loop = Accelerators.at(world, pos.x, pos.y, pos.z);
        return loop == null ? null : new AcceleratorPage(player, world, pos, loop);
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!"Reverse".equals(button)) {
            super.click(button);
            return;
        }
        Accelerator loop = block();
        if (backwards != loop.reversed()) {
            tell("panel.updated");
        } else if (restart(button, loop.progressShare())) {
            loop.reverse();
            BlockEntities.markChanged(world, x, y, z);
        }
    }

    /** The marker follows this loop's paid distance, including the return when reversed. */
    @Override
    protected int frame(Accelerator loop) {
        int phase = (int) (loop.progressShare() * loop.goal() * TOP_FRAMES);
        return 1 + Math.floorMod(loop.reversed() ? -phase : phase, TOP_FRAMES);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        Accelerator loop = block();
        if (backwards != loop.reversed()) cancelRestart();
        backwards = loop.reversed();
        process(view, loop, !loop.aligned(), loop.alignment());
        view.text("#Direction", words(backwards ? "fieldLoop.reverse" : "fieldLoop.forward"));
        view.text("#ReverseText", words(backwards ? "fieldLoop.forward" : "fieldLoop.reverse"));
        int speed = loop.working() ? loop.speed() : 0;
        view.text("#Speed", speed + " blocks/s");
        meter(view, "#Pulse", 12, speed / 10d);
        view.text("#Laps", loop.laps() + " / " + loop.goal());
        view.text("#Length", Integer.toString(loop.length()));
        view.text("#Detectors", Integer.toString(loop.detectors()));
    }
}
