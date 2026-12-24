package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.steam.BoilerPanel;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One shared port for every face, so a pipe returning to the same tank cannot loop fluid. */
final class TankVolume implements FluidPort {
    private final KineticTanks.Changes changes;
    private final List<KineticTank> cells;
    final int width;
    private String fluid = "";
    private int total;
    private boolean active = true;
    private boolean checking;
    BoilerPanel boiler;
    private int delivered;

    int inflow() {
        return boiler != null && boiler.freshFeed() ? delivered : 0;
    }

    void report(BoilerPanel sample) {
        if (!active || cells.getFirst().creative) return;
        if (boiler == null) changes.boilers.add(this);
        if (boiler == null || boiler.pressure() != sample.pressure() || boiler.wrongFluid() != sample.wrongFluid()) {
            for (KineticTank cell : cells) changes.draw.add(cell.position);
        }
        boiler = sample;
        delivered = 0;
    }

    boolean expired(long before) {
        if (!active || boiler == null) return true;
        if (boiler.tick() >= before) return false;
        boiler = null;
        delivered = 0;
        for (KineticTank cell : cells) changes.draw.add(cell.position);
        return true;
    }

    void reconnect(KineticTank cell) {
        reset(cell, changes);
        changes.rebuild = true;
    }

    static void reset(KineticTank cell, KineticTanks.Changes changes) {
        new TankVolume(new java.util.ArrayList<>(List.of(cell)), 1, changes);
    }

    static void join(List<KineticTank> cells, int width, KineticTanks.Changes changes) {
        TankVolume previous = cells.getFirst().volume;
        if (previous != null && previous.active && previous.width == width && previous.cells.equals(cells)) {
            return;
        }
        new TankVolume(cells, width, changes);
    }

    private TankVolume(List<KineticTank> cells, int width, KineticTanks.Changes changes) {
        this.cells = cells;
        this.width = width;
        this.changes = changes;
        KineticTank bottom = cells.getFirst();
        for (KineticTank cell : cells) {
            if (cell.volume != null) {
                cell.volume.active = false;
            }
            cell.volume = this;
            changes.draw.add(cell.position);
            if (cell.share.amount() > 0) {
                fluid = cell.share.fluid();
                total += cell.share.amount();
            }
            if (cell.covered != bottom.covered || cell.selection != bottom.selection || !cell.sample.equals(bottom.sample)) {
                cell.covered = bottom.covered;
                cell.selection = bottom.selection;
                cell.sample = bottom.sample;
                changed(cell);
            }
        }
        if (!bottom.creative) {
            balance(0, cells.size());
        }
    }

    List<KineticTank> end(boolean top) {
        int count = width * width;
        int start = top ? cells.size() - count : 0;
        return cells.subList(start, start + count);
    }

    boolean isolatedEmpty(KineticTank section) {
        return active && cells.size() == 1 && cells.getFirst() == section && total == 0 && boiler == null;
    }

    boolean aboard(KineticTank section, LongSet frame) {
        if (!active || cells.getFirst() != section || cells.size() > frame.size()) return false;
        for (var cell : cells) if (!frame.contains(cell.position)) return false;
        return true;
    }

    int height() {
        return cells.size() / (width * width);
    }

    private void changed(KineticTank cell) {
        cell.info.markNeedsSaving();
        changes.draw.add(cell.position);
    }

    boolean sample(String liquid) {
        if (!active || checking || !cells.getFirst().creative || liquid.isEmpty()) return false;
        for (KineticTank cell : cells) {
            cell.selection = 0;
            cell.sample = liquid;
            changed(cell);
        }
        return true;
    }

    /** A creative operation affects every section. Check the shared source again
     * after all policies, including one that replaces a section or changes its setting. */
    boolean permits(@Nullable UUID operator, String liquid) {
        if (!active || checking) return false;
        var bottom = cells.getFirst();
        var section = bottom.info.getSectionRef();
        if (section == null || !section.isValid()) return false;
        var world = section.getStore().getExternalData().getWorld();
        int selection = bottom.selection;
        String source = bottom.sample;
        if (!world.isInThread() || !intact(world, selection, source)) return false;
        if (!MachinePermissions.registered()) return true;
        checking = true;
        try {
            for (var cell : List.copyOf(cells)) {
                int x = BlockPos.x(cell.position), y = BlockPos.y(cell.position), z = BlockPos.z(cell.position);
                var block = Blocks.type(world, x, y, z);
                if (!active || block == null || MachinePermissions.check(new MachinePermissions.Contact(world, operator,
                        x, y, z, Direction.DOWN, MachinePermissions.Kind.USE, KineticTank.CREATIVE,
                        block, ItemStack.EMPTY, liquid)) == MachinePermissions.Decision.DENY) return false;
            }
            return intact(world, selection, source);
        } finally {
            checking = false;
        }
    }

    private boolean intact(World world, int selection, String source) {
        if (!active) return false;
        for (var cell : cells) {
            int x = BlockPos.x(cell.position), y = BlockPos.y(cell.position), z = BlockPos.z(cell.position);
            var type = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (!cell.creative || cell.selection != selection || !cell.sample.equals(source) || cell.volume != this
                || type == null || !KineticTank.CREATIVE.equals(type.getId()) || KineticTank.at(world, x, y, z) != cell)
                return false;
        }
        return true;
    }

    boolean wrench(boolean alternate, @Nullable UUID operator) {
        if (!active || checking) return false;
        var first = cells.getFirst();
        if (alternate && first.creative && first.selection == KineticTank.DRAIN && first.sample.isEmpty()
            && !permits(operator, "Learn")) return false;
        for (KineticTank cell : cells) {
            if (cell.creative) {
                cell.select(alternate);
            } else {
                cell.covered = !cell.covered;
            }
            changed(cell);
        }
        return true;
    }

    /** Keep as much as still fits on breaking a block. Unloading must leave its saved share intact. */
    void detach(KineticTank removed, boolean broken, CommandBuffer<ChunkStore> buffer) {
        active = false;
        cells.remove(removed);
        removed.volume = null;
        if (broken && removed.share.amount() > 0) {
            for (KineticTank cell : cells) {
                String id = removed.share.fluid();
                int space = KineticTank.capacityPerSection() - cell.share.amount();
                int moved = cell.share.insert(id, Math.min(space, removed.share.amount()), false);
                if (moved > 0) {
                    removed.share.extract(id, moved, false);
                    cell.info.markNeedsSaving(buffer);
                    changes.draw.add(cell.position);
                }
                if (removed.share.amount() == 0) {
                    break;
                }
            }
        }
    }

    // Cells are ordered by height. Only the layers touched by the transfer need saving.
    private void balance(int first, int end) {
        int area = width * width;
        // Distribute any excess left by a settings change without truncating the last layers.
        int perCell = Math.max(KineticTank.capacityPerSection(), Math.ceilDiv(total, cells.size()));
        int capacity = area * perCell;
        for (int i = first; i < end; i += area) {
            int layer = Math.clamp(total - i * perCell, 0, capacity);
            // A single drop reaches every window. Only an entirely full layer shows eight marks.
            int level = layer == capacity ? 8 : Math.min(7, Math.ceilDiv(layer * 8, capacity));
            for (int j = 0; j < area; j++) {
                KineticTank cell = cells.get(i + j);
                int part = layer / area + (j < layer % area ? 1 : 0);
                if (cell.share.amount() != part) {
                    cell.share.set(fluid, part);
                    cell.info.markNeedsSaving();
                }
                if (cell.level != level) {
                    cell.level = level;
                    changes.draw.add(cell.position);
                }
            }
        }
    }

    private void adjust(String id, int delta) {
        int area = width * width;
        int layer = area * KineticTank.capacityPerSection();
        int before = total;
        total += delta;
        if (boiler != null && boiler.freshFeed() && id.equals("Water")) delivered = Math.max(0, delivered + delta);
        fluid = total == 0 ? "" : id;
        if (before > cells.size() * KineticTank.capacityPerSection()) {
            balance(0, cells.size());
        } else {
            balance(Math.min(before, total) / layer * area, Math.ceilDiv(Math.max(before, total), layer) * area);
        }
        if (total == 0 && changes.incompatible) {
            // Emptying one of two incompatible tanks may allow them to join.
            changes.rebuild = true;
        }
    }

    @Override
    public boolean canInsert() {
        if (!active) return false;
        KineticTank first = cells.getFirst();
        return !first.creative || first.selection == KineticTank.DRAIN || first.awaitingSample() || !first.sample.isEmpty();
    }

    @Override
    public boolean canExtract() {
        if (!active) return false;
        var first = cells.getFirst();
        return !first.creative || first.selection != KineticTank.DRAIN && !first.awaitingSample();
    }

    @Override
    @Nonnull
    public String fluid() {
        if (!canExtract()) {
            return "";
        }
        KineticTank bottom = cells.getFirst();
        return bottom.creative ? bottom.mode() : fluid;
    }

    @Override
    public int amount() {
        return canExtract() ? cells.getFirst().creative ? capacity() : total : 0;
    }

    @Override
    public int capacity() {
        return active ? Math.max(total, cells.size() * KineticTank.capacityPerSection()) : 0;
    }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        if (!canInsert() || amount <= 0 || id.isBlank() || total > 0 && !id.equals(fluid)) {
            return 0;
        }
        if (cells.getFirst().creative) {
            if (cells.getFirst().awaitingSample()
                && (!FluidContainers.supported(id) || !permits(null, id) || !simulate && !sample(id))) return 0;
            return amount;
        }
        int accepted = Math.min(amount, capacity() - total);
        // Keep excess in the supply. Full tanks need headroom before a continuous feed can start.
        if (boiler != null && boiler.freshFeed() && id.equals("Water")) {
            accepted = Math.min(accepted, Math.max(0, boiler.waterRequest() - delivered));
        }
        if (!simulate && accepted > 0) {
            adjust(id, accepted);
        }
        return accepted;
    }

    @Override
    public int extract(@Nonnull String id, int amount, boolean simulate) {
        if (!canExtract() || amount <= 0 || !id.equals(fluid())) {
            return 0;
        }
        // A single creative section can fill a reservoir larger than its displayed volume.
        // Ordinary pipe moves still apply their own per-transfer and available-volume limits.
        if (cells.getFirst().creative) return amount;
        int offered = Math.min(amount, amount());
        if (!simulate && offered > 0) {
            adjust(id, -offered);
        }
        return offered;
    }
}
