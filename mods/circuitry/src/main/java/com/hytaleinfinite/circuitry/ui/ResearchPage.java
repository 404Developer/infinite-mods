package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldDevice;
import com.hytaleinfinite.circuitry.accelerator.QuantumResearch;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Shows the shared station's current discoveries and the next project that can advance them. */
public final class ResearchPage extends FieldProcessPage<QuantumResearch> {
    public static final String ID = Accelerators.RESEARCH;

    private ResearchPage(PlayerRef player, World world, Vector3i pos, QuantumResearch lab) {
        super(player, world, pos, ID, lab, Accelerators::research, List.of("Run", "Stop", "Next"));
    }

    @Nullable
    public static ResearchPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        long base = Blocks.base(world, pos.x, pos.y, pos.z);
        Vector3i at = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        QuantumResearch lab = Accelerators.research(world, at.x, at.y, at.z);
        if (lab == null) return null;
        ResearchPage page = new ResearchPage(player, world, at, lab);
        return page.isThere() ? page : null;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        QuantumResearch lab = block();
        process(view, lab, lab.locked(), lab.unlockText());
        view.text("#Access", words(lab.locked() ? "fieldLab.locked" : "fieldLab.available"));
        view.text("#Tier", lab.tier() + " / 2");
        showLit(view, "#Milestone", 2, lab.tier());
        view.text("#Hint2", lab.status() == FieldDevice.Status.SIGNAL ? words("prism.signal")
            : words("atomic.batch") + " " + Format.number(lab.batches() + 1L));
    }
}
