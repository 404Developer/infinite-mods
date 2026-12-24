package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.StockFitting;
import java.util.function.Predicate;

/** Factory settings alone are insufficient for parts that can be glued into a moving build. */
public abstract class IdleStock<T extends Component<ChunkStore>> extends StockFitting<T> {
    protected IdleStock(ComponentType<ChunkStore, T> type) { super(type); }

    @Override public final boolean detached(World world, long pos) { return Bonds.detached(world, pos); }

    public static <T extends Component<ChunkStore>> void register(ComponentType<ChunkStore, T> type,
            boolean collects, Predicate<T> idle, String... ids) {
        var part = new IdleStock<>(type) {
            @Override public boolean collectsDrops() { return collects; }
            @Override protected boolean idle(World world, long pos, T live) { return idle.test(live); }
        };
        for (String id : ids) part.register(id);
    }
}
