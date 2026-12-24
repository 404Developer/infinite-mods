package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** The live route is rebuilt from loaded components. Keep both ends of a known shaft reserved
 * when one section sleeps, including a stroke before the first route tick after restart. */
final class LiftSites implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore, LiftSites> type;
    private static final BuilderCodec<LiftSites> CODEC = BuilderCodec.builder(LiftSites.class, LiftSites::new)
        .documentation("Known lift sites, including sleeping sections. This index never loads a section.")
        .append(new KeyedCodec<>("Pulleys", Codec.LONG_ARRAY),
            (s, values) -> s.pulleys = new LongOpenHashSet(values), s -> s.pulleys.toLongArray())
            .documentation("Locations of winding drums.").add()
        .append(new KeyedCodec<>("Panels", Codec.LONG_ARRAY),
            (s, values) -> s.panels = new LongOpenHashSet(values), s -> s.panels.toLongArray())
            .documentation("Locations of cabin and landing parts.").add()
        .build();

    private LongOpenHashSet pulleys = new LongOpenHashSet();
    private LongOpenHashSet panels = new LongOpenHashSet();

    @Override public LiftSites clone() {
        var copy = new LiftSites();
        copy.pulleys = pulleys.clone();
        copy.panels = panels.clone();
        return copy;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(LiftSites.class, "KineticLiftSites", CODEC);
        for (String item : List.of(PLATFORM, CONTROLS, CONTACT, GATE, INDICATOR)) {
            new IdleStock<>(ElevatorStop.type) {
                @Override public boolean clear(World world, long pos) { return free(world, pos, item); }
                @Override protected boolean idle(World world, long pos, ElevatorStop panel) {
                    return loose(world, pos);
                }
            }.register(item);
        }
    }

    // A sleeping endpoint can be any of the supported landing pieces. Never use an unloaded
    // component or the absence of a live cable render as evidence of an empty shaft.
    private static boolean reaches(long pulley, long panel, String item) {
        int dx = Math.abs(BlockPos.x(panel) - BlockPos.x(pulley));
        int dz = Math.abs(BlockPos.z(panel) - BlockPos.z(pulley));
        int dy = BlockPos.y(pulley) - BlockPos.y(panel);
        int range = KineticSettings.current().elevatorRange();
        if (dx == 0 && dz == 0)
            return (item.isEmpty() || CONTROLS.equals(item)) && dy >= 4 && dy <= range + 1;
        if (dx != 0 && dz != 0 || Math.max(dx, dz) > CabinCells.RADIUS + 1
                || PLATFORM.equals(item) || CONTROLS.equals(item)) return false;
        // Gate pairs resolve from their sill. An indicator resolves from the contact beneath.
        return dy >= (CONTACT.equals(item) ? 3 : 2) && dy <= range;
    }

    private static boolean near(long pulley, long panel) {
        return Math.abs(BlockPos.x(pulley) - BlockPos.x(panel)) <= 2
            && Math.abs(BlockPos.z(pulley) - BlockPos.z(panel)) <= 2;
    }

    private boolean cabin(World world, long pulley) {
        for (var it = panels.iterator(); it.hasNext();) {
            long panel = it.nextLong();
            if (reaches(pulley, panel, CONTROLS)) {
                var name = id(world, panel);
                if (name.isEmpty() || CONTROLS.equals(name)) return true;
            }
        }
        return false;
    }

    static boolean free(World world, long pos, String item) {
        var sites = world.getChunkStore().getStore().getResource(type);
        if (PULLEY.equals(item)) {
            for (var it = sites.panels.iterator(); it.hasNext();) {
                long panel = it.nextLong();
                // Landing reach beyond two requires controls directly below this candidate.
                // Those controls already make this pulley ineligible in their own right.
                if (near(pos, panel) && reaches(pos, panel, "") && reaches(pos, panel, id(world, panel))) return false;
            }
            // An additional winding drum can become an assistant above a wide moving floor.
            for (var it = sites.pulleys.iterator(); it.hasNext();) {
                long other = it.nextLong();
                if (other != pos && BlockPos.y(other) == BlockPos.y(pos)
                        && Math.abs(BlockPos.x(pos) - BlockPos.x(other)) <= CabinCells.RADIUS
                        && Math.abs(BlockPos.z(pos) - BlockPos.z(other)) <= CabinCells.RADIUS
                        && sites.cabin(world, other)) return false;
            }
        } else {
            for (var it = sites.pulleys.iterator(); it.hasNext();) {
                long pulley = it.nextLong();
                if (!reaches(pulley, pos, item)) continue;
                if (near(pulley, pos) || sites.cabin(world, pulley)) return false;
            }
        }
        return true;
    }

    abstract static class Tracker extends BlockTracker {
        private final boolean pulley;

        Tracker(boolean pulley) {
            super(pulley ? Elevator.type : ElevatorStop.type);
            this.pulley = pulley;
        }

        private void update(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer, boolean add) {
            var point = BlockEntities.position(ref, buffer);
            if (point == null) return;
            long pos = BlockPos.pack(point.x, point.y, point.z);
            var sites = buffer.getResource(type);
            var index = pulley ? sites.pulleys : sites.panels;
            if (add) index.add(pos);
            else index.remove(pos);
        }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            super.onEntityAdded(ref, reason, store, buffer);
            update(ref, buffer, true);
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            super.onEntityRemove(ref, reason, store, buffer);
            if (reason == RemoveReason.REMOVE) update(ref, buffer, false);
        }
    }
}
