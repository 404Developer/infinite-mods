package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A four-hook rack. The instrument owns the actual items and the props only show them. */
public final class OutfitStand {
    private OutfitStand() {}

    public static final String MOUNTED = "Armor mounted";

    @Nullable public static ItemArmorSlot hook(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        var armor = stack.getItem().getArmor();
        return armor == null ? null : armor.getArmorSlot();
    }

    @Nullable public static ItemStack on(Instrument stand, ItemArmorSlot hook) {
        for (var item : stand.outfit) if (hook(item) == hook) return item;
        return null;
    }

    static String describe(Instrument stand) {
        return stand.outfit.isEmpty() ? "Empty stand · F with armor"
            : "Outfit · " + stand.outfit.size() + "/4 · Crouch + F empty-handed to take "
            + Format.name(stand.outfit.getFirst().getItem(), "en-US");
    }

    /** List snapshots make reentrant changes by inventory listeners observable. */
    @Nullable public static String use(World world, Vector3i p, boolean crouch, ItemContainer items, short slot) {
        int x = p.x, y = p.y, z = p.z;
        if (slot < 0 || slot >= items.getCapacity() || !Instruments.OUTFIT.equals(Instruments.block(world, x, y, z))) return null;
        var stand = Instrument.at(world, x, y, z);
        if (stand == null) return null;
        var before = stand.outfit;
        var held = items.getItemStack(slot);
        boolean take = ItemStack.isEmpty(held);
        if (take) {
            if (!crouch || before.isEmpty()) return describe(stand);
            var first = before.getFirst();
            var left = List.copyOf(before.subList(1, before.size()));
            stand.outfit = left;
            var result = items.addItemStackToSlot(slot, first);
            if (!result.succeeded() || !ItemStack.isEmpty(result.getRemainder())) {
                if (stand == Instrument.at(world, x, y, z) && stand.outfit == left) stand.outfit = before;
                else DroppedItems.drop(world, x + .5, y + .5, z + .5, first);
                return null;
            }
        } else {
            var hook = hook(held);
            if (hook == null) return "Hold a piece of armor";
            if (on(stand, hook) != null) return hook + " hook occupied · Crouch + F empty-handed to retrieve armor";
            var one = held.withQuantity(1);
            if (!items.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return null;
            if (stand != Instrument.at(world, x, y, z) || stand.outfit != before) {
                var back = items.addItemStackToSlot(slot, one);
                if (!back.succeeded() || !ItemStack.isEmpty(back.getRemainder()))
                    DroppedItems.drop(world, x + .5, y + .5, z + .5, one);
                return null;
            }
            var next = new ArrayList<>(before);
            next.add(one);
            next.sort(Comparator.comparing(OutfitStand::hook));
            stand.outfit = List.copyOf(next);
        }
        BlockEntities.markChanged(world, x, y, z);
        InstrumentUse.click(world, x, y, z);
        return take ? "Armor returned" : MOUNTED;
    }

    static void show(ItemDisplays displays, World world, long pos, Direction front, Instrument stand) {
        var views = new ArrayList<ItemDisplays.Shown>(4);
        float yaw = front.dy != 0 ? 0 : (float) Math.atan2(-front.dx, -front.dz);
        for (var stack : stand.outfit) {
            var hook = hook(stack);
            if (hook == null) continue;
            double side = hook == ItemArmorSlot.Hands ? .31 : 0;
            double height = switch (hook) {
                case Head -> .85;
                case Chest -> .55;
                case Hands -> .50;
                case Legs -> .22;
            };
            var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + height, BlockPos.z(pos) + .5)
                .add(.16 * front.dx + side * front.dz, 0, .16 * front.dz - side * front.dx);
            views.add(new ItemDisplays.Shown(stack, at, yaw, hook == ItemArmorSlot.Hands ? .34f : .48f));
        }
        displays.show(world, pos, views.toArray(ItemDisplays.Shown[]::new));
    }
}
