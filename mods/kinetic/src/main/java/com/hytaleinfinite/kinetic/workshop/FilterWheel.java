package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryActiveSlotRequestEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A brief extension of crouch-use. Changing the sample, target, slot or stance releases the wheel. */
public final class FilterWheel extends EntityEventSystem<EntityStore, InventoryActiveSlotRequestEvent> {
    record Selection(Vector3i at, short slot, ItemStack held, @Nullable BeltGate gate, @Nullable Chute chute,
                     ItemStack sample, int amount, boolean exact, long until) {
        boolean current(World world, Ref<EntityStore> ref, InventoryComponent.Hotbar bar) {
            if (world.getTick() >= until || bar.getActiveSlot() != slot || !WorkshopKit.crouching(ref.getStore(), ref)
                || !held.equals(bar.getInventory().getItemStack(slot))) return false;
            if (gate != null) return BeltGate.at(world, at.x, at.y, at.z) == gate && gate.kind() == BeltGate.Kind.FILTERED
                && sample.equals(gate.samples().getItemStack((short) 0)) && gate.exact() == exact && gate.amount() == amount;
            return chute != null && Chutes.at(world, at.x, at.y, at.z) == chute && chute.smart()
                && sample.equals(chute.sample()) && chute.amount() == amount && chute.exact() == exact;
        }
    }

    FilterWheel() { super(InventoryActiveSlotRequestEvent.class); }

    public static void begin(World world, Ref<EntityStore> ref, Vector3i at, ItemStack held,
                             @Nullable BeltGate gate, @Nullable Chute chute) {
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0 || (gate == null) == (chute == null)) return;
        var sample = gate == null ? chute.sample() : gate.samples().getItemStack((short) 0);
        if (ItemStack.isEmpty(sample)) return;
        WorkshopKit.session(ref.getStore(), ref).filter = new Selection(new Vector3i(at), bar.getActiveSlot(), held, gate, chute,
            sample, gate == null ? chute.amount() : gate.amount(), gate == null ? chute.exact() : gate.exact(),
            world.getTick() + 6L * world.getTps());
    }

    @Override public Query<EntityStore> getQuery() { return InventoryComponent.Hotbar.getComponentType(); }

    @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                 @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InventoryActiveSlotRequestEvent event) {
        if (event.isCancelled() || !event.isClientRequest()
            || event.getInventorySectionId() != InventoryComponent.HOTBAR_SECTION_ID) return;
        var ref = chunk.getReferenceTo(index);
        var viewer = chunk.getComponent(index, PlayerRef.getComponentType());
        if (viewer == null) return;
        var session = WorkshopKit.session(store, ref);
        var pick = session.filter;
        if (pick == null) return;
        session.filter = null;
        var world = store.getExternalData().getWorld();
        var bar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
        int before = event.getPreviousSlot(), after = event.getNewSlot(), size = bar.getInventory().getCapacity();
        if (before != pick.slot || before >= size || after < 0 || after >= size || size < 3) return;
        int delta = Math.floorMod(after - before, size);
        if (delta != 1 && delta != size - 1) return;
        var player = chunk.getComponent(index, Player.getComponentType());
        if (player == null || player.getPageManager().getCustomPage() != null || WorkshopKit.live(world, viewer) == null
            || !pick.current(world, ref, bar) || !pick.at.equals(WorkshopAim.find(world, ref, 6))) return;
        event.setCancelled(true);
        int amount = Math.clamp(pick.amount + (delta == 1 ? -1 : 1), 1, 64);
        if (pick.gate != null) pick.gate.amount(amount);
        else pick.chute.amount(amount);
        BlockEntities.markChanged(world, pick.at.x, pick.at.y, pick.at.z);
        begin(world, ref, pick.at, pick.held, pick.gate, pick.chute);
        viewer.sendMessage(Message.raw((pick.exact ? "Exactly " : "Up to ") + amount + " per batch"));
    }
}
