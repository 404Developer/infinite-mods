package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.Config;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

public final class StowagePlugin extends JavaPlugin {
    private final Config<StowageSettings> settings = withConfig("Stowage", StowageSettings.CODEC);
    private final Registrations registrations = new Registrations();
    private BlockTracker liquids;
    private Tracker tracker;
    private final Unpack unpack = new Unpack();

    public StowagePlugin(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        StowageSettings.use(settings.get());
        settings.save().join();
        RecoveryShell.directory(getDataDirectory().resolve("Recovery"));
        var registry = getChunkStoreRegistry();
        Cabinet.type = registry.registerComponent(Cabinet.class, "StowageCabinet", Cabinet.CODEC);
        registry.registerSystem(tracker = new Tracker());
        registry.registerSystem(new ScatterOnBreak<>(Cabinet.type, Packed::drops, true) {});
        ItemLookup.registerComponent(Cabinet.type);
        ItemMetadataValidation.registerCodec(Packed.DATA);
        ItemMetadataValidation.registerCodec(Pack.DATA);
        ItemMetadataValidation.registerCodec(Pack.HOME);
        ItemMetadataValidation.registerCodec(FittingRule.DATA);
        ItemMetadataValidation.registerCodec(StorePreset.DATA);
        ItemMetadataValidation.registerCodec(SlotCard.DATA);
        StorePreferences.type = getEntityStoreRegistry().registerComponent(StorePreferences.class,
            "StowagePreferences", StorePreferences.CODEC);
        PackShortcuts.register(this);
        getEntityStoreRegistry().registerSystem(unpack);
        getEntityStoreRegistry().registerSystem(new Pickup());
        getCodecRegistry(Interaction.CODEC).register("StowageOpenTrunk", OpenTrunk.class, OpenTrunk.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageOpenRefit", OpenRefit.class, OpenRefit.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageOpenPack", OpenPack.class, OpenPack.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageUseFitting", UseFitting.class, UseFitting.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageUseTag", UseTag.class, UseTag.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageDeployColumn", DeployColumn.class, DeployColumn.CODEC);
        getCodecRegistry(Interaction.CODEC).register("StowageConvert", ConvertChest.class, ConvertChest.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, StorePage.class, "StowageStore", SharedPage::placed);
        registrations.record(() -> {
            Finishing.register(this);
            liquids = Cisterns.register(this, unpack);
            FrontPanels.register(this);
            getEntityStoreRegistry().registerSystem(new DrawerHands());
            PlacedPack.register(this, unpack);
            PackProtection.register(this);
            Collectors.register(this);
            NetworkTool.register(this);
            Channels.register(this);
            Wilds.register(this);
            ServiceState.register(this);
            Processing.register(this, tracker);
            ReelSession.register(this);
            connectGlyph();
            for (String shell : PackCanvas.SHELLS.keySet()) {
                var handler = ParcelHandlers.registerStorage(shell, (world, pos) -> {
                    var pack = BlockEntities.get(PlacedPack.type, world, x(pos), y(pos), z(pos));
                    if (pack == null || !pack.live(world, pos, null, null)) return null;
                    if (!Channels.bound(pack.slot().get())) return pack;
                    var balance = Channels.resolve(shell, Channels.token(pack.slot().get()));
                    return balance == null ? null : balance.id();
                });
                Registrations.undo(handler::close);
            }
            for (String block : StoreKind.registered()) {
                SignalReadings.register(block, (world, x, y, z, kind) -> {
                    if (kind == SignalReadings.Kind.FLUID) return Cisterns.reading(world, x, y, z);
                    if (kind != SignalReadings.Kind.ITEMS) return null;
                    var port = Wall.open(world, pack(x, y, z), null, null);
                    return port == null ? null : port.reading();
                });
                var link = ParcelHandlers.registerStorage(block, (world, pos) -> {
                    var port = Wall.open(world, pos, null, null);
                    if (port == null) return null;
                    var members = port.route().members();
                    if (members.size() == 1 || members.size() == 2
                            && members.get(1).store().id().equals(members.getFirst().store().partner())) {
                        var tray = members.getFirst().store();
                        return tray.shared ? tray.id() : tray;
                    }
                    return port.root;
                });
                Registrations.undo(link::close);
            }
            Inspector.register((world, x, y, z, lines) -> {
                var port = Wall.open(world, pack(x, y, z), null, null);
                if (port == null) return;
                var store = port.root;
                lines.add((store.name().isBlank() ? store.displayTitle() : store.name()) + "   /   " + describe(port));
                if (!store.controller() && !store.channel()) {
                    String move = store.spec().family() == StoreKind.Family.TRUNK ? "Pack the trunk"
                        : store.partner() != null ? "Split the pair and use Packing Tape"
                        : store.links().parent() != null ? "Unlink and use Packing Tape" : "Use Packing Tape";
                    lines.add("Stock is tied to this position. " + move + " before moving.");
                }
                if (!store.links().hidden(16) && (store.supportsGear() || store.spec().rack())) {
                    int fitted = store.supportsGear() ? com.hytaleinfinite.api.item.Containers.stacks(store.gear()).size()
                : store.fittings().count() + store.fittings().utilityCount();
                    if (fitted > 0) lines.add(fitted + " fittings");
                }
                var stock = Channels.stock(store);
                if (!store.drawer() || stock == null) return;
                if (!store.channel() && !store.spec().compact() && !store.spec().echo()) {
                    lines.add("Crouch + Use to store a held stack or take with an empty hand. Aim at the pull for one.");
                }
                for (int i = 0; i < store.spec().compartments(); i++) {
                    var sample = stock.sample(i);
                    if (sample == null) continue;
                    long max = Math.max(1, stock.capacity(i));
                    lines.add((i + 1) + "   " + (store.hidden(i) ? "Hidden" : sample.getItemId())
                        + (store.showAmount(i) ? "   " + Format.number(stock.count(i)) + " / " + Format.number(max) : "")
                        + (store.showFill(i) ? "   " + (100L * stock.count(i) / max) + "%" : ""));
                }
            });
            WorldTicks.register(unpack::expire);
            WorldTicks.register(this::showLabels);
        });
    }

    /** Older or absent Glyph installations keep their normal item and fluid ports. */
    private void connectGlyph() {
        try {
            var peripherals = Class.forName("com.hytaleinfinite.glyph.Peripherals", false, getClass().getClassLoader());
            peripherals.getMethod("registerInventory", Class.forName(peripherals.getName() + "$Lookup", false, getClass().getClassLoader()));
            peripherals.getMethod("itemVariant", com.hypixel.hytale.server.core.inventory.ItemStack.class);
        } catch (ClassNotFoundException | NoSuchMethodException unavailable) {
            return;
        }
        GlyphStock.register();
    }

    @Override protected void shutdown() { registrations.close(); }

    static String describe(Wall port) { return describe(port, false); }

    static String describe(Wall port, boolean reveal) {
        var store = port.root;
        if (store.controller()) {
            var route = port.route();
            return route.members().size() + " linked   /   " + route.unavailable() + " unavailable sides";
        }
        if (!store.drawer()) {
            var members = port.route().members();
            int used = members.stream().mapToInt(m -> m.store().contents().size()).sum();
            return (!reveal && store.links().hidden(1) ? "Store" : used + " / " + (store.slots() * members.size()) + " slots used")
                + (!reveal && store.links().hidden(32) || members.isEmpty() ? "" : "   /   " + 100L * used / (store.slots() * members.size()) + "%")
                + (store.partner() == null ? "" : members.size() == 2 ? "   /   joined" : "   /   other half unavailable");
        }
        var stock = Channels.stock(store);
        if (stock == null) return "No active channel";
        var fronts = new java.util.StringJoiner("   /   ");
        for (int i = 0; i < store.spec().compartments(); i++) {
            var sample = stock.sample(i);
            fronts.add(((reveal || !store.links().hidden(4)) && stock.locked(i) ? "Locked " : "") + (sample == null ? "Empty"
                : reveal || store.showAmount(i) ? Format.number(stock.count(i)) : "Set"));
        }
        return fronts.toString();
    }

    private final class Tracker extends BlockTracker {
        Tracker() { super(Cabinet.type); }
        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                            CommandBuffer<ChunkStore> buffer) {
            var cabinet = buffer.getComponent(ref, Cabinet.type);
            if (cabinet == null) return;
            var here = BlockEntities.position(ref, buffer);
            if (here != null) {
                long p = pack(here.x, here.y, here.z);
                cabinet.attach(store.getExternalData().getWorld(), p);
                Routes.changed(store.getExternalData().getWorld(), p);
            }
            // Ignore a packed shell's old identity. Reloads keep the one assigned on placement.
            if (cabinet.id == null) {
                if (reason == AddReason.SPAWN) {
                    if (cabinet.hub() && cabinet.links() == StoreLinks.EMPTY) cabinet.links(StoreLinks.freshController());
                    unpack.restore(store.getExternalData().getWorld(), BlockEntities.position(ref, buffer), cabinet);
                }
                cabinet.id = UUID.randomUUID();
                cabinet.forgetLink();
                buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
            }
            if (cabinet.drawer() || cabinet.plannable()) super.onEntityAdded(ref, reason, store, buffer);
            if (reason == AddReason.SPAWN && cabinet.available() && (cabinet.style() != 0 || !cabinet.finish().isEmpty())) {
                var pos = BlockEntities.position(ref, buffer);
                var world = store.getExternalData().getWorld();
                if (pos != null) world.execute(() -> Workshop.appearance(world, pack(pos.x, pos.y, pos.z), cabinet));
            }
        }

        @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason reason, Store<ChunkStore> store,
                                             CommandBuffer<ChunkStore> buffer) {
            super.onEntityRemove(ref, reason, store, buffer);
            var here = BlockEntities.position(ref, buffer);
            var chest = buffer.getComponent(ref, Cabinet.type);
            if (here != null) {
                var world = store.getExternalData().getWorld();
                long pos = pack(here.x, here.y, here.z);
                Routes.changed(world, pos);
                FrontPanels.removed(world, pos, chest);
                if (reason == RemoveReason.REMOVE && chest != null) Linking.removed(world, pos, chest.id(), chest.links());
            }
            if (reason != RemoveReason.REMOVE || chest == null || chest.partner() == null || !chest.available()) return;
            var pos = BlockEntities.position(ref, buffer);
            if (pos == null) return;
            var world = store.getExternalData().getWorld();
            long next = offset(pack(pos.x, pos.y, pos.z), chest.side());
            world.execute(() -> {
                var peer = Cabinet.at(world, next);
                if (peer == null || !peer.available() || !chest.partner().equals(peer.id()) || !chest.id().equals(peer.partner())) return;
                peer.pair(null, null);
                Workshop.appearance(world, next, peer);
                BlockEntities.markChanged(world, x(next), y(next), z(next));
            });
        }
    }

    private void showLabels(World world) {
        boolean service = world.getTick() % 10 == 0;
        if (!service && world.getTick() % 4 != 0) {
            if (FrontPanels.due(world)) FrontPanels.show(world, tracker.positions(world), liquids.positions(world));
            return;
        }
        long[] positions = tracker.positions(world);
        for (long pos : positions) {
            var drawer = Cabinet.at(world, pos);
            if (drawer != null && (service || drawer.fittings() != null && drawer.fittings().utilityCount() > 0) && drawer.available()) {
                if (service) {
                    MachineFeed.run(world, pos, drawer);
                    Collectors.stationary(world, pos, drawer);
                }
                DrawerAutomation.tick(world, pos, drawer, null);
            }
        }
        if (service || FrontPanels.due(world)) FrontPanels.show(world, positions, liquids.positions(world));
    }
}
