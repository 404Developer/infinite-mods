package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.side.BlockSides;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;

/**
 * A block with a portable component, optional energy sides and fixed data such as shaft geometry.
 * Register only components with detached clones. Removal handlers for their cargo must honor
 * {@link StorageTransfer#moving}. Other components on the same block are rebuilt from its type.
 */
public final class CarriedComponent {
    private CarriedComponent() {}

    public static <T extends Component<ChunkStore>> void register(String id, ComponentType<ChunkStore, T> type) {
        register(id, type, null);
    }

    public static <T extends Component<ChunkStore>> void register(String id, ComponentType<ChunkStore, T> type,
            @Nullable BiConsumer<T, UnaryOperator<Direction>> rotate) {
        register(id, type, rotate, null);
    }

    public static <T extends Component<ChunkStore>> void register(String id, ComponentType<ChunkStore, T> type,
            @Nullable BiConsumer<T, UnaryOperator<Direction>> rotate, @Nullable BiConsumer<T, Map<Long, Long>> remap) {
        BlockMotion.registerFitting(id, (world, pos) -> {
            var machine = capture(world, pos, type, rotate);
            if (machine == null) return null;
            var sides = BlockSides.getComponentType();
            // Side modes use the block's local axes and already follow its rotation.
            var block = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            boolean configured = Blocks.template(block, sides) != null;
            var ports = configured ? capture(world, pos, sides, null) : null;
            if (configured && ports == null) return null;
            if (remap == null && ports == null) return machine;
            return new BlockMotion.Settings() {
                @Override public boolean restore(World target, long cell) {
                    return machine.restore(target, cell) && (ports == null || ports.restore(target, cell));
                }

                @Override public boolean restoreMoved(World target, long cell, Map<Long, Long> destinations) {
                    if (!restore(target, cell)) return false;
                    if (remap == null) return true;
                    var placed = BlockEntities.get(type, target, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                    if (placed == null) return false;
                    remap.accept(placed, destinations);
                    return true;
                }
            };
        });
    }

    @Nullable
    public static <T extends Component<ChunkStore>> BlockMotion.Settings capture(World world, long pos,
            ComponentType<ChunkStore, T> type, @Nullable BiConsumer<T, UnaryOperator<Direction>> rotate) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        T current = BlockEntities.get(type, world, x, y, z);
        if (current == null) return null;
        T saved = copy(current);
        var before = Blocks.rotation(world, x, y, z);
        return (target, cell) -> restore(target, cell, type, saved, before, rotate);
    }

    /** Restore a detached component to a new shell without sharing its mutable storage with the carrier. */
    public static <T extends Component<ChunkStore>> boolean restore(World target, long cell,
            ComponentType<ChunkStore, T> type, T saved, RotationTuple before,
            @Nullable BiConsumer<T, UnaryOperator<Direction>> rotate) {
        int tx = BlockPos.x(cell), ty = BlockPos.y(cell), tz = BlockPos.z(cell);
        var ref = BlockModule.getBlockEntity(target, tx, ty, tz);
        if (ref == null || !ref.isValid() || ref.getStore().getComponent(ref, type) == null) return false;
        var after = Blocks.rotation(target, tx, ty, tz);
        // Never change the snapshot itself. A later failed placement can still roll back.
        T placed = copy(saved);
        if (rotate != null && before.index() != after.index()) {
            rotate.accept(placed, face -> turn(face, before, after));
        }
        ref.getStore().replaceComponent(ref, type, placed);
        BlockEntities.markChanged(target, tx, ty, tz);
        return BlockEntities.get(type, target, tx, ty, tz) == placed;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Component<ChunkStore>> T copy(T source) {
        return (T) source.clone();
    }

    private static Direction turn(Direction face, RotationTuple before, RotationTuple after) {
        for (var d : Direction.ALL) {
            if (Direction.of(Blocks.rotate(before, d.dx, d.dy, d.dz)) == face)
                return Direction.of(Blocks.rotate(after, d.dx, d.dy, d.dz));
        }
        throw new IllegalArgumentException("Unknown face " + face);
    }
}
