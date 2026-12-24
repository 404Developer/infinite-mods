package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Sample all devices after the signal step, then resolve competing outputs in position order. */
public final class Controls {
    public static final String DOOR = "Signals_Automatic_Door";
    public static final String GATE = "Signals_Automatic_Gate";
    public static final String DISPENSER = "Signals_Utility_Dispenser";
    public static final String PAD = "Signals_Target_Pad";

    private Controls() {}

    static void setup(JavaPlugin plugin) {
        TargetContacts.setup(plugin);
        ControlDevice.type = plugin.getChunkStoreRegistry().registerComponent(
            ControlDevice.class, "InfiniteSignalControl", ControlDevice.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("Signals_Control", ControlInteraction.class, ControlInteraction.CODEC);
        WrenchInteraction.register(ControlInteraction::wrench);
        Inspector.register(ControlInteraction::inspect);
        ItemLookup.registerProvider(Dispenser::port);
        BlockMotion.registerStorage(DISPENSER, 9, new Dispenser.Carriage());
        SignalInputs.register(DOOR);
        SignalInputs.register(GATE);
        SignalInputs.register(DISPENSER, Dispenser::input);
        SignalOutputs.register(PAD, (world, x, y, z) -> {
            var pad = at(world, pack(x, y, z));
            return new SignalOutputs.Output(pad == null ? 0 : ControlTarget.sample(world, pack(x, y, z), pad), null);
        });
        for (String id : List.of(DOOR, GATE, DISPENSER, PAD)) {
            SignalReadings.register(id, Controls::read);
        }
    }

    static java.util.function.Consumer<World> systems(JavaPlugin plugin) {
        TargetContacts.start(plugin);
        var tracker = new BlockTracker(ControlDevice.type) {
            @Override
            public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                    @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
                super.onEntityRemove(ref, reason, store, buffer);
                var block = BlockEntities.position(ref, buffer);
                if (block != null) {
                    BlockFrames.of(buffer.getExternalData().getWorld()).letGo(block.x, block.y, block.z);
                }
            }
        };
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(tracker);
        registry.registerSystem(new ScatterOnBreak<>(ControlDevice.type, ControlDevice::contents) {});
        return world -> tick(world, tracker.positions(world));
    }

    static boolean awake(World world, long pos) {
        var ref = Blocks.sectionRef(world, x(pos), y(pos), z(pos));
        return ref != null && ref.getStore().getComponent(ref, ChunkStore.REGISTRY.getNonTickingComponentType()) == null;
    }

    static String id(World world, long pos) {
        var base = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return base == null ? "" : base.getId();
    }

    static Direction front(World world, long pos) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x(pos), y(pos), z(pos)), 0, 0, 1));
    }

    @Nullable
    public static ControlDevice at(World world, long pos) {
        return awake(world, pos) ? BlockEntities.get(ControlDevice.type, world, x(pos), y(pos), z(pos)) : null;
    }

    static void save(World world, long pos) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
    }

    static void show(World world, long pos, String state) {
        Blocks.setState(world, x(pos), y(pos), z(pos), state);
    }

    static void sound(World world, long pos, String name) {
        LeverInteraction.sound(world, x(pos), y(pos), z(pos), name);
    }

    static double countdown(double seconds, double dt) {
        return seconds <= dt + 1e-8 ? 0 : seconds - dt;
    }

    /** A point relative to the block centre and its outward surface normal, both in world axes. */
    public static int contactScore(Direction front, Vector3d point, Vector3d normal) {
        return ControlTarget.contactScore(front, point, normal);
    }

    /** Some contacts record the body's centre at impact. Keep both coordinates along the face. */
    public static int contactScore(Direction front, Vector3d point, Vector3d normal, double reach) {
        double depth = point.x * front.dx + point.z * front.dz;
        if (depth > ControlTarget.FACE && depth <= reach + TargetSurface.EPS) {
            double adjustment = ControlTarget.FACE - depth;
            point = new Vector3d(point).add(front.dx * adjustment, 0, front.dz * adjustment);
        }
        return contactScore(front, point, normal);
    }

    private static void tick(World world, long[] positions) {
        Arrays.sort(positions);
        TargetContacts.resolve(world, positions);
        if (positions.length == 0) {
            return;
        }
        double dt = 1.0 / Math.max(1, world.getTps());
        var gates = new LinkedHashMap<Long, SignalGate>();
        var pulses = new ArrayList<Dispenser.Pulse>();
        for (long pos : positions) {
            var device = at(world, pos);
            if (device == null) {
                continue;
            }
            String id = id(world, pos);
            switch (id) {
                case DOOR, GATE -> {
                    if (GATE.equals(id) || awake(world, offset(pos, Direction.UP))) {
                        gates.put(pos, new SignalGate(pos, device, front(world, pos), DOOR.equals(id)));
                    }
                }
                case DISPENSER -> Dispenser.prepare(world, pos, device, dt, pulses);
                case PAD -> {
                    if (device.target == null) {
                        device.target = new ControlTarget();
                    }
                    device.target.tick(world, pos, device);
                }
            }
        }
        SignalGate.advance(world, gates, dt);
        for (var pulse : pulses) {
            pulse.perform(world);
        }
    }

    @Nullable
    private static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        long pos = pack(x, y, z);
        var d = at(world, pos);
        if (d == null) {
            return null;
        }
        String name = id(world, pos);
        if (kind == SignalReadings.Kind.ITEMS && DISPENSER.equals(name)) {
            var a = SignalReadings.inventory(d.supply());
            var b = SignalReadings.inventory(d.returns());
            return new SignalReadings.Reading(kind, a.amount() + b.amount(), a.capacity() + b.capacity());
        }
        if (kind != SignalReadings.Kind.ACTIVITY) {
            return null;
        }
        double level = switch (name) {
            case DOOR, GATE -> d.travel;
            case PAD -> d.strength / 15.0;
            default -> d.remaining > 0 ? 1 : 0;
        };
        return new SignalReadings.Reading(kind, level, 1);
    }
}
