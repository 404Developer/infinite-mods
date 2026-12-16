package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.ReactorLinks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;

/** Connections are derived from live neighbours. The world save owns the machines and their lines only. */
public final class ReactorDisplays implements Resource<EntityStore> {
    private static final String MODEL = "Circuitry_Reactor_Port_";
    private static final String CAP = MODEL + "Cap";
    private static final List<Mount> TIER = layout(false);
    private static final List<Mount> BENCH = layout(true);
    private static ResourceType<EntityStore, ReactorDisplays> type;

    private final Long2ObjectOpenHashMap<Layer> layers = new Long2ObjectOpenHashMap<>();

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(ReactorDisplays.class, ReactorDisplays::new);
    }

    static ReactorDisplays of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    @Override public ReactorDisplays clone() { return new ReactorDisplays(); }

    /** Offsets are measured from the rod, so world directions are independent of each fitted core's yaw. */
    record Mount(int dx, int dz, Direction face, String model) {
        Direction orientation(Direction front) {
            // The bridge above the rod rides on guides across the local X axis of the crown.
            return CAP.equals(model) ? front : face;
        }
    }

    static List<Mount> layout(boolean bench) {
        var mounts = new ArrayList<Mount>();
        int radius = bench ? 0 : 1;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (Direction face : Direction.ALL) {
                    if (face.dy == 0 && dx * face.dx + dz * face.dz != radius) continue;
                    String model = switch (face) {
                        case UP -> !bench && dx == 0 && dz == 0 ? "Cap" : "Top";
                        case DOWN -> "Bottom";
                        default -> bench ? "Bench" : "Side";
                    };
                    mounts.add(new Mount(dx, dz, face, MODEL + model));
                }
            }
        }
        return List.copyOf(mounts);
    }

    void tier(World world, PrismPorts ports) {
        var layer = layer(world, ports.x(), ports.y(), ports.z(), ports, false);
        int index = ports.y() - ports.baseY();
        layer.refresh(world, index == 0, index + 1 == ports.owner().layers());
    }

    void bench(World world, int x, int y, int z, CellReclaimer station) {
        layer(world, x, y, z, station, true).refresh(world, true, true);
    }

    private Layer layer(World world, int x, int y, int z, Object owner, boolean bench) {
        long key = BlockPos.pack(x, y, z);
        var layer = layers.get(key);
        if (layer == null || layer.owner != owner) {
            if (layer != null) layer.clear();
            var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
            layer = new Layer(bench ? x : x - front.dx, y, bench ? z : z - front.dz, front, owner, bench ? BENCH : TIER);
            layers.put(key, layer);
        }
        return layer;
    }

    /** A missing host, interrupted assembly or orphaned upper layer has nothing left to retract into. */
    void finish(World world) {
        var it = layers.values().iterator();
        while (it.hasNext()) {
            var layer = it.next();
            if (layer.seen != world.getTick()) {
                layer.clear();
                it.remove();
            }
        }
    }

    boolean visible(World world, int x, int y, int z, Direction face) {
        var layer = layers.get(Blocks.base(world, x, y, z));
        if (layer == null) return false;
        for (int i = 0; i < layer.mounts.size(); i++) {
            var mount = layer.mounts.get(i);
            if (face == mount.face && x == layer.x + mount.dx && y == layer.y && z == layer.z + mount.dz) {
                var arm = layer.arms[i];
                return arm != null && arm.visible();
            }
        }
        return false;
    }

    private static final class Layer {
        final int x, y, z;
        final Direction front;
        final Object owner;
        final List<Mount> mounts;
        final ReactorCoupling[] arms;
        long seen = Long.MIN_VALUE;

        Layer(int x, int y, int z, Direction front, Object owner, List<Mount> mounts) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.front = front;
            this.owner = owner;
            this.mounts = mounts;
            arms = new ReactorCoupling[mounts.size()];
        }

        void refresh(World world, boolean bottom, boolean top) {
            boolean first = seen == Long.MIN_VALUE;
            seen = world.getTick();
            int phase = Math.floorMod(seen + x + y + z, 3);
            for (int i = 0; i < arms.length; i++) {
                var arm = arms[i];
                // Spread the search over three ticks. Check deployed sockets on every tick.
                if (arm == null && !first && i % 3 != phase) continue;
                var mount = mounts.get(i);
                var face = mount.face;
                if (face == Direction.UP && !top || face == Direction.DOWN && !bottom) {
                    remove(i);
                    continue;
                }
                int bx = x + mount.dx, bz = z + mount.dz;
                boolean attached = ReactorLinks.connected(world, bx, y, bz, face);
                if (arm == null || !arm.visible()) {
                    arms[i] = attached ? ReactorCoupling.attach(world, bx, y, bz, mount.orientation(front), mount.model) : null;
                } else if (!attached && Blocks.type(world, bx + face.dx, y + face.dy, bz + face.dz) == null) {
                    remove(i);
                } else if (!arm.tick(world, attached)) {
                    arms[i] = null;
                }
            }
        }

        void remove(int i) {
            if (arms[i] != null) {
                arms[i].remove();
                arms[i] = null;
            }
        }

        void clear() {
            for (int i = 0; i < arms.length; i++) remove(i);
        }
    }
}
