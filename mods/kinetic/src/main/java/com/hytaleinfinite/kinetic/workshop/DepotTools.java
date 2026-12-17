package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Hand work on open depots. The grip has no access to closed containers or creatures. */
public final class DepotTools {
    public static final int USES = 8;
    public static final Map<String, String> FINISHES = finishes();
    private static final String WEAR = "KineticPolishingUses";

    private DepotTools() {}

    private static Map<String, String> finishes() {
        Map<String, String> recipes = new LinkedHashMap<>();
        recipes.put("Ingredient_Crystal_Cyan", WorkshopKit.LENS);
        for (String stone : List.of("Aqua", "Basalt", "Calcite", "Chalk", "Gold", "Ledge", "Lime", "Magma_Cooled",
                "Marble", "Quartzite", "Sandstone", "Sandstone_Red", "Sandstone_White", "Shale", "Slate", "Stone", "Volcanic")) {
            String brick = "Rock_" + stone + "_Brick";
            recipes.put(brick, brick + "_Smooth");
        }
        return Map.copyOf(recipes);
    }

    public static int remaining(@Nullable ItemStack cloth) {
        if (ItemStack.isEmpty(cloth) || !WorkshopKit.CLOTH.equals(cloth.getItemId())) {
            return 0;
        }
        Integer left = cloth.getFromMetadataOrNull(WEAR, Codec.INTEGER);
        return left == null ? USES : Math.clamp(left, 0, USES);
    }

    /** Use the same wear counter and tooltip in a player's hand and in a powered hand. */
    public static ItemStack worn(ItemStack cloth) {
        int left = remaining(cloth) - 1;
        return left <= 0 ? ItemStack.EMPTY : Headgear.describe(cloth.withMetadata(WEAR, Codec.INTEGER, left), wear(left));
    }

    private static Message wear(int left) {
        return Message.translation("kinetic.workshop.wear").param("count", left);
    }

    private static boolean free(Depot depot, ItemStack input) {
        // A press or deployer has first claim on the middle. Its input disappears from the output port.
        return input.equals(depot.held()) && depot.port(null).extract(1, candidate -> candidate == input, true) != null;
    }

    static boolean polish(WorkshopUse.Hand hand, Vector3i target) {
        var world = hand.world();
        int x = target.x, y = target.y, z = target.z;
        var depot = Depots.at(world, x, y, z);
        var input = depot == null ? null : depot.held();
        String product = ItemStack.isEmpty(input) ? null : FINISHES.get(input.getItemId());
        if (product == null || !input.isStackableWith(new ItemStack(input.getItemId(), 1))) {
            return hand.fail("polish");
        }
        var result = List.of(new ItemStack(product, 1));
        if (!free(depot, input) || !depot.make(1, result, true)) {
            return hand.fail("occupied");
        }
        int left = remaining(hand.item());
        ItemStack reserved = hand.item();
        if (!hand.creative()) {
            if (left <= 0) {
                return hand.fail("spent");
            }
            left--;
            reserved = worn(hand.item());
            if (!hand.replace(reserved)) {
                return false;
            }
        }
        // The hand transaction may invoke another inventory callback. Recheck the exact workpiece.
        if (Depots.at(world, x, y, z) != depot || !free(depot, input) || !depot.make(1, result, false)) {
            if (!hand.creative()) {
                refund(hand, reserved, target);
            }
            return hand.fail("occupied");
        }
        BlockEntities.markChanged(world, x, y, z);
        hand.player().sendMessage(Message.join(result.getFirst().getItem().getTranslationMessage(), Message.raw(" · "), wear(left)));
        hand.feedback(target, "Polish", "Polish", 27 / 32.0);
        return true;
    }

    private static void refund(WorkshopUse.Hand hand, ItemStack reserved, Vector3i target) {
        if (!ItemStack.isEmpty(reserved)) {
            // Only repair the same cloth. A callback may have moved or replaced it.
            WorkshopKit.replace(hand.bar(), hand.slot(), reserved, hand.item());
        } else if (ContainerPort.of(hand.bar()).insert(hand.item(), false) == 0) {
            drop(hand.world(), target, hand.item());
        }
        hand.sync();
    }

    static boolean grip(WorkshopUse.Hand hand, Vector3i at) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || Depots.at(world, at.x, at.y, at.z) == null) {
            return hand.fail("reach");
        }
        int count;
        ItemStack sample;
        if (hand.crouch()) {
            var port = ItemLookup.find(world, at.x, at.y, at.z, null);
            if (port == null) {
                return false;
            }
            short slot = (short) ((hand.slot() + 1) % hand.bar().getCapacity());
            sample = hand.bar().getItemStack(slot);
            if (slot == hand.slot() || ItemStack.isEmpty(sample)) {
                return hand.fail("next");
            }
            count = send(world, at, hand.bar(), slot, port, hand.creative());
        } else {
            var inventory = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            sample = collect(world, at, inventory);
            if (sample == null) {
                return hand.fail("nothing");
            }
            if (ItemStack.isEmpty(sample)) {
                return hand.fail("space");
            }
            count = sample.getQuantity();
        }
        if (count <= 0) {
            return hand.fail("space");
        }
        hand.player().sendMessage(Message.translation(hand.crouch() ? "kinetic.workshop.sent" : "kinetic.workshop.grabbed")
            .param("stack", Format.items(sample.withQuantity(count))));
        hand.feedback(at, "Grip", null, .85);
        return true;
    }

    private static int send(World world, Vector3i at, ItemContainer bar, short slot, ItemPort port, boolean creative) {
        var source = bar.getItemStack(slot);
        int fits = port.insert(source, true);
        if (fits <= 0 || !creative && !bar.removeItemStackFromSlot(slot, source, fits, true, true).succeeded()) {
            return 0;
        }
        int moved = port.insert(source.withQuantity(fits), false);
        if (!creative && moved < fits) {
            int restored = ContainerPort.of(bar).insert(source.withQuantity(fits - moved), false);
            if (restored + moved < fits) {
                drop(world, at, source.withQuantity(fits - moved - restored));
            }
        }
        return moved;
    }

    /** A null result means there is nothing ready. An empty stack means the receiving bag is full. */
    @Nullable
    public static ItemStack collect(World world, Vector3i at, ItemContainer inventory) {
        if (!world.isInThread() || Depots.at(world, at.x, at.y, at.z) == null) {
            return null;
        }
        var port = ItemLookup.find(world, at.x, at.y, at.z, null);
        var sample = port == null ? null : port.extract(Integer.MAX_VALUE, s -> true, true);
        if (ItemStack.isEmpty(sample)) {
            return null;
        }
        var into = ContainerPort.of(inventory);
        int room = into.insert(sample, true);
        if (room <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = port.extract(room, item -> sample.equals(item) || sample.isStackableWith(item), false);
        if (ItemStack.isEmpty(taken)) {
            return null;
        }
        int added = into.insert(taken, false);
        if (added < taken.getQuantity()) {
            int extra = taken.getQuantity() - added;
            int restored = port.insert(taken.withQuantity(extra), false);
            if (restored < extra) {
                drop(world, at, taken.withQuantity(extra - restored));
            }
        }
        return added > 0 ? taken.withQuantity(added) : ItemStack.EMPTY;
    }

    private static void drop(World world, Vector3i at, ItemStack items) {
        world.execute(() -> DroppedItems.drop(world, at.x + .5, at.y + 1.2, at.z + .5, items));
    }
}
