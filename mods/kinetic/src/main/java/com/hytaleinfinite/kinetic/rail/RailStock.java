package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One purchased plain track, separate from every line, user selection, train and service.
 * Curves and ramps are single native blocks but their sleepers need additional free space. */
final class RailStock extends StockFitting<Rail> {
    private final String id;
    private final int kind;

    private RailStock(String id, int kind) {
        super(Rail.type);
        this.id = id;
        this.kind = kind;
    }

    static void setup() {
        for (var gauge : Railways.TRACKS) {
            for (int i = 0; i < gauge.size(); i++) new RailStock(gauge.get(i), i).register(gauge.get(i));
        }
    }

    @Override @Nullable protected String emptyState(String id, Rail fresh) {
        return switch (kind) {
            case Rail.STOP -> "Load";
            case Rail.ASSEMBLER -> "On";
            default -> null;
        };
    }

    @Override public boolean detached(World world, long pos) {
        var drives = KineticNetworks.of(world);
        if (drives.isSwept(x(pos), y(pos), z(pos)) || drives.isCarried(x(pos), y(pos), z(pos))
                || drives.carrying(x(pos), y(pos), z(pos)) != null) return false;
        return Railways.at(world, pos) == null ? Bonds.detached(world, pos) : Bonds.detachedTrack(world, pos);
    }

    @Override protected boolean idle(World world, long pos, Rail rail) {
        return rail == Railways.at(world, pos) && rail.kind() == kind && rail.post == 0 && rail.flex() == null
            && !rail.occupied() && !rail.wreck() && !rail.gate() && rail.contents().isEmpty()
            && rail.automatic == null && rail.detector == null && world.getTick() >= rail.passingUntil;
    }

    @Override @Nullable public List<Long> clearance(World world, long pos, RotationTuple turn, boolean placing) {
        return clearance(world, pos, turn, placing, false);
    }

    /** Only a validated, exclusive Trackside choice may use an otherwise isolated selected rail. */
    @Nullable List<Long> attaching(World world, long pos) {
        return clearance(world, pos, Blocks.rotation(world, x(pos), y(pos), z(pos)), false, true);
    }

    @Nullable private List<Long> clearance(World world, long pos, RotationTuple turn, boolean placing, boolean selected) {
        if (!world.isInThread() || placing != (Railways.at(world, pos) == null)
                || TrackBuilder.selected(world, pos) || !selected && Trackside.selected(world, pos)
                || kind == Rail.STOP && !RailMail.isolated(world, pos)) return null;
        var bed = TrackBeds.isolated(world, pos, id, turn);
        if (bed == null) return null;
        var cells = new LongLinkedOpenHashSet();
        cells.add(pos);
        if (!TrackFootprint.single(bed).loaded(cell -> {
            cells.add(cell);
            return Railways.loaded(world, cell);
        })) return null;
        for (long cell : cells) {
            if (RailSections.claimed(world, cell, null) || TrackPath.reserved(world, cell, cell)
                    || !NativeRail.clear(world, cell)) return null;
        }
        if (Railways.intersects(world, LongSet.of(), cells)) return null;
        cells.remove(pos);
        return List.copyOf(cells);
    }
}
