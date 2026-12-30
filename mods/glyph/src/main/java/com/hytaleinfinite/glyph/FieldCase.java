package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.Predicate;

/** Expose the contents of the actual mounted bag. A view lives for one world-thread call,
 * so a successful write can replace the fitted stack before anyone moves or refits it. */
final class FieldCase implements ItemPort {
    static final String ID="Glyph_Field_Case";
    static final String TYPES="field_case inventory";
    private final GlyphNode owner;
    private final String side;
    private SimpleItemContainer mount;
    private ItemContainer tray;

    FieldCase(GlyphNode owner,String side) {
        this.owner=owner;
        this.side=side;
    }

    boolean same(FieldCase other) { return owner==other.owner && side.equals(other.side); }

    ItemContainer slots() {
        if (tray==null) {
            var item=Equipment.fitted(owner,side);
            if (ItemStack.isEmpty(item) || !ID.equals(item.getItemId())) throw new IllegalArgumentException("Case removed");
            mount=new SimpleItemContainer((short)1);
            mount.setItemStackForSlot((short)0,item,false);
            tray=OpenFieldCase.tray(mount,(short)0);
            if (tray==null) throw new IllegalArgumentException("Cannot open Field Case");
        }
        return tray;
    }

    void save() {
        if (mount==null) return;
        var item=mount.getItemStack((short)0);
        if ("left".equals(side)) owner.drive.left=item;
        else owner.drive.right=item;
    }

    /** A legacy bag can be emptied by hand. Do not turn a nested inventory into a peripheral. */
    static boolean mountable(ItemStack item) {
        var parent=new SimpleItemContainer((short)1);
        parent.setItemStackForSlot((short)0,item,false);
        try {
            var contents=OpenFieldCase.tray(parent,(short)0);
            return contents!=null && Containers.stacks(contents).stream().allMatch(FieldCase::accepts);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    static boolean accepts(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || Containers.holdsItems(stack)) return false;
        return !stack.getItemId().startsWith("Glyph_") || !stack.getItemId().endsWith("Rover");
    }

    @Override public int insert(ItemStack stack,boolean simulate) {
        return accepts(stack)?ContainerPort.of(slots()).insert(stack,simulate):0;
    }

    @Override public ItemStack extract(int limit,Predicate<ItemStack> filter,boolean simulate) {
        return ContainerPort.of(slots()).extract(limit,filter,simulate);
    }
}
