package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.joml.Vector3d;

/** A telescoping, three-cell panel. Touching drives share their input on all six faces. */
public final class HangarDoors implements Component<ChunkStore> {
    public static final String ID = "Circuitry_Hangar_Door";
    private static ComponentType<ChunkStore, HangarDoors> type;

    @Override public HangarDoors clone() { return new HangarDoors(); }

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(HangarDoors.class, "CircuitryHangar",
            BuilderCodec.builder(HangarDoors.class, HangarDoors::new).build());
        SignalInputs.register(ID);
        Inspector.register((world, x, y, z, lines) -> {
            var base = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (base == null || !ID.equals(base.getId())) return;
            lines.add("Hangar door · " + (open(world, BlockPos.pack(x, y, z)) ? "Open" : "Closed"));
            lines.add("Signal any connected drive to retract all panels");
        });
    }

    public static void start(JavaPlugin plugin) {
        var doors = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(doors);
        WorldTicks.register(world -> {
            if (world.getTick() % Math.max(1, world.getTps() / 10) != 0) return;
            long[] all = doors.positions(world);
            if (all.length == 0) return;
            var unvisited = new LongOpenHashSet(all);
            for (long anchor : all) {
                if (!unvisited.remove(anchor)) continue;
                var group = new LongArrayList();
                group.add(anchor);
                boolean powered = false;
                for (int i = 0; i < group.size(); i++) {
                    long p = group.getLong(i);
                    powered |= SignalInputs.level(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) > 0;
                    for (Direction face : Direction.ALL) {
                        long other = BlockPos.offset(p, face);
                        if (unvisited.remove(other)) group.add(other);
                    }
                }
                move(world, group, powered);
            }
        });
    }

    /** Mount on a floor or ceiling by looking along the doorway's normal.
     * On a wall, aim steeply for a horizontal hatch, or straight for a sideways door. */
    public static RotationTuple rotation(Direction support, double x, double y, double z) {
        if (support.dy != 0) return IndustrialLights.rotation(support, x, z);
        if (Math.abs(y) > Math.max(Math.abs(x), Math.abs(z))) return ModulePlacement.rotation(support);
        for (var pose : RotationTuple.VALUES)
            if (Direction.of(Blocks.rotate(pose, 0, 1, 0)) == support.opposite()
                    && Blocks.rotate(pose, 1, 0, 0).y == 1) return pose;
        return ModulePlacement.rotation(support);
    }

    private static boolean open(World world, long p) {
        return "Open".equals(Blocks.state(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
    }

    private static boolean clear(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.section(world, x, y, z);
        if (section == null) return false;
        var pose = section.getRotation(x, y, z);
        var step = Blocks.rotate(pose, 0, 1, 0);
        for (int i = 1; i <= 2; i++)
            if (Blocks.origin(world, x + i*step.x, y + i*step.y, z + i*step.z) != pos) return false;
        var normal = Blocks.rotate(pose, 0, 0, 1);
        var centre = new Vector3d(x + .5 + step.x, y + .5 + step.y, z + .5 + step.z);
        var half = new Vector3d(.5 + Math.abs(step.x) - .3 * Math.abs(normal.x),
            .5 + Math.abs(step.y) - .3 * Math.abs(normal.y), .5 + Math.abs(step.z) - .3 * Math.abs(normal.z));
        return Creatures.touching(world, new Vector3d(centre).sub(half), centre.add(half)).isEmpty();
    }

    private static void move(World world, LongArrayList group, boolean powered) {
        var changed = new LongArrayList();
        String next = powered ? "Open" : "Closed";
        for (long p : group) {
            if (open(world, p) == powered) continue;
            if (!powered && !clear(world, p)) return;
            var block = Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            if (block == null || !ID.equals(Blocks.withoutState(block).getId()) || block.getBlockForState(next) == null) return;
            changed.add(p);
        }
        if (changed.isEmpty()) return;
        for (long p : changed) Blocks.setState(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), next);
        int audio = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Door_Tall", -1);
        long p = changed.getLong(0);
        if (audio >= 0) SoundUtil.playSoundEvent3d(audio, SoundCategory.SFX, BlockPos.x(p) + .5,
            BlockPos.y(p) + .5, BlockPos.z(p) + .5, world.getEntityStore().getStore());
    }
}
