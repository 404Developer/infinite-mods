package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Only a settled loose post is recoverable. Installing a new one requires the
 * owner's explicit fresh track choice, including the original rail component. */
final class PostStock extends StockFitting<RailPost> implements StockFitting.Selected {
    private final int role;

    PostStock(ComponentType<ChunkStore, RailPost> type, String id) {
        super(type);
        role = RailPost.role(id);
    }

    @Override public boolean detached(World world, long pos) {
        var net = KineticNetworks.of(world);
        return !net.isSwept(x(pos), y(pos), z(pos)) && !net.isCarried(x(pos), y(pos), z(pos))
            && net.carrying(x(pos), y(pos), z(pos)) == null && Bonds.detached(world, pos);
    }

    @Override public boolean clear(World world, long pos) {
        return world.isInThread() && !Trackside.pending(world, pos) && !RailSections.claimed(world, pos, null)
            && !TrackPath.reserved(world, pos, pos) && NativeRail.clear(world, pos)
            && !Railways.intersects(world, LongSet.of(), LongSet.of(pos))
            && (role != Rail.STOP || RailMail.isolated(world, pos));
    }

    @Override protected boolean idle(World world, long pos, RailPost post) {
        return post == RailPost.at(world, pos) && post.role() == role && post.loose();
    }

    @Override public boolean selected(@Nullable World world, UUID builder) {
        return Trackside.choice(world, builder, role) != null;
    }

    static boolean owned(World world, long pos, UUID builder) {
        var stamp = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, x(pos), y(pos), z(pos));
        return stamp != null && builder.equals(stamp.getWhoPlacedUuid());
    }

    @Override @Nullable public Connection plan(World world, long pos, UUID builder) {
        var pick = Trackside.choice(world, builder, role);
        if (pick == null || !RailPost.close(pick.track(), pos)) return null;
        long target = pick.track();
        var block = Blocks.withoutState(Blocks.type(world, x(target), y(target), z(target)));
        if (block == null || !(of(block.getId()) instanceof RailStock line)
                || role == Rail.STOP && !RailMail.isolated(world, target)) return null;
        var free = line.attaching(world, target);
        return free == null ? null : new Link(this, pick, free);
    }

    private record Link(PostStock stock, Trackside.Choice choice, List<Long> clearance) implements Connection {
        @Override public long target() { return choice.track(); }

        @Override public boolean commit(World world, long pos, UUID builder) {
            var post = RailPost.at(world, pos);
            if (post == null || !owned(world, pos, builder) || !stock.idle(world, pos, post)
                    || !stock.clear(world, pos) || !equals(stock.plan(world, pos, builder))) return false;
            long p = target();
            var block = Blocks.withoutState(Blocks.type(world, x(p), y(p), z(p)));
            var ref = BlockModule.getBlockEntity(world, x(p), y(p), z(p));
            return block != null && ref != null && ref.isValid() && of(block.getId()) instanceof RailStock line
                && line.pristine(world, p, block, ref, builder)
                && Trackside.attach(world, builder, choice, pos, post);
        }
    }
}
