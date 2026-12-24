package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Search;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Site;
import java.util.List;
import java.util.UUID;
import java.util.function.LongFunction;
import javax.annotation.Nullable;
import org.joml.Vector3dc;

/** Controls and world-thread checks shared by the straight laser and marked quarry. */
public final class QuarryWork {
    public enum Action { LOCK, UNLOCK, DEPTH, RESET, HUNT, START, STOP, REPEAT, FOLLOW, HUNT_RANGE }

    private QuarryWork() {}

    /** A stopped screen can identify the prospective receiver without writing a marker. Include the
     * live installation so a new battery at the same coordinates requires another look. */
    public record Supply(long hit, long base, String controller, String contact, int rotation, @Nullable Ref<ChunkStore> installation) {}

    @Nullable
    public static Supply supply(World world, long controller, Direction front, MiningMachine machine) {
        if (machine.locked() || machine.hunts() || machine.radius() > 0 || machine.running()) return null;
        long hit;
        if (machine.transmitting()) {
            long aim = machine.aim();
            hit = BlockPos.offset(controller, BlockPos.x(aim), BlockPos.y(aim), BlockPos.z(aim));
        } else {
            // A selected mining direction is never silently redirected. With no link, only the
            // first visible receiver can be offered at Start, never one exposed during a cut.
            if (machine.aim() != 0) return null;
            var sight = new Sight(world, BlockPos.offset(controller, front));
            hit = controller;
            for (int n = 1; n <= MiningTargets.RANGE; n++) {
                hit = BlockPos.offset(hit, front);
                var id = sight.apply(hit);
                if (id == null) return null;
                if (!id.isEmpty()) break;
                if (n == MiningTargets.RANGE) return null;
            }
        }
        if (!LaserTools.receiver(world, controller, hit)) return null;
        var endpoint = LaserRun.Receiver.read(world, hit, false);
        if (endpoint == null) return null;
        long base = endpoint.base();
        return new Supply(hit, base, endpoint.controller(), endpoint.contact(), endpoint.rotation(),
            BlockModule.getBlockEntity(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)));
    }

    /** Both clicks are local to the player. Neither click authorizes a run or loads a chunk. */
    public static boolean aim(World world, UUID player, MiningMachine selected, long controller, long target) {
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        if (!world.isInThread() || selected.kind() != MiningMachine.Kind.LASER || selected.running()
                || selected.plan.authorizing || !selected.permits(player) || selected.locked() || selected != MiningMachines.at(world, x, y, z)
                || !Assemblies.isReady(world, x, y, z)) return false;
        var direction = front(world, x, y, z);
        if (direction == null || direction.dy != 0
                || WorkArea.find(world, controller, direction, 2, MiningTargets.BORDER).present()) return false;
        int dx = BlockPos.x(target) - x, dy = BlockPos.y(target) - y, dz = BlockPos.z(target) - z;
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > MiningTargets.RANGE) return false;
        boolean power = controller != target && LaserTools.receiver(world, controller, target);
        // A training target is an intentional beam stop. It can set a direction but cannot be cut.
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(target), BlockPos.y(target), BlockPos.z(target)));
        if (controller != target && !power && (block == null || !BeamMaterials.TARGET.equals(block.getId()))) {
            var hit = LaserBreaks.preview(world, target, selected, player);
            if (hit == null || hit.fixture() == null
                    && Blocks.base(world, BlockPos.x(target), BlockPos.y(target), BlockPos.z(target)) != target) return false;
        }
        selected.plan.power = power;
        selected.plan.aim = BlockPos.pack(dx, dy, dz);
        selected.restartSurvey();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    @Nullable
    private static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    static boolean present(World world, PlayerRef player, long pos, int radius) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) {
            return false;
        }
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(BlockPos.x(pos) + .5,
            BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) <= radius * radius;
    }

    @Nullable
    static PlayerRef operator(World world, MiningMachine machine) {
        for (var player : world.getPlayerRefs()) {
            // Prefer the real operator whenever their entity belongs to this world.
            var ref = player.getReference();
            if (player.getUuid().equals(machine.plan.owner) && ref != null && ref.isValid()
                    && ref.getStore() == world.getEntityStore().getStore()) {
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
        if (plan.authorizing) return false;
        if (action == Action.STOP) {
            if (!machine.running()) return false;
            machine.stop(world, pos, Status.IDLE);
        } else if (action == Action.UNLOCK) {
            if (machine.running() || !plan.locked()) return false;
            machine.plan = new QuarryPlan();
            machine.plan.owner = plan.owner;
            machine.plan.hunt = plan.hunt;
            machine.plan.huntRange = plan.huntRange;
            machine.plan.repeat = plan.repeat;
            machine.plan.follow = plan.follow;
        } else {
            var direction = front(world, x, y, z);
            if (direction == null || direction.dy != 0 || machine.running()
                    || !Assemblies.isReady(world, x, y, z)) return false;
            var area = WorkArea.find(world, pos, direction, 2, MiningTargets.BORDER);
            if (machine.hunts() && !machine.stillFitted(world, pos)) return false;
            var prior = action == Action.START ? plan.copy() : plan;
            if (action == Action.REPEAT) {
                if (!area.valid() && (area.present() || machine.hunts() || machine.transmitting())) return false;
                plan.repeat = !plan.repeat;
            } else if (action == Action.FOLLOW) {
                if (area.present() || machine.radius() <= 0) return false;
                plan.follow = !plan.follow;
            } else if (action == Action.HUNT_RANGE) {
                if (area.present() || !machine.hunts()) return false;
                var ranges = MiningMachine.HuntRange.values();
                plan.huntRange = ranges[(plan.huntRange.ordinal() + 1) % ranges.length];
            } else if (action == Action.HUNT) {
                if (area.present() || !machine.hunts()) return false;
                var modes = MiningMachine.Hunt.values();
                plan.hunt = modes[(plan.hunt.ordinal() + 1) % modes.length];
            } else if (!plan.configure(action, player.getUuid(), world.getWorldConfig().getUuid(), pos, direction, area)) {
                return false;
            } else if (action == Action.START) {
                plan.authorizing = true;
                try {
                    plan.run = LaserRun.start(world, pos, direction, machine, player);
                } finally {
                    plan.authorizing = false;
                    // A failed Start must not claim an unowned head or change its plot.
                    if (plan.run == null && machine.plan == plan) machine.plan = prior;
                }
                if (plan.run == null) return false;
                plan.radius = plan.run.optics().radius();
            }
        }
        machine.restartSurvey();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    static Search find(World world, long controller, Direction front, MiningMachine machine, @Nullable Vector3dc aperture) {
        boolean plot = machine.locked();
        if (!machine.running()) return new Search(null, Status.IDLE, plot);
        var area = WorkArea.find(world, controller, front, 2, MiningTargets.BORDER);
        if (area.unloaded()) return new Search(null, Status.UNLOADED, plot);
        if (aperture == null || !machine.plan.authorized(world.getWorldConfig().getUuid(), controller, front, area)) {
            return new Search(null, Status.BORDER_CHANGED, plot);
        }
        var sight = new Sight(world, BlockPos.offset(controller, front));
        if (plot) return MiningTargets.survey(machine, area, aperture, sight, p -> LaserBreaks.preview(world, p, machine));
        if (machine.radius() > 0) return LaserTools.cube(world, controller, front, machine, aperture, sight);
        return line(world, controller, front, machine, aperture, sight);
    }

    static Search line(World world, long controller, Direction front, MiningMachine machine,
                       Vector3dc aperture, LongFunction<String> sight) {
        LongFunction<MiningTargets.Preview> drops = pos -> LaserBreaks.preview(world, pos, machine);
        return machine.aim() == 0 ? MiningTargets.straight(controller, front, sight, drops)
            : MiningTargets.aimed(controller, machine.aim(), aperture, sight, drops);
    }

    /** Cache only for the duration of a single survey. An open shaft needs one lookup per section. */
    static final class Sight implements LongFunction<String> {
        private final World world;
        private int sx = Integer.MIN_VALUE, sy, sz;
        private BlockSection blocks;

        private final long lens;

        Sight(World world, long lens) {
            this.world = world;
            this.lens = lens;
        }

        @Override @Nullable
        public String apply(long pos) {
            if (pos == lens) return ""; // The assembled barrel ends inside the first frame.
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            int mask = ~ChunkUtil.SIZE_MASK;
            if (sx != (x & mask) || sy != (y & mask) || sz != (z & mask)) {
                sx = x & mask;
                sy = y & mask;
                sz = z & mask;
                var ref = Blocks.sectionRef(world, x, y, z);
                var store = world.getChunkStore().getStore();
                blocks = ref == null ? null : store.getComponent(ref, BlockSection.getComponentType());
            }
            if (blocks == null) {
                return null;
            }
            // Fluids have a separate layer. A ray can cross water, but never consumes the liquid.
            int id = blocks.get(x, y, z);
            if (id == BlockType.EMPTY_ID) {
                return "";
            }
            var block = BlockType.getAssetMap().getAsset(id);
            if (BeamMaterials.passes(block)) return "";
            if (block != null && block.isState()) {
                String base = Blocks.withoutState(block).getId();
                if (WorkArea.MARKER.equals(base) || BeamMaterials.TARGET.equals(base)) return base;
            }
            return block == null ? null : block.getId();
        }
    }

    /** Enforce the exact authorized target, including after an owner's break event runs other plugins. */
    static boolean cut(World world, long controller, MiningMachine machine, Site site, @Nullable Vector3dc aperture,
                       List<ItemStack> drops) {
        var run = machine.plan.run;
        if (run == null || aperture == null || !LaserOperator.allowed(world, machine, site.pos(),
                MachinePermissions.Kind.BREAK, site.product())) return false;
        var live = operator(world, machine);
        return LaserOperator.consult(world, machine, owner -> LaserBreaks.cut(world, controller, machine, site, owner, drops, () -> {
            // A permission listener may itself spend power, stop the beam or replace the controller.
            if (!LaserOperator.allowed(world, machine, site.pos(), MachinePermissions.Kind.BREAK, site.product())) return false;
            int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
            var direction = front(world, x, y, z);
            if (direction == null || machine.plan.run != run || machine.getAmount() < machine.cost()
                    || MiningMachines.at(world, x, y, z) != machine || Blocks.base(world, x, y, z) != controller
                    || !Assemblies.isReady(world, x, y, z) || Assemblies.quality(world, controller) == 0
                    || SignalInputs.level(world, x, y, z) > 0 || operator(world, machine) != live
                    || !machine.stillFitted(world, controller)) return false;
            var area = WorkArea.find(world, controller, direction, 2, MiningTargets.BORDER);
            if (!machine.plan.authorized(world.getWorldConfig().getUuid(), controller, direction, area)) return false;
            var sight = new Sight(world, BlockPos.offset(controller, direction));
            if (!machine.locked() && machine.radius() > 0) {
                return site.equals(LaserTools.cube(world, controller, direction, machine, aperture, sight).site());
            }
            return clear(controller, direction, machine.plan, area, site, aperture, sight);
        }));
    }

    /** No jumping a new obstruction, switching columns or reaching below the selected depth. */
    static boolean clear(long controller, Direction front, QuarryPlan plan, WorkArea area, Site site,
                         Vector3dc aperture, LongFunction<String> read) {
        if (site.quarry() != plan.locked() || !site.metal().equals(read.apply(site.pos()))) return false;
        if (!site.quarry()) {
            if (plan.aim != 0) {
                var current = MiningTargets.aimed(controller, plan.aim, aperture, read,
                    p -> new MiningTargets.Preview(site.product(), true, site.fixture()));
                return site.equals(current.site());
            }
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
