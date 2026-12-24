package com.hytaleinfinite.circuitry.journal;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.EnumSet;
import javax.annotation.Nonnull;

/** A character's personal checklist. Goals never charge, gate recipes or teach another player. */
public final class CircuitryGoals implements Component<EntityStore> {
    private static final BuilderCodec<CircuitryGoals> CODEC = BuilderCodec.builder(CircuitryGoals.class, CircuitryGoals::new)
        .append(new KeyedCodec<>("Completed", Codec.STRING_ARRAY), CircuitryGoals::read,
            p -> p.completed.stream().map(Enum::name).toArray(String[]::new)).add()
        .append(new KeyedCodec<>("Notify", Codec.BOOLEAN), (p, enabled) -> p.notify = enabled, p -> p.notify).add()
        .build();
    private static ComponentType<EntityStore, CircuitryGoals> type;

    final EnumSet<Goal> completed = EnumSet.noneOf(Goal.class);
    boolean notify;
    private boolean dirty = true;

    private void read(String[] names) {
        completed.clear();
        for (var name : names) {
            if (name == null) continue;
            try {
                completed.add(Goal.valueOf(name));
            } catch (IllegalArgumentException ignored) {
                // A removed objective cannot invalidate a character.
            }
        }
    }

    @Override public CircuitryGoals clone() {
        var copy = new CircuitryGoals();
        copy.completed.addAll(completed);
        copy.notify = notify;
        return copy;
    }

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        type = registry.registerComponent(CircuitryGoals.class, "CircuitryGoals", CODEC);
        registry.registerSystem(new Inventory());
        plugin.getCommandRegistry().registerCommand(new GoalCommand());
        WorldTicks.register(world -> {
            for (var player : world.getPlayerRefs()) {
                var ref = ChargeStations.live(world, player);
                if (ref != null) update(world, player, ref);
            }
        });
    }

    static CircuitryGoals update(World world, PlayerRef player, Ref<EntityStore> ref) {
        var goals = ref.getStore().ensureAndGetComponent(ref, type);
        if (goals.completed.size() == Goal.ALL.size()) return goals;
        if (goals.dirty) goals.inventory(ref, player);
        if (!goals.completed.contains(Goal.NODE) && onNode(world, ref)) goals.earn(player, Goal.NODE);
        return goals;
    }

    private static boolean onNode(World world, Ref<EntityStore> ref) {
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var state = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var motion = state == null ? null : state.getMovementStates();
        if (motion == null || !motion.onGround || motion.flying || body == null || body.isSectionLoadPending()) return false;
        var p = body.getPosition();
        if (!p.isFinite() || Math.abs(p.y - Math.rint(p.y)) > .05) return false;
        var beneath = Blocks.type(world, (int) Math.floor(p.x), (int) Math.rint(p.y) - 1, (int) Math.floor(p.z));
        return beneath != null && !beneath.isUnknown() && beneath.getId().startsWith("Circuitry_Resource_Node_");
    }

    private void inventory(Ref<EntityStore> ref, PlayerRef player) {
        var items = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.EVERYTHING);
        if (items == null) return;
        dirty = false;
        for (short slot = 0; slot < items.getCapacity(); slot++) {
            var held = items.getItemStack(slot);
            if (ItemStack.isEmpty(held) || !held.isValid()) continue;
            var goal = Goal.carried(held);
            if (goal != null) earn(player, goal);
            if (!completed.contains(Goal.OVERCHARGE) && Enchantments.appliedAtLeast(held, 10)) earn(player, Goal.OVERCHARGE);
        }
    }

    private void earn(PlayerRef player, Goal goal) {
        if (completed.add(goal) && notify) player.sendMessage(Message.raw("Circuitry goal complete · "
            + completed.size() + "/" + Goal.ALL.size() + " · " + goal.step));
    }

    /** Inspect the final inventory after the transaction, including a player's first loaded inventory. */
    private static final class Inventory extends EntityEventSystem<EntityStore, InventoryChangeEvent> {
        Inventory() { super(InventoryChangeEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InventoryChangeEvent event) {
            var goals = store.getComponent(chunk.getReferenceTo(index), type);
            if (goals != null) goals.dirty = true;
        }
    }
}
