package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Validate the physical fittings before taking the circuit's next electrical snapshot. */
final class SignalMounts {
    // A player can place a part and mine its support between two samples. The validated
    // placement is enough to know it had a backing, even if the backing is already gone.
    private final Long2ObjectOpenHashMap<String> fitting = new Long2ObjectOpenHashMap<>();

    void placed(long pos, String item) {
        fitting.put(pos, item);
    }

    static boolean mounted(@Nullable SignalLogic logic) {
        // An observer's normal is its sensing face. The block it watches may come and go.
        return logic != null && logic.kind != SignalLogic.Kind.OBSERVER;
    }

    void refresh(World world, LongOpenHashSet edits) {
        if (edits.isEmpty() && fitting.isEmpty()) {
            return;
        }
        edits.addAll(fitting.keySet());
        long[] cells = edits.toLongArray();
        Arrays.sort(cells);
        for (long pos : cells) {
            check(world, pos, fitting.remove(pos));
        }
    }

    private void check(World world, long pos, @Nullable String placed) {
        int x = x(pos), y = y(pos), z = z(pos);
        BlockType type = Blocks.type(world, x, y, z);
        boolean wire = SignalPart.of(type) != null;
        boolean floor = Blocks.template(type, SignalSensor.type) != null;
        if (!wire && !floor && !mounted(Blocks.template(type, SignalLogic.type))) {
            return;
        }
        String id = Blocks.withoutState(type).getId();
        var rotation = Blocks.rotation(world, x, y, z);
        if (SurfaceWires.ITEM.equals(id)) {
            var surface = SurfaceWires.at(world, x, y, z);
            if (surface != null) {
                surface.refresh(world, pos, rotation);
            } else {
                fitting.put(pos, placed);
            }
            return;
        }
        SignalPart part = wire ? BlockEntities.get(SignalPart.type, world, x, y, z) : null;
        SignalSensor sensor = floor ? SignalSensor.at(world, pos) : null;
        SignalLogic logic = wire || floor ? null : SignalLogic.at(world, x, y, z);
        if (part == null && sensor == null && logic == null) {
            // Retry before the boundary graph wakes the line. Section data may arrive first.
            fitting.put(pos, placed);
            return;
        }
        Direction side = floor ? Direction.DOWN : SurfaceWires.turn(rotation, Direction.DOWN);
        var support = SurfaceWires.support(world, pos, side);
        // Placement refuses the underside, so this one is from an earlier version. The block it hangs from
        // may load after it, and nothing would ask again.
        boolean hanging = logic != null && logic.kind == SignalLogic.Kind.TORCH && side == Direction.UP
            && support != SurfaceWires.Support.MISSING;
        boolean attached = part != null ? part.mounted : sensor != null ? sensor.mounted : logic.mounted;
        if (!attached && !hanging) {
            // Older builds allowed free-standing parts. Leave those alone until a builder
            // fits a real support. From then on the attachment survives unload and restart.
            if (support != SurfaceWires.Support.PRESENT && !id.equals(placed)) {
                return;
            }
            if (part != null) {
                part.mounted = true;
            } else if (sensor != null) {
                sensor.mounted = true;
            } else {
                logic.mounted = true;
            }
            BlockEntities.markChanged(world, x, y, z);
        }
        if (support == SurfaceWires.Support.MISSING || hanging) {
            if (clear(world, pos)) {
                DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(id, 1));
            } else {
                fitting.put(pos, placed);
            }
        }
    }

    /** Only the successful removal owns the refund. A manual break already owns its own drop. */
    static boolean clear(World world, long pos) {
        int x = x(pos), y = y(pos), z = z(pos);
        var ref = Blocks.sectionRef(world, x, y, z);
        return ref != null && BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, BlockType.EMPTY_ID,
            BlockType.EMPTY, 0, FillerBlockUtil.NO_FILLER, SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_BREAK_FILLER);
    }
}
