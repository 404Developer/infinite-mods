package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The placard owns one real sample. Presenting a key never transfers it. */
public final class ItemPlacard {
    public enum Action {
        MOUNTED("Sample mounted"), TAKEN("Sample removed"), YES("Item accepted"), NO("Item does not match"),
        EMPTY("Hold an item or a configured filter"), TAKE("Crouch empty-handed to remove the sample");

        final String label;
        Action(String label) { this.label = label; }
    }

    private ItemPlacard() {}

    @Nullable
    public static Action use(World world, Vector3i pos, boolean crouch, ItemContainer items, short slot) {
        int x = pos.x, y = pos.y, z = pos.z;
        if (slot < 0 || slot >= items.getCapacity() || !Instruments.PLACARD.equals(Instruments.block(world, x, y, z))) return null;
        var s = Instrument.at(world, x, y, z);
        return s == null ? null : transfer(world, pos, crouch, items, slot, s);
    }

    /** Install a separately supplied blank handset on an empty control stand. */
    public static boolean handset(World world, Vector3i pos, ItemContainer items, short slot) {
        if (slot < 0 || slot >= items.getCapacity() || !RemoteControl.isHandset(items.getItemStack(slot))
            || !Instruments.STAND.equals(Instruments.block(world, pos.x, pos.y, pos.z))) return false;
        var target = Instrument.at(world, pos.x, pos.y, pos.z);
        return target != null && target.displayItem() == null
            && transfer(world, pos, false, items, slot, target) == Action.MOUNTED;
    }

    @Nullable
    static Action transfer(World world, Vector3i pos, boolean crouch, ItemContainer items, short slot, Instrument s) {
        int x = pos.x, y = pos.y, z = pos.z;
        var held = items.getItemStack(slot);
        var sample = s.displayItem;
        if (sample == null) {
            if (ItemStack.isEmpty(held) || RoutingTools.card(held) && !HandlingFilter.read(held).ready()) return Action.EMPTY;
            var one = held.withQuantity(1);
            if (!items.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return null;
            // Transfer listeners may break or refill the block before returning.
            if (s != Instrument.at(world, x, y, z) || s.displayItem != null) {
                var back = items.addItemStackToSlot(slot, one);
                if (!back.succeeded() || !ItemStack.isEmpty(back.getRemainder())) {
                    DroppedItems.drop(world, x + .5, y + .5, z + .5, one);
                }
                return null;
            }
            s.displayItem = one;
            BlockEntities.markChanged(world, x, y, z);
            InstrumentUse.click(world, x, y, z);
            return Action.MOUNTED;
        }
        if (ItemStack.isEmpty(held)) {
            if (!crouch) return Action.TAKE;
            s.displayItem = null;
            var give = items.addItemStackToSlot(slot, sample);
            if (!give.succeeded() || !ItemStack.isEmpty(give.getRemainder())) {
                if (s == Instrument.at(world, x, y, z) && s.displayItem == null) s.displayItem = sample;
                else DroppedItems.drop(world, x + .5, y + .5, z + .5, sample);
                return null;
            }
            s.placardSteps = s.output = 0;
            BlockEntities.markChanged(world, x, y, z);
            InstrumentUse.click(world, x, y, z);
            return Action.TAKEN;
        }
        boolean match = RoutingTools.card(sample) ? HandlingFilter.read(sample).accepts(held)
            : sample.getItemId().equals(held.getItemId());
        if (match) s.placardSteps = 19;
        InstrumentUse.sound(world, x, y, z, match ? "SFX_Kinetic_Chime_High" : "SFX_Kinetic_Chime_Low");
        return match ? Action.YES : Action.NO;
    }

    static void sample(Instrument s) {
        s.output = s.placardSteps > 0 && s.displayItem != null ? 15 : 0;
        if (s.placardSteps > 0) s.placardSteps--;
    }

    static void show(ItemDisplays displays, World world, long pos, Direction front, ItemStack item) {
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5)
            .add(-.16 * front.dx, -.16 * front.dy, -.16 * front.dz);
        float yaw = front.dy != 0 ? 0 : (float) Math.atan2(-front.dx, -front.dz);
        float pitch = (float) (front.dy * Math.PI / 2);
        displays.show(world, pos, new ItemDisplays.Shown(item, at, yaw, pitch, .72f));
    }
}
