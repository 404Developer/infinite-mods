package example.interop;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Independent native bag fixture. The Trial bench can open its own docked harness only.
 * A portable cargo stack from an older save may leave the bag, never enter it. */
final class PocketDock {
    private PocketDock() {}

    static ItemPort mounted(ItemContainer rack, BooleanSupplier enabled) {
        short slot = 0;
        var owner = rack.getItemStack(slot);
        if (ItemStack.isEmpty(owner) || !"Trial_Harness".equals(owner.getItemId())) return null;
        var pocket = ItemStackItemContainer.getContainer(rack, slot);
        if (pocket == null) return null;
        var port = ContainerPort.of(pocket);
        return new ItemPort() {
            private boolean live() { return enabled.getAsBoolean() && rack.getItemStack(slot) == owner; }

            @Override public boolean canInsert() { return live(); }
            @Override public boolean canExtract() { return live(); }

            @Override public int insert(ItemStack item, boolean simulate) {
                return live() && !Containers.holdsItems(item) ? port.insert(item, simulate) : 0;
            }

            @Override public ItemStack extract(int max, Predicate<ItemStack> match, boolean simulate) {
                return live() ? port.extract(max, item -> match.test(item) && live(), simulate) : null;
            }
        };
    }
}
