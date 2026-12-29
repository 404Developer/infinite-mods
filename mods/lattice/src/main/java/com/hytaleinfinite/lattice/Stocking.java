package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** An interface keeps requests separate from real stock. A slot can hold a stack
 * or a single liquid. Excess is returned before replacing a requested type. */
final class Stocking {
    static final int SLOTS=9, VOLUME=16000;

    static final class Slot {
        static final BuilderCodec<Slot> CODEC=BuilderCodec.builder(Slot.class,Slot::new)
            .append(new KeyedCodec<>("Target",ItemStack.CODEC),(s,v)->s.target=v,s->s.target).add()
            .append(new KeyedCodec<>("Amount",Codec.INTEGER),(s,v)->s.amount=Math.clamp(v,0,VOLUME),s->s.amount).add()
            .append(new KeyedCodec<>("Held",ItemStack.CODEC),(s,v)->s.held=v,s->s.held).add()
            .append(new KeyedCodec<>("Fluid",Codec.STRING),(s,v)->s.fluid=v,s->s.fluid).add()
            .append(new KeyedCodec<>("Volume",Codec.INTEGER),(s,v)->s.volume=Math.clamp(v,0,VOLUME),s->s.volume).add()
            .build();
        ItemStack target,held;
        int amount,volume;
        String fluid="";

        boolean requested() { return !ItemStack.isEmpty(target); }
        String liquid() { return ExternalStorage.fluidKey(target); }
        int limit() { return !requested() ? 0 : liquid()==null ? Math.max(1,target.getItem().getMaxStack()) : VOLUME; }
        int count() { return ItemStack.isEmpty(held) ? volume : held.getQuantity(); }
        boolean matches(ItemStack item,int fuzzy) {
            return requested() && liquid()==null && !ItemStack.isEmpty(item)
                && (fuzzy>=0 ? CellRules.similar(target,item,fuzzy) : target.isStackableWith(item));
        }
        void add(ItemStack sample,int n) {
            int next=count()+n;
            held=next==0 ? null : sample.withQuantity(next);
        }
        void change(String id,int n) {
            volume+=n;
            fluid=volume==0 ? "" : id;
        }
        Slot copy(boolean inventory) {
            Slot s=new Slot();
            s.target=target;
            s.amount=amount;
            if (inventory) {
                s.held=held;
                s.fluid=fluid;
                s.volume=volume;
            }
            return s;
        }
    }

    static final BuilderCodec<Stocking> CODEC=BuilderCodec.builder(Stocking.class,Stocking::new)
        .append(new KeyedCodec<>("Slots",new ArrayCodec<>(Slot.CODEC,n->{
            if (n>SLOTS) throw new IllegalArgumentException("Too many interface requests");
            return new Slot[n];
        })),(s,v)->System.arraycopy(v,0,s.slots,0,v.length),s->s.slots).add().build();

    final Slot[] slots=new Slot[SLOTS];
    Stocking() { for (int i=0;i<SLOTS;i++) slots[i]=new Slot(); }

    boolean configured() {
        for (Slot s:slots) if (s.requested()) return true;
        return false;
    }

    boolean active() {
        for (Slot s:slots) if (s.requested() || s.count()>0) return true;
        return false;
    }
    Stocking copy(boolean inventory) {
        var s=new Stocking();
        for (int i=0;i<SLOTS;i++) s.slots[i]=slots[i].copy(inventory);
        return s;
    }
    void settings(Stocking template) {
        for (int i=0;i<SLOTS;i++) {
            slots[i].target=template==null ? null : template.slots[i].target;
            slots[i].amount=template==null ? 0 : template.slots[i].amount;
        }
    }
    void drops(List<ItemStack> out) {
        for (Slot s:slots) {
            if (!ItemStack.isEmpty(s.held)) out.add(s.held);
            if (s.volume>0 && !s.fluid.isBlank()) out.add(FluidParcel.seal(s.fluid,s.volume));
        }
    }

    boolean request(int index,ItemStack key,boolean fluid,int amount) {
        if (index<0 || index>=SLOTS) return false;
        var s=slots[index];
        if (ItemStack.isEmpty(key)) {
            s.target=null;
            s.amount=0;
            return true;
        }
        if (!Cell.storable(key) || fluid && FluidContainers.fluid(key).isEmpty()) return false;
        s.target=ExternalStorage.sample(key.withQuantity(1),fluid);
        s.amount=Math.clamp(amount,1,s.limit());
        return true;
    }

    ResourceSlots targets() {
        var requests=new ResourceSlots(SLOTS,ResourceSlots.Mode.REQUEST,VOLUME,null);
        for (int i=0;i<SLOTS;i++) {
            var slot=slots[i];
            if (!slot.requested()) continue;
            String id=slot.liquid();
            requests.set(i,ResourceStack.target(slot.target,id,slot.amount));
        }
        return requests;
    }

    /** Validate all requests before replacing any. Never transfer stored items with settings. */
    boolean configure(ResourceSlots requests) {
        if (requests==null || requests.size()!=SLOTS || requests.mode()!=ResourceSlots.Mode.REQUEST) return false;
        var next=new Stocking();
        for (int i=0;i<SLOTS;i++) {
            var entry=requests.get(i);
            if (entry==null) continue;
            if (!entry.available() || entry.taggedFluid() || entry.amount()<1 || entry.amount()>VOLUME) return false;
            boolean liquid=entry.fluid()!=null;
            var sample=liquid ? FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),entry.fluid()) : entry.item();
            if (ItemStack.isEmpty(sample) || ExternalStorage.fluidKey(sample)!=null
                    || !next.request(i,sample,liquid,(int)entry.amount())
                    || next.slots[i].amount!=entry.amount()) return false;
        }
        settings(next);
        return true;
    }

    // Transient clocks belong to the buffer, never to saved ingredients or
    // a Memory Card copy. An edit, withdrawal or new supply can wake it early.
    private long checked=-1, stockSeen, retryAt;

    private boolean pending(Device d) {
        int fuzzy=d.has("Fuzzy") ? d.durability : -1;
        for (var slot:slots) {
            int held=slot.count();
            if (held!=(slot.requested() ? slot.amount : 0)) return true;
            if (held==0) continue;
            if (slot.volume>0 ? !slot.fluid.equals(slot.liquid()) : !slot.matches(slot.held,fuzzy)) return true;
        }
        return false;
    }

    long poll(Device d,long now) {
        if (!d.online() || d.mode==1) {
            d.transferPeriod=0;
            checked=-1;
            return Long.MAX_VALUE;
        }
        if (checked==d.inventoryRevision) {
            if (d.transferPeriod==0) return Long.MAX_VALUE;
            if (now<retryAt && stockSeen==d.grid.stockRevision) return retryAt;
        } else d.transferPeriod=0;
        var grid=d.grid;
        long before=d.inventoryRevision;
        if (active()) grid.storage.restock(d);
        checked=d.inventoryRevision;
        if (!pending(d)) {
            d.transferPeriod=0;
            return Long.MAX_VALUE;
        }
        var rates=LatticeSettings.interfacePolling();
        d.transferPeriod=before!=checked || d.transferPeriod==0 ? rates.period(true) : rates.adjust(d.transferPeriod,false);
        stockSeen=grid.stockRevision;
        retryAt=now+d.transferPeriod;
        return retryAt;
    }

    void work(Device d) {
        d.status="";
        if (d.mode==1) return;
        Storage storage=d.grid.storage;
        var power=new TransferPower(d);
        int fuzzy=d.has("Fuzzy") ? d.durability : -1;
        boolean dirty=false,ordered=false;
        for (int i=0;i<slots.length;i++) {
            Slot s=slots[i];
            String id=s.liquid();
            if (s.volume>0) {
                int extra=s.volume-(s.fluid.equals(id) ? s.amount : 0);
                if (extra>0) {
                    int room=storage.transfer(s.fluid,extra,true,true);
                    int n=power.move(room,true,count->storage.transfer(s.fluid,count,true,false));
                    if (n>0) { s.change(s.fluid,-n); dirty=true; }
                }
                if (s.volume>0 && !s.fluid.equals(id)) continue;
            }
            if (!ItemStack.isEmpty(s.held)) {
                int extra=s.count()-(s.matches(s.held,fuzzy) ? s.amount : 0);
                if (extra>0) {
                    int room=storage.insert(s.held.withQuantity(extra),true);
                    int n=power.move(room,false,count->storage.insert(s.held.withQuantity(count),false));
                    if (n>0) { s.add(s.held,-n); dirty=true; }
                }
                if (!ItemStack.isEmpty(s.held) && !s.matches(s.held,fuzzy)) continue;
            }
            if (!s.requested()) continue;
            int need=Math.min(s.limit(),s.amount)-s.count();
            if (need<=0) continue;
            if (InterfaceOrders.incoming(d,i)) {
                if (!ordered) d.status="Awaiting delivery";
                continue;
            }
            if (id!=null) {
                int available=storage.transfer(id,need,false,true);
                int n=power.move(available,true,count->storage.transfer(id,count,false,false));
                if (n>0) { s.change(id,n); dirty=true; }
                if (available<need && n==available && !ordered && d.has("Crafting")) {
                    Crafting.restock(d,sample->id.equals(FluidParcel.fluid(sample)),need-n,i);
                    ordered=true;
                }
                continue;
            }
            // Prefer the requested variant across all priority tiers. Once a
            // slot contains a substitute, top up that exact stack until empty.
            var exact=ItemStack.isEmpty(s.held) ? s.target : s.held;
            var match=storage.extract(need,exact::isStackableWith,true);
            var offer=ItemStack.isEmpty(match) && fuzzy>=0 && ItemStack.isEmpty(s.held)
                ? storage.matching(true).extract(need,item->s.matches(item,fuzzy),true) : match;
            if (!ItemStack.isEmpty(offer)) {
                int n=power.move(offer.getQuantity(),false,count->{
                    var taken=storage.extract(count,offer::isStackableWith,false);
                    if (ItemStack.isEmpty(taken)) return 0;
                    s.add(taken,taken.getQuantity());
                    return taken.getQuantity();
                });
                if (n>0) dirty=true;
            } else if (!ordered && d.has("Crafting")) {
                Crafting.restock(d,item->s.matches(item,fuzzy) && (ItemStack.isEmpty(s.held) || s.held.isStackableWith(item)),need,i);
                ordered=true;
            }
        }
        if (dirty) d.changed();
    }

    private int deposit(Items port,ItemStack stack,boolean simulate) {
        if (!IndexEntry.known(stack) || !Cell.routable(stack)) return 0;
        int left=stack.getQuantity();
        int fuzzy=port.owner.has("Fuzzy") ? port.owner.durability : -1;
        // Top up matching targets before using an unassigned return slot.
        for (int pass=0;pass<4;pass++) for (int i=port.from();i<port.end();i++) {
            var s=slots[i];
            if (s.requested()!=(pass<2) || s.volume>0 || ItemStack.isEmpty(s.held)!=(pass%2==1)
                    || s.requested() && !s.matches(stack,fuzzy)
                    || !ItemStack.isEmpty(s.held) && !s.held.isStackableWith(stack)) continue;
            int n=Math.min(left,stack.getItem().getMaxStack()-s.count());
            if (n<=0) continue;
            if (!simulate) s.add(stack,n);
            left-=n;
            if (left==0) return stack.getQuantity();
        }
        return stack.getQuantity()-left;
    }

    // Machines can retain a pipe handle across a power cut. Don't redirect a
    // pending network transfer into local slots, or expose the grid through an
    // old offline handle once service returns. Indexed ports stay local.
    private enum Access {
        DIRECT, LOCAL, OFFLINE;
        static Access resolve(Device owner,int index) {
            if (index>=0) return LOCAL;
            if (owner.offlineBuffer()) return OFFLINE;
            return owner.buffered() ? LOCAL : DIRECT;
        }
        boolean available(Device owner) {
            return owner.attached() && switch(this) {
                case DIRECT -> owner.online();
                case OFFLINE -> owner.buffered();
                case LOCAL -> true;
            };
        }
    }

    // An in-grid bus must never mount the same network it is exporting
    // from. Use the actual slot buffer even on an unconfigured Interface.
    static Items localItems(Device owner) { return new Items(owner,-1,Access.LOCAL); }

    record Items(Device owner,int index,Access access) implements ItemPort {
        Items(Device owner,int index) { this(owner,index,Access.resolve(owner,index)); }
        Items(Device owner) { this(owner,-1); }
        private int from() { return index<0 ? 0 : index; }
        private int end() { return index<0 ? SLOTS : index+1; }
        List<FluidPort> availableAfter(List<ItemStack> stacks,List<FluidPort> ports) {
            var trial=owner.stock().copy(true);
            for (var stack:stacks) if (trial.deposit(this,stack,false)!=stack.getQuantity()) return List.of();
            if (ports.size()!=SLOTS) return List.of();
            var free=new ArrayList<FluidPort>();
            for (int i=0;i<SLOTS;i++) if (ItemStack.isEmpty(trial.slots[i].held)) free.add(ports.get(i));
            return free;
        }
        @Override public boolean canInsertAll(List<ItemStack> stacks) {
            if (!access.available(owner)) return false;
            if (access!=Access.LOCAL && !owner.buffered()) return index<0 && owner.online() && owner.grid.storage.canInsertAll(stacks);
            var trial=owner.stock().copy(true);
            for (var stack:stacks) if (trial.deposit(this,stack,false)!=stack.getQuantity()) return false;
            return true;
        }
        @Override public int insert(ItemStack stack,boolean simulate) {
            if (!access.available(owner)) return 0;
            if (access!=Access.LOCAL && !owner.buffered()) return index<0 && owner.online() ? owner.grid.storage.insert(stack,simulate) : 0;
            int n=owner.stock().deposit(this,stack,simulate);
            if (n>0 && !simulate) owner.changed();
            return n;
        }
        @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
            if (!access.available(owner) || max<=0) return null;
            if (access!=Access.LOCAL && !owner.buffered()) return index<0 && owner.online() ? owner.grid.storage.extract(max,filter,simulate) : null;
            for (int i=from();i<end();i++) {
                var s=owner.stock().slots[i];
                var before=s.held;
                if (!IndexEntry.known(before) || !filter.test(before) || s.held!=before || !access.available(owner)) continue;
                int n=Math.min(max,s.count());
                var out=s.held.withQuantity(n);
                if (!simulate) { s.add(s.held,-n); owner.changed(); }
                return out;
            }
            return null;
        }
        @Override public long storageBase(long base) {
            return access!=Access.LOCAL && index<0 && access.available(owner) && !owner.buffered() && owner.online() ? owner.grid.id() : base;
        }
    }

    /** Index -1 serves pipes that expose just one coupling. Multi-port consumers
     * receive nine distinct views, never nine copies of the whole buffer. */
    record Tank(Device owner,int index,Access access) implements FluidPort {
        Tank(Device owner,int index) { this(owner,index,Access.resolve(owner,index)); }
        private boolean live() { return access.available(owner) && (access==Access.LOCAL || owner.buffered()); }
        private boolean passthrough() { return access!=Access.LOCAL && index<0 && access.available(owner) && !owner.buffered() && owner.online(); }
        private int from() { return index<0 ? 0 : index; }
        private int end() { return index<0 ? SLOTS : index+1; }
        @Override public String fluid() {
            if (!live()) return passthrough() ? owner.grid.storage.firstFluid() : "";
            for (int i=from();i<end();i++) {
                var slot=owner.stock().slots[i];
                if (slot.volume>0 && IndexEntry.knownFluid(slot.fluid)) return slot.fluid;
            }
            return "";
        }
        @Override public int amount() {
            String id=fluid();
            if (id.isEmpty()) return 0;
            if (!live()) return passthrough() ? owner.grid.storage.volume(id) : 0;
            int n=0;
            for (int i=from();i<end();i++) {
                var s=owner.stock().slots[i];
                if (s.fluid.equals(id)) n+=s.volume;
            }
            return n;
        }
        @Override public int capacity() {
            String id=fluid();
            if (id.isEmpty() && live()) for (int i=from();i<end();i++) {
                String target=owner.stock().slots[i].liquid();
                if (target!=null) { id=target; break; }
            }
            return Math.clamp((long)amount()+insert(id.isEmpty() ? "Water" : id,Integer.MAX_VALUE,true),0,Integer.MAX_VALUE);
        }
        @Override public int insert(String id,int n,boolean simulate) { return transfer(id,n,true,simulate); }
        @Override public int extract(String id,int n,boolean simulate) { return transfer(id,n,false,simulate); }
        private int transfer(String id,int n,boolean add,boolean simulate) {
            if (n<=0 || !IndexEntry.knownFluid(id)) return 0;
            if (!live()) return passthrough() ? owner.grid.storage.transfer(id,n,add,simulate) : 0;
            int left=n;
            for (int pass=0;pass<(add ? 4 : 1) && left>0;pass++) for (int i=from();i<end() && left>0;i++) {
                Slot s=owner.stock().slots[i];
                if (!ItemStack.isEmpty(s.held) || add && (s.requested()!=(pass<2)
                        || s.requested() && !id.equals(s.liquid()))) continue;
                if (pass%2==0 ? !id.equals(s.fluid) : s.volume!=0) continue;
                int moved=Math.min(left,add ? VOLUME-s.volume : s.volume);
                if (moved>0 && !simulate) s.change(id,add ? moved : -moved);
                left-=moved;
            }
            if (!simulate && left<n) owner.changed();
            return n-left;
        }
    }

    static List<FluidPort> reservoirs(Device owner) {
        var result=new ArrayList<FluidPort>();
        for (int i=0;i<SLOTS;i++) result.add(new Tank(owner,i));
        return result;
    }
}
