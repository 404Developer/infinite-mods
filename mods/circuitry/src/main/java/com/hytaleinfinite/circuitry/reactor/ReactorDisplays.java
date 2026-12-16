package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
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
        var layer = layer(world, ports.x(), ports.y(), ports.z(), false);
        int index = ports.y() - ports.baseY();
        layer.mark(world, index == 0, index + 1 == ports.owner().layers());
    }

    void bench(World world, int x, int y, int z) {
        layer(world, x, y, z, true).mark(world, true, true);
    }

    private Layer layer(World world, int x, int y, int z, boolean bench) {
        long key = BlockPos.pack(x, y, z);
        var layer = layers.get(key);
        var front = bench ? Direction.SOUTH : Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        var mounts = bench ? BENCH : TIER;
        // Rebinding the storage ports does not move the housing or interrupt its current stroke.
        if (layer == null || layer.front != front || layer.mounts != mounts) {
            if (layer != null) layer.clear();
            layer = new Layer(bench ? x : x - front.dx, y, bench ? z : z - front.dz, front, mounts);
            layers.put(key, layer);
        }
        return layer;
    }

    /** Sample the links only after all machines have finished binding their ports for this tick. */
    void finish(World world) {
        var it = layers.values().iterator();
        while (it.hasNext()) {
            var layer = it.next();
            if (!layer.refresh(world)) {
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
        final List<Mount> mounts;
        final ReactorCoupling[] arms;
        long seen = Long.MIN_VALUE;
        boolean first = true;
        boolean bottom, top;

        Layer(int x, int y, int z, Direction front, List<Mount> mounts) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.front = front;
            this.mounts = mounts;
            arms = new ReactorCoupling[mounts.size()];
        }

        void mark(World world, boolean bottom, boolean top) {
            seen = world.getTick();
            this.bottom = bottom;
            this.top = top;
        }

        /** An isolated but still assembled upper ring has a housing to retract into. */
        boolean housed(World world) {
            boolean bench = mounts == BENCH;
            int bx = bench ? x : x + front.dx, bz = bench ? z : z + front.dz;
            var block = Blocks.withoutState(Blocks.type(world, bx, y, bz));
            if (block == null) return false;
            if (bench) return Reactors.RECLAIMER.equals(block.getId());
            return (Reactors.RING.equals(block.getId()) || Reactors.REACTOR.equals(block.getId()))
                && Assemblies.isReady(world, bx, y, bz);
        }

        boolean refresh(World world) {
            boolean live = seen == world.getTick();
            if (!live && !housed(world)) return false;
            boolean keep = live;
            int phase = Math.floorMod(seen + x + y + z, 3);
            for (int i = 0; i < arms.length; i++) {
                var arm = arms[i];
                // Spread the search over three ticks. Check deployed sockets on every tick.
                if (arm == null && (!live || !first && i % 3 != phase)) continue;
                var mount = mounts.get(i);
                var face = mount.face;
                int bx = x + mount.dx, bz = z + mount.dz;
                boolean external = (face != Direction.UP || top) && (face != Direction.DOWN || bottom);
                boolean attached = live && external && ReactorLinks.connected(world, bx, y, bz, face);
                if (arm == null || !arm.visible()) {
                    arms[i] = attached ? ReactorCoupling.attach(world, bx, y, bz, mount.orientation(front), mount.model) : null;
                } else {
                    if (!attached) {
                        // Only the mount needs to exist. The last cable can leave an empty neighbour section.
                        var host = Blocks.type(world, bx, y, bz);
                        if (host == null || Blocks.isClear(host)) {
                            remove(i);
                            continue;
                        }
                    }
                    if (!arm.tick(world, attached)) arms[i] = null;
                }
                keep |= arms[i] != null;
            }
            first = false;
            return keep;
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
