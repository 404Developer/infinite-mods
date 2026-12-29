package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** A session's terminal shortcuts. Only the key belongs here. A visible row
 * and the actual transaction always come from this terminal's filtered list. */
final class TerminalPins {
    private static final int LIMIT=9;
    private static final WeakHashMap<PlayerRef,TerminalPins> SESSIONS=new WeakHashMap<>();
    private record Pin(ItemStack item,String fluid,boolean auto,boolean taken) {
        boolean matches(ItemStack candidate,String liquid) {
            if (fluid!=null) return fluid.equals(liquid);
            return liquid==null && item.isStackableWith(candidate);
        }
    }
    private final ArrayList<Pin> pins=new ArrayList<>(LIMIT);

    static synchronized TerminalPins open(PlayerRef viewer) {
        var shelf=SESSIONS.computeIfAbsent(viewer,k->new TerminalPins());
        shelf.pins.removeIf(pin->pin.auto && pin.taken);
        return shelf;
    }

    boolean empty() { return pins.isEmpty(); }
    int size() { return pins.size(); }
    void clear() { pins.clear(); }

    int index(ItemStack item,String fluid) {
        for (int i=0;i<pins.size();i++) if (pins.get(i).matches(item,fluid)) return i;
        return -1;
    }

    private void add(ItemStack item,String fluid,boolean automatic) {
        if (pins.size()==LIMIT) pins.removeFirst();
        pins.add(new Pin(fluid==null ? item.withQuantity(1) : null,fluid,automatic,false));
    }

    String toggle(ItemStack item,String fluid) {
        int i=index(item,fluid);
        if (i>=0) {
            pins.remove(i);
            return "Unpinned";
        }
        boolean full=pins.size()==LIMIT;
        add(item,fluid,false);
        return full ? "Replaced oldest pin" : "Pinned   /   "+pins.size()+" of "+LIMIT;
    }

    void requested(ItemStack output) {
        if (ItemStack.isEmpty(output) || IndexEntry.marker(output.getItemId())) return;
        String fluid=FluidParcel.fluid(output);
        int i=index(output,fluid);
        if (i>=0 && !pins.get(i).auto) return;
        if (i>=0) pins.remove(i);
        add(output,fluid,true);
    }

    void collected(ItemStack item,String fluid) {
        int i=index(item,fluid);
        if (i<0) return;
        var pin=pins.get(i);
        if (pin.auto && !pin.taken) pins.set(i,new Pin(pin.item,pin.fluid,true,true));
    }
}
