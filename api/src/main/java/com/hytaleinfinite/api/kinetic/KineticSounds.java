package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.component.Ref;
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
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Plays the sounds kinetic blocks make while they turn. A block's type names its sound
 * ({@link KineticBlock#sound()}); while the block turns, the sound plays at it over and over, a new
 * one every {@link KineticBlock#soundEvery()} seconds, higher as its type says (see
 * {@link KineticBlock.SoundBySpeed}) and a little louder the faster it turns.
 *
 * <p>Each player hears each sound once, however many blocks near them make it: at the nearest, a
 * little louder the more there are, out to {@link #RANGE} blocks and up to {@link #PER_PLAYER}
 * sounds, the nearest. A big machine sounds like a machine, not like a hundred of them. A block
 * that stops is quiet from what would have been its next play, as its last one fades out.
 *
 * <p>A machine can keep quiet while it only turns, and sound only at its work: its type says so
 * ({@link KineticBlock.SoundWhen#WORKING}), and its mod calls {@link #working} each tick it works.
 */
public final class KineticSounds {
    /** How far from a player a turning block is heard, in blocks. */
    public static final double RANGE = 16;
    /** How many different sounds each player hears at once: the nearest. */
    public static final int PER_PLAYER = 5;
    /**
     * The speeds, in RPM, that a block's four sounds are made for when its type has
     * {@link KineticBlock.SoundBySpeed#BANDS}: each plays from its own speed, as made, up to the
     * next one's, higher the faster; the first below its speed too, the last above.
     */
    public static final List<Float> BAND_RPM = List.of(16f, 32f, 64f, 128f);
    /** Ticks between looks at what's turning near each player. */
    private static final int LOOK_EVERY_TICKS = 4;
    /** How many turning blocks with a sound near a player are counted, nearest first. */
    private static final int COUNTED = 64;
    /** A sound that plays as soon as it's heard. */
    private static final long NOT_DUE = Long.MIN_VALUE;
    /** How many ticks a machine counts as at work after its mod last said so. */
    private static final int WORKING_TICKS = 3;

    private static final Map<World, KineticSounds> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final World world;
    /** What each player in the world hears, by their id. */
    private final Map<UUID, Listener> listeners = new HashMap<>();
    /** The machines at work, packed (see {@link BlockPos}), and the tick each last said so. */
    private final Long2LongOpenHashMap working = new Long2LongOpenHashMap();
    private long ticks;
    private long plays;

    private KineticSounds(World world) {
        this.world = world;
    }

    @Nonnull
    public static KineticSounds of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, KineticSounds::new);
    }

    /**
     * A sound a listener hears.
     *
     * @param pos the nearest block making it, where it plays, packed (see {@link BlockPos})
     * @param sound the sound event
     * @param pitch how high it plays: 1 as made
     * @param volume how loud it plays: 1 as made
     * @param count how many blocks near the listener make it
     * @param everyNanos how long from one play to the next, in nanoseconds
     * @param when when the nearest block makes it
     */
    public record Heard(long pos, String sound, float pitch, float volume, int count, long everyNanos, KineticBlock.SoundWhen when) {}

    /**
     * Says that the machine here is at work, so that it sounds if its type sounds only then. Call it
     * every tick it works, on the world's thread.
     */
    public void working(int x, int y, int z) {
        working.put(BlockPos.pack(x, y, z), ticks);
    }

    /** Whether a block that sounds at these times does at the moment: turning, and at work if it must be. */
    private boolean isSounding(long pos, KineticBlock.SoundWhen when) {
        KineticNetworks.Node node = KineticNetworks.of(world).node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return node != null && node.isTurning() && (when != KineticBlock.SoundWhen.WORKING || working.containsKey(pos));
    }

    /** How many turning sounds have been played in this world so far: for tests. */
    public long playCount() {
        return plays;
    }

    /** Once a world tick, on the world's thread. */
    void tick() {
        ticks++;
        if (!working.isEmpty()) {
            working.values().removeIf((long at) -> ticks - at > WORKING_TICKS);
        }
        Collection<PlayerRef> players = world.getPlayerRefs();
        if (players.isEmpty()) {
            listeners.clear();
            return;
        }
        long now = System.nanoTime();
        Store<EntityStore> store = world.getEntityStore().getStore();
        Set<UUID> present = new HashSet<>();
        for (PlayerRef player : players) {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            present.add(player.getUuid());
            Listener listener = listeners.computeIfAbsent(player.getUuid(), id -> new Listener());
            if (ticks - listener.lookedAt >= LOOK_EVERY_TICKS) {
                look(player, listener);
            }
            for (Heard heard : listener.heard) {
                long due = listener.due.getLong(heard.sound());
                if (due != NOT_DUE && now - due < 0) {
                    continue;
                }
                long pos = heard.pos();
                int x = BlockPos.x(pos);
                int y = BlockPos.y(pos);
                int z = BlockPos.z(pos);
                if (!isSounding(pos, heard.when())) {
                    // It's stopped since the last look: quiet, and a fresh look next tick.
                    listener.lookedAt = ticks - LOOK_EVERY_TICKS;
                    continue;
                }
                int index = SoundEvent.getAssetMap().getIndexOrDefault(heard.sound(), -1);
                if (index < 0) {
                    continue;
                }
                SoundUtil.playSoundEvent3dToPlayer(ref, index, SoundCategory.SFX, x + 0.5, y + 0.5, z + 0.5,
                    heard.volume(), heard.pitch(), store);
                plays++;
                // Played a tick late, the next comes no later for it; just begun, it counts from now.
                boolean inStep = due != NOT_DUE && now - due < heard.everyNanos();
                listener.due.put(heard.sound(), (inStep ? due : now) + heard.everyNanos());
            }
        }
        listeners.keySet().retainAll(present);
    }

    /** Looks again at what a player hears. */
    private void look(PlayerRef player, Listener listener) {
        listener.lookedAt = ticks;
        Transform transform = player.getTransform();
        Vector3d at = transform == null ? null : transform.getPosition();
        listener.heard = at == null ? List.of() : heard(at.x, at.y + 1.5, at.z);
        // A sound that's gone quiet plays at once when it's heard again.
        Set<String> sounds = new HashSet<>();
        for (Heard heard : listener.heard) {
            sounds.add(heard.sound());
        }
        listener.due.keySet().removeIf(sound -> !sounds.contains(sound));
    }

    /**
     * The sounds a listener at ({@code x}, {@code y}, {@code z}) hears, nearest first: each once,
     * at the nearest block within {@link #RANGE} making it, up to {@link #PER_PLAYER}.
     * On the world's thread.
     */
    @Nonnull
    public List<Heard> heard(double x, double y, double z) {
        KineticNetworks networks = KineticNetworks.of(world);
        List<Near> near = new ArrayList<>();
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
                near.add(new Near(pos, Math.abs(node.speed()), d2));
            }
        });
        near.sort(Comparator.comparingDouble(Near::distance2));
        Map<String, Group> groups = new LinkedHashMap<>();
        int counted = 0;
        for (Near block : near) {
            if (counted == COUNTED) {
                break;
            }
            long pos = block.pos();
            KineticBlock type = KineticBlock.of(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
            String sound = type == null ? null : sound(type, block.rpm());
            if (sound == null || type.soundWhen() == KineticBlock.SoundWhen.WORKING && !working.containsKey(pos)) {
                continue;
            }
            counted++;
            Group group = groups.get(sound);
            if (group != null) {
                group.count++;
            } else if (groups.size() < PER_PLAYER) {
                groups.put(sound, new Group(block, type));
            }
        }
        List<Heard> heard = new ArrayList<>(groups.size());
        for (Map.Entry<String, Group> entry : groups.entrySet()) {
            Group group = entry.getValue();
            float rpm = group.nearest.rpm();
            float pitch = pitch(group.type, rpm);
            float volume = Math.min(1f, volume(rpm) * crowd(group.count));
            heard.add(new Heard(group.nearest.pos(), entry.getKey(), pitch, volume, group.count, everyNanos(group.type, pitch), group.type.soundWhen()));
        }
        return heard;
    }

    /**
     * The sound event a block plays turning at {@code rpm}: its type's, or with Bands, the one for
     * its speed. Null if it's quiet.
     */
    @Nullable
    public static String sound(@Nonnull KineticBlock type, float rpm) {
        String sound = type.sound();
        if (sound == null || type.soundBySpeed() != KineticBlock.SoundBySpeed.BANDS) {
            return sound;
        }
        return sound + "_" + (band(rpm) + 1);
    }

    /** Which of a block's four sounds plays at {@code rpm} when its type has Bands: 0 to 3. */
    public static int band(float rpm) {
        int band = 0;
        while (band + 1 < BAND_RPM.size() && rpm >= BAND_RPM.get(band + 1)) {
            band++;
        }
        return band;
    }

    /** How high a block's sound plays turning at {@code rpm}: 1 as made. */
    public static float pitch(@Nonnull KineticBlock type, float rpm) {
        float pitch = switch (type.soundBySpeed()) {
            case PITCH -> pitch(rpm);
            case BANDS -> pitch(rpm) / pitch(BAND_RPM.get(band(rpm)));
            case FIXED -> 1;
        };
        return pitch * type.soundPitch();
    }

    /**
     * How long from one play of a block's sound to the next, in nanoseconds, played at
     * {@code pitch}: its type's {@link KineticBlock#soundEvery()}, and sooner if it plays higher,
     * as it's that much shorter, so that one still runs into the next.
     */
    public static long everyNanos(@Nonnull KineticBlock type, float pitch) {
        return (long) (type.soundEvery() * 1.0e9 / Math.max(1f, pitch));
    }

    /**
     * How high a sound pitched by speed plays at {@code rpm}: as made at 64 RPM, half an octave
     * lower at 16 or less and half an octave higher at 256, a quarter of an octave for each
     * doubling between.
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

    /**
     * How much louder a sound plays for {@code count} blocks making it than for one: a tenth more
     * each time their number doubles (never past as loud as made: see {@link #heard}).
     */
    public static float crowd(int count) {
        return (float) (1 + 0.1 * Math.log(Math.max(1, count)) / Math.log(2));
    }

    /** A turning block near a listener. */
    private record Near(long pos, float rpm, double distance2) {}

    /** The blocks near a listener making one sound. */
    private static final class Group {
        private final Near nearest;
        private final KineticBlock type;
        private int count = 1;

        private Group(Near nearest, KineticBlock type) {
            this.nearest = nearest;
            this.type = type;
        }
    }

    /** What one player hears, and when each sound plays next for them. */
    private static final class Listener {
        private List<Heard> heard = List.of();
        private long lookedAt = Long.MIN_VALUE / 2;
        /** When each sound heard plays next, on {@link System#nanoTime}. */
        private final Object2LongOpenHashMap<String> due = new Object2LongOpenHashMap<>();

        private Listener() {
            due.defaultReturnValue(NOT_DUE);
        }
    }
}
