package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.kinetic.workshop.ParcelFlight;
import com.hytaleinfinite.kinetic.workshop.PlacedParcel;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** A hand delivery is never a receipt at a stock gauge. */
public final class ParcelUse extends SimpleInstantInteraction {
    public static final String ID = "KineticParcelUse";
    public static final BuilderCodec<ParcelUse> CODEC = BuilderCodec
        .builder(ParcelUse.class, ParcelUse::new, SimpleInstantInteraction.CODEC)
        .documentation("Handle a sealed parcel. Crouch to unpack into inventory.")
        .append(new KeyedCodec<>("Charge", Codec.INTEGER), (p, v) -> p.charge = v, p -> p.charge)
        .documentation("Throw strength from one to four. Zero sets down or opens a parcel.").add().build();
    private int charge;

    @Override public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var commands = context.getCommandBuffer();
        var ref = context.getEntity();
        var box = context.getHeldItem();
        if (type != (charge == 0 ? InteractionType.Secondary : InteractionType.Primary)
            || charge < 0 || charge > 4 || commands == null || ref == null || !Parcel.box(box)
            || !Hands.holding(context, box)) return;
        var player = commands.getComponent(ref, PlayerRef.getComponentType());
        var hotbar = commands.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = context.getHeldItemSlot();
        if (player == null || hotbar == null || hotbar.getInventory() != context.getHeldItemContainer()
            || hotbar.getActiveSlot() != slot) return;
        var world = commands.getExternalData().getWorld();
        if (charge > 0) world.execute(() -> ParcelFlight.launch(world, player, slot, box, charge));
        else if (FreightUse.crouching(commands, ref)) world.execute(() -> open(world, player, slot, box));
        else world.execute(() -> PlacedParcel.place(world, player, slot, box));
        context.getState().state = InteractionState.Finished;
    }

    /** Revalidate the selected parcel after leaving the interaction's entity iteration. */
    public static boolean open(World world, PlayerRef player, short slot, ItemStack box) {
        var ref = player.getReference();
        if (!world.isInThread() || !player.isValid() || ref == null || !ref.isValid()
            || ref.getStore() != world.getEntityStore().getStore() || !Parcel.box(box)) return false;
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        if (store.getComponent(ref, DeathComponent.getComponentType()) != null
            || store.getComponent(ref, PlayerRef.getComponentType()) != player || pose == null || motion == null
            || motion.getMovementStates() == null || !motion.getMovementStates().crouching
            || hotbar == null || hotbar.getActiveSlot() != slot || slot < 0
            || slot >= hotbar.getInventory().getCapacity() || !box.equals(hotbar.getInventory().getItemStack(slot))) return false;
        var contents = Parcel.contents(box);
        if (contents.isEmpty()) return false;
        var bar = hotbar.getInventory();
        var targets = new ArrayList<ItemContainer>();
        targets.add(bar);
        var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
        var pack = store.getComponent(ref, InventoryComponent.Backpack.getComponentType());
        if (storage != null) targets.add(storage.getInventory());
        if (pack != null) targets.add(pack.getInventory());
        var trial = new ContainerPort(targets.stream().map(ItemContainer::clone).toList(), List.of());
        if (!trial.into().getFirst().removeItemStackFromSlot(slot, box, 1, true, true).succeeded()) return false;
        for (var item : contents) {
            if (trial.insert(item, false) != item.getQuantity()) {
                player.sendMessage(Message.translation("kinetic.freight.space"));
                return false;
            }
        }
        var point = new Vector3d(pose.getPosition()).add(0, .5, 0);
        if (!bar.removeItemStackFromSlot(slot, box, 1, true, true).succeeded()) return false;
        var inventory = new ContainerPort(targets, List.of());
        for (var item : contents) {
            int left = item.getQuantity() - inventory.insert(item, false);
            // An inventory listener may have filled a slot during the removal callback.
            if (left > 0) DroppedItems.drop(world, point.x, point.y, point.z, item.withQuantity(left));
        }
        return true;
    }
}
