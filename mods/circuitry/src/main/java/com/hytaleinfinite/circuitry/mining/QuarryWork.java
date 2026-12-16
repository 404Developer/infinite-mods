package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Search;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Site;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.joml.Vector3dc;
import org.joml.Vector3i;

/** A survey reads deposits. An owner can separately approve ground and the cover of a marked pit. */
public final class QuarryWork {
    public enum Action { LOCK, UNLOCK, DEPTH, FILTER, CUT, STOP }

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

    /** Re-read the facing and border on the world thread. The UI never supplies positions or depths. */
    public static boolean configure(World world, int x, int y, int z, PlayerRef player, Action action) {
        long pos = BlockPos.pack(x, y, z);
        var machine = MiningMachines.at(world, x, y, z);
        if (machine == null || machine.kind() != MiningMachine.Kind.LASER || !machine.permits(player.getUuid())
                || !present(world, player, pos, 8) || !Assemblies.isReady(world, x, y, z)
                || Blocks.base(world, x, y, z) != pos) {
            return false;
        }
        var plan = machine.plan;
        if (action == Action.STOP && plan.cutting) {
            QuarryGround.stop(world, plan);
        } else if (action == Action.UNLOCK && plan.locked() && !plan.cutting) {
            machine.plan = new QuarryPlan();
            machine.plan.owner = plan.owner;
        } else {
            var direction = front(world, x, y, z);
            if (direction == null || direction.dy != 0 || plan.cutting) {
                return false;
            }
            var area = WorkArea.find(world, pos, direction, 1, MiningTargets.BORDER);
            var dimension = world.getWorldConfig().getUuid();
            if (!area.valid() || dimension == null) {
                return false;
            }
            if (action == Action.LOCK && !plan.locked()) {
                plan.lock(player.getUuid(), dimension, pos, area);
            } else if (plan.matches(dimension, pos, direction, area)) {
                switch (action) {
                    case DEPTH -> plan.cycleDepth();
                    case FILTER -> plan.cycleFilter();
                    case CUT -> {
                        approve(plan, area, new Sight(world));
                        QuarryGround.watch(world, plan);
                        plan.cutting = true;
                    }
                    default -> { return false; }
                }
            } else {
                return false;
            }
        }
        machine.restartSurvey();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    static Search find(World world, long controller, Direction front, MiningMachine machine, WorkArea area,
                       @Nullable Vector3dc aperture) {
        if (area.unloaded()) {
            return stop(Status.UNLOADED);
        }
        if (aperture == null || !machine.plan.matches(world.getWorldConfig().getUuid(), controller, front, area)) {
            return stop(Status.BORDER_CHANGED);
        }
        if (machine.cutting() && operator(world, controller, machine) == null) {
            return stop(Status.OWNER_AWAY);
        }
        var sight = new Sight(world);
        return survey(machine, area, aperture, sight, p -> product(world, machine.plan, p, sight),
            item -> machine.output().canAddItemStack(new ItemStack(item), false, true));
    }

    private static Search stop(Status reason) { return new Search(null, reason, true); }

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

    /** Look only through plain cover and air. A single loose ore, a build or fluid ends the sounding. */
    @Nullable
    static QuarryPlan.Cover buried(long top, String block, int floor, String filter, LongFunction<String> read) {
        if (!QuarryGround.cover(block)) return null;
        for (int y = BlockPos.y(top) - 1; y >= Math.max(1, floor); y--) {
            long pos = BlockPos.pack(BlockPos.x(top), y, BlockPos.z(top));
            String id = read.apply(pos);
            if (id == null) return null;
            if (id.isEmpty() || QuarryGround.cover(id)) continue;
            if (Deposits.check(read, pos, id) == Deposits.Match.DEPOSIT
                    && (filter.isEmpty() || filter.equals(Deposits.candidate(id)))) {
                return new QuarryPlan.Cover(block, pos, id);
            }
            break;
        }
        return null;
    }

    /** Only cells already covering a verified deposit at confirmation can bypass the natural mask. */
    static void approve(QuarryPlan plan, WorkArea area, LongFunction<String> read) {
        plan.approved.clear();
        int floor = Math.max(1, BlockPos.y(area.first()) - plan.depth);
        for (int i = 0; i < area.count(); i++) {
            long pos = area.cell(i);
            while (BlockPos.y(pos) > floor) {
                String id = read.apply(pos);
                if (id == null) break;
                if (!id.isEmpty()) {
                    var cover = buried(pos, id, floor, plan.filter, read);
                    if (cover == null) break;
                    while (pos != cover.deposit()) {
                        String layer = read.apply(pos);
                        if (QuarryGround.cover(layer)) {
                            plan.approved.put(pos, new QuarryPlan.Cover(layer, cover.deposit(), cover.ore()));
                        }
                        pos = BlockPos.offset(pos, Direction.DOWN);
                    }
                    break;
                }
                pos = BlockPos.offset(pos, Direction.DOWN);
            }
        }
    }

    /**
     * One bounded slice per pass. The top of every candidate column is checked again before each
     * paid step. A sweeping beam runs at marker height and turns down the exposed shaft.
     */
    static Search survey(MiningMachine machine, WorkArea area, Vector3dc aperture, LongFunction<String> read,
                         LongFunction<String> drops, Predicate<String> fits) {
        var plan = machine.plan;
        int count = area.count();
        int drop = Math.max(0, Math.min(plan.depth, BlockPos.y(area.first()) - 1));
        int budget = Math.max(1, Math.min(32, 768 / (drop + 1)));
        int start = machine.cursor % count;
        while (plan.searched < count && budget-- > 0) {
            int index = (start + plan.searched) % count;
            long column = area.cell(index);
            Status sight = MiningRay.sight(aperture, column, read);
            if (sight == Status.UNLOADED) {
                return stop(sight);
            }
            if (sight == Status.BLOCKED) {
                skip(plan, sight);
                continue;
            }
            Status reason = Status.NO_NODE;
            for (int d = 0; d <= drop; d++) {
                long pos = BlockPos.offset(column, 0, -d, 0);
                String id = read.apply(pos);
                if (id == null) {
                    return stop(Status.UNLOADED);
                }
                if (id.isEmpty()) {
                    continue;
                }
                String material = Deposits.candidate(id);
                String product;
                if (plan.cutting) {
                    if (material != null) {
                        break; // Deposits, including lone ore, are permanent stops.
                    }
                    product = QuarryGround.cover(id) ? drops.apply(pos) : null;
                    if (product == null) {
                        reason = Status.PROTECTED;
                        break;
                    }
                    material = id;
                } else {
                    if (!plan.covered && buried(pos, id, BlockPos.y(column) - drop, plan.filter, read) != null) {
                        plan.covered = true;
                        break;
                    }
                    var match = Deposits.check(read, pos, id);
                    if (match == Deposits.Match.UNLOADED) {
                        return stop(Status.UNLOADED);
                    }
                    if (match != Deposits.Match.DEPOSIT || !plan.filter.isEmpty() && !plan.filter.equals(material)) {
                        break;
                    }
                    product = "Circuitry_Dust_Small_" + material;
                }
                if (fits.test(product)) {
                    plan.resetSearch();
                    return new Search(new Site(pos, material, true, index, count, product, id.startsWith(Deposits.NODE)),
                        Status.WORKING, true);
                }
                if (machine.paid() && machine.matches(pos, material, true)) {
                    return stop(Status.FULL);
                }
                reason = Status.FULL;
                break;
            }
            skip(plan, reason);
        }
        if (plan.searched < count) {
            return stop(Status.SCANNING);
        }
        var end = plan.skipped;
        boolean covered = plan.covered;
        plan.resetSearch();
        if (covered && end == Status.BLOCKED) end = Status.NO_NODE;
        return new Search(null, plan.cutting && end == Status.NO_NODE ? Status.COMPLETE : end, true, covered);
    }

    private static void skip(QuarryPlan plan, Status reason) {
        plan.searched++;
        if (reason == Status.FULL || plan.skipped == Status.NO_NODE
                || reason == Status.PROTECTED && plan.skipped == Status.BLOCKED) {
            plan.skipped = reason;
        }
    }

    private static boolean wet(World world, long pos) {
        return Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null;
    }

    private static boolean safe(World world, QuarryPlan plan, long pos, Sight sight) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (y < 1 || type == null || !plan.cutting || !plan.contains(pos) || !QuarryGround.cover(type.getId())
                || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)
                || type.isState() || type.isUnknown() || !type.isCubeDrawType() || type.getBlockEntity() != null
                || BlockBreaking.hardness(type) < 0
                || Blocks.base(world, x, y, z) != pos || Blocks.spaces(world, x, y, z).length != 1
                || BlockModule.getBlockEntity(world, x, y, z) != null || wet(world, pos)) {
            return false;
        }
        var permission = plan.approved.get(pos);
        boolean approved = permission != null && permission.equals(buried(pos, type.getId(),
            BlockPos.y(permission.deposit()), plan.filter, sight));
        if (!approved && !(QuarryGround.terrain(type.getId()) && QuarryGround.natural(world, pos))) return false;
        for (var face : Direction.ALL) {
            long neighbour = BlockPos.offset(pos, face);
            String id = Deposits.read(world, neighbour);
            if (id == null || wet(world, neighbour)) {
                return false;
            }
            if (id.isEmpty() || face.dy == 0 && WorkArea.MARKER.equals(id)) {
                continue;
            }
            if (face == Direction.UP) return false;
            if (approved && plan.contains(neighbour) && QuarryGround.cover(id)) continue;
            if (Deposits.candidate(id) == null
                    && !(QuarryGround.terrain(id) && QuarryGround.natural(world, neighbour))) {
                return false;
            }
        }
        return !BlockMotion.occupied(world, pos) && !BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP));
    }

    /** The ordinary single drop of the rock or soil, including cobble. Never roll loot tables twice. */
    @Nullable
    private static String product(World world, QuarryPlan plan, long pos, Sight sight) {
        if (!safe(world, plan, pos, sight)) {
            return null;
        }
        var block = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var breaking = block.getGathering().getBreaking();
        if (breaking == null || breaking.getDropListId() != null && !breaking.getDropListId().isBlank()
                || breaking.getQuantity() > 1) {
            return null;
        }
        String id = breaking.getItemId() == null || breaking.getItemId().isBlank() ? block.getId() : breaking.getItemId();
        return Item.getAssetMap().getAsset(id) != null ? id : null;
    }

    /** Give permission handlers the actual owner's veto. Recheck the exact site after callbacks. */
    static boolean cut(World world, long controller, MiningMachine machine, Site site, @Nullable Vector3dc aperture) {
        var player = operator(world, controller, machine);
        long pos = site.pos();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.type(world, x, y, z);
        if (aperture == null || player == null || block == null || !site.metal().equals(block.getId())
                || !site.product().equals(product(world, machine.plan, pos, new Sight(world)))) {
            return false;
        }
        var tool = new ItemStack(MiningMachines.LASER);
        var event = new BreakBlockEvent(world.getChunkStore(), tool, new Vector3i(x, y, z), block);
        return QuarryGround.checkBreak(world, pos,
            () -> world.getEntityStore().getStore().invoke(player.getReference(), event),
            () -> !event.isCancelled() && new Vector3i(x, y, z).equals(event.getTargetBlock())
                && event.getBlockType() == block && tool.equals(event.getItemInHand())
                && block == Blocks.type(world, x, y, z)
                && commit(world, controller, machine, site, aperture, player));
    }

    private static boolean commit(World world, long controller, MiningMachine machine, Site site,
                                  Vector3dc aperture, PlayerRef player) {
        long pos = site.pos();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        int cx = BlockPos.x(controller), cy = BlockPos.y(controller), cz = BlockPos.z(controller);
        var direction = front(world, cx, cy, cz);
        var sight = new Sight(world);
        if (direction == null
                || !machine.cutting() || machine.getAmount() < machine.cost() || MiningMachines.at(world, cx, cy, cz) != machine
                || !Assemblies.isReady(world, cx, cy, cz) || SignalInputs.level(world, cx, cy, cz) > 0
                || !machine.plan.matches(world.getWorldConfig().getUuid(), controller, direction,
                    WorkArea.find(world, controller, direction, 1, MiningTargets.BORDER))
                || operator(world, controller, machine) != player
                || !site.product().equals(product(world, machine.plan, pos, sight))
                || MiningRay.sight(aperture, BlockPos.pack(x, cy, z), sight) != Status.WORKING
                || !machine.output().canAddItemStack(new ItemStack(site.product()), false, true)) {
            return false;
        }
        for (int above = y + 1; above <= cy; above++) {
            if (!"".equals(sight.apply(BlockPos.pack(x, above, z)))) return false;
        }
        return Blocks.place(world, x, y, z, "air", Direction.UP);
    }
}
