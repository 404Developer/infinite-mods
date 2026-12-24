package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.fluid.FluidTicker;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;
import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** A temporary port on one pipe or pump socket, with a persistent bucket for fractional pump transfers. */
record PipeEnd(World world, MachineOwners.Machine machine, PipeOutlet pipe, long at, long cell) implements FluidPort {

    private boolean present() {
        return machine instanceof FluidPipe ? FluidPipe.at(world, x(at), y(at), z(at)) == machine
            : MechanicalPump.at(world, x(at), y(at), z(at)) == machine;
    }

    /** The engine checks the actual rotated footprint, including partial-height blocks. */
    static boolean open(World world, int x, int y, int z) {
        var block = Blocks.type(world, x, y, z);
        if (WorldLiquids.permeable(block) || OutletFire.lit(block)) return true;
        if (block == null || block.isUnknown() || block.getBlockEntity() != null || Blocks.reservedPart(block)) return false;
        var section = Blocks.section(world, x, y, z);
        return section != null && FluidTicker.canPlaceFluidInside(section, x, y, z);
    }

    private boolean clear() {
        return y(cell) > 0 && present()
            && Blocks.sectionRef(world, x(cell), y(cell), z(cell)) != null
            && open(world, x(cell), y(cell), z(cell))
            && !KineticNetworks.of(world).isSwept(x(cell), y(cell), z(cell));
    }

    private boolean permit() {
        var block = Blocks.type(world, x(cell), y(cell), z(cell));
        return block != null && MachineOwners.permitUse(world, machine.owner(), x(cell), y(cell), z(cell), block)
            && clear() && Blocks.type(world, x(cell), y(cell), z(cell)) == block;
    }

    private void changed(boolean splash) {
        BlockEntities.markChanged(world, x(at), y(at), z(at));
        if (splash) HosePulleys.splash(world, x(cell), y(cell), z(cell));
    }

    private String source() {
        var fluid = Fluids.fluid(world, x(cell), y(cell), z(cell));
        return WorldLiquids.source(fluid) && world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
            && Fluids.writeReady(world, x(cell), y(cell), z(cell), null)
            && clear() && !OutletFire.lit(Blocks.type(world, x(cell), y(cell), z(cell))) ? WorldLiquids.liquid(fluid) : "";
    }

    /** Only supported ordinary water between two renewable horizontal neighbours is inexhaustible. */
    private boolean renewable() {
        var fluid = Fluids.fluid(world, x(cell), y(cell), z(cell));
        if (fluid == null || !"Water_Source".equals(fluid.getId())) return false;
        int below = y(cell) - 1;
        var base = Fluids.fluid(world, x(cell), below, z(cell));
        if (base == null) {
            var floor = Blocks.type(world, x(cell), below, z(cell));
            if (floor == null || floor.getMaterial() != BlockMaterial.Solid) return false;
        } else if (!"Water_Source".equals(base.getId())) return false;
        int neighbours = 0;
        for (Direction d : Direction.ALL) {
            if (d.dy != 0) continue;
            var side = Fluids.fluid(world, x(cell) + d.dx, y(cell), z(cell) + d.dz);
            if (side != null && "Water_Source".equals(side.getId()) && ++neighbours == 2) return true;
        }
        return false;
    }

    @Override public int capacity() { return VOLUME; }
    @Override public int amount() {
        return pipe.buffer.amount() > 0 ? pipe.buffer.amount() : source().isEmpty() ? 0 : VOLUME;
    }
    @Override @Nonnull public String fluid() {
        return pipe.buffer.amount() > 0 ? pipe.buffer.fluid() : source();
    }

    @Override
    public int extract(@Nonnull String id, int max, boolean simulate) {
        if (max <= 0 || id.isBlank() || !present()) return 0;
        if (pipe.buffer.amount() > 0) {
            int n = pipe.buffer.extract(id, max, simulate);
            if (!simulate && n > 0) changed(false);
            return n;
        }
        if (!id.equals(source())) return 0;
        int n = Math.min(max, VOLUME);
        if (simulate) return n;
        if (!permit() || !id.equals(source()) || pipe.buffer.amount() != 0) return 0;
        if (!renewable() && !Fluids.set(world, x(cell), y(cell), z(cell), null, 0)) return 0;
        pipe.buffer.set(id, VOLUME - n);
        PipeSpray.drip(world, pipe, at, cell, id);
        changed(true);
        return n;
    }

    private boolean canPour(String id) {
        if (!clear() || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        if (PipeSpray.measure(id) == VOLUME) {
            if (WorldLiquids.hasSource(id)) {
                if (!Fluids.writeReady(world, x(cell), y(cell), z(cell), WorldLiquids.sourceId(id))) return false;
            } else if (!KineticSettings.current().spillUnplaceableFluids() || !FluidContainers.supported(id)) return false;
        }
        if (OutletFire.lit(Blocks.type(world, x(cell), y(cell), z(cell)))) return "Water".equals(id);
        var current = Fluids.fluid(world, x(cell), y(cell), z(cell));
        return current == null || !WorldLiquids.source(current) && id.equals(WorldLiquids.liquid(current))
            || Cooling.into(world, cell, id, current) != null;
    }

    @Override
    public int insert(@Nonnull String id, int max, boolean simulate) {
        if (max <= 0 || !canPour(id)) return 0;
        // Keep another consumable dose in storage until this outlet can apply it.
        if (PipeSpray.measure(id) < VOLUME && !pipe.ready(world.getTick(), id)) return 0;
        int n = pipe.buffer.insert(id, Math.min(max, PipeSpray.measure(id) - pipe.buffer.amount()), true);
        if (n <= 0 || simulate) return n;
        if (!permit() || !canPour(id)) return 0;
        return accept(id, n);
    }

    /** Permission hooks run before taking liquid. A changed destination keeps the paid fraction in the pipe. */
    int receive(FluidPort from, String id, int max) {
        int offered = from.extract(id, Math.min(max, from.amount()), true);
        int requested = insert(id, offered, true);
        if (requested == 0 || !permit() || !canPour(id)) return 0;
        int paid = from.extract(id, pipe.buffer.insert(id, requested, true), false);
        return paid <= 0 ? 0 : accept(id, paid);
    }

    private int accept(String id, int paid) {
        int n = pipe.buffer.insert(id, paid, false);
        int measure = PipeSpray.measure(id);
        boolean poured = false;
        String rock = null;
        if (n > 0 && canPour(id)) {
            var other = Fluids.fluid(world, x(cell), y(cell), z(cell));
            rock = Cooling.into(world, cell, id, other);
            if (pipe.buffer.amount() == measure) {
                poured = OutletFire.lit(Blocks.type(world, x(cell), y(cell), z(cell)))
                    ? OutletFire.douse(world, x(cell), y(cell), z(cell))
                    : rock != null ? Cooling.place(world, cell, rock, other)
                    : measure < VOLUME || !WorldLiquids.hasSource(id)
                    || Fluids.set(world, x(cell), y(cell), z(cell), WorldLiquids.sourceId(id), 1);
            }
        }
        if (n > 0) PipeSpray.drip(world, pipe, at, cell, id);
        if (poured) {
            pipe.buffer.set("", 0);
            PipeSpray.splash(world, cell, rock == null ? id : "Steam");
        }
        if (n > 0 && rock == null && (poured || measure == VOLUME)) PipeSpray.wet(world, cell, id, pipe, machine);
        changed(poured);
        return n;
    }
}
