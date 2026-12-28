package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

public final class StowagePlugin extends JavaPlugin {
    private final Registrations registrations = new Registrations();
    private final ItemDisplays labels = new ItemDisplays();
    private Tracker tracker;

    public StowagePlugin(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        var registry = getChunkStoreRegistry();
        Cabinet.type = registry.registerComponent(Cabinet.class, "StowageCabinet", Cabinet.CODEC);
        registry.registerSystem(tracker = new Tracker());
        registry.registerSystem(new ScatterOnBreak<>(Cabinet.type, Cabinet::contents) {});
        ItemLookup.registerComponent(Cabinet.type);
        ItemMetadataValidation.registerCodec(Pack.DATA);
        ItemMetadataValidation.registerCodec(Pack.HOME);
        getEntityStoreRegistry().registerSystem(new Pickup());
        getCodecRegistry(Interaction.CODEC).register("StowageOpenPack", OpenPack.class, OpenPack.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageUseTag", UseTag.class, UseTag.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, StorePage.class, "StowageStore", StorePage::open);
        registrations.record(() -> {
            for (String block : List.of(Cabinet.CHEST, Cabinet.DRAWER, Cabinet.CONTROLLER)) {
                SignalReadings.register(block, (world, x, y, z, kind) -> {
                    if (kind != SignalReadings.Kind.ITEMS) return null;
                    var port = Wall.open(world, pack(x, y, z), null, null);
                    return port == null ? null : port.reading();
                });
                var link = ParcelHandlers.registerStorage(block, (world, pos) -> {
                    var port = Wall.open(world, pos, null, null);
                    if (port == null) return null;
                    var members = port.route().members();
                    return members.size() == 1 ? members.getFirst().store() : port.root;
                });
                Registrations.undo(link::close);
            }
            Inspector.register((world, x, y, z, lines) -> {
                var port = Wall.open(world, pack(x, y, z), null, null);
                if (port != null) lines.add(describe(port));
            });
            WorldTicks.register(this::showLabels);
        });
    }

    @Override protected void shutdown() { registrations.close(); }

    static String describe(Wall port) {
        var store = port.root;
        if (store.controller()) {
            var route = port.route();
            return route.members().size() + " linked   /   " + route.unavailable() + " unavailable sides";
        }
        if (!store.drawer()) return store.contents().size() + " / 27 slots used";
        var sample = store.sample();
        if (sample == null) return "Unassigned   /   32 stacks";
        int count = Cargo.count(store.items(), sample);
        return (store.locked() ? "Locked   " : "Open   ") + Format.number(count) + " / "
            + Format.number(32L * sample.getItem().getMaxStack()) + "   " + sample.getItemId();
    }

    private static final class Tracker extends BlockTracker {
        Tracker() { super(Cabinet.type); }
        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                            CommandBuffer<ChunkStore> buffer) {
            var cabinet = buffer.getComponent(ref, Cabinet.type);
            if (cabinet == null) return;
            // Asset templates carry no ID. Allocate on placement, never during a query.
            if (cabinet.id == null) {
                cabinet.id = UUID.randomUUID();
                buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
            }
            if (cabinet.drawer()) super.onEntityAdded(ref, reason, store, buffer);
        }
    }

    private void showLabels(World world) {
        if (world.getTick() % 10 != 0) return;
        long[] positions = tracker.positions(world);
        labels.keep(world, positions);
        for (long pos : positions) {
            var drawer = Cabinet.at(world, pos);
            if (drawer == null) continue;
            var front = Direction.SOUTH.toWorld(Blocks.rotation(world, x(pos), y(pos), z(pos)));
            if (drawer.labelRevision == drawer.revision() && drawer.labelFace == front) continue;
            drawer.labelRevision = drawer.revision();
            drawer.labelFace = front;
            var sample = drawer.sample();
            if (sample == null || !sample.isValid()) {
                labels.show(world, pos);
                continue;
            }
            var at = new Vector3d(x(pos) + .5 + front.dx * .53, y(pos) + .4, z(pos) + .5 + front.dz * .53);
            float yaw = (float) Math.atan2(-front.dx, -front.dz);
            labels.show(world, pos, new ItemDisplays.Shown(sample, at, yaw, drawer.items().isEmpty() ? .43f : .68f));
        }
    }
}
