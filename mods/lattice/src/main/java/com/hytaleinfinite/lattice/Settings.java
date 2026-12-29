package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;

/** Save settings and layout descriptions, never inventory contents, charge or a job. */
final class Settings {
    private static final BuilderCodec<Settings> CODEC = BuilderCodec.builder(Settings.class,Settings::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (s,v) -> s.kind = v, s -> s.kind).add()
        .append(new KeyedCodec<>("Layout",MemoryLayout.CODEC),(s,v)->s.layout=v,s->s.layout).add()
        .append(new KeyedCodec<>("Requests",Stocking.CODEC),(s,v)->s.requests=v,s->s.requests).add()
        .append(new KeyedCodec<>("Face", Codec.INTEGER), (s,v) -> s.face = Direction.ALL[Math.clamp(v,0,5)], s -> s.face.ordinal()).add()
        .append(new KeyedCodec<>("Priority", Codec.INTEGER), (s,v) -> s.priority = v, s -> s.priority).add()
        .append(new KeyedCodec<>("Durability",Codec.INTEGER),(s,v)->s.durability=Math.clamp(v,0,99),s->s.durability).add()
        .append(new KeyedCodec<>("AdaptiveTransfers",Codec.BOOLEAN),(s,v)->s.adaptive=v,s->s.adaptive).add()
        .append(new KeyedCodec<>("TransferLimit",Codec.INTEGER),(s,v)->s.transferLimit=Math.clamp(v,0,32000),s->s.transferLimit).add()
        .append(new KeyedCodec<>("Eject",Codec.BOOLEAN),(s,v)->s.eject=v,s->s.eject).add()
        .append(new KeyedCodec<>("WatchIncoming",Codec.BOOLEAN),(s,v)->s.watchIncoming=v,s->s.watchIncoming ? true : null).add()
        .append(new KeyedCodec<>("Access",Codec.INTEGER),(s,v)->s.access=Math.clamp(v,0,2),s->s.access).add()
        .append(new KeyedCodec<>("Unfiltered",Codec.BOOLEAN),(s,v)->s.unfiltered=v,s->s.unfiltered).add()
        .append(new KeyedCodec<>("ShowAllStock",Codec.BOOLEAN),(s,v)->s.showAllStock=v,s->s.showAllStock).add()
        .append(new KeyedCodec<>("SidedCells",Codec.BOOLEAN),(s,v)->s.sidedCells=v,s->s.sidedCells).add()
        .append(new KeyedCodec<>("SeparateCell",Codec.BOOLEAN),(s,v)->s.separateCell=v,s->s.separateCell ? true : null).add()
        .append(new KeyedCodec<>("TransferWhenFull",Codec.BOOLEAN),(s,v)->s.transferWhenFull=v,s->s.transferWhenFull).add()
        .append(new KeyedCodec<>("Threshold",Codec.LONG),(s,v)->s.largeThreshold=v>Integer.MAX_VALUE ? v : 0,
            s->s.largeThreshold==0 ? null : s.largeThreshold).add()
        .append(new KeyedCodec<>("Setting", Codec.INTEGER), (s,v) -> s.setting = Math.max(0,v), s -> s.setting).add()
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (s,v) -> s.mode = Math.clamp(v,0,3), s -> s.mode).add()
        .append(new KeyedCodec<>("Samples",CellRules.SAMPLES), (s,v)->s.samples=v,s->s.samples).add()
        .append(new KeyedCodec<>("Sample",ItemStack.CODEC), (s,v) -> s.sample = v, s -> s.sample).add()
        .build();
    static final KeyedCodec<Settings> KEY = new KeyedCodec<>("LatticeSettings",CODEC);

    private String kind = "";
    private Direction face = Direction.DOWN;
    private int priority, setting, mode, access,transferLimit,durability;
    private long largeThreshold;
    private boolean unfiltered,adaptive,showAllStock,sidedCells,transferWhenFull,separateCell;
    private boolean eject,watchIncoming;
    private Stocking requests;
    private MemoryLayout layout;
    private ItemStack sample;
    private ItemStack[] samples=new ItemStack[0];

    private static final String CARD="Lattice_Memory_Card";
    static boolean card(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        var id=stack.getItemId();
        return id.equals(CARD) || id.startsWith(CARD+"_") && Paint.pigment(id.substring(CARD.length()+1));
    }

    @SuppressWarnings("deprecation")
    static ItemStack recolour(ItemStack original,String colour) {
        if (!card(original) || original.getQuantity()!=1 || colour==null || !colour.isEmpty() && !Paint.pigment(colour)) return null;
        var id=colour.isEmpty() ? CARD : CARD+"_"+colour;
        if (id.equals(original.getItemId())) return original;
        var changed=new ItemStack(id,1,original.getMetadata());
        if (!changed.isValid()) return null;
        var display=original.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        if (display!=null && display.getName()!=null && original.getItem().getTranslationKey().equals(display.getName().getMessageId()))
            changed=changed.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(changed.getItem().getTranslationMessage(),display.getDescription()));
        return changed;
    }

    static String clear(com.hypixel.hytale.server.core.inventory.container.ItemContainer bar,short slot,ItemStack held) {
        if (held.getFromMetadataOrNull(KEY)==null) return "Memory Card already blank";
        var blank=held.withMetadata(KEY,null).withMetadata(ItemDisplayMetadata.KEYED_CODEC,null);
        return bar.replaceItemStackInSlot(slot,held,blank).succeeded() ? "Memory Card cleared" : "Card moved";
    }

    static ItemStack save(Device d, ItemStack card) {
        Settings s = new Settings();
        s.kind = d.medium();
        s.layout=MemoryLayout.capture(d);
        if (d.interfaceUnit()) s.requests=d.stock().copy(false);
        s.face = d.face;
        s.priority = d.priority;
        s.access=d.access;
        s.unfiltered=d.unfiltered;
        s.showAllStock=d.showAllStock;
        s.sidedCells=d.sidedCells;
        s.transferWhenFull=d.transferWhenFull;
        s.separateCell=d.separateCell();
        s.mode = d.mode;
        s.setting = d.setting;
        if (d.emitter()) s.largeThreshold=d.largeThreshold;
        if (d.tunnel()) {
            if (d.mode!=0 || d.setting==0) s.setting=Tuning.unused(d);
            if (s.setting==0) return null;
            s.mode=0;
        }
        s.eject = d.eject;
        s.watchIncoming = d.watchIncoming;
        s.transferLimit=d.transferLimit;
        s.adaptive=d.adaptiveTransfers();
        s.durability=d.durability;
        if (d.kind.equals("Cell_Workbench") || d.bus()) s.samples=d.extra.toArray(ItemStack[]::new);
        if (d.sampling() && !ItemStack.isEmpty(d.filter) && !d.filter.getItemId().equals(card.getItemId()))
            s.sample = d.filter.withQuantity(1);
        return card.withMetadata(KEY,s).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(card.getItem().getTranslationMessage(),
                Message.raw(s.kind.replace('_',' ') + "   /   " + d.face + "   /   " + Math.max(s.setting,s.largeThreshold)
                    + (d.tunnel() ? "   /   0x"+Frequency.hex(s.setting) : ""))));
    }

    // Do not change a live route until the caller actually owns the written card.
    static void saved(Device d,ItemStack card) {
        if (!d.tunnel()) return;
        var s=card.getFromMetadataOrNull(KEY);
        if (s!=null && (d.mode!=0 || d.setting!=s.setting)) d.configure(d.face,null,s.setting,0);
    }

    static String paste(Device d,ItemStack card,com.hypixel.hytale.server.core.inventory.container.ItemContainer pockets) {
        var s=card.getFromMetadataOrNull(KEY);
        if (s==null || s.kind==null || s.kind.isBlank()) return "Save matching settings first";
        if (d.display() && d.eject) return "Monitor locked";
        var source=new Device();
        source.kind=s.kind;
        if (d.kind.equals("Cell_Workbench") && sharesFilters(source)) {
            boolean same=d.kind.equals(s.kind);
            var keys=same ? List.of(s.samples) : s.filters(source);
            if (keys.size()>CellRules.MAX_KEYS) return "Too many filters";
            var error=CellWorkbench.paste(d,keys,same ? s.durability : d.durability);
            if (error!=null) return error;
        }
        var missing=new ArrayList<String>();
        var copied=new ArrayList<String>();
        if (d.kind.equals(s.kind) || d.tunnel()) {
            if (s.layout!=null && !d.tunnel()) {
                String reason=s.layout.install(d,pockets,null,missing);
                if (reason!=null) return reason;
            }
            if (!apply(d,s)) return "Save matching settings first";
        } else {
            // Only the source kind is needed to decide which settings are meaningful
            // to both devices. Never read the source's live inventory on paste.
            if (s.layout!=null && MemoryLayout.upgrades(source) && MemoryLayout.upgrades(d)) {
                String reason=s.layout.install(d,pockets,source,missing);
                if (reason!=null) return reason;
                copied.add("cards");
            }
            if (prioritized(source) && prioritized(d)) {
                d.priority=s.priority;
                copied.add("priority");
            }
            if (sharesFilters(source) && sharesFilters(d)) {
                s.shareFilters(source,d);
                copied.add(source.bus() && d.bus() ? "filters and mode" : "filters");
            } else if (source.sampling() && d.sampling()) {
                d.configure(d.face,s.sample,d.threshold(),d.mode);
                copied.add("sample");
            } else if (source.cable() && d.cable()) {
                d.configure(d.face,null,Math.min(16,s.setting),d.mode);
                copied.add("colour");
            }
            if (copied.isEmpty()) return "No shared settings";
            d.changed();
        }
        return "Settings applied"+(copied.isEmpty() ? "" : " / "+String.join(", ",copied))
            +(missing.isEmpty() ? "" : " / Need "+String.join(", ",missing));
    }

    private static boolean sharesFilters(Device d) {
        return d.bus() || d.interfaceUnit() || d.kind.equals("Level_Emitter") || d.kind.equals("Cell_Workbench");
    }

    // Translate configured keys without copying physical buffers or upgrades.
    private List<ItemStack> filters(Device source) {
        var keys=new ArrayList<ItemStack>();
        if (source.interfaceUnit()) {
            if (requests!=null) for (var slot:requests.slots)
                if (slot.requested()) keys.add(slot.target.withQuantity(1));
        } else if (source.kind.equals("Cell_Workbench") && samples.length>0) {
            keys.addAll(List.of(samples));
        } else {
            if (!ItemStack.isEmpty(sample)) keys.add(source.emitter() && !unfiltered
                ? ExternalStorage.sample(sample,true) : sample);
            if (source.bus()) keys.addAll(List.of(samples));
        }
        return keys;
    }

    private void shareFilters(Device source,Device d) {
        var keys=filters(source);
        if (d.interfaceUnit()) {
            var next=new Stocking();
            int index=0;
            for (var key:keys) {
                if (index==Stocking.SLOTS) break;
                String liquid=ExternalStorage.fluidKey(key);
                var request=liquid==null ? key : FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),liquid);
                if (!ItemStack.isEmpty(request) && next.request(index,request,liquid!=null,1)) index++;
            }
            d.stock().settings(next);
        } else if (d.kind.equals("Cell_Workbench")) {
            d.extra.clear();
            d.extra.addAll(keys.subList(0,Math.min(CellRules.MAX_KEYS,keys.size())));
        } else if (d.emitter()) {
            var first=keys.isEmpty() ? null : keys.getFirst();
            String liquid=ExternalStorage.fluidKey(first);
            d.unfiltered=liquid==null && !FluidContainers.fluid(first).isEmpty();
            d.configure(d.face,liquid==null ? first : FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),liquid),
                d.threshold(),d.mode);
        } else {
            if (TransferBus.mixed(source) && TransferBus.mixed(d)) {
                d.transferLimit=transferLimit;
                d.adaptiveTransfers(adaptive);
            }
            d.configure(d.face,null,source.bus() ? setting : d.threshold(),source.bus() ? mode : d.mode);
            for (var key:keys) d.addSample(key);
        }
    }

    private static boolean prioritized(Device d) {
        return d.rack() || d.provider() || d.storageBus() || d.formation() || d.interfaceUnit();
    }

    private static boolean apply(Device d,Settings s) {
        if (d.tunnel()) {
            if (s.setting<=0 || s.setting>65535 || !LatticeAddons.medium(s.kind)) return false;
            boolean same=s.setting==d.setting && s.kind.equals(d.medium());
            if (!d.tune(s.kind)) return false;
            d.eject=s.eject;
            d.configure(d.face,null,s.setting,same ? d.mode : 1);
            return true;
        }
        d.priority = s.priority;
        if (d.interfaceUnit()) d.stock().settings(s.requests);
        d.access=s.access;
        d.transferLimit=s.transferLimit;
        if (TransferBus.mixed(d)) {
            d.adaptive=s.adaptive;
            d.transferDelay=d.transferPeriod=0;
        }
        d.durability=s.durability;
        d.unfiltered=s.unfiltered;
        d.showAllStock=s.showAllStock;
        if (d.kind.equals("Level_Emitter")) d.watchIncoming=s.watchIncoming;
        d.sidedCells=s.sidedCells;
        d.transferWhenFull=s.transferWhenFull;
        if (d.chest()) d.separateCell(s.separateCell);
        long value = d.emitter() ? Math.max(s.setting,s.largeThreshold) : Math.min(d.cable() ? 16 : 65535,s.setting);
        int mode=Math.min(d.bus() ? 3 : d.condenser() || d.chest() || d.interfaceUnit() ? 2 : 1,s.mode);
        if (d.inscriber() || d.io() || TransferBus.exporter(d) || d.display()) d.eject=s.eject;
        d.configure(d.provider() && s.unfiltered ? null : s.face, s.sample,
            d.inscriber() ? Math.min(value,100) : value, mode);
        if (d.kind.equals("Cell_Workbench")) {
            d.eject=s.eject;
            d.extra.addAll(java.util.List.of(s.samples));
            d.changed();
        } else if (d.bus()) for (var entry:s.samples) d.addSample(entry);
        return true;
    }
}
