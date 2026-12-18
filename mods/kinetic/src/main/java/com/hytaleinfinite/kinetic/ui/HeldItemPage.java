package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A tool editor follows its original hotbar slot and closes on a swap, death or world change. */
public abstract class HeldItemPage extends BlockScreen {
    protected final ItemContainer bar;
    protected final short slot;
    protected ItemStack held;

    @FunctionalInterface
    protected interface Factory {
        HeldItemPage page(PlayerRef reader, World world, ItemContainer bar, short slot);
    }

    protected HeldItemPage(PlayerRef reader, World world, ItemContainer bar, short slot, String layout) {
        super(reader, world, new Vector3i(), "Pages/Infinite/" + layout + ".ui");
        this.bar = bar;
        this.slot = slot;
        held = bar.getItemStack(slot);
    }

    @Nullable
    private static InventoryComponent.Hotbar hand(PlayerRef reader, World world) {
        var ref = reader.getReference();
        if (!world.isInThread() || ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) return null;
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    protected static boolean openItem(PlayerRef reader, World world, @Nullable InteractionContext context,
                                      String id, Factory factory) {
        var hand = hand(reader, world);
        if (hand == null) return false;
        short slot = hand.getActiveSlot();
        ItemContainer bar = hand.getInventory();
        if (slot < 0 || slot >= bar.getCapacity()) return false;
        ItemStack held = bar.getItemStack(slot);
        if (ItemStack.isEmpty(held) || held.getQuantity() != 1 || !id.equals(held.getItemId())) return false;
        if (context != null && (context.getHeldItemContainer() != bar || context.getHeldItemSlot() != slot
            || !held.equals(context.getHeldItem()))) return false;
        var ref = reader.getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null || player.getPageManager().getCustomPage() != null) return false;
        player.getPageManager().openCustomPage(ref, ref.getStore(), factory.page(reader, world, bar, slot));
        return true;
    }

    @Override protected boolean isThere() {
        var hand = hand(playerRef, world);
        return hand != null && hand.getInventory() == bar && hand.getActiveSlot() == slot
            && held.equals(bar.getItemStack(slot));
    }

    protected final boolean update(ItemStack written) {
        if (!isThere() || !bar.replaceItemStackInSlot(slot, held, written).succeeded()) return false;
        held = written;
        return true;
    }
}
