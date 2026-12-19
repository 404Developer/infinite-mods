package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailPost;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Read pre-adjacency saves into real rail components. Only paid frames carry items. */
final class SavedTrain {
    private SavedTrain() {}

    /** Restore both halves of a saved signal link in different sections before a cold restart. */
    static void signal(World world, long rail, long mast) {
        var track = Rail.at(world, x(rail), y(rail), z(rail));
        var post = RailPost.at(world, mast);
        var link = new BsonInt64((77L << 21) | (long) Rail.SIGNAL << 18
            | (long) (z(mast) - z(rail) + 16) << 12 | (long) (y(mast) - y(rail) + 16) << 6
            | (x(mast) - x(rail) + 16));
        var base = Rail.CODEC.encode(track, new ExtraInfo()).asDocument().append("Post", link);
        var signal = RailPost.CODEC.encode(post, new ExtraInfo()).asDocument().append("Connection", link);
        restore(world, rail, base, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
        restore(world, mast, signal, ChunkStore.REGISTRY.getData().getComponentType("KineticRailPost"));
        for (long p : new long[]{rail, mast}) BlockEntities.markChanged(world, x(p), y(p), z(p));
    }

    static void reload(World world, long pos) {
        var rail = Rail.at(world, x(pos), y(pos), z(pos));
        var saved = Rail.CODEC.encode(rail.clone(), new ExtraInfo()).asDocument();
        restore(world, pos, saved, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
    }

    static void spaced(World world, long head, Direction travel, int length) {
        var first = Rail.at(world, x(head), y(head), z(head));
        if (first == null || !first.parked() || first.heading() != travel) throw new IllegalArgumentException("head");
        long key = Math.max(1, Math.abs(head));
        for (int i = 0; i < length; i++) {
            long pos = offset(head, -travel.dx * i, 0, -travel.dz * i);
            var rail = Rail.at(world, x(pos), y(pos), z(pos));
            var data = Rail.CODEC.encode(rail, new ExtraInfo()).asDocument();
            BsonDocument car;
            if (rail.occupied()) {
                if (!rail.parked() || rail.heading() != travel) throw new IllegalArgumentException("frame");
                car = data.getDocument("Wagon");
            } else {
                if (i == length - 1) throw new IllegalArgumentException("tail");
                car = new BsonDocument();
                car.put("Spacer", BsonBoolean.TRUE);
                car.put("Parked", BsonBoolean.TRUE);
                car.put("Entry", new BsonInt32(travel.opposite().ordinal()));
                car.put("Exit", new BsonInt32(travel.ordinal()));
                car.put("Line", new BsonInt32(first.wagonLine()));
                data.put("Wagon", car);
            }
            car.put("Coupling", new BsonInt64(i == 0 ? key : -key));
            car.put("TrainLength", new BsonInt32(length));
            car.put("TrainIndex", new BsonInt32(i));
            restore(world, pos, data, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
        }
    }

    private static <T extends Component<ChunkStore>> void restore(World world, long pos, BsonDocument data,
                                                                  ComponentType<ChunkStore, T> type) {
        var ref = BlockModule.getBlockEntity(world, x(pos), y(pos), z(pos));
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        ref.getStore().replaceComponent(ref, type, codec.decode(data, new ExtraInfo()));
    }
}
