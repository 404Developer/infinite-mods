package com.hytaleinfinite.kinetic.journal;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.journal.Milestones.Action;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import com.hytaleinfinite.kinetic.journal.Milestones.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Consolidate inventory and placement events after the world has applied them. No polling idle players. */
public final class MilestoneTracker implements Resource<EntityStore> {
    private static ResourceType<EntityStore, MilestoneTracker> type;

    public static void setup(JavaPlugin plugin) {
        MilestoneObjectives.setup();
        var registry = plugin.getEntityStoreRegistry();
        WorkshopJournal.type = registry.registerComponent(WorkshopJournal.class, "KineticWorkshopJournal", WorkshopJournal.CODEC);
        type = registry.registerResource(MilestoneTracker.class, MilestoneTracker::new);
    }

    public static void start() {
        MilestoneObjectives.start();
    }

    /** Placement runs after the API's orientation handler, registered during setup. */
    public static void systems(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new Arrival());
        registry.registerSystem(new Inventory());
        registry.registerSystem(new Placement());
        WorldTicks.register(world -> {
            var store = world.getEntityStore().getStore();
            store.getResource(type).finish(world, store);
        });
    }

    @Override public MilestoneTracker clone() { return new MilestoneTracker(); }

    private record Placed(String id, Vector3i at, PlaceBlockEvent event) {}
    private record Notice(long when, Goal first, int count) {}

    private static final class Batch {
        boolean scan, arriving;
        final List<Placed> sites = new ArrayList<>();
        final Map<String, Integer> best = new HashMap<>();

        void observe(String key, int value) {
            int limit = Milestones.limit(key);
            if (limit > 0 && value > 0) best.merge(key, Math.min(limit, value), Math::max);
        }
    }

    private final Map<Ref<EntityStore>, Batch> pending = new HashMap<>();
    private final Map<Ref<EntityStore>, Notice> notices = new HashMap<>();

    private Batch batch(Ref<EntityStore> ref) {
        return pending.computeIfAbsent(ref, ignored -> new Batch());
    }

    @Nullable public static WorkshopJournal journal(PlayerRef reader) {
        var ref = reader.getReference();
        return ref == null || !ref.isValid() ? null : ref.getStore().getComponent(ref, WorkshopJournal.type);
    }

    public static void action(PlayerRef player, Action action) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || !KineticSettings.current().milestones()) return;
        var next = ref.getStore().getResource(type).batch(ref);
        next.observe("ACTION/" + action.name(), 1);
        if (action == Action.READ) next.scan = true;
    }

    /** Called only after the server aims the book at the target, within its ordinary six-block reach. */
    public static void inspect(World world, PlayerRef reader, Vector3i at, String id) {
        var ref = reader.getReference();
        if (!KineticSettings.current().milestones() || ref == null || !ref.isValid()
                || ref.getStore().getExternalData().getWorld() != world) return;
        String key = Kind.INSPECT.name() + "/" + id;
        if (Milestones.limit(key) == 0) return;
        var node = KineticNetworks.of(world).node(at.x, at.y, at.z);
        if (node != null && node.isTurning() && Float.isFinite(node.speed())) {
            ref.getStore().getResource(type).batch(ref).observe(key, Math.max(1, (int) Math.abs(node.speed())));
        }
    }

    private static void inventory(Store<EntityStore> store, Ref<EntityStore> ref, Batch batch) {
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        if (bag == null) return;
        for (short slot = 0; slot < bag.getCapacity(); slot++) {
            var stack = bag.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) continue;
            String id = stack.getItemId();
            if (!id.startsWith("Kinetic_") && !id.equals("Infinite_Wrench")) continue;
            String key = Kind.CARRY.name() + "/" + Milestones.family(id);
            int limit = Milestones.limit(key);
            if (limit > 0) {
                int current = batch.best.getOrDefault(key, 0);
                batch.best.put(key, (int) Math.min(limit, (long) current + stack.getQuantity()));
            }
        }
    }

    private void finish(World world, Store<EntityStore> store) {
        if (pending.isEmpty() && notices.isEmpty()) return;
        if (!KineticSettings.current().milestones()) {
            pending.clear();
            notices.clear();
            return;
        }
        if (!pending.isEmpty()) {
            var work = new HashMap<>(pending);
            pending.clear();
            work.forEach((ref, batch) -> {
                if (!ref.isValid() || ref.getStore() != store || store.getComponent(ref, PlayerRef.getComponentType()) == null) return;
                if (batch.scan) inventory(store, ref, batch);
                for (var site : batch.sites) {
                    if (site.event.isCancelled() || !site.at.equals(site.event.getTargetBlock()) || !matches(world, site.at, site.id)) continue;
                    batch.observe(Kind.PLACE.name() + "/" + Milestones.family(site.id), 1);
                }
                var book = store.ensureAndGetComponent(ref, WorkshopJournal.type);
                int previous = book.revision();
                var earned = book.record(batch.best);
                if (batch.arriving || previous != book.revision()) MilestoneObjectives.sync(ref, book, earned, batch.arriving);
                if (earned.isEmpty() || batch.arriving || book.quiet() || !KineticSettings.current().milestoneNotifications()) return;
                notices.compute(ref, (r, old) -> old == null
                    ? new Notice(world.getTick() + 10, earned.getFirst(), earned.size())
                    : new Notice(old.when, old.first, old.count + earned.size()));
            });
        }
        notices.entrySet().removeIf(entry -> {
            var notice = entry.getValue();
            if (world.getTick() < notice.when) return false;
            var ref = entry.getKey();
            if (!ref.isValid() || ref.getStore() != store) return true;
            var reader = store.getComponent(ref, PlayerRef.getComponentType());
            var journal = store.getComponent(ref, WorkshopJournal.type);
            if (reader != null && journal != null && !journal.quiet() && KineticSettings.current().milestoneNotifications()) {
                String more = notice.count == 1 ? "" : "  +" + (notice.count - 1);
                NotificationUtil.sendNotification(reader.getPacketHandler(), Message.raw(KineticText.get(reader.getLanguage(), "journal.toast")),
                    Message.raw(notice.first.title(reader.getLanguage()) + more), new ItemStack(notice.first.icon()).toPacket());
            }
            return true;
        });
    }

    private static boolean matches(World world, Vector3i at, String id) {
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        return block != null && id.equals(block.getId());
    }

    private static final class Arrival extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            if (!KineticSettings.current().milestones()) return;
            var batch = store.getResource(type).batch(ref);
            batch.scan = batch.arriving = true;
        }

        @Override public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            var tracker = store.getResource(type);
            tracker.pending.remove(ref);
            tracker.notices.remove(ref);
        }
    }

    private static final class Inventory extends EntityEventSystem<EntityStore, InventoryChangeEvent> {
        Inventory() { super(InventoryChangeEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InventoryChangeEvent event) {
            if (KineticSettings.current().milestones()) store.getResource(type).batch(chunk.getReferenceTo(index)).scan = true;
        }
    }

    private static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
        }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (!KineticSettings.current().milestones() || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var held = event.getItemInHand();
            var at = event.getTargetBlock();
            if (ItemStack.isEmpty(held) || at == null) return;
            String id = held.getBlockKey();
            if (id == null || Milestones.limit(Kind.PLACE.name() + "/" + Milestones.family(id)) == 0) return;
            if (matches(store.getExternalData().getWorld(), at, id)) return;
            var batch = store.getResource(type).batch(chunk.getReferenceTo(index));
            if (batch.sites.size() < 128) batch.sites.add(new Placed(id, new Vector3i(at), event));
        }
    }
}
