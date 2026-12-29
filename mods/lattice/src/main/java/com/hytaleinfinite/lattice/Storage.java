package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;

/** All access is on the world thread. Staging a batch against private cell images
 * accounts for type overhead and free bytes exactly once across all ingredients. */
final class Storage implements ItemPort {
    private final Grid grid;
    private boolean busy;
    boolean canMeasure() { return !busy && restocking==null; }

    private void finished(boolean simulate) {
        busy=false;
        if (!simulate) grid.refreshMeters();
    }
    private Device restocking;

    void restock(Device owner) {
        var prior=restocking;
        restocking=owner;
        try {
            owner.stocking.work(owner);
        } finally {
            restocking=prior;
        }
    }
    // One decoded image per occupied bay, scoped to this grid generation. Every
    // write replaces the stack, so even an ejection from a different page expires it.
    private final Map<Device,Mount[]> cache = new java.util.IdentityHashMap<>();
    private final Device local;
    Storage(Grid grid) { this(grid,null); }
    private final boolean cartridge;
    Storage(Grid grid,Device local) { this(grid,local,false); }
    private Storage(Grid grid,Device local,boolean cartridge) {
        this.grid=grid;
        this.local=local;
        this.cartridge=cartridge;
    }
    static Storage cartridge(Device chest) { return new Storage(chest.grid,chest,true); }

    // A grid's first node can be this same chest. Keep the scoped path
    // distinct from the Interface leading to the entire grid at its position.
    private static Object path(ExternalStorage view) {
        return view.remote()!=null && view.remote().local!=null ? view.remote().local : view.source();
    }

    private boolean active() {
        return local==null ? grid.live() : local.grid==grid && (cartridge || local.localCell()) && local.online() && local.attached();
    }

    long revision() { return grid.localRevision; }

    record Entry(ItemStack sample, long amount) {}
    record Mount(Device drive, DriveSlots cells, int priority, short slot, ItemStack original, Cell data) {}

    private List<ExternalStorage> external(boolean liquid) { return external(liquid,false); }

    private List<ExternalStorage> external(boolean liquid,boolean inserting) {
        return external(liquid,inserting,null);
    }

    private List<ExternalStorage> external(boolean liquid,boolean inserting,ItemStack offer) {
        if (local!=null) return List.of();
        var result=new ArrayList<ExternalStorage>();
        for (Device d:grid.buses) {
            if (!d.online() || !Machines.enabled(d)) continue;
            if (d.formation() && inserting && d.access!=2) {
                result.add(ExternalStorage.plane(d));
                continue;
            }
            if (!d.storageBus()) continue;
            var view=ExternalStorage.at(d,liquid);
            if (view==null) continue;
            // A return must leave the local buffers. Permit a refill from
            // another buffer only towards a strictly higher priority.
            if (restocking!=null && view.items() instanceof Stocking.Items local && local.owner().grid==grid
                    && (inserting || restocking.priority<=local.owner().priority)) continue;
            if (!liquid && (!inserting || offer!=null) && view.items()!=null && view.remote()==null && view.machine()==null) {
                // A controller and a second direct bus can point at the very same drawer.
                // Preserve each bus's access policy and deduplicate by the restricted source.
                var ports = inserting ? view.items().stockInputs(offer) : view.items().stockSources();
                for (var source : ports) {
                    result.add(source == view.items() ? view : new ExternalStorage(d,source.storageBase(view.base()),
                        source,List.of(),null,view.sender(),null));
                }
            } else result.add(view);
        }
        if (!grid.links.isEmpty()) for (var socket:BridgePorts.linked(grid)) {
            var view=socket.storage(grid.world,liquid);
            if (view!=null) result.add(view);
        }
        result.sort(Comparator.comparingInt((ExternalStorage e)->e.bus().priority).reversed());
        return result;
    }

    final class Batch {
        private final List<Mount> mounts = new ArrayList<>();
        private final List<Mount> dirty = new ArrayList<>();
        private final boolean liquid;
        private Device processor;
        private JobInventory expected,staged,produced;
        long inputVolume;
        AssemblyDelivery assembly;

        Batch(boolean liquid) { this(liquid,null); }
        Batch(boolean liquid,Device cpu) {
            this.liquid=liquid;
            if (cpu!=null && cpu.reserved!=null) {
                processor=cpu;
                expected=cpu.reserved;
                staged=expected.copy();
                return;
            }
            if (local!=null) {
                if (active()) load(local,local.cells(),local.priority,liquid);
                return;
            }
            for (Device d : grid.racks) if (d.online() && !d.separateCell()) load(d,d.cells(),d.priority,liquid);
            if (!grid.links.isEmpty()) for (var bank:Interworld.remote(grid)) load(null,bank.slots(),bank.priority(),liquid);
            mounts.sort(Comparator.comparingInt(Mount::priority).reversed());
        }

        private Batch(Batch parent) {
            if (parent.staged!=null) throw new IllegalArgumentException("Expected a cell snapshot");
            liquid=parent.liquid;
            for (var m:parent.mounts) {
                var clone=new Mount(m.drive,m.cells,m.priority,m.slot,m.original,m.data.copy());
                mounts.add(clone);
                if (parent.dirty.contains(m)) dirty.add(clone);
            }
        }

        Batch fork() { return new Batch(this); }

        private void load(Device d,DriveSlots cells,int priority,boolean liquid) {
            Mount[] slots=d==null ? null : cache.computeIfAbsent(d,k->new Mount[cells.getCapacity()]);
            for (short i=0;i<cells.getCapacity();i++) {
                ItemStack stack=cells.read(i);
                if (slots!=null && slots[i]!=null && slots[i].original!=stack) slots[i]=null;
                if (ItemStack.isEmpty(stack) || Cell.view(stack) || !Cell.creative(stack) && Cell.fluidCell(stack)!=liquid) continue;
                var image=slots==null ? null : slots[i];
                if (image==null) {
                    Cell decoded=Cell.read(stack);
                    if (decoded==null) continue;
                    image=new Mount(d,cells,priority,i,stack,decoded);
                    if (slots!=null) slots[i]=image;
                }
                Cell working=image.data.copy();
                working.supply(liquid);
                mounts.add(new Mount(d,cells,priority,i,stack,working));
            }
        }

        List<Entry> entries() { return staged==null ? stock().itemEntries() : List.copyOf(staged.entries); }

        // Compare the staged inputs before any byproducts or containers
        // from this step are added. A blocked step still needs its catalyst.
        private int unspent(ItemStack key) {
            return staged.count(key)-(produced==null ? 0 : produced.count(key));
        }
        boolean leavesInputsFor(Batch blocked) {
            for (var e:blocked.expected.entries)
                if (unspent(e.sample())<e.amount()-blocked.unspent(e.sample())) return false;
            return true;
        }

        // Count withdrawals before returns. Another running recipe may need
        // some of the same samples even though they still sit in this CPU.
        SharedWork.Component component(String id) {
            var materials=new JobInventory();
            for (var e:expected.entries) {
                int used=(int)e.amount()-unspent(e.sample());
                if (used>0) materials.change(e.sample(),used,true);
            }
            return new SharedWork.Component(id,materials,produced);
        }

        int fundedCopies(long wanted,List<SharedWork.Component> others) {
            for (var e:expected.entries) {
                long used=e.amount()-unspent(e.sample());
                if (used<=0) continue;
                long available=e.amount();
                for (var component:others) available-=component.required(e.sample());
                if (available<used) return 0;
                wanted=Math.min(wanted,available/used);
            }
            return Math.clamp(wanted,0,Integer.MAX_VALUE);
        }

        ResourceCounter stock() {
            ResourceCounter list = new ResourceCounter();
            for (Mount m : mounts) {
                Cell c = m.data;
                for (int i = 0; i < c.types(); i++) list.add(c.item(i), c.count(i));
            }
            return list;
        }

        Map<String,Long> fluids() {
            var totals=new LinkedHashMap<String,Long>();
            for (Mount mount:mounts) {
                Cell c=mount.data;
                for (int i=0;i<c.types();i++) totals.merge(c.fluid(i),(long)c.count(i),Long::sum);
            }
            return totals;
        }

        TreeSet<Integer> ranks(List<ExternalStorage> stores,boolean add) {
            var ranks=new TreeSet<Integer>(add ? Comparator.reverseOrder() : Comparator.naturalOrder());
            for (var m:mounts) ranks.add(m.priority);
            for (var store:stores) ranks.add(store.bus().priority);
            return ranks;
        }

        int change(ItemStack sample,String fluid,int amount,boolean add) {
            if (staged!=null) {
                int moved=assembly==null ? staged.change(sample,amount,add) : assembly.change(staged,sample,amount,add);
                // Charge only inputs, including reusable tools. A product or
                // returned container never cancels its own withdrawal.
                if (!add && moved>0) inputVolume+=TransferPower.input(sample,moved);
                if (assembly==null && add && moved>0 && processor.schedule!=null) {
                    if (produced==null) produced=new JobInventory();
                    produced.change(sample,moved,true);
                }
                return moved;
            }
            return (int)changeCells(sample,fluid,amount,add);
        }

        long changeCells(ItemStack sample,String fluid,long amount,boolean add) {
            if (amount<=0 || mounts.isEmpty()) return 0;
            long left=amount;
            for (int rank:ranks(List.of(),add)) {
                left-=at(rank,sample,fluid,left,add,true);
                if (add && left>0) left-=at(rank,sample,fluid,left,true,false);
                if (left==0) break;
            }
            return amount-left;
        }

        /** Reserve directly from cells only up to the first eligible bus.
         * Higher priority cells must wait until that inventory has had its turn. */
        private List<ExternalStorage> suppliers;
        int reserve(ItemStack sample,String fluid,int amount) {
            if (suppliers==null) suppliers=external(liquid);
            int first=Integer.MAX_VALUE;
            for (var view:suppliers) if (view.bus().priority<first && view.allows(sample,fluid,false)
                    && (liquid ? view.remote()!=null || view.tanks().stream().anyMatch(t->t.canExtract())
                               : view.items().canExtract())) first=view.bus().priority;
            int left=amount;
            for (int rank:ranks(List.of(),false)) {
                if (rank>first) break;
                left-=at(rank,sample,fluid,left,false,true);
                if (left==0) break;
            }
            return amount-left;
        }

        long indexed(Device drive,int slot,ItemStack sample,String fluid,long amount,boolean add) {
            if (amount<=0 || drive==null || slot<0) return 0;
            for (var m:mounts) {
                if (m.drive!=drive || m.slot!=slot) continue;
                long n=add ? m.data.add(sample,fluid,amount) : m.data.remove(m.data.index(sample,fluid),amount);
                if (n>0 && !m.data.creative && !dirty.contains(m)) dirty.add(m);
                return n;
            }
            return 0;
        }

        int at(int rank,ItemStack sample,String fluid,int amount,boolean add,boolean preferred) {
            return (int)at(rank,sample,fluid,(long)amount,add,preferred);
        }

        private long at(int rank,ItemStack sample,String fluid,long amount,boolean add,boolean preferred) {
            long left=amount;
            for (var m:mounts) {
                if (rank!=m.priority) continue;
                Cell cell=m.data;
                int index=cell.index(sample,fluid);
                boolean keyed=!cell.rules.keys.isEmpty() && !cell.rules.has("Inverter");
                if (add && preferred!=(index>=0 || keyed)) continue;
                long n=add ? cell.add(sample,fluid,left) : cell.remove(index,left);
                if (n>0 && !cell.creative && !dirty.contains(m)) dirty.add(m);
                left-=n;
                if (left==0) break;
            }
            return amount-left;
        }

        private Storage owner() { return Storage.this; }

        // Final operation only. Non-creative cartridges can appear in just one
        // batch. The write locks span both sets, even on separate remote banks.
        boolean commitWith(Batch tanks) {
            if (tanks!=null) {
                if (owner()!=tanks.owner() || liquid || !tanks.liquid || staged!=null || tanks.staged!=null)
                    throw new IllegalArgumentException("Expected item and fluid cells on one endpoint");
                mounts.addAll(tanks.mounts);
                dirty.addAll(tanks.dirty);
            }
            return commit();
        }

        boolean commit() {
            if (staged!=null) {
                if (processor.reserved!=expected || !processor.online() || processor.grid!=grid) return false;
                processor.reserved=staged;
                if (produced!=null && processor.schedule!=null) for (var e:produced.entries)
                    processor.schedule.received(e.sample(),(int)e.amount());
                processor.changed();
                return true;
            }
            if (!active()) return false;
            var encoded=dirty.stream().map(m->m.data.save(m.original)).toList();
            if (local!=null || grid.links.isEmpty()) {
                if (!exchange(encoded,List.of())) return false;
            } else synchronized (Interworld.class) {
                if (!exchange(encoded,Interworld.remote(grid))) return false;
            }
            if (dirty.size()==1) {
                var drive=dirty.getFirst().drive;
                if (drive!=null) drive.changed();
            } else if (!dirty.isEmpty()) {
                var updated=new HashSet<Device>();
                for (var m:dirty) if (m.drive!=null && updated.add(m.drive)) m.drive.changed();
            }
            return true;
        }

        // Never wait on the peer's UI. Check identity under all write locks
        // before exchanging any images. A simultaneous withdrawal can win once.
        private boolean exchange(List<ItemStack> encoded,List<Interworld.Bank> peers) {
            var held=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<DriveSlots,Boolean>());
            try {
                for (var m:mounts) {
                    if (m.drive!=null ? !m.drive.online() || m.drive.grid!=grid || local==null && m.drive.separateCell()
                            : peers.stream().noneMatch(b->b.slots()==m.cells)) return false;
                    if (!held.contains(m.cells)) {
                        if (!m.cells.acquire()) return false;
                        held.add(m.cells);
                    }
                    if (m.cells.read(m.slot)!=m.original) return false;
                }
                for (int i=0;i<dirty.size();i++) {
                    Mount m=dirty.get(i);
                    m.cells.exchange(m.slot,encoded.get(i),m.drive==null);
                }
                return true;
            } finally { held.forEach(DriveSlots::release); }
        }
    }

    boolean itemBuses() { return !external(false).isEmpty(); }

    boolean readableBuses() { return external(false).stream().anyMatch(e->e.bus().access!=1); }

    /** Discover each subnet once. A path can be open for one key and closed
     * for another. Resolve that reachability before adding physical stock,
     * otherwise two different branches may both count the same third Drive. */
    private final class ReadGraph {
        private final boolean liquid;
        private final Map<Storage,List<ExternalStorage>> edges=new LinkedHashMap<>();
        private final Map<Object,HashSet<Storage>> paths=new java.util.HashMap<>();
        private final Map<Object,ResourceCounter> sources=new LinkedHashMap<>();

        // A monitor can count locked inputs. Reservations, pipes and recipes
        // always ask for the extractable graph, even across an Interface.
        private final boolean listing;

        ReadGraph(boolean liquid,boolean listing) {
            this.liquid=liquid;
            this.listing=listing;
        }

        private boolean showsAll(ExternalStorage view) {
            return listing && view.bus().showAllStock;
        }

        private void discover(Storage store) {
            if (store.busy || !store.active()) return;
            var views=store.external(liquid);
            edges.put(store,views);
            store.busy=true;
            for (var view:views) {
                if (view.remote()!=null && (showsAll(view) || view.bus().access!=1)) discover(view.remote());
            }
        }

        private boolean visible(Storage store,ItemStack sample,String fluid) {
            if (store==Storage.this) return true;
            return paths.computeIfAbsent(liquid ? fluid : sample,key->{
                var visited=new HashSet<Storage>();
                var frontier=new java.util.ArrayDeque<Storage>();
                visited.add(Storage.this);
                frontier.add(Storage.this);
                while (!frontier.isEmpty()) {
                    for (var view:edges.get(frontier.removeFirst())) {
                        var next=view.remote();
                        if (next!=null && edges.containsKey(next) && (showsAll(view) || view.allows(sample,fluid,false))
                                && visited.add(next)) frontier.addLast(next);
                    }
                }
                return visited;
            }).contains(store);
        }

        private void project(Storage store,Object source,ResourceCounter stock) {
            if (store!=Storage.this) {
                var rows=stock.iterator();
                while (rows.hasNext()) {
                    var row=rows.next();
                    if (!visible(store,row.item(),row.fluid())) rows.remove();
                }
            }
            var existing=sources.putIfAbsent(source,stock);
            if (existing!=null) existing.union(stock);
        }

        private void read(Storage store,List<ExternalStorage> views) {
            var banks=new LinkedHashMap<Object,ResourceCounter>();
            for (var mount:store.new Batch(liquid).mounts) {
                var stock=banks.computeIfAbsent(mount.cells.identity,k->new ResourceCounter());
                var cell=mount.data;
                for (int i=0;i<cell.types();i++) {
                    if (liquid) stock.addFluid(cell.fluid(i),cell.count(i));
                    else stock.add(cell.item(i),cell.count(i));
                }
            }
            banks.forEach((slots,stock)->project(store,slots,stock));
            for (var view:views) {
                if (view.remote()!=null || view.bus().access==1 && !showsAll(view)) continue;
                var stock=new ResourceCounter();
                view.collect(stock,liquid,showsAll(view),true);
                project(store,view.source(),stock);
            }
        }

        ResourceCounter totals() {
            var result=new ResourceCounter();
            try {
                discover(Storage.this);
                edges.forEach(this::read);
                sources.values().forEach(result::combine);
                return result;
            } finally {
                for (var store:edges.keySet()) store.busy=false;
            }
        }
    }

    /** Build filters from the neighbour, independent of the old samples.
     * Hold this grid out of the scan in case a subnet points back here. */
    String partition(Device bus) {
        if (busy || !active() || bus.grid!=grid || !bus.storageBus()) return "Storage unavailable";
        var stock=new ResourceCounter();
        boolean found=false;
        busy=true;
        try {
            for (boolean liquid:new boolean[]{false,true}) {
                var view=ExternalStorage.at(bus,liquid);
                if (view==null) continue;
                found=true;
                var remote=view.remote();
                if (remote==null) view.collect(stock,liquid,bus.showAllStock,false);
                else if (liquid) remote.listedFluids().forEach(stock::addFluid);
                else for (var row:remote.listedItems()) stock.add(row.sample(),row.amount());
            }
        } finally {
            busy=false;
        }
        if (!found) return "No attached storage";
        int limit=bus.filterLimit();
        var keys=new ArrayList<ItemStack>(limit);
        boolean full=false;
        for (var row:stock) {
            var key=row.item()!=null ? row.item() : FilterCatalogue.sample(bus,row.fluid(),true,false);
            if (ItemStack.isEmpty(key) || !IndexEntry.known(key) || !Cell.routable(key)) continue;
            if (keys.size()==limit) { full=true; break; }
            keys.add(key);
        }
        bus.filter=keys.isEmpty() ? null : keys.getFirst();
        bus.extra.clear();
        if (keys.size()>1) bus.extra.addAll(keys.subList(1,keys.size()));
        bus.changed();
        return full ? "Used first "+limit+" types" : "Filters set   /   "+keys.size();
    }

    List<Entry> contents() { return contents(false); }
    List<Entry> listedItems() { return contents(true); }

    private List<Entry> contents(boolean listing) {
        if (busy || !active()) return List.of();
        if (local!=null || grid.buses.isEmpty() && grid.links.isEmpty()) return new Batch(false).entries();
        return new ReadGraph(false,listing).totals().itemEntries();
    }

    private Shipment afterPayment(List<ItemStack> bill) {
        var plan=new Shipment(false);
        for (var input:bill) {
            plan.seen.clear();
            if (plan.withdraw(this,input,input.getQuantity())!=input.getQuantity()) return null;
        }
        return plan;
    }

    // Reserve the tray's surplus in order on the same private inventories
    // that paid the bill. Two buses on one chest share its free slots.
    int[] gridReturns(List<ItemStack> bill,List<ItemStack> surplus,int limit) {
        var plan=afterPayment(bill);
        if (plan==null) return null;
        int[] moved=new int[surplus.size()];
        for (int i=0;i<moved.length && limit>0;i++) {
            var item=surplus.get(i);
            if (!IndexEntry.known(item) || !Cell.routable(item)) continue;
            plan.seen.clear();
            moved[i]=plan.reserve(this,item,null,Math.min(limit,item.getQuantity()));
            limit-=moved[i];
        }
        return moved;
    }

    // A full inventory may still have room once this exact recipe has been
    // paid for. Only simulate the withdrawal when an ordinary preview fails.
    boolean roomForRecipe(List<ItemStack> bill,List<ItemStack> products) {
        if (canInsertAll(products)) return true;
        var plan=afterPayment(bill);
        if (plan==null) return false;
        for (var output:products) if (!IndexEntry.known(output) || !Cell.routable(output)
                || !plan.fits(this,output,null,output.getQuantity())) return false;
        return true;
    }

    /** Providers facing an unbuffered Interface must reserve space for
     * the entire ordered batch. A clone of a cell or an external inventory
     * can count each free slot only once. Never mutate a port to probe it. */
    @Override public boolean canInsertAll(List<ItemStack> stacks) {
        if (stacks.size()<=1) return ItemPort.super.canInsertAll(stacks);
        if (busy || !active()) return false;
        var shipment=new Shipment(false);
        for (var item:stacks) {
            if (!IndexEntry.known(item) || !Cell.routable(item)
                    || !shipment.fits(this,item,null,item.getQuantity())) return false;
        }
        return true;
    }

    /** One private cell image per physical slot for the entire ordered
     * shipment. Different subnets may point to the same Drive or port.
     * The path guard resets between keys, the reservations do not. */
    private static final class Shipment {
        private final boolean liquid;
        private final Map<Storage,Batch> batches=new java.util.HashMap<>();
        private final Map<Object,Cell[]> images=new java.util.HashMap<>();
        private final PortReservations ports=new PortReservations();
        private final HashSet<Long> sources=new HashSet<>();
        private final HashSet<Object> seen=new HashSet<>();
        private final Planes.DropBatch drops=new Planes.DropBatch();
        private boolean unsafe;
        private Map<Object,ItemPort> chests;

        // Keep one inventory image for every physical chest, even with two
        // buses looking at it. Machine inputs and remote proxies are opaque.
        private ExternalStorage projected(ExternalStorage view) {
            if (chests==null || view.remote()!=null || view.items()==null) return view;
            var port=chests.get(view.source());
            return port==null ? view : new ExternalStorage(view.bus(),view.base(),port,List.of(),null,null,null);
        }

        private int withdraw(Storage store,ItemStack key,int count) {
            if (store.busy || !store.active() || !seen.add(store)) return 0;
            store.busy=true;
            try {
                int left=count;
                var batch=batches.computeIfAbsent(store,this::snapshot);
                var views=store.external(false);
                for (int rank:batch.ranks(views,false)) {
                    left-=batch.at(rank,key,null,left,false,true);
                    if (left==0) break;
                    for (var view:views) {
                        if (view.bus().priority!=rank || !view.allows(key,null,false) || !view.items().canExtract()) continue;
                        if (view.remote()!=null) left-=withdraw(view.remote(),key,left);
                        else if (seen.add(view.source())) {
                            if (chests==null) chests=new java.util.HashMap<>();
                            var port=chests.computeIfAbsent(view.source(),k->view.chestImage());
                            if (port==null) {
                                left-=view.extractStock(key,left,true);
                            } else while (left>0) {
                                var paid=port.extract(left,key::isStackableWith,false);
                                if (ItemStack.isEmpty(paid)) break;
                                left-=paid.getQuantity();
                            }
                        }
                        if (left==0) break;
                    }
                    if (left==0) break;
                }
                return count-left;
            } finally { store.busy=false; }
        }

        Shipment(boolean liquid) { this.liquid=liquid; }

        private Batch snapshot(Storage store) {
            var batch=store.new Batch(liquid);
            batch.mounts.replaceAll(m->{
                if (store.grid.links.isEmpty() && !m.drive.chest()) return m;
                var slots=images.computeIfAbsent(m.cells.identity,k->new Cell[m.cells.getCapacity()]);
                if (slots[m.slot]==null) slots[m.slot]=m.data;
                return new Mount(m.drive,m.cells,m.priority,m.slot,m.original,slots[m.slot]);
            });
            return batch;
        }

        boolean fits(Storage root,ItemStack item,String id,int amount) {
            seen.clear();
            return amount>0 && reserve(root,item,id,amount)==amount && !unsafe;
        }

        private int reserve(Storage store,ItemStack item,String id,int amount) {
            if (store.busy || !store.active()) return 0;
            store.busy=true;
            try {
                var batch=batches.computeIfAbsent(store,this::snapshot);
                var views=store.external(liquid,true,item);
                int left=amount;
                for (int rank:batch.ranks(views,true)) {
                    for (int pass=0;pass<2 && left>0;pass++) {
                        left-=batch.at(rank,item,id,left,true,pass==0);
                        for (var original:views) {
                            if (left==0) break;
                            var view=projected(original);
                            if (rank!=view.bus().priority || seen.contains(path(view)) || !view.allows(item,id,true)) continue;
                            if (pass==0 && !view.preferred(item,id) && (liquid ||
                                    !ports.contains(view.source(),item))) continue;
                            int moved=accept(view,item,id,left);
                            if (moved>0) {
                                seen.add(path(view));
                                left-=moved;
                            }
                        }
                    }
                    if (left==0) break;
                }
                return amount-left;
            } finally { store.busy=false; }
        }

        private int accept(ExternalStorage view,ItemStack item,String id,int amount) {
            var bus=view.bus();
            if (bus.formation()) {
                if (liquid) {
                    if (sources.contains(view.base())) return 0;
                    int moved=view.change(null,id,amount,true,true);
                    if (moved>0) sources.add(view.base());
                    return moved;
                }
                // Placing a block can change support for the next target.
                // Only loose drops have independent capacity for a batch.
                if (bus.access!=1) { unsafe=true; return 0; }
                return drops.reserve(view,item,amount);
            }
            if (view.remote()!=null) return view.accepted(amount,reserve(view.remote(),item,id,amount));
            return ports.accept(view,item,id,amount,seen);
        }
    }

    @Override public int insert(ItemStack stack,boolean simulate) {
        return IndexEntry.known(stack) && Cell.routable(stack) ? route(stack,null,stack.getQuantity(),true,simulate) : 0;
    }

    // Ports move counts between cells without creating oversized native stacks.
    // Follow ordinary stack limits for any route through an external machine.
    int fromCell(ItemStack sample,int amount,boolean simulate) {
        if (!IndexEntry.known(sample) || !Cell.routable(sample)) return 0;
        int limit=sample.getItem().getMaxStack();
        if (amount>limit) for (var bus:grid.buses) {
            if (bus.formation()) { amount=limit; break; }
            if (!bus.storageBus() || !bus.online()) continue;
            var view=ExternalStorage.at(bus,false);
            if (view==null || !view.allows(sample,null,true)) continue;
            if (view.remote()!=null || view.items()==null || view.items().stockInputs(sample).stream().anyMatch(p->!p.bulkStock())) {
                amount=limit;
                break;
            }
        }
        return route(sample,null,amount,true,simulate);
    }

    @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
        var found=withdraw(max,filter,simulate,false,false);
        return found==null ? null : found.sample().withQuantity((int)found.amount());
    }

    // A CPU stores a count separately. Large orders can take several
    // priority tiers without creating oversized physical stacks.
    int reserve(ItemStack sample,int max) {
        return reserve(sample,max,false);
    }

    int reserve(ItemStack sample,int max,boolean preview) {
        var paid=withdraw(max,sample::isStackableWith,preview,true,false);
        return paid==null ? 0 : (int)paid.amount();
    }

    // Only a fuzzy request may choose between wear variants. Keep stock
    // priority ahead of condition and take the most worn acceptable tool.
    private final ItemPort tools=new ItemPort() {
        @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
            var found=withdraw(max,filter,simulate,false,true);
            return found==null ? null : found.sample().withQuantity((int)found.amount());
        }
        @Override public int insert(ItemStack item,boolean simulate) {
            return Storage.this.insert(item,simulate);
        }
    };
    ItemPort matching(boolean fuzzy) { return fuzzy ? tools : this; }

    private Entry withdraw(int max,Predicate<ItemStack> filter,boolean simulate,boolean bulk,boolean fuzzy) {
        if (busy || !active() || max<=0) return null;
        busy=true;
        try {
            Batch batch=new Batch(false);
            var views=external(false);
            var ranks=batch.ranks(views,false);
            for (int rank:ranks) {
                ItemStack selected=null;
                scan: for (var m:batch.mounts) {
                    if (m.priority!=rank) continue;
                    for (int i=0;i<m.data.types();i++) {
                        var sample=m.data.item(i);
                        if (!IndexEntry.known(sample)) continue;
                        int n=Math.clamp(m.data.count(i),1,Math.max(1,sample.getItem().getMaxStack()));
                        if (!filter.test(sample.withQuantity(n))) continue;
                        if (selected==null || CellRules.condition(sample)<CellRules.condition(selected)) selected=sample;
                        if (!fuzzy || CellRules.condition(selected)==0) break scan;
                    }
                }
                for (var view:views) {
                    if (selected!=null && (!fuzzy || CellRules.condition(selected)==0)) break;
                    if (view.bus().priority!=rank || view.bus().access==1) continue;
                    var other=fuzzy ? view.mostWorn(max,filter) : view.extract(max,filter,true);
                    if (!ItemStack.isEmpty(other) && (selected==null || CellRules.condition(other)<CellRules.condition(selected)))
                        selected=other;
                }
                if (selected==null) continue;
                int limit=bulk ? max : Math.min(max,selected.getItem().getMaxStack());
                var seen=views.isEmpty() ? null : new HashSet<Object>();
                int taken=collect(batch,views,ranks.tailSet(rank),selected,limit,simulate,seen);
                return taken==0 ? null : new Entry(selected,taken);
            }
            return null;
        } finally { finished(simulate); }
    }

    // After the first match, only the same stack variant may fill the request.
    // Both the preview and the withdrawal visit a shared bank or chest once,
    // even if several Interfaces lead to it. Cells commit together per grid.
    private int collect(Batch batch,List<ExternalStorage> views,Iterable<Integer> ranks,
                        ItemStack key,int max,boolean simulate,HashSet<Object> seen) {
        if (seen!=null) {
            batch.mounts.removeIf(m->seen.contains(m.cells.identity));
            for (var m:batch.mounts) seen.add(m.cells.identity);
        }
        int left=max,externalMoved=0;
        for (int rank:ranks) {
            left-=batch.at(rank,key,null,left,false,true);
            if (left==0) break;
            for (var view:views) {
                if (view.bus().priority!=rank || !view.allows(key,null,false) || !view.items().canExtract()) continue;
                int taken;
                if (view.remote()!=null) {
                    taken=view.remote().collect(key,left,simulate,seen);
                } else {
                    Object source=view.source();
                    if (seen.contains(source)) continue;
                    taken=view.extractStock(key,left,simulate);
                    if (taken==0) continue;
                    seen.add(source);
                }
                externalMoved+=taken;
                left-=taken;
                if (left==0) break;
            }
            if (left==0) break;
        }
        // A change listener on a physical inventory can invalidate the local
        // cell snapshot. Deliver only the withdrawals that actually succeeded.
        if (!simulate && externalMoved>0) grid.stockChanged();
        if (!simulate && max-left>externalMoved && !batch.commit()) return externalMoved;
        return max-left;
    }

    private int collect(ItemStack key,int max,boolean simulate,HashSet<Object> seen) {
        if (busy || !active() || !seen.add(this)) return 0;
        busy=true;
        try {
            var batch=new Batch(false);
            var views=external(false);
            return collect(batch,views,batch.ranks(views,false),key,max,simulate,seen);
        } finally { finished(simulate); }
    }

    Map<String,Long> fluids() { return fluids(false); }
    Map<String,Long> listedFluids() { return fluids(true); }

    private Map<String,Long> fluids(boolean listing) {
        if (busy || !active()) return Map.of();
        if (local!=null || grid.buses.isEmpty() && grid.links.isEmpty()) return new Batch(true).fluids();
        var totals=new LinkedHashMap<String,Long>();
        for (var row:new ReadGraph(true,listing).totals()) totals.put(row.fluid(),row.amount());
        return totals;
    }

    int volume(String id) { return Math.clamp(fluids().getOrDefault(id,0L),0,Integer.MAX_VALUE); }
    // Retain missing keys in read-only totals, but never present them to a pipe as usable stock.
    String firstFluid() { return fluids().keySet().stream().filter(IndexEntry::knownFluid).findFirst().orElse(""); }

    boolean canInsertFluids(Map<String,Integer> shipment) {
        if (busy || !active()) return false;
        if (shipment.size()==1) {
            var only=shipment.entrySet().iterator().next();
            return only.getValue()>0 && transfer(only.getKey(),only.getValue(),true,true)==only.getValue();
        }
        var plan=new Shipment(true);
        for (var row:shipment.entrySet()) {
            if (!IndexEntry.knownFluid(row.getKey()) || !plan.fits(this,null,row.getKey(),row.getValue())) return false;
        }
        return true;
    }

    int transfer(String fluid,int amount,boolean fill,boolean simulate) {
        return IndexEntry.knownFluid(fluid) ? route(null,fluid,amount,fill,simulate) : 0;
    }

    // A transaction may cross several native ports. Only the cell portion is staged.
    // Count external moves separately so a removed drive cannot undo a completed transfer.
    private int route(ItemStack sample,String fluid,int amount,boolean add,boolean simulate) {
        return route(sample,fluid,amount,add,simulate,new HashSet<>(),add && simulate && local==null && (!grid.buses.isEmpty() || !grid.links.isEmpty()) ? new PortReservations() : null);
    }

    private static final Object PROVIDER_RETURN=new Object();
    private static final Object CPU_RELEASE=new Object();

    // Completed products, excess materials and cancelled reservations have
    // already entered this network. Moving them out of CPU storage cannot
    // complete another order. Keep this distinction through storage buses.
    int release(ItemStack key,String fluid,int amount) {
        if (fluid!=null ? !IndexEntry.knownFluid(fluid) : !IndexEntry.known(key) || !Cell.routable(key)) return 0;
        var seen=new HashSet<Object>();
        seen.add(CPU_RELEASE);
        seen.add(PROVIDER_RETURN);
        return route(fluid==null ? key : null,fluid,amount,true,false,seen,null);
    }

    // A provider has already offered these goods to processing orders. Do
    // not claim the same debt twice in a preview with excess stock.
    int unclaimed(ItemStack key,String id,int amount,boolean preview) {
        if (id!=null ? !IndexEntry.knownFluid(id) : !IndexEntry.known(key) || !Cell.routable(key)) return 0;
        // Share this marker across the entire route, even through remote
        // Interfaces. Only newly arriving stock may enter a return buffer.
        var seen=new HashSet<Object>();
        seen.add(PROVIDER_RETURN);
        return route(id==null ? key : null,id,amount,true,preview,seen,
            preview && (!grid.buses.isEmpty() || !grid.links.isEmpty()) ? new PortReservations() : null,false);
    }

    // Keep one ledger for the whole request, including paths that meet again
    // behind different Interfaces. An untouched preview cannot consume space.
    private int route(ItemStack sample,String fluid,int amount,boolean add,boolean simulate,HashSet<Object> seen,PortReservations ports) {
        return route(sample,fluid,amount,add,simulate,seen,ports,true);
    }

    private int route(ItemStack sample,String fluid,int amount,boolean add,boolean simulate,
                      HashSet<Object> seen,PortReservations ports,boolean claim) {
        if (busy || !active() || amount<=0) return 0;
        busy=true;
        try {
            int externalMoved=0;
            if (add && local==null && !seen.contains(CPU_RELEASE)) {
                if (claim && (!grid.processors.isEmpty() || !grid.links.isEmpty()))
                    externalMoved=ProviderReturns.claim(grid,null,fluid==null ? sample : FluidParcel.measure(fluid,1),amount,simulate);
                if (externalMoved<amount)
                    externalMoved+=EmitterPattern.receive(grid,sample,fluid,amount-externalMoved,simulate);
            }
            int claimed=externalMoved;
            int left=amount-claimed;
            if (left==0) return amount;
            var batch=new Batch(fluid!=null);
            var views=external(fluid!=null,add,sample);
            // An Interface and a bus on a chest can reach the same
            // bank. Reserve it once for both previews and actual writes.
            if (!seen.isEmpty()) batch.mounts.removeIf(m->seen.contains(m.cells.identity));
            for (var m:batch.mounts)
                if (!grid.links.isEmpty() || m.drive.chest()) seen.add(m.cells.identity);
            for (int rank:batch.ranks(views,add)) {
                for (int pass=0;pass<(add ? 2 : 1) && left>0;pass++) {
                    left-=batch.at(rank,sample,fluid,left,add,pass==0);
                    for (var e:views) {
                        if (left==0) break;
                        if (e.bus().priority!=rank || !e.allows(sample,fluid,add) || seen.contains(path(e))) continue;
                        if (e.machine()!=null && e.machine().provider() && seen.contains(PROVIDER_RETURN)) continue;
                        if (add && pass==0 && !e.preferred(sample,fluid)) continue;
                        int n;
                        if (e.remote()!=null) {
                            n=e.remote().route(sample,fluid,left,add,simulate,seen,ports);
                            if (add) n=e.accepted(left,n);
                        } else if (ports!=null && !e.bus().formation()) {
                            n=ports.accept(e,sample,fluid,left,seen);
                        } else n=e.change(sample,fluid,left,add,simulate);
                        if (n>0) seen.add(path(e));
                        externalMoved+=n;
                        left-=n;
                    }
                }
                if (left==0) break;
            }
            int moved=amount-left;
            if (!simulate && externalMoved>claimed) grid.stockChanged();
            if (!simulate && moved>externalMoved && !batch.commit()) moved=externalMoved;
            return moved;
        } finally { finished(simulate); }
    }
}
