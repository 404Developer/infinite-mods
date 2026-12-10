package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * Plays the sounds kinetic blocks make while they turn. A block's type names its sound (its
 * {@link KineticBlock#sound()}); while the block turns, the sound plays at it again every
 * {@link #PERIOD_NANOS}, higher and a little louder the faster it turns. Each player hears the
 * {@link #PER_PLAYER} turning blocks with a sound nearest them, out to {@link #RANGE} blocks: a big
 * machine sounds like a machine, not like a hundred of them.
 */
public final class KineticSounds {
    /**
     * How often a turning block plays its sound again, in nanoseconds. A turning sound lasts a
     * little longer and fades in and out, so one runs into the next (tools/sound makes them 1.6
     * seconds long, fading over 0.2).
     */
    public static final long PERIOD_NANOS = 1_400_000_000L;
    /** How far from a player a turning block is heard, in blocks. */
    public static final double RANGE = 16;
    /** How many turning blocks each player hears at once: the nearest. */
    public static final int PER_PLAYER = 4;
    /** Ticks between looks at what's turning near each player. */
    private static final int EVERY_TICKS = 4;
    /** How long a block's last play is remembered, in nanoseconds. */
    private static final long FORGET_NANOS = 10_000_000_000L;

    private static final Map<World, KineticSounds> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final World world;
    /** When each block last played its sound, on {@link System#nanoTime}. */
    private final Long2LongOpenHashMap playedAt = new Long2LongOpenHashMap();
    private int ticks;
    private long plays;

    private KineticSounds(World world) {
        this.world = world;
    }

    @Nonnull
    public static KineticSounds of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, KineticSounds::new);
    }

    /**
     * A turning block a listener hears.
     *
     * @param pos the block, packed (see {@link BlockPos})
     * @param sound the sound event it plays
     * @param pitch how high it plays: 1 as made
     * @param volume how loud it plays: 1 as made
     */
    public record Heard(long pos, String sound, float pitch, float volume) {}

    /** How many turning sounds have been played in this world so far: for tests. */
    public long playCount() {
        return plays;
    }

    /** Once a world tick, on the world's thread. */
    void tick() {
        if (++ticks % EVERY_TICKS != 0) {
            return;
        }
        long now = System.nanoTime();
        if (ticks % (EVERY_TICKS * 50) == 0) {
            playedAt.long2LongEntrySet().removeIf(e -> now - e.getLongValue() > FORGET_NANOS);
        }
        Collection<PlayerRef> players = world.getPlayerRefs();
        if (players.isEmpty()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (PlayerRef player : players) {
            Transform transform = player.getTransform();
            if (transform == null || transform.getPosition() == null) {
                continue;
            }
            Vector3d at = transform.getPosition();
            for (Heard heard : heard(at.x, at.y + 1.5, at.z)) {
                if (playedAt.containsKey(heard.pos()) && now - playedAt.get(heard.pos()) < PERIOD_NANOS) {
                    continue;
                }
                int index = SoundEvent.getAssetMap().getIndexOrDefault(heard.sound(), -1);
                if (index < 0) {
                    continue;
                }
                long pos = heard.pos();
                SoundUtil.playSoundEvent3d(index, SoundCategory.SFX,
                    BlockPos.x(pos) + 0.5, BlockPos.y(pos) + 0.5, BlockPos.z(pos) + 0.5,
                    heard.volume(), heard.pitch(), store);
                playedAt.put(pos, now);
                plays++;
            }
        }
    }

    /**
     * The turning blocks with a sound that a listener at ({@code x}, {@code y}, {@code z}) hears:
     * the {@link #PER_PLAYER} nearest within {@link #RANGE}, nearest first. On the world's thread.
     */
    @Nonnull
    public List<Heard> heard(double x, double y, double z) {
        KineticNetworks networks = KineticNetworks.of(world);
        LongArrayList near = new LongArrayList();
        ArrayList<double[]> distances = new ArrayList<>();
        double range2 = RANGE * RANGE;
        networks.forEachNode((pos, node) -> {
            if (!node.isTurning()) {
                return;
            }
            double dx = BlockPos.x(pos) + 0.5 - x;
            double dy = BlockPos.y(pos) + 0.5 - y;
            double dz = BlockPos.z(pos) + 0.5 - z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 <= range2) {
                distances.add(new double[] {d2, near.size()});
                near.add(pos);
            }
        });
        distances.sort((a, b) -> Double.compare(a[0], b[0]));
        List<Heard> heard = new ArrayList<>(PER_PLAYER);
        for (double[] entry : distances) {
            long pos = near.getLong((int) entry[1]);
            KineticBlock block = KineticBlock.of(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
            KineticNetworks.Node node = networks.node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (block == null || block.sound() == null || node == null) {
                continue;
            }
            float rpm = Math.abs(node.speed());
            heard.add(new Heard(pos, block.sound(), pitch(rpm) * block.soundPitch(), volume(rpm)));
            if (heard.size() == PER_PLAYER) {
                break;
            }
        }
        return heard;
    }

    /**
     * How high a block's sound plays at {@code rpm}: as made at 64 RPM, half an octave lower at 16
     * or less and half an octave higher at 256, a quarter of an octave for each doubling between.
     */
    public static float pitch(float rpm) {
        if (rpm <= 0) {
            return 1;
        }
        double octaves = Math.log(rpm / 64.0) / Math.log(2) / 4;
        return (float) Math.max(Math.pow(2, -0.5), Math.min(Math.pow(2, 0.5), Math.pow(2, octaves)));
    }

    /** How loud a block's sound plays at {@code rpm}: 0.7 at 8 RPM or less, rising to 1 at 256. */
    public static float volume(float rpm) {
        if (rpm <= 8) {
            return 0.7f;
        }
        double up = Math.log(rpm / 8.0) / Math.log(2) / 5;
        return (float) (0.7 + 0.3 * Math.min(1, up));
    }
}
