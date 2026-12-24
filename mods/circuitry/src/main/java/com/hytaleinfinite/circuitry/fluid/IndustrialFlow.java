package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktick.BlockTickStrategy;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.DefaultFluidTicker;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.fluid.FluidTicker;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.component.SectionSavingSystem;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Set;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Kind;

/** Finite springs. Currents carry pressure, never a collectible bucket or a new spring. */
public final class IndustrialFlow extends DefaultFluidTicker implements WorldLiquids.Spreading {
    private static final BuilderCodec<IndustrialFlow> CODEC = BuilderCodec
        .builder(IndustrialFlow.class, IndustrialFlow::new, DefaultFluidTicker.CODEC).build();
    private static final int HEAD = 8;
    private static ResourceType<ChunkStore, Pending> pending;

    public static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(FluidTicker.CODEC).register("CircuitryFlow", IndustrialFlow.class, CODEC);
        var registry = plugin.getChunkStoreRegistry();
        pending = registry.registerResource(Pending.class, Pending::new);
        registry.registerSystem(new Advance());
        IndustrialContacts.setup(plugin);
    }

    public static final class Pending implements Resource<ChunkStore> {
        private final LongOpenHashSet cells = new LongOpenHashSet();
        @Override public Pending clone() { return new Pending(); }
    }

    /** The asynchronous section saver may be active during ordinary world callbacks. Apply
     * pressure on the world thread before the next save starts, never during serialization. */
    private static final class Advance extends TickingSystem<ChunkStore> {
        @Override public Set<Dependency<ChunkStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.BEFORE, SectionSavingSystem.class));
        }

        @Override public void tick(float dt, int index, Store<ChunkStore> store) {
            var world = store.getExternalData().getWorld();
            var cells = store.getResource(pending).cells;
            var it = cells.iterator();
            while (it.hasNext()) {
                long cell = it.nextLong();
                it.remove();
                int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
                var fluid = Fluids.fluid(world, x, y, z);
                if (fluid != null && fluid.getTicker() instanceof IndustrialFlow ticker
                        && ticker.advance(world, x, y, z, fluid)) {
                    var blocks = Blocks.section(world, x, y, z);
                    if (blocks != null) blocks.setTicking(x, y, z, true);
                }
            }
        }
    }

    @Override public boolean rises(Fluid fluid) { return "Steam".equals(WorldLiquids.liquid(fluid)); }

    @Override protected boolean breaksBlock(BlockType block) { return false; }

    @Override
    public BlockTickStrategy process(World world, long tick, Accessor access, FluidSection fluids, BlockSection blocks,
                                     Fluid fluid, int fluidId, int x, int y, int z) {
        // Section ticks can run on workers. Claims, moving geometry and mutations must run on
        // the world thread. No section or accessor escapes its tick, and a pickup cancels the job.
        if (!world.isAlive()) return BlockTickStrategy.CONTINUE;
        world.execute(() -> world.getChunkStore().getStore().getResource(pending).cells.add(BlockPos.pack(x, y, z)));
        return BlockTickStrategy.SLEEP;
    }

    /** True if an unavailable neighbour or a temporary protection requires a retry. */
    private boolean advance(World world, int x, int y, int z, Fluid fluid) {
        String liquid = WorldLiquids.liquid(fluid);
        if (liquid.isEmpty()) return false;
        boolean up = rises(fluid);
        var direction = up ? Direction.UP : Direction.DOWN;
        if (!allowed(world, x, y, z, direction, Kind.USE, liquid)) return true;
        boolean retry = false;
        int pressure = HEAD;
        if (!WorldLiquids.source(fluid)) {
            pressure = 0;
            for (Direction d : Direction.ALL) {
                if (up ? d != Direction.DOWN : d == Direction.DOWN) continue;
                int a = x + d.dx, b = y + d.dy, c = z + d.dz;
                if (b < 0 || b >= ChunkUtil.HEIGHT) continue;
                if (Blocks.sectionRef(world, a, b, c) == null) {
                    retry = true;
                    continue;
                }
                var next = Fluids.fluid(world, a, b, c);
                if (next == null || !liquid.equals(WorldLiquids.liquid(next))
                        || !allowed(world, a, b, c, d.opposite(), Kind.USE, liquid)) continue;
                int head = WorldLiquids.source(next) ? HEAD : Fluids.level(world, a, b, c);
                pressure = Math.max(pressure, d == Direction.UP ? HEAD : head - 1);
            }
            if (retry) return true; // The missing section could contain the only supply.
            if (pressure != Fluids.level(world, x, y, z)) {
                if (!allowed(world, x, y, z, direction, pressure == 0 ? Kind.BREAK : Kind.PLACE, liquid)) return true;
                if (!Fluids.set(world, x, y, z, pressure == 0 ? null : liquid, pressure)) return true;
            }
            if (pressure == 0) return false;
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return true;
        if (up) return pressure > 1 && send(world, x, y, z, direction, liquid, pressure - 1);
        if (y > 1 && WorldLiquids.permeable(Blocks.type(world, x, y - 1, z))) {
            var below = Fluids.fluid(world, x, y - 1, z);
            if (below == null) return send(world, x, y, z, direction, liquid, HEAD);
            if (liquid.equals(below.getId())) return false; // Follow the drop to the floor.
        }
        if (pressure > 1) {
            for (Direction d : Direction.ALL) {
                if (d.dy == 0) retry |= send(world, x, y, z, d, liquid, pressure - 1);
            }
        }
        return retry;
    }

    private static boolean send(World world, int x, int y, int z, Direction d, String liquid, int level) {
        int a = x + d.dx, b = y + d.dy, c = z + d.dz;
        if (b < 1 || b >= ChunkUtil.HEIGHT) return false;
        var target = Blocks.type(world, a, b, c);
        if (target == null) return true;
        if (!WorldLiquids.permeable(target) || Fluids.fluid(world, a, b, c) != null) return false;
        if (!allowed(world, a, b, c, d, Kind.PLACE, liquid)) return true;
        return !Fluids.set(world, a, b, c, liquid, level);
    }

    private static boolean allowed(World world, int x, int y, int z, Direction d, Kind kind, String liquid) {
        if (KineticNetworks.of(world).isSwept(x, y, z)) return false;
        if (!MachinePermissions.registered()) return true;
        var block = Blocks.type(world, x, y, z);
        return block != null && MachinePermissions.check(new MachinePermissions.Contact(world, null,
            x, y, z, d, kind, "Circuitry_Fluid", block, ItemStack.EMPTY, liquid)) != MachinePermissions.Decision.DENY;
    }
}
