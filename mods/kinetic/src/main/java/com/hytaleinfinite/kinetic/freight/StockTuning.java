package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A tuned stack remembers the channel and privacy setting. The placer supplies the identity. */
public final class StockTuning implements Resource<EntityStore> {
    private static final String KEY = "KineticStockChannel";
    private static final String GROUP = "KineticStockGroup";
    private static final String ORDER = "KineticRequestOrder";
    private static final String ADDRESS = "KineticRequestAddress";
    private static final String LINK = "Kinetic_Stock_Link";
    private static final String REQUESTER = "Kinetic_Stock_Requester";
    private static final String GAUGE = "Kinetic_Factory_Gauge";
    private static final Set<String> ITEMS = Set.of(LINK, REQUESTER, GAUGE);
    private static ResourceType<EntityStore, StockTuning> type;

    private record Build(UUID builder, PlaceBlockEvent event, Vector3i target, String id, int channel) {}
    private final java.util.Map<UUID, GaugeRoute.Mark> marks = new java.util.HashMap<>();
    private final List<Build> pending = new ArrayList<>();

    @Override public StockTuning clone() { return new StockTuning(); }

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        type = registry.registerResource(StockTuning.class, StockTuning::new);
    }

    static void start(JavaPlugin plugin) {
        StockKeeper.start(plugin);
        plugin.getEntityStoreRegistry().registerSystem(new Copy());
        plugin.getEntityStoreRegistry().registerSystem(new Mount());
    }

    /** A negative number selects the placer's own network. Zero means no preset. */
    public static int channel(ItemStack item) {
        if (ItemStack.isEmpty(item) || !ITEMS.contains(item.getItemId())) return 0;
        try {
            Integer n = item.getFromMetadataOrNull(KEY, Codec.INTEGER);
            return n != null && n >= -Parcel.ADDRESSES && n <= Parcel.ADDRESSES ? n : 0;
        } catch (RuntimeException damaged) {
            return 0;
        }
    }

    @Nullable
    private static UUID group(ItemStack held) {
        try {
            var value = held.getFromMetadataOrNull(GROUP, Codec.STRING);
            return value == null || value.isEmpty() ? null : UUID.fromString(value);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static ItemStack tune(ItemStack held, int number, @Nullable UUID group) {
        var tuned = held.withMetadata(KEY, Codec.INTEGER, number);
        if (group == null && group(held) == null) return tuned;
        return tuned.withMetadata(GROUP, Codec.STRING, group == null ? "" : group.toString());
    }

    public static boolean requester(@Nullable ItemStack item) {
        return !ItemStack.isEmpty(item) && REQUESTER.equals(item.getItemId());
    }

    /** Keep the same validated, non-transferable instructions as a held shopping list. */
    @Nullable
    public static ItemStack preset(ItemStack held, Freight link, String address, List<ItemStack> lines, boolean partial) {
        return preset(held, link, address, lines, partial, null);
    }

    @Nullable
    public static ItemStack preset(ItemStack held, Freight link, String address, List<ItemStack> lines, boolean partial,
                                   @Nullable CraftOrder craft) {
        if (!requester(held) || link.kind() != Freight.LINK || lines.isEmpty()) return null;
        if (craft != null && !craft.lines().equals(lines)) return null;
        address = Parcel.clean(address);
        if (address.isEmpty()) return null;
        var paper = new ItemStack(ShoppingListUse.ITEM);
        var order = craft == null ? ShoppingListUse.write(paper, lines, partial) : craft.write(paper, partial);
        if (order == null) return null;
        int number = link.locked() ? -link.network() : link.network();
        try {
            var description = Message.raw(address + (partial ? " · Some" : " · All") + "\n" + ShoppingListUse.summary(lines));
            var item = tune(held, number, link.group)
                .withMetadata(ORDER, ItemStack.CODEC, order).withMetadata(ADDRESS, Codec.STRING, address)
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                    new ItemDisplayMetadata(held.getItem().getTranslationMessage(), description));
            if (channel(item) != number || !order.equals(item.getFromMetadataOrNull(ORDER, ItemStack.CODEC))
                    || !address.equals(item.getFromMetadataOrNull(ADDRESS, Codec.STRING))) return null;
            link.unusedGroup = false;
            return item;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static void applyOrder(Freight station, ItemStack held) {
        try {
            var sheet = held.getFromMetadataOrNull(ORDER, ItemStack.CODEC);
            var address = Parcel.clean(held.getFromMetadataOrNull(ADDRESS, Codec.STRING));
            if (ShoppingListUse.paper(sheet) && !address.isEmpty() && station.order(sheet)) station.address(address);
        } catch (RuntimeException ignored) {
            // Invalid metadata leaves a normal, unconfigured requester.
        }
    }

    static void bind(World world) {
        var list = world.getEntityStore().getStore().getResource(type).pending;
        if (list.isEmpty()) return;
        for (var build : list) {
            var at = build.target;
            if (build.event.isCancelled() || !at.equals(build.event.getTargetBlock())) continue;
            var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
            if (block == null || !build.id.equals(block.getId())) continue;
            if (Freight.POSTBOX_ITEM.equals(build.id)) {
                var box = Freight.at(world, at.x, at.y, at.z);
                if (box == null) continue;
                box.restoreEnamel(build.event.getItemInHand());
            } else if (GAUGE.equals(build.id)) {
                var m = StockMarket.at(world, at.x, at.y, at.z);
                if (m == null || m.owner != null || m.kind() != StockMarket.GAUGE) continue;
                bind(m, build.builder, build.channel, build.event.getItemInHand());
            } else {
                var f = Freight.at(world, at.x, at.y, at.z);
                if (f == null || !f.install(build.builder, build.channel)) continue;
                if (build.channel != 0) f.group = group(build.event.getItemInHand());
                if (f.kind() == Freight.REQUESTER) applyOrder(f, build.event.getItemInHand());
            }
            BlockEntities.markChanged(world, at.x, at.y, at.z);
        }
        list.clear();
    }

    /** Restore builder attribution for a plain shell printed while its operator is away. */
    public static void printed(World world, String id, Vector3i at, UUID builder) {
        if (MarketClothPlacement.counter(id)) {
            var market = StockMarket.at(world, at.x, at.y, at.z);
            if (market == null || MarketCloth.ID.equals(id) == market.cloth.isEmpty()) return;
            MarketClothPlacement.claim(market, builder);
            BlockEntities.markChanged(world, at.x, at.y, at.z);
            return;
        }
        if (!ITEMS.contains(id)) return;
        if (GAUGE.equals(id)) {
            var gauge = StockMarket.at(world, at.x, at.y, at.z);
            if (gauge == null || gauge.owner != null || gauge.kind() != StockMarket.GAUGE) return;
            bind(gauge, builder, 0, new ItemStack(id));
        } else {
            var freight = Freight.at(world, at.x, at.y, at.z);
            if (freight == null || !freight.install(builder, 0)) return;
        }
        BlockEntities.markChanged(world, at.x, at.y, at.z);
    }

    static void bind(StockMarket m, UUID builder, int channel, ItemStack held) {
        m.builder = builder;
        if (channel == 0) {
            // Extra panels mounted on an existing gauge do not pass through the block tracker.
            if (m.group == null) m.group = UUID.randomUUID();
        } else {
            m.network = Math.abs(channel);
            m.unusedGroup = false;
            m.group = group(held);
            if (channel < 0) {
                m.locked = true;
                m.owner = builder;
            }
        }
    }

    private static final class Copy extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Copy() { super(UseBlockEvent.Pre.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null || !event.getChunkGrid().isMainChunkGrid()
                    || event.getInteractionType() != InteractionType.Use) return;
            var ref = chunk.getReferenceTo(index);
            var bar = buffer.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            short slot = bar == null ? -1 : bar.getActiveSlot();
            if (slot < 0 || slot >= bar.getInventory().getCapacity()) return;
            var held = bar.getInventory().getItemStack(slot);
            if (ItemStack.isEmpty(held)) return;
            boolean pairing = "Kinetic_Paper".equals(held.getItemId()) && FreightUse.crouching(buffer, ref);
            boolean tint = !MarketCloth.swatch(held).isEmpty() && FreightUse.crouching(buffer, ref);
            boolean wand = com.hytaleinfinite.kinetic.handling.Handling.WAND.equals(held.getItemId());
            if (!wand && !tint && !pairing && !ITEMS.contains(held.getItemId())) return;
            var player = FreightUse.nearby(buffer, ref, at);
            if (player == null || !ref.equals(player.getReference()) || !ref.equals(event.getContext().getEntity())) return;
            var world = store.getExternalData().getWorld();
            var plate = StockMarket.at(world, at.x, at.y, at.z);
            if (plate != null && plate.kind() == StockMarket.GAUGE && GAUGE.equals(held.getItemId())
                    && FreightUse.crouching(buffer, ref)) {
                event.setCancelled(true);
                String result = plate.install(bar.getInventory(), slot, held, player.getUuid());
                BlockEntities.markChanged(world, at.x, at.y, at.z);
                player.sendMessage(Message.raw(result));
                return;
            }
            var pointed = plate == null || plate.panelCount() == 1 ? plate
                : plate.pointing(world, at, com.hytaleinfinite.api.interaction.BlockHit.of(world, buffer, ref, at));
            if (wand) {
                var target = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
                if (target != null && com.hytaleinfinite.kinetic.instruments.Instruments.LINK.equals(target.getId())) {
                    event.setCancelled(true);
                    var mark = store.getResource(type).marks.remove(player.getUuid());
                    long link = com.hytaleinfinite.api.world.BlockPos.pack(at.x, at.y, at.z);
                    player.sendMessage(Message.raw(GaugeRoute.display(world, mark, player.getUuid(), link,
                        FreightUse.crouching(buffer, ref))));
                    return;
                }
                if (pointed == null || pointed.kind() != StockMarket.GAUGE) return;
                event.setCancelled(true);
                long pos = com.hytaleinfinite.api.world.BlockPos.pack(at.x, at.y, at.z);
                player.sendMessage(Message.raw(GaugeRoute.use(world, store.getResource(type).marks, player.getUuid(),
                    pos, pointed, FreightUse.crouching(buffer, ref))));
                return;
            }
            if (tint) {
                var counter = StockMarket.at(world, at.x, at.y, at.z);
                if (counter == null || counter.cloth().isEmpty()) return;
                event.setCancelled(true);
                player.sendMessage(Message.raw(counter.act(world, at.x, at.y, at.z, bar.getInventory(), slot,
                    player.getUuid(), "Finish", counter.quote())));
                return;
            }
            var source = Freight.at(world, at.x, at.y, at.z);
            if (pairing) {
                var gauge = pointed;
                boolean resetGauge = gauge != null && gauge.kind() == StockMarket.GAUGE && gauge.group != null;
                if (!resetGauge && (source == null || source.kind() != Freight.LINK
                        && (source.kind() != Freight.REQUESTER || source.group == null))) return;
                event.setCancelled(true);
                if (resetGauge) {
                    if (!gauge.leaveGroup(player.getUuid())) {
                        player.sendMessage(Message.raw("Only the owner can disconnect an idle gauge"));
                        return;
                    }
                } else if (!source.pair(player.getUuid())) {
                    player.sendMessage(Message.raw("Only the builder can change an idle network"));
                    return;
                }
                BlockEntities.markChanged(world, at.x, at.y, at.z);
                player.sendMessage(Message.raw(!resetGauge && source.group != null
                    ? "New paired network · Use F with a Link, Requester or Gauge to copy"
                    : "Disconnected · Back on numbered channels"));
                return;
            }
            int number;
            UUID group;
            if (source != null && (source.kind() == Freight.LINK || source.kind() == Freight.REQUESTER)) {
                if (!source.accessible(player.getUuid())) return;
                number = source.locked() ? -source.network() : source.network();
                group = source.group;
            } else {
                var gauge = pointed;
                if (gauge == null || gauge.kind() != StockMarket.GAUGE || gauge.locked && !gauge.editable(player.getUuid())) return;
                number = gauge.locked ? -gauge.network : gauge.network;
                group = gauge.group;
            }
            // The normal link interaction also opens the ledger to write the selected products.
            boolean open = requester(held) && source != null && source.kind() == Freight.LINK;
            if (!open) event.setCancelled(true);
            // Reserve the key before touching inventory. An inventory listener can run other machines.
            if (group != null) {
                if (source != null) source.unusedGroup = false;
                else pointed.unusedGroup = false;
                BlockEntities.markChanged(world, at.x, at.y, at.z);
            }
            var tuned = tune(held, number, group);
            if (channel(tuned) == number && (held.equals(tuned)
                    || bar.getInventory().replaceItemStackInSlot(slot, held, tuned).succeeded())) {
                player.sendMessage(Message.raw(
                    (number < 0 ? "Your private network " : "Public network ") + (group == null ? "" : "K") + Math.abs(number)
                    + (open ? " · Use Write to save an order" : " · Place to connect")));
            }
        }
    }

    private static final class Mount extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Mount() { super(PlaceBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var held = event.getItemInHand();
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null || !event.getChunkGrid().isMainChunkGrid()
                    || ItemStack.isEmpty(held)) return;
            if (!ITEMS.contains(held.getItemId()) && !FreightFacing.press(held.getItemId())
                    && !Freight.POSTBOX_ITEM.equals(held.getItemId())) return;
            var world = store.getExternalData().getWorld();
            if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) return;
            if (FreightFacing.press(held.getItemId())) {
                var ref = chunk.getReferenceTo(index);
                if (!KineticPlacement.planned(event) && !FreightUse.crouching(buffer, ref)) {
                    var clicked = KineticPlacement.clicked(world, buffer, ref, at);
                    var pose = FreightFacing.align(world, at, clicked);
                    if (pose != null) event.setRotation(pose);
                }
                if (!"Kinetic_Packager".equals(held.getItemId())) return;
            }
            if ((LINK.equals(held.getItemId()) || GAUGE.equals(held.getItemId())) && !KineticPlacement.planned(event)) {
                var support = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), at);
                Direction outward = support == null ? null : Direction.of(at.x - support.x, at.y - support.y, at.z - support.z);
                if (outward != null) event.setRotation(GAUGE.equals(held.getItemId())
                    ? FreightFacing.outward(outward) : RotationTuple.get(Blocks.rotationFacing(outward)));
            }
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player != null) store.getResource(type).pending.add(new Build(player.getUuid(), event,
                new Vector3i(at), held.getItemId(), channel(held)));
        }
    }
}
