package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongUnaryOperator;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Hold the cargo in escrow during one synchronous world edit. The rest still uses normal block motion. */
record HoldMove(long from, int rotation, int turned, MobileHold source) {
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER | SetBlockSettings.NO_SEND_AUDIO
        | SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;

    static boolean write(World world, long pos, String key, int rotation) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.sectionRef(world, x, y, z);
        boolean empty = BlockType.EMPTY_KEY.equals(key);
        var type = empty ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(key);
        if (section == null || type == null || type.isUnknown()) {
            return false;
        }
        int index = empty ? BlockType.EMPTY_ID : BlockType.getAssetMap().getIndex(key);
        BlockOperations.setBlock(world.getChunkStore(), section, x, y, z, index, type, rotation,
            FillerBlockUtil.NO_FILLER, FLAGS);
        return Blocks.type(world, x, y, z) == type && (empty || Blocks.rotation(world, x, y, z).index() == rotation);
    }

    private String key() {
        return source.tank ? TANK : CHEST;
    }

    private boolean detach(World world) {
        if (source.retired || source.inTransit || MobileHold.at(world, from) != source || !key().equals(id(world, from))) {
            return false;
        }
        source.inTransit = true;
        return write(world, from, BlockType.EMPTY_KEY, 0);
    }

    private void install(World world, long to, boolean moved, boolean collect) {
        if (MobileHold.at(world, to) == source) {
            source.inTransit = false;
            return;
        }
        if (BlockMotion.clear(world, to) && write(world, to, key(), moved ? turned : rotation)) {
            MobileHold destination = MobileHold.at(world, to);
            if (destination != null && destination.tank == source.tank && !destination.filled()) {
                destination.restore(source);
                if (source.viewed != null) {
                    destination.viewed = source.viewed;
                    destination.viewed.pos = to;
                    source.viewed = null;
                }
                // Only this successfully relocated chest may collect at the new cell.
                destination.collectOnArrival = !moved ? source.collectOnArrival : collect && !destination.tank;
                changed(world, to);
                return;
            }
        }
        // A neighbouring update unexpectedly claimed a reserved landing. Never overwrite it or void cargo.
        var drops = new ArrayList<>(source.contents());
        if (source.tank) {
            drops.add(source.sealed());
        } else if (!CHEST.equals(id(world, to))) {
            drops.add(new ItemStack(CHEST, 1));
        }
        DroppedItems.scatter(world, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to), drops);
    }

    private record Head(long from, MobileTool saved) {}

    static boolean translate(World world, long[] payload, Direction way, boolean collect) {
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            if (BlockPos.x(next) - BlockPos.x(pos) != way.dx || BlockPos.y(next) - BlockPos.y(pos) != way.dy
                    || BlockPos.z(next) - BlockPos.z(pos) != way.dz) return false;
        }
        return transfer(world, payload, pos -> BlockPos.offset(pos, way), Direction.UP, 0, collect);
    }

    /** All sources and destinations were reserved by the carrier, including overlapping rings. */
    static boolean transfer(World world, long[] payload, LongUnaryOperator target, Direction axis, int turns, boolean collect) {
        return transfer(world, payload, target, axis, turns, collect, Map.of(), Set.of());
    }

    @SuppressWarnings("deprecation") // A hold-only move also needs a mutable section store.
    static boolean transfer(World world, long[] payload, LongUnaryOperator target, Direction axis, int turns,
                            boolean collect, Map<Long, Long> platforms, Set<Long> swept) {
        if (!world.isInThread() || world.getChunkStore().getStore().isProcessing()
            || payload.length == 0 || payload.length > BlockMotion.MAX_BLOCKS) return false;
        var cells = new LongOpenHashSet(payload);
        if (cells.size() != payload.length) return false;
        var landings = new LongOpenHashSet(payload.length);
        var passage = turns == 0 ? new BlockMotion.Passage(world, payload, target) : null;
        BlockMotion.Clearance arc = null;
        if (!swept.isEmpty()) {
            Map<Long, Long> travel = HashMap.newHashMap(payload.length);
            for (long pos : payload) travel.put(pos, target.applyAsLong(pos));
            arc = BlockMotion.clearance(world, travel, axis, turns, platforms, swept);
            if (arc == null) return false;
        }
        Map<Long, Long> frame = HashMap.newHashMap(payload.length);
        List<HoldMove> holds = new ArrayList<>();
        List<Head> heads = new ArrayList<>();
        for (long pos : payload) {
            long next = target.applyAsLong(pos);
            String name = id(world, pos);
            if (!landings.add(next) || !cells.contains(next) && !(cargo(name)
                    ? BlockMotion.clear(world, next) : arc != null ? arc.path(next)
                    : passage == null ? BlockMotion.landing(world, pos, next) : passage.landing(pos, next))) return false;
            if (!cargo(name)) {
                frame.put(pos, next);
                if (tool(name)) {
                    var tool = MobileTool.at(world, pos);
                    if (tool == null) return false;
                    heads.add(new Head(pos, tool.clone()));
                }
                continue;
            }
            MobileHold hold = MobileHold.at(world, pos);
            if (hold == null || hold.retired || hold.inTransit || hold.tank != TANK.equals(name)
                || BlockMotion.occupied(world, pos) || BlockMotion.occupied(world, next)) {
                return false;
            }
            var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (rotation == null) return false;
            holds.add(new HoldMove(pos, rotation.index(), AxialRotation.about(axis).turn(rotation, platforms.containsKey(pos) ? 0 : turns).index(), hold));
        }
        if (frame.isEmpty()) for (long cell : swept) if (BlockMotion.occupied(world, cell)) return false;
        boolean moved = false;
        try {
            for (var transfer : holds) {
                if (!transfer.detach(world)) {
                    return false;
                }
            }
            moved = frame.isEmpty() || BlockMotion.carry(world, frame, axis, turns, platforms, swept);
            return moved;
        } finally {
            // A rejected step puts each box back at its own origin, including adjacent identical boxes.
            for (var transfer : holds) {
                if (transfer.source.inTransit) {
                    transfer.install(world, moved ? target.applyAsLong(transfer.from) : transfer.from, moved, collect);
                }
            }
            // Preserve paid visits across a tentative move and its rollback. Only the carrier's
            // final commit can clear them, including for adjacent heads of the same type.
            for (Head head : heads) {
                MobileTool.restore(world, moved ? target.applyAsLong(head.from) : head.from,
                    head.saved);
            }
        }
    }
}
