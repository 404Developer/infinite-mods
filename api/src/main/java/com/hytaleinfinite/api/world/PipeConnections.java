package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Registrations;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Physical ends exposed by transport blocks. The receiving machine checks its own port separately. */
public final class PipeConnections {
    private static final List<Entry> ENDS = new CopyOnWriteArrayList<>();

    private PipeConnections() {}

    public enum Kind { FLUID, ITEM }

    @FunctionalInterface
    public interface End {
        /** Inspect only this block and its orientation. A stopped pump still has both sockets. */
        boolean open(World world, int x, int y, int z, Direction face);
    }

    private record Entry(ComponentType<ChunkStore, ? extends Component<ChunkStore>> type, Kind kind, End end) {}

    /** Register during setup. Each transport component supplies its own end geometry and wrench settings. */
    public static void register(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type,
                                @Nonnull Kind kind, @Nonnull End end) {
        Registrations.add(ENDS, new Entry(type, kind, end));
    }

    /** On the world thread, query the pipe cell and the face pointing from it toward the machine. */
    @Nullable
    public static Kind at(@Nonnull World world, int x, int y, int z, @Nonnull Direction face) {
        if (!world.isInThread()) return null;
        var block = Blocks.type(world, x, y, z);
        if (block == null || Blocks.isClear(block)) return null;
        for (var entry : ENDS) {
            if (Blocks.template(block, entry.type) != null && entry.end.open(world, x, y, z, face)) {
                return entry.kind;
            }
        }
        return null;
    }
}
