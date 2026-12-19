package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongList;
import javax.annotation.Nullable;

/** The last physical inputs of drives that cross a section boundary. A live neighbor must
 * still reach each recorded member through the normal connection rules. No chunk tickets. */
final class DriveArchive implements Resource<ChunkStore> {
    static final class Member {
        static final BuilderCodec<Member> CODEC = BuilderCodec.builder(Member.class, Member::new)
            .append(new KeyedCodec<>("At", Codec.LONG), (m, v) -> m.at = v, m -> m.at).add()
            .append(new KeyedCodec<>("Block", Codec.STRING), (m, v) -> m.block = v, m -> m.block).add()
            .append(new KeyedCodec<>("Rotation", Codec.INTEGER), (m, v) -> m.rotation = v, m -> m.rotation).add()
            .append(new KeyedCodec<>("Source", Codec.FLOAT), (m, v) -> m.speed = v, m -> m.speed).add()
            .append(new KeyedCodec<>("Factor", Codec.FLOAT), (m, v) -> m.factor = v, m -> m.factor).add()
            .append(new KeyedCodec<>("Control", Codec.INT_ARRAY), Member::control, Member::control).add()
            .append(new KeyedCodec<>("Chain", Codec.INT_ARRAY), Member::chain, Member::chain).add()
            .append(new KeyedCodec<>("Peers", Codec.LONG_ARRAY), (m, v) -> m.peers = v, m -> m.peers).add()
            .append(new KeyedCodec<>("Corner", Codec.BOOLEAN), (m, v) -> m.corner = v, m -> m.corner).add()
            .build();

        long at;
        String block;
        int rotation;
        float speed;
        float factor = 1;
        KineticControl control = KineticControl.OFF;
        KineticChain.Drive chain;
        long[] peers;
        boolean corner;

        Member() {}

        Member(long at, KineticNetworks.Part part) {
            this.at = at;
            block = part.asset();
            rotation = part.rotation().index();
            speed = part.speed();
            factor = part.factor();
            control = part.control();
            chain = part.chain();
            var links = part.spans();
            if (!links.peers().isEmpty()) peers = links.peers().toLongArray();
            corner = links.corner();
        }

        private void control(int[] v) {
            if (v.length == 2 && Math.abs((long) v[0]) <= 1024) control = new KineticControl(v[0], v[1] != 0);
        }

        private int[] control() {
            return control.equals(KineticControl.OFF) ? null : new int[]{control.setting(), control.frontInput() ? 1 : 0};
        }

        private void chain(int[] v) {
            if (v.length == 3 && v[0] >= -1 && v[0] <= 2 && v[1] >= 16 && v[1] <= 32)
                chain = new KineticChain.Drive(v[0], v[1], v[2] != 0);
        }

        private int[] chain() {
            return chain == null ? null : new int[]{chain.axis(), chain.teeth(), chain.across() ? 1 : 0};
        }

        KineticSpans.Links links() {
            return peers == null ? KineticSpans.Links.NONE : new KineticSpans.Links(LongList.of(peers), corner);
        }

        boolean valid() {
            return block != null && !block.isBlank() && rotation >= 0 && rotation < RotationTuple.VALUES.length
                && Float.isFinite(speed) && Float.isFinite(factor) && factor >= 0 && factor <= 2;
        }
    }

    private static final BuilderCodec<DriveArchive> CODEC = BuilderCodec.builder(DriveArchive.class, DriveArchive::new)
        .append(new KeyedCodec<>("Members", new ArrayCodec<>(Member.CODEC, Member[]::new)),
            DriveArchive::restore, archive -> archive.parts.values().toArray(Member[]::new)).add()
        .build();

    private static ResourceType<ChunkStore, DriveArchive> type;
    private final Long2ObjectOpenHashMap<Member> parts = new Long2ObjectOpenHashMap<>();

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(DriveArchive.class, "InfiniteDrives", CODEC);
    }

    static DriveArchive of(World world) {
        return world.getChunkStore().getStore().getResource(type);
    }

    private void restore(Member[] saved) {
        for (var part : saved) if (part != null && part.valid()) parts.put(part.at, part);
    }

    @Nullable Member get(long pos) { return parts.get(pos); }

    void forget(long pos) { parts.remove(pos); }

    void remember(long pos, KineticNetworks.Part part) {
        parts.put(pos, new Member(pos, part));
    }

    static boolean crossesSections(LongList order) {
        if (order.size() < 2) return false;
        long start = order.getLong(0);
        int x = ChunkUtil.chunkCoordinate(BlockPos.x(start)), y = ChunkUtil.chunkCoordinate(BlockPos.y(start));
        int z = ChunkUtil.chunkCoordinate(BlockPos.z(start));
        for (int i = 1; i < order.size(); i++) {
            long pos = order.getLong(i);
            if (ChunkUtil.chunkCoordinate(BlockPos.x(pos)) != x || ChunkUtil.chunkCoordinate(BlockPos.y(pos)) != y
                    || ChunkUtil.chunkCoordinate(BlockPos.z(pos)) != z) return true;
        }
        return false;
    }

    @Override public DriveArchive clone() {
        var copy = new DriveArchive();
        // The map replaces snapshots in full. There are no writes to decoded members.
        copy.parts.putAll(parts);
        return copy;
    }
}
