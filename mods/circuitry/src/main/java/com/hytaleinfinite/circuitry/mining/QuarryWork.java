package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Search;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Site;
import java.util.function.LongFunction;
import javax.annotation.Nullable;
import org.joml.Vector3dc;

/** Controls and world-thread checks shared by the straight laser and marked quarry. */
public final class QuarryWork {
    public enum Action { LOCK, UNLOCK, DEPTH, START, STOP }

    private QuarryWork() {}

    @Nullable
    private static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    private static boolean present(World world, PlayerRef player, long pos, int radius) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) {
            return false;
        }
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(BlockPos.x(pos) + .5,
            BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) <= radius * radius;
    }

    @Nullable
    static PlayerRef operator(World world, long controller, MiningMachine machine) {
        for (var player : world.getPlayerRefs()) {
            if (player.getUuid().equals(machine.plan.owner) && present(world, player, controller, 64)) {
                return player;
            }
        }
        return null;
    }

    /** Start one run, using only the live machine, its actual facing and a server-read marker border. */
    public static boolean configure(World world, int x, int y, int z, PlayerRef player, Action action) {
        if (!world.isInThread()) return false;
        long pos = BlockPos.pack(x, y, z);
        var machine = MiningMachines.at(world, x, y, z);
        if (machine == null || machine.kind() != MiningMachine.Kind.LASER || !machine.permits(player.getUuid())
                || !present(world, player, pos, 8) || Blocks.base(world, x, y, z) != pos) return false;
        var plan = machine.plan;
        if (action == Action.STOP) {
            if (!machine.running()) return false;
            plan.run = null;
        } else if (action == Action.UNLOCK) {
            if (machine.running() || !plan.locked()) return false;
            machine.plan = new QuarryPlan();
            machine.plan.owner = plan.owner;
        } else {
            var direction = front(world, x, y, z);
            if (direction == null || direction.dy != 0 || machine.running()
                    || !Assemblies.isReady(world, x, y, z)) return false;
            var area = WorkArea.find(world, pos, direction, 1, MiningTargets.BORDER);
            if (!plan.configure(action, player.getUuid(), world.getWorldConfig().getUuid(), pos, direction, area)) {
                return false;
            }
        }
        machine.restartSurvey();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    static Search find(World world, long controller, Direction front, MiningMachine machine, @Nullable Vector3dc aperture) {
        boolean plot = machine.locked();
        if (!machine.running()) return new Search(null, Status.IDLE, plot);
        var area = WorkArea.find(world, controller, front, 1, MiningTargets.BORDER);
        if (area.unloaded()) return new Search(null, Status.UNLOADED, plot);
        if (aperture == null || !machine.plan.authorized(world.getWorldConfig().getUuid(), controller, front, area)) {
            return new Search(null, Status.BORDER_CHANGED, plot);
        }
        var sight = new Sight(world);
        LongFunction<String> drops = pos -> LaserBreaks.product(world, pos);
        return plot ? MiningTargets.survey(machine, area, aperture, sight, drops, machine::canCollect)
            : MiningTargets.straight(controller, front, sight, drops, machine::canCollect);
    }

    /** Cache only for the duration of a single survey. An open shaft needs one lookup per section. */
    private static final class Sight implements LongFunction<String> {
        private final World world;
        private int sx = Integer.MIN_VALUE, sy, sz;
        private BlockSection blocks;
        private FluidSection fluids;

        Sight(World world) { this.world = world; }

        @Override @Nullable
        public String apply(long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            int mask = ~ChunkUtil.SIZE_MASK;
            if (sx != (x & mask) || sy != (y & mask) || sz != (z & mask)) {
                sx = x & mask;
                sy = y & mask;
                sz = z & mask;
                var ref = Blocks.sectionRef(world, x, y, z);
                var store = world.getChunkStore().getStore();
                blocks = ref == null ? null : store.getComponent(ref, BlockSection.getComponentType());
                fluids = ref == null ? null : store.getComponent(ref, FluidSection.getComponentType());
            }
            if (blocks == null) {
                return null;
            }
            if (fluids != null && fluids.getFluidId(x, y, z) != Fluid.EMPTY_ID) {
                return "Fluid";
            }
            int id = blocks.get(x, y, z);
            if (id == BlockType.EMPTY_ID) {
                return "";
            }
            var block = BlockType.getAssetMap().getAsset(id);
            return block == null ? null : block.getId();
        }
    }

    /** Enforce the exact authorized target, including after an owner's break event runs other plugins. */
    static boolean cut(World world, long controller, MiningMachine machine, Site site, @Nullable Vector3dc aperture) {
        var owner = operator(world, controller, machine);
        var run = machine.plan.run;
        if (owner == null || run == null || aperture == null) return false;
        return LaserBreaks.cut(world, controller, machine, site, owner, () -> {
            int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
            var direction = front(world, x, y, z);
            if (direction == null || machine.plan.run != run || machine.getAmount() < machine.cost()
                    || MiningMachines.at(world, x, y, z) != machine || Blocks.base(world, x, y, z) != controller
                    || !Assemblies.isReady(world, x, y, z) || Assemblies.quality(world, controller) == 0
                    || SignalInputs.level(world, x, y, z) > 0 || operator(world, controller, machine) != owner
                    || !machine.canCollect(site.product())) return false;
            var area = WorkArea.find(world, controller, direction, 1, MiningTargets.BORDER);
            return machine.plan.authorized(world.getWorldConfig().getUuid(), controller, direction, area)
                && clear(controller, direction, machine.plan, area, site, aperture, new Sight(world));
        });
    }

    /** No jumping a new obstruction, switching columns or reaching below the selected depth. */
    static boolean clear(long controller, Direction front, QuarryPlan plan, WorkArea area, Site site,
                         Vector3dc aperture, LongFunction<String> read) {
        if (site.quarry() != plan.locked() || !site.metal().equals(read.apply(site.pos()))) return false;
        if (!site.quarry()) {
            long pos = controller;
            for (int n = 1; n <= MiningTargets.RANGE; n++) {
                pos = BlockPos.offset(pos, front);
                if (pos == site.pos()) return true;
                if (!"".equals(read.apply(pos))) return false;
            }
            return false;
        }
        if (!area.valid() || site.index() < 0 || site.index() >= area.count() || site.count() != area.count()) return false;
        long column = area.cell(site.index());
        int below = BlockPos.y(column) - BlockPos.y(site.pos());
        if (below < 0 || below > plan.depth || BlockPos.y(site.pos()) < 1
                || BlockPos.offset(column, 0, -below, 0) != site.pos()
                || MiningRay.sight(aperture, column, read) != Status.WORKING) return false;
        for (int i = 0; i < below; i++) {
            if (!"".equals(read.apply(BlockPos.offset(column, 0, -i, 0)))) return false;
        }
        return true;
    }
}
