package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.EnumMap;
import java.util.UUID;
import java.util.WeakHashMap;

/** Editable copies are private to the settings panel. Search text stays in
 * memory for this connection only, even when remember-search is enabled. */
final class TerminalOptions {
    static final BuilderCodec<TerminalOptions> CODEC=BuilderCodec.builder(TerminalOptions.class,TerminalOptions::new)
        .append(new KeyedCodec<>("PinOrders",Codec.BOOLEAN),(o,v)->o.pin=v,o->o.pin).add()
        .append(new KeyedCodec<>("Notify",Codec.BOOLEAN),(o,v)->o.notify=v,o->o.notify).add()
        .append(new KeyedCodec<>("SearchModNameInTooltips",Codec.BOOLEAN),(o,v)->o.modNames=v,o->o.modNames).add()
        .append(new KeyedCodec<>("AutoFocusSearch",Codec.BOOLEAN),(o,v)->o.focus=v,o->o.focus).add()
        .append(new KeyedCodec<>("LargeCounts",Codec.BOOLEAN),(o,v)->o.large=v,o->o.large).add()
        .append(new KeyedCodec<>("RememberSearch",Codec.BOOLEAN),(o,v)->o.remember=v,o->o.remember).add()
        .append(new KeyedCodec<>("ReturnGrid",Codec.BOOLEAN),(o,v)->o.clear=v,o->o.clear).add()
        .append(new KeyedCodec<>("HalfStacks",Codec.BOOLEAN),(o,v)->o.half=v,o->o.half).add()
        .append(new KeyedCodec<>("ShowCellUpgrades",Codec.BOOLEAN),(o,v)->o.upgrades=v,o->o.upgrades).add()
        .append(new KeyedCodec<>("ShowCellContent",Codec.BOOLEAN),(o,v)->o.contents=v,o->o.contents).add()
        .append(new KeyedCodec<>("MaxCellContentShown",Codec.INTEGER),(o,v)->o.entries=Math.clamp(v,1,32),o->o.entries).add()
        .append(new KeyedCodec<>("Rows",Codec.INTEGER),(o,v)->o.rows=Math.clamp(v,2,4),o->o.rows).add()
        .append(new KeyedCodec<>("ProviderRows",Codec.INTEGER),(o,v)->o.providerRows=Math.clamp(v,1,3),o->o.providerRows).add()
        .append(new KeyedCodec<>("OpeningPage",Codec.INTEGER),(o,v)->o.start=Math.clamp(v,0,3),o->o.start).add()
        .append(new KeyedCodec<>("Sort",Codec.INTEGER),(o,v)->o.sort=Math.clamp(v,0,5),o->o.sort).add()
        .append(new KeyedCodec<>("View",Codec.INTEGER),(o,v)->o.view=Math.clamp(v,0,2),o->o.view).add()
        .build();

    private static final WeakHashMap<PlayerRef,EnumMap<Console.Tab,String>> SEARCH=new WeakHashMap<>();
    boolean pin=true,notify=true,clear,remember=true,half;
    boolean upgrades=true,contents=true,modNames,focus,large;
    int entries=5;
    int rows=4,providerRows=3,sort,view=2,start;

    TerminalOptions copy() {
        var o=new TerminalOptions();
        o.pin=pin;
        o.notify=notify;
        o.clear=clear;
        o.remember=remember;
        o.modNames=modNames;
        o.focus=focus;
        o.large=large;
        o.half=half;
        o.upgrades=upgrades;
        o.contents=contents;
        o.entries=entries;
        o.rows=rows;
        o.providerRows=providerRows;
        o.sort=sort;
        o.view=view;
        o.start=start;
        return o;
    }

    boolean defaults() { return pin && notify && !clear && remember && !modNames && !focus && !large && !half && upgrades && contents && entries==5 && rows==4 && providerRows==3 && sort==0 && view==2 && start==0; }

    static boolean notices(UUID user) { return PanelTheme.options(user).notify; }

    static synchronized void forgetSearch(PlayerRef viewer) { SEARCH.remove(viewer); }

    static synchronized void search(PlayerRef viewer,Console.Tab tab,String text) {
        if (text.isEmpty()) {
            var saved=SEARCH.get(viewer);
            if (saved==null) return;
            saved.remove(tab);
            if (saved.isEmpty()) SEARCH.remove(viewer);
        } else SEARCH.computeIfAbsent(viewer,k->new EnumMap<>(Console.Tab.class)).put(tab,text);
    }

    static synchronized String search(PlayerRef viewer,Console.Tab tab) {
        var saved=SEARCH.get(viewer);
        return saved==null ? "" : saved.getOrDefault(tab,"");
    }
}
