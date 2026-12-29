package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.Objects;

/** The right slot holds the editable pattern, leaving the blank stack alone.
 * Read older terminals with a pattern in the left slot as well. Each editor
 * must see a particular pattern before it can overwrite or erase it. */
final class PatternTray {
    private static final short FIRST=0;
    private final Device terminal;
    private ItemStack loaded;

    PatternTray(Device terminal) { this.terminal=terminal; }

    private ItemStack output() { return terminal.result().getItemStack(FIRST); }
    ItemStack current() {
        if (Crafting.encoded(output())) return output();
        var input=terminal.bays().getItemStack(FIRST);
        return Crafting.encoded(input) ? input : null;
    }
    boolean insert(ItemContainer items,short slot) {
        if (current()!=null || !ItemStack.isEmpty(output()) || !Crafting.encoded(items.getItemStack(slot))) return false;
        if (Containers.move(items,slot,terminal.result(),FIRST,1)!=1) return false;
        terminal.changed();
        return true;
    }
    ItemStack read() { return loaded=current(); }
    void removed() { if (current()==null) loaded=null; }
    boolean stale() { return !Objects.equals(loaded,current()); }

    boolean write(ItemStack encoded) {
        if (!terminal.online() || encoded==null || stale()) return false;
        if (Crafting.encoded(output())) {
            if (!terminal.result().replaceItemStackInSlot(FIRST,loaded,encoded).succeeded()) return false;
            terminal.changed();
        } else if (!Crafting.install(terminal,encoded)) return false;
        read();
        return true;
    }

    boolean erase() {
        if (stale() || loaded==null || !terminal.online()) return false;
        if (!Crafting.encoded(output())) {
            if (!Crafting.erase(terminal)) return false;
        } else {
            if (!terminal.result().replaceItemStackInSlot(FIRST,loaded,new ItemStack("Lattice_Blank_Pattern")).succeeded()) return false;
            terminal.changed();
        }
        read();
        return true;
    }
}
