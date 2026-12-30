package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A cell is its own save file. Keep one example per variant, with separate counts so
 * even a full fluid cell fits in an int and no oversized stack enters an inventory. */
final class Cell {
    static final String PREFIX = "Lattice_";
    private static final int[] TIERS = {1, 4, 16, 64, 256};
    private static final int MAX_TYPES = 63;

    private static final BuilderCodec<Cell> CODEC = BuilderCodec.builder(Cell.class, Cell::new)
        .append(new KeyedCodec<>("Items", new ArrayCodec<>(ItemStack.CODEC, n -> {
            if (n > MAX_TYPES) throw new IllegalArgumentException("Too many cell types");
            return new ItemStack[n];
        })), (c, v) -> c.items.addAll(List.of(v)), c -> c.items.toArray(ItemStack[]::new)).add()
        .append(new KeyedCodec<>("Fluids", Codec.STRING_ARRAY),
            (c, v) -> c.fluids.addAll(List.of(v)), c -> c.fluids.toArray(String[]::new)).add()
        .append(new KeyedCodec<>("Counts", Codec.INT_ARRAY),
            (c, v) -> { for (int n : v) c.counts.add(n); }, c -> c.counts.stream().mapToInt(i -> i).toArray()).add()
        .append(new KeyedCodec<>("Partition", Codec.STRING), (c, v) -> c.partition = v, c -> c.partition).add()
        .append(new KeyedCodec<>("Rules",CellRules.CODEC),(c,v)->c.rules=v,c->c.rules).add()
        .build();
    static final KeyedCodec<Boolean> CHEST_CASE = new KeyedCodec<>("LatticeChestCase",Codec.BOOLEAN);
    static final KeyedCodec<Cell> KEY = new KeyedCodec<>("LatticeCell", CODEC);

    private final List<ItemStack> items = new ArrayList<>();
    private final List<String> fluids = new ArrayList<>();
    private final List<Integer> counts = new ArrayList<>();
    String partition = "";
    private int bytes;
    private long total;
    boolean liquid, creative, view, portable;
    private static final String PORTABLE=PREFIX+"Portable_";
    private static final String STATE="_State_";
    private static String casing(ItemStack stack) {
        String id=stack.getItemId();
        int at=id.startsWith("*"+PORTABLE) ? id.indexOf(STATE) : -1;
        return at<0 ? "" : id.substring(at+STATE.length());
    }
    /** Resolve a painted portable cell to its original type and capacity. */
    static String base(ItemStack stack) {
        String id=stack.getItemId();
        return id.startsWith("*"+PORTABLE) && Paint.pigment(casing(stack)) ? id.substring(1,id.indexOf(STATE)) : id;
    }
    static boolean portable(ItemStack item) {
        return !ItemStack.isEmpty(item) && base(item).startsWith(PORTABLE);
    }
    static boolean fluidCell(ItemStack item) {
        String id=base(item);
        var extension=LatticeAddons.media(id);
        if (extension!=null) return extension.liquid();
        return id.startsWith("Lattice_Fluid_Cell_") || id.startsWith("Lattice_Portable_Fluid_Cell_");
    }
    // Cell-based batteries gain eight base capacities per Energy Card.
    // The Charger adds only one base intake per card. Wireless terminals
    // use their separate upgrade slots and a different capacity curve.
    private static final long EXTRA_CAPACITY=8;
    static long chargingRate(long storedCapacity,long baseCapacity,long baseRate) {
        long cards=(storedCapacity/baseCapacity-1)/EXTRA_CAPACITY;
        return baseRate*(1+cards);
    }
    long battery() { return LatticeSettings.portable()*batteries(0); }
    long batteries(int removing) {
        int fitted=Math.max(0,rules.count("Energy")-removing);
        return 1L+(portable || !magazine.isEmpty() ? EXTRA_CAPACITY : 1L)*fitted;
    }
    String magazine="";
    private boolean paintRemoved;
    CellRules rules=new CellRules();

    // Samples are immutable. The counts and the list structure belong to one transaction.
    Cell copy() {
        var c = new Cell();
        c.items.addAll(items);
        c.fluids.addAll(fluids);
        c.counts.addAll(counts);
        c.partition = partition;
        c.rules = rules;
        c.creative=creative;
        c.view=view;
        c.portable=portable;
        c.magazine=magazine;
        c.paintRemoved=paintRemoved;
        c.bytes = bytes;
        c.total = total;
        c.liquid = liquid;
        return c;
    }

    static int memoryTier(ItemStack part) {
        if (!ItemStack.isEmpty(part)) for (int k:TIERS)
            if (part.getItemId().equals("Lattice_Memory_"+k+"K")) return k;
        return 0;
    }

    private record Media(int tier,int upkeep) {}
    private static final Map<String,Media> MEDIA=storageMedia();

    // One power step spans four game ticks. Mounted handhelds draw a fixed
    // half E per tick. Ordinary cartridges add half E per tick for each rank.
    private static Map<String,Media> storageMedia() {
        var types=new java.util.HashMap<String,Media>();
        for (int i=0;i<TIERS.length;i++) {
            int tier=TIERS[i];
            for (String medium:List.of("Item","Fluid")) {
                String suffix=medium+"_Cell_"+tier+"K";
                types.put(PREFIX+suffix,new Media(tier,2*(i+1)));
                types.put(PORTABLE+suffix,new Media(tier,2));
            }
        }
        return Map.copyOf(types);
    }

    static int tier(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return 0;
        String id=base(stack);
        if (PoweredTools.magazine(id)) return 1;
        var media=MEDIA.get(id);
        if (media!=null) return media.tier();
        var extension=LatticeAddons.media(id);
        return extension==null ? 0 : extension.kib();
    }

    static int upkeep(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity()!=1) return 0;
        String id=base(stack);
        if (PoweredTools.magazine(id)) return 2;
        var media=MEDIA.get(id);
        if (media!=null) return media.upkeep();
        var extension=LatticeAddons.media(id);
        return extension==null ? 0 : extension.upkeep();
    }

    static boolean view(ItemStack stack) { return !ItemStack.isEmpty(stack) && stack.getItemId().equals("Lattice_View_Cell"); }
    static boolean creative(ItemStack stack) { return !ItemStack.isEmpty(stack) && stack.getItemId().equals("Lattice_Creative_Cell"); }

    private static boolean safeBag(ItemStack bag,boolean nesting) {
        // An absent native inventory says nothing about a mod's private storage codec.
        // Check new deposits only. Earlier cartridges must still let their owner take the bag out.
        if (nesting) {
            var config=bag.getItem().getItemStackContainerConfig();
            if (config==null || config.getCapacity()<=0) return false;
        }
        try {
            var saved=bag.getFromMetadataOrNull(ItemStackItemContainer.CONTAINER_CODEC);
            if (saved==null) return true;
            var contents=ItemStackItemContainer.ITEMS_CODEC.getOrNull(saved,new com.hypixel.hytale.codec.ExtraInfo());
            if (contents!=null) for (var item:contents) {
                if (ItemStack.isEmpty(item)) continue;
                if (Containers.holdsItems(item) || SpatialTransfer.filled(item) || !storable(item,nesting)) return false;
            }
            return true;
        } catch (RuntimeException unreadable) { return false; }
    }

    // A loaded cartridge may travel to a physical slot. Only Cell.add decides
    // whether the item is allowed inside another cartridge.
    static boolean routable(ItemStack stack) {
        return storable(stack) || !ItemStack.isEmpty(stack) && hasData(stack)
            && !Containers.holdsItems(stack) && read(stack)!=null;
    }

    static boolean storable(ItemStack stack) {
        return storable(stack,false);
    }

    // Apply the physical nesting restriction only on the way into a cell.
    // Older saves can contain programmed Creative Cells. Their filter keys
    // must still decode and the original cartridges must remain removable.
    private static boolean storable(ItemStack stack,boolean nesting) {
        if (ItemStack.isEmpty(stack) || IndexEntry.marker(stack.getItemId()) || FluidParcel.fluid(stack)!=null
                || Containers.holdsItems(stack) && !safeBag(stack,nesting)) return false;
        if (!hasData(stack)) return true;
        if (tier(stack)==0 && !view(stack) && !creative(stack)) return false;
        // Inspect the payload without recursively decoding its filter examples.
        // Upgrades, labels, empty partitions and battery charge travel intact.
        try {
            var data=stack.getFromMetadataOrNull(KEY);
            if (data==null || !data.counts.isEmpty() || !data.items.isEmpty() || !data.fluids.isEmpty()) return false;
            // Creative media supply their filter keys without a saved count.
            return !nesting || !creative(stack) || data.rules.keys.isEmpty() && data.partition.isEmpty();
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /** Decode into a private working copy. Never silently replace unreadable inventory data. */
    static Cell read(ItemStack stack) {
        int tier = tier(stack);
        if (tier == 0 && !view(stack) && !creative(stack) || stack.getQuantity() != 1) return null;
        Cell cell;
        try {
            cell = stack.getFromMetadataOrNull(KEY);
        } catch (RuntimeException invalidMetadata) {
            return null;
        }
        if (cell == null) {
            if (hasData(stack)) return null;
            cell = new Cell();
        }
        cell.creative=creative(stack);
        cell.view=view(stack);
        if (PoweredTools.magazine(stack.getItemId())) cell.magazine=stack.getItemId();
        cell.bytes = PoweredTools.COLOUR.equals(cell.magazine) ? 2048 : 1024 * tier;
        cell.liquid=fluidCell(stack);
        cell.portable=portable(stack);
        if (tier==0 && cell.types()!=0 || !cell.rules.valid(cell)) return null;
        if (!cell.partition.isEmpty() && cell.rules.keys.isEmpty()) {
            // Preserve the old ID-only restriction when no canister exists for that fluid.
            ItemStack old=cell.liquid ? FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),cell.partition)
                : new ItemStack(cell.partition);
            if (storable(old) && old.isValid()) {
                cell.rules.keys.add(old.withQuantity(1));
                cell.partition="";
            }
        }
        if (cell.types() > cell.limit() || cell.types() != (cell.liquid ? cell.fluids : cell.items).size()
                || !(cell.liquid ? cell.items : cell.fluids).isEmpty()) return null;
        cell.total = 0;
        for (int i = 0; i < cell.types(); i++) {
            int count = cell.count(i);
            if (count <= 0 || (cell.liquid ? cell.fluid(i).isBlank() : ItemStack.isEmpty(cell.item(i)))) return null;
            // Missing optional assets stay in place until their pack returns.
            // Reject installed non-ammo and prevent firing an unresolved round.
            if (!cell.magazine.isEmpty() && IndexEntry.known(cell.item(i))
                    && !PoweredTools.ammo(cell.magazine,cell.item(i))) return null;
            cell.total += count;
        }
        return cell.used() <= cell.bytes ? cell : null;
    }

    @SuppressWarnings("deprecation")
    static boolean hasData(ItemStack stack) {
        return stack.getMetadata() != null && stack.getMetadata().containsKey("LatticeCell");
    }

    // A creative drive contributes virtual entries to a batch, never to saved contents.
    void supply(boolean fluidsOnly) {
        if (!creative) return;
        liquid=fluidsOnly;
        for (var key:rules.keys) {
            String fluid=CellFilter.fluid(key);
            if (fluid.isEmpty()==liquid) continue;
            if (liquid) { if (fluids.contains(fluid)) continue; fluids.add(fluid); }
            else items.add(CellFilter.item(key));
            counts.add(Integer.MAX_VALUE);
        }
    }

    ItemStack upgrade(ItemStack original,int tier) {
        String id=PREFIX+(portable ? "Portable_" : "")+(liquid ? "Fluid_" : "Item_")+"Cell_"+tier+"K";
        return transfer(original,id,casing(original));
    }

    ItemStack paint(ItemStack original,String colour) {
        if (!portable || colour.equals(casing(original))) return null;
        return transfer(original,base(original),colour);
    }

    @SuppressWarnings("deprecation")
    private ItemStack transfer(ItemStack original,String id,String colour) {
        var plain=new ItemStack(id);
        if (!plain.isValid()) return null;
        if (!colour.isEmpty()) id=plain.getItem().getItemIdForState(colour);
        if (id==null || id.isEmpty()) return null;
        var target=new ItemStack(id,1,original.getMetadata());
        var name=original.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        if (name!=null && name.getName()!=null && original.getItem().getTranslationKey().equals(name.getName().getMessageId()))
            target=target.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(target.getItem().getTranslationMessage(),null));
        var updated=read(target);
        return updated==null || !target.isValid() ? null : updated.save(target);
    }

    Message description(ItemStack stack,boolean upgrades,int entries) {
        String charge=portable ? com.hytaleinfinite.api.energy.ItemEnergy.get(stack)+"/"+battery()+" E  /  "
            : magazine.isEmpty() ? "" : PoweredTools.status(stack,this)+"  /  ";
        var colour=portable ? casing(stack) : "";
        String scale=bytes<1024 ? "" : "\n"+ItemHint.bytes(used(),java.util.Locale.ROOT)+" / "
            +ItemHint.bytes(bytes,java.util.Locale.ROOT);
        var options=new java.util.StringJoiner("  /  ");
        if (!rules.keys.isEmpty()) options.add(rules.keys.size()+" filters");
        if (upgrades && !rules.cards.isEmpty()) options.add(String.join(", ",rules.cards).replace("Lattice_","").replace("_Card","").replace('_',' '));
        if (upgrades && rules.has("Fuzzy")) options.add(CellRules.label(rules.durability));
        return ItemHint.preview(this,(colour.isEmpty() ? "" : colour.replace('_',' ')+"  /  ")
            +charge+usage()+scale,options.toString(),entries);
    }

    ItemStack save(ItemStack stack) {
        if (creative && !counts.isEmpty()) throw new IllegalStateException("Virtual stock is not stored");
        // A chest, I/O Port, shot or manual withdrawal can remove a whole
        // paint entry. Follow the selected variant when earlier slots shift.
        if (paintRemoved && stack.getFromMetadataOrNull(PoweredTools.SELECTED)!=null) {
            var before=read(stack);
            if (before!=null && before.types()>0) {
                var picked=before.item(PoweredTools.selection(stack,before));
                stack=stack.withMetadata(PoweredTools.SELECTED,Math.max(0,index(picked,null)));
            }
        }
        // Preserve the existing fallback format in storage. Personal display
        // choices must never change recipe keys or inventory comparisons.
        var description=description(stack,true,3);
        var display=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var label=display==null || display.getName()==null ? stack.getItem().getTranslationMessage() : display.getName();
        return stack.withMetadata(KEY, this).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(label, description));
    }

    int types() { return counts.size(); }
    int limit() { return liquid ? 18 : MAX_TYPES; }
    int count(int i) { return counts.get(i); }
    String fluid(int i) { return fluids.get(i); }
    ItemStack item(int i) { return items.get(i); }
    private int units() { return liquid ? 8000 : 8; }
    private int overhead() { return bytes / 128; }
    int bytes() { return bytes; }
    long used() { return types() * overhead() + (total + units() - 1) / units(); }

    String usage() {
        if (creative || view) return creative ? "Creative supply" : "View filter";
        return used() + "/" + bytes + " B   " + types() + "/" + limit() + " types   " + total + (liquid ? " mB" : " items");
    }

    int index(ItemStack sample, String id) {
        if (liquid) return fluids.indexOf(id);
        for (int i = 0; i < items.size(); i++) if (items.get(i).isStackableWith(sample)) return i;
        return -1;
    }

    // Full type capacity also occurs when the next type's overhead no longer fits.
    String lamp() {
        if (creative) return "Types";
        if (types()==0) return "Empty";
        if (full()) return "Full";
        long room=(long)(bytes-(types()+1)*overhead())*units()-total;
        return types()>=limit() || room<=0 ? "Types" : "Used";
    }

    private long capacityFor(int types) { return (long)(bytes-types*overhead())*units(); }

    // Only an exact allow list bounds the number of physical variants.
    private int sections() {
        if (rules.keys.isEmpty() || rules.has("Fuzzy") || rules.has("Inverter")) return limit();
        return Math.min(limit(),rules.keys.size());
    }

    boolean full() {
        return !creative && total>=capacityFor(types());
    }

    // A filler must stop before a Void Card would start destroying its supply.
    int room(ItemStack sample,String fluid,int requested) {
        return (int)copy().add(sample,fluid,requested,false);
    }

    int add(ItemStack sample, String fluid, int requested) {
        return (int)add(sample,fluid,requested,true);
    }

    long add(ItemStack sample,String fluid,long requested) {
        return add(sample,fluid,requested,true);
    }

    private long add(ItemStack sample,String fluid,long requested,boolean allowVoid) {
        if (requested <= 0 || liquid != (fluid != null) || (liquid ? !IndexEntry.knownFluid(fluid) : !IndexEntry.known(sample) || !storable(sample,!creative))) return 0;
        if (!partition.isEmpty() && !partition.equals(liquid ? fluid : sample.getItemId())) return 0;
        if (!magazine.isEmpty() && !PoweredTools.ammo(magazine,sample)) return 0;
        if (view || !rules.accepts(sample,fluid)) return 0;
        int i = index(sample, fluid);
        if (creative) return i>=0 ? requested : 0;
        boolean discard=allowVoid && rules.has("Void");
        boolean filtered=!rules.keys.isEmpty();
        if (i<0 && types()>=limit()) return discard && filtered ? requested : 0;
        long available=capacityFor(types()+(i<0 ? 1 : 0))-total;
        if (rules.has("Equal_Distribution")) {
            int slots=sections();
            // Round each share up. The physical byte budget caps the final type.
            long share=Math.ceilDiv(capacityFor(slots),slots);
            available=Math.min(available,share-(i<0 ? 0 : count(i)));
        }
        // A transfer may span a whole grid, but each stored type remains
        // bounded by the cartridge and its existing 32-bit save format.
        int n=Math.clamp(Math.min(available,requested),0,Integer.MAX_VALUE-(i<0 ? 0 : count(i)));
        if (n > 0) {
            if (i < 0) {
                if (liquid) fluids.add(fluid);
                else items.add(sample.withQuantity(1));
                counts.add(n);
            } else counts.set(i, count(i) + n);
            total += n;
        }
        // An unpartitioned cell must hold a type before destroying its excess.
        return discard && (filtered || i>=0 || n>0) ? requested : n;
    }

    int remove(int index,int requested) {
        return (int)remove(index,(long)requested);
    }

    long remove(int index,long requested) {
        if (index < 0 || requested <= 0) return 0;
        if (creative) return requested;
        int n = (int)Math.min(count(index), requested);
        if (n == count(index)) {
            if (PoweredTools.COLOUR.equals(magazine)) paintRemoved=true;
            counts.remove(index);
            if (liquid) fluids.remove(index);
            else items.remove(index);
        } else counts.set(index, count(index) - n);
        total -= n;
        return n;
    }
}
