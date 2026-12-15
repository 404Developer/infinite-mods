package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Hold the cargo in escrow during one synchronous world edit. The rest still uses normal block motion. */
record HoldMove(long from, int rotation, MobileHold source) {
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

    private void install(World world, long to) {
        if (MobileHold.at(world, to) == source) {
            source.inTransit = false;
            return;
        }
        if (BlockMotion.clear(world, to) && write(world, to, key(), rotation)) {
            MobileHold destination = MobileHold.at(world, to);
            if (destination != null && destination.tank == source.tank && !destination.filled()) {
                destination.restore(source);
                // Only this successfully relocated chest may collect at the new cell.
                destination.collectOnArrival = to != from && !destination.tank;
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

    static boolean translate(World world, long[] payload, Direction way) {
        LongArrayList frame = new LongArrayList();
        List<HoldMove> holds = new ArrayList<>();
        for (long pos : payload) {
            if (!cargo(id(world, pos))) {
                frame.add(pos);
                continue;
            }
            MobileHold hold = MobileHold.at(world, pos);
            if (hold == null) {
                return false;
            }
            var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            holds.add(new HoldMove(pos, rotation.index(), hold));
        }
        boolean moved = false;
        try {
            for (var transfer : holds) {
                if (!transfer.detach(world)) {
                    return false;
                }
            }
            moved = BlockMotion.translate(world, frame.toLongArray(), way);
            return moved;
        } finally {
            // A rejected step puts each box back at its own origin, including adjacent identical boxes.
            for (var transfer : holds) {
                if (transfer.source.inTransit) {
                    transfer.install(world, moved ? BlockPos.offset(transfer.from, way) : transfer.from);
                }
            }
        }
    }
}
