package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.iterator.BlockIterator;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import org.joml.Vector3i;

/** The server decides which physical front the player can reach. No packet-supplied slot or quantity. */
final class DrawerHands extends EntityEventSystem<EntityStore, DamageBlockEvent> {
    private record Tap(UUID cabinet, long revision, int part, short slot, ItemStack sample, long at) {}
    private static final Map<PlayerRef, Tap> taps = Collections.synchronizedMap(new WeakHashMap<>());

    DrawerHands() { super(DamageBlockEvent.class); }
    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
    @Override public Set<Dependency<EntityStore>> getDependencies() { return RootDependency.lastSet(); }

    @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> db,
                                 CommandBuffer<EntityStore> buffer, DamageBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || !(event.getDamage() > 0)
                || !ItemStack.isEmpty(event.getItemInHand())) return;
        var world = db.getExternalData().getWorld();
        var at = event.getTargetBlock();
        var store = Cabinet.at(world, BlockPos.pack(at.x, at.y, at.z));
        if (store != null && interact(world, at, store, chunk.getComponent(index, PlayerRef.getComponentType()), true))
            event.setCancelled(true);
    }

    private static boolean clear(World world, Vector3i at, PlayerRef player, BlockHit hit) {
        var ref = player.getReference();
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (eye == null || !eye.isFinite()) return false;
        double endX = at.x + .5 + hit.x(), endY = at.y + .5 + hit.y(), endZ = at.z + .5 + hit.z();
        double distance = eye.distanceSquared(endX, endY, endZ);
        // Even a sliver of a solid neighbour across the sight line blocks the shortcut.
        return distance > 0 && distance <= 36 && BlockIterator.iterateFromTo(eye.x, eye.y, eye.z, endX, endY, endZ,
            (x, y, z, x0, y0, z0, x1, y1, z1) -> at.equals(x,y,z) || Blocks.isClear(Blocks.type(world,x,y,z)));
    }

    static boolean interact(World world, Vector3i at, Cabinet store, PlayerRef player, boolean hitBlock) {
        Tap previous = taps.remove(player);
        if (!store.drawer() || store.channel() || store.spec().echo()) return false;
        var carry = Carry.of(world, player);
        if (carry == null || carry.at().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 36
                || carry.active() < 0 || carry.active() >= carry.bar().getCapacity() || !ServiceState.adventure(carry)) return false;
        var held = carry.hand().get();
        boolean empty = ItemStack.isEmpty(held);
        if (!empty && (hitBlock || !Cargo.automatic(held))) return false;
        var ref = player.getReference();
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        boolean crouch = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        if (!hitBlock && !crouch && empty && previous == null) return false;
        var hit = BlockHit.of(world, ref.getStore(), ref, at);
        var target = Fronts.target(hit, Blocks.rotation(world, at.x, at.y, at.z), store.spec().compartments());
        if (target == null || !clear(world, at, player, hit)) return false;
        if (hitBlock && MachinePermissions.registered()) {
            var block = Blocks.type(world, at.x, at.y, at.z);
            if (block == null || MachinePermissions.check(new MachinePermissions.Contact(world, player.getUuid(),
                    at.x, at.y, at.z, hit.face().opposite(), MachinePermissions.Kind.BREAK, block.getId(), block,
                    ItemStack.EMPTY, "")) == MachinePermissions.Decision.DENY) return false;
        }
        var wall = Wall.open(world, BlockPos.pack(at.x, at.y, at.z), null, player.getUuid());
        if (wall == null || wall.root != store || !wall.live() || held != carry.hand().get()) return false;
        int part = target.part();
        var sample = store.sample(part);
        boolean repeat = !hitBlock && !target.pull() && previous != null && previous.part == part
            && previous.slot == carry.active() && previous.cabinet.equals(store.id()) && previous.revision == store.revision()
            && Cargo.same(previous.sample, sample) && (empty || Cargo.same(sample, held))
            && System.nanoTime() - previous.at < 300_000_000L;
        // Ordinary Use still opens the menu with an empty hand, tools or an unrelated stack.
        if (!hitBlock && !crouch && !repeat) {
            if (empty || target.pull()) return false;
            if (ItemStack.isEmpty(sample)) {
                int space = store.spec().compact() ? store.put(held, true) : store.put(part, held, true);
                if (space <= 0 || held != carry.hand().get()) return false;
            } else if (!Cargo.same(held, sample)) return false;
        }
        var control = new StoreControls(wall, part);
        control.refresh();
        if (!control.current()) return false;
        long moved;
        if (repeat) {
            moved = matching(carry, control, store, part, sample);
        } else if (empty) {
            // A held attack can land again just after the last withdrawal.
            // Leave the front intact, even when there is no longer anything to take.
            moved = control.takeStack(carry, hitBlock ? !crouch : target.pull());
        } else {
            // Pay only for actual space. Never pass a disposal receipt from a shortcut.
            moved = control.deposit(carry.hand(), target.pull() ? 1 : held.getQuantity());
            if (moved > 0 && !target.pull() && Cargo.same(held, store.sample(part)))
                taps.put(player, new Tap(store.id(), store.revision(), part, carry.active(), held.withQuantity(1), System.nanoTime()));
        }
        player.sendMessage(Message.raw("Front " + (part + 1) + "   /   " +
            (moved == 0 ? "Nothing moved." : (empty && !repeat ? "Took " : "Stored ") + moved)));
        return true;
    }

    private static long matching(Carry carry, StoreControls control, Cabinet store, int part, ItemStack sample) {
        long total = 0;
        for (var bag : List.of(carry.pockets(), carry.bar())) {
            for (short i = 0; i < bag.getCapacity(); i++) {
                var stack = bag.getItemStack(i);
                if (!Cargo.same(sample, stack) || !Cargo.automatic(stack)) continue;
                control.refresh();
                if (!control.current() || !Cargo.same(sample, store.sample(part))) return total;
                int paid = control.deposit(new ReturnTrip.Slot(bag, i), stack.getQuantity());
                total += paid;
                if (paid < stack.getQuantity()) return total;
            }
        }
        return total;
    }
}
