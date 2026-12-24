package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import com.hytaleinfinite.circuitry.ui.FissionPage;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

public final class FissionPlants {
    private static ComponentType<ChunkStore, FissionReactor> panels;
    private static ComponentType<ChunkStore, FissionPort> ports;
    private static ComponentType<ChunkStore, FissionCharge> charges;

    private FissionPlants() {}

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        panels = registry.registerComponent(FissionReactor.class, FissionReactor.ID, FissionReactor.CODEC);
        ports = registry.registerComponent(FissionPort.class, FissionPort.ID, FissionPort.CODEC);
        charges = registry.registerComponent(FissionCharge.class, FissionCharge.ID, FissionCharge.CODEC);
        EnergyLookup.registerComponent(panels);
        ItemLookup.registerComponent(ports);
        SignalInputs.register(Part.PANEL.id);
        SignalInputs.register(Part.SENSOR.id);
        SignalInputs.register(FissionCharge.SMALL);
        SignalInputs.register(FissionCharge.LARGE);
        SignalOutputs.register(Part.SENSOR.id, (world, x, y, z) -> {
            long pos = BlockPos.pack(x, y, z);
            var port = port(world, pos);
            if (port == null) return new SignalOutputs.Output(0, null);
            return new SignalOutputs.Output(port.level(port.owner(world, pos)), port.face());
        });
        SignalReadings.register(Part.PANEL.id, (world, x, y, z, kind) -> {
            var panel = reactor(world, x, y, z);
            return panel == null || panel.grid() == null || kind != SignalReadings.Kind.ACTIVITY ? null
                : new SignalReadings.Reading(kind, panel.grid().peak(), FissionGrid.MAX_HEAT);
        }, SignalReadings.Kind.ACTIVITY);
        EnergyLookup.registerProvider((world, x, y, z, side) -> {
            long pos = BlockPos.pack(x, y, z);
            var port = port(world, pos);
            if (port == null || port.kind() != Part.OUTLET || (side != null && port.face() != side)
                    || port.owner(world, pos) == null) return null;
            return new FissionPort.Outlet(world, pos, port, port.face());
        });
        Inspector.register(FissionPlants::inspect);
        plugin.getCodecRegistry(Interaction.CODEC).register(ChargeIgnition.ID, ChargeIgnition.class, ChargeIgnition.CODEC);
        FissionPage.setup(plugin);
        UraniteDeposits.setup(plugin);
        RodLights.setup(plugin);
    }

    static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        var plants = new BlockTracker(panels) {
            @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commands) {
                var panel = commands.getComponent(ref, panels);
                if (panel != null) panel.disconnectVisuals();
                super.onEntityRemove(ref, reason, store, commands);
            }
        };
        var devices = new BlockTracker(charges) {};
        registry.registerSystem(plants);
        registry.registerSystem(devices);
        plugin.getEntityStoreRegistry().registerSystem(new ChargeIgnition.Fireballs());
        registry.registerSystem(new ScatterOnBreak<>(ports, p -> Containers.stacks(p.input())) {});
        WorldTicks.register(world -> {
            BlastWave.tick(world);
            FissionFlames.tick(world);
            for (long pos : plants.positions(world)) {
                var panel = reactor(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (panel != null) panel.tick(world, pos);
            }
            RodLights.tick(world);
            FissionAssembly.tick(world);
            for (long pos : devices.positions(world)) {
                var device = charge(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (device != null) device.tick(world, pos);
            }
        });
    }

    @Nullable public static FissionReactor reactor(World world, int x, int y, int z) {
        return BlockEntities.get(panels, world, x, y, z);
    }

    @Nullable public static FissionPort port(World world, long pos) {
        return BlockEntities.get(ports, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Nullable public static FissionCharge charge(World world, int x, int y, int z) {
        return BlockEntities.get(charges, world, x, y, z);
    }

    static void warn(World world, long pos, String label, int radius, boolean extended, int steps) {
        int range = extended ? BlastWave.extendedReach(radius) : radius + FissionFront.RIM;
        int near = range + 16;
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body == null || body.getPosition().distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                    BlockPos.z(pos) + .5) > near * near) continue;
            player.sendMessage(Message.raw(label + " at " + BlockPos.toString(pos) + " in " + Math.ceilDiv(steps, 20)
                + " s. Move beyond " + range + " blocks." + (extended ? " Waves can start fires and ignite other charges." : "")));
        }
    }

    /** Use the server's sounds and particles. Terrain and creature hits need separate claim checks. */
    static boolean blast(World world, long pos, int radius, boolean extended, Component<ChunkStore> origin) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var source = Blocks.type(world, x, y, z);
        if (source == null || !BlastWave.permits(world, x, y, z, source, null, Kind.USE, "")
                || !BlastWave.allowed(world, x, y, z, source)) return false;
        // A claim callback may replace a device without changing the block type.
        if (origin instanceof FissionCharge ? origin != charge(world, x, y, z) : origin != reactor(world, x, y, z)) return false;
        if (!Blocks.place(world, x, y, z, "air", Direction.UP)) return false;
        FissionFront.start(world, pos, radius, extended, origin instanceof FissionCharge charge ? charge.igniter() : null);
        if (!world.getPlayerRefs().isEmpty()) {
            var center = new Vector3d(x + .5, y + .5, z + .5);
            var store = world.getEntityStore().getStore();
            ParticleUtil.spawnParticleEffect("Explosion_Barrel", center, 0, 0, 0, radius / 4f, 1, store);
            int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Explosion_Boomshroom_Barrel", -1);
            if (sound >= 0) SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, center.x, center.y, center.z, 1, 1, store);
        }
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var panel = reactor(world, x, y, z);
        if (panel != null) {
            lines.add("Fission Reactor · " + panel.status());
            if (panel.grid() != null) {
                var grid = panel.grid();
                lines.add(grid.dimensions() + " · " + grid.active() + " / " + grid.rods() + " burning columns");
                lines.add("Heat " + grid.peak() + " / " + FissionGrid.MAX_HEAT + " · Alarm " + panel.alarm());
                lines.add(grid.thermalState() + " · +" + Format.number(grid.heatProduction()) + " heat/step");
                lines.add(Format.number(panel.production() * 20) + " E/s · " + Format.number(panel.stored()) + " E stored");
            }
            lines.add(panel.safety() ? "Safety on · 120 s lock on trip" : "Safety off · meltdown destroys blocks");
            lines.add(panel.extended() ? "Extended · Up to " + BlastWave.extendedReach(BlastWave.MAX_RADIUS)
                + " blocks · Surface fires and chain reactions" : "Standard · Blast radius 9, 14 or 20 blocks");
            lines.add("Beam input · Extract through power outlets");
            return;
        }
        long pos = BlockPos.pack(x, y, z);
        var port = port(world, pos);
        if (port != null) {
            var owner = port.owner(world, pos);
            lines.add(port.kind().label + " · " + (owner == null ? "Unlinked" : owner.status()));
            if (port.intake()) lines.add(Format.number(port.remaining()) + " / " + Format.number(port.capacity()) + " units");
            if (port.kind() == Part.SENSOR) lines.add(port.meter() + " · Signal " + port.level(owner) + " / 15");
            if (port.kind() == Part.OUTLET) lines.add("25,000 E per tick · Outer face");
            return;
        }
        var device = charge(world, x, y, z);
        if (device != null) lines.add((device.extended() ? "Extended · Up to " + device.reach() + " blocks · Surface fires and chain reactions"
            : "Blast radius " + device.radius()) + " · "
            + (device.fuse() > 0 ? "Armed · " + Math.ceilDiv(device.fuse(), 20) + " s" : "Signal starts a 5 s fuse"));
    }
}
