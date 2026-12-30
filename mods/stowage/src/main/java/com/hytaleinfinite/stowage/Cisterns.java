package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;

/** Bind sections when loaded. Pipes, the Probe and the menu resolve columns on demand. */
final class Cisterns extends RefSystem<ChunkStore> {
    private final Unpack unpack;
    private Cisterns(Unpack unpack) { this.unpack = unpack; }

    static BlockTracker register(JavaPlugin plugin, Unpack unpack) {
        var registry = plugin.getChunkStoreRegistry();
        Cistern.type = registry.registerComponent(Cistern.class, "StowageCistern", Cistern.CODEC);
        registry.registerSystem(new Cisterns(unpack));
        var tracker = new BlockTracker(Cistern.type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            if (world.getTick() % 10 != 0 && world.getTick() % 4 != 0) return;
            for (long pos : tracker.positions(world)) {
                var tank = Cistern.at(world, pos);
                if (tank != null && tank.gear() != null && world.getTick() % 10 == 0) MachineFeed.run(world, pos, tank);
                if (tank != null && tank.fittings() != null && tank.fittings().utilityCount() > 0 && tank.intact()) {
                    DrawerAutomation.tick(world, pos, null, tank);
                }
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(Cistern.type, Cistern::drops, true) {});
        ItemMetadataValidation.registerCodec(Cistern.DATA);
        ItemMetadataValidation.registerCodec(ColumnCase.DATA);
        FluidLookup.registerComponent(Cistern.type);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, CisternPage.class, "StowageCistern", CisternPage::use);
        for (var id : Cistern.TYPES.keySet()) {
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                if (kind != SignalReadings.Kind.FLUID) return null;
                return reading(world, x, y, z);
            }, SignalReadings.Kind.FLUID);
        }
        Inspector.register((world, x, y, z, lines) -> {
            var tank = Cistern.at(world, BlockPos.pack(x, y, z));
            if (tank == null || !tank.intact()) return;
            var first = tank.body(0);
            if (first == null || !first.permitted(null, null)) return;
            if (!tank.name().isEmpty()) lines.add(tank.name());
            if (first.paused()) lines.add("Ports paused");
            if (!tank.links().hidden(16)) for (var side : com.hytaleinfinite.api.world.Direction.ALL) {
                int cell = tank.selector(side);
                if (cell > 0) lines.add(side + "   /   Cell " + cell);
            }
            if (!tank.links().hidden(8)) lines.add(tank.id().substring(8).replace('_', ' '));
            if (!tank.links().hidden(16) && !tank.fittings().vacant()) {
                lines.add(tank.fittings().count() + " capacity fittings   /   " + tank.fittings().description());
            }
            for (int i = 0; i < tank.spec().cells(); i++) {
                var port = tank.body(i);
                if (port != null && port.permitted(null, null)) lines.add(summary(tank, i, port));
            }
        });
        return tracker;
    }

    /** Direct drawers can override signal strength. A controller reports all accessible physical cells once. */
    static SignalReadings.Reading reading(World world, int x, int y, int z) {
        var ports = FluidLookup.findAll(world, x, y, z, null);
        if (ports.isEmpty()) return null;
        var tank = Cistern.at(world, BlockPos.pack(x, y, z));
        var rack = tank != null && tank.intact() ? tank.fittings() : null;
        long amount = 0, capacity = 0;
        int signal = -1;
        for (var port : ports) {
            amount += port.amount();
            capacity += port.capacity();
            if (rack != null) for (int i = 0; i < DrawerFittings.UTILITY_SLOTS; i++) {
                var tool = rack.tool(i);
                if (tool != null && tool.signal() && FluidLookup.identity(port) == tank.body(tool.cell()))
                    signal = Math.max(signal, new SignalReadings.Reading(SignalReadings.Kind.FLUID,
                        port.amount(), port.capacity()).level());
            }
        }
        return new SignalReadings.Reading(SignalReadings.Kind.FLUID, amount, capacity, signal);
    }

    static String summary(Cistern tank, int index, FluidPort port) {
        return summary(tank, index, port, false);
    }

    static String summary(Cistern tank, int index, FluidPort port, boolean reveal) {
        var labels = reveal ? StoreLinks.EMPTY : tank.links();
        String fluid = port.fluid().isEmpty() ? tank.sample(index) : port.fluid();
        String name = fluid.isEmpty() ? "Empty" : FluidContainers.name(fluid);
        return (!labels.hidden(4) && tank.locked(index) ? "Locked  " : "") + (labels.hidden(2) ? "Hidden" : name)
            + (labels.hidden(1) ? "" : "    " + Format.number(port.amount()) + " / " + Format.number(port.capacity()) + " mB")
            + (labels.hidden(32) || port.capacity() <= 0 ? "" : "    " + (100L * port.amount() / port.capacity()) + "%");
    }

    @Override public Query<ChunkStore> getQuery() {
        return Query.and(BlockModule.BlockStateInfo.getComponentType(), Cistern.type);
    }

    @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                        CommandBuffer<ChunkStore> buffer) {
        var tank = buffer.getComponent(ref, Cistern.type);
        var pos = BlockEntities.position(ref, buffer);
        if (tank == null || pos == null || !tank.intact()) return;
        var world = store.getExternalData().getWorld();
        tank.attach(world, BlockPos.pack(pos.x, pos.y, pos.z));
        if (tank.identify(reason == AddReason.SPAWN)) {
            buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
        }
        Routes.changed(world, BlockPos.pack(pos.x, pos.y, pos.z));
        if (reason == AddReason.SPAWN && unpack.restore(world, pos, tank)) {
            buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
            if (!tank.finish().isEmpty()) world.execute(() -> {
                if (Cistern.at(world, BlockPos.pack(pos.x, pos.y, pos.z)) == tank) {
                    Blocks.setFinish(world, pos.x, pos.y, pos.z, tank.finish());
                }
            });
        }
    }

    @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason reason, Store<ChunkStore> store,
                                         CommandBuffer<ChunkStore> buffer) {
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            var world = store.getExternalData().getWorld();
            long here = BlockPos.pack(pos.x, pos.y, pos.z);
            Routes.changed(world, here);
            var tank = buffer.getComponent(ref, Cistern.type);
            FrontPanels.removed(world, here, tank);
            if (reason == RemoveReason.REMOVE && tank != null) Linking.removed(world, here, tank.identity(), tank.links());
        }
    }
}
