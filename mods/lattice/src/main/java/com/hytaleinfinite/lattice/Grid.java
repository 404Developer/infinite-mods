package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** One connected component. A generation expires synchronously on a topology edit,
 * so a retained pipe port cannot extract from a drive after its cable is broken. */
final class Grid {
    final World world;
    private final Networks owner;
    private final long revision;
    long stockRevision,localRevision;

    void observedStock() {
        stockRevision++;
        refreshMeters();
        if (!interfaces.isEmpty()) alertInterfaces();
    }
    private final List<Device> meters=new ArrayList<>();
    private boolean measuring;

    void stockChanged() {
        localRevision++;
        stockRevision++;
        if (links.isEmpty() && buses.isEmpty()) refreshMeters();
    }

    /** A transfer may replace several cells and update an external inventory.
     * Only sample after the participating storage has finished its transaction.
     * Linked and external networks can also change independently and retain
     * their periodic sample even when there are no local edits. */
    void refreshMeters() {
        if (meters.isEmpty() || measuring || !storage.canMeasure() || !live() || !world.isInThread()) return;
        measuring=true;
        try {
            for (var d:meters) {
                if (d.measuredRevision==stockRevision || d.grid!=this || !d.online() || EmitterPattern.enabled(d)) continue;
                Machines.measure(d);
            }
        } finally { measuring=false; }
    }
    final List<Device> nodes, racks = new ArrayList<>(), buses = new ArrayList<>(), tunnels = new ArrayList<>();
    final List<Device> interfaces=new ArrayList<>();
    final List<Device> radios=new ArrayList<>();
    final List<Device> links=new ArrayList<>();
    final QuantumJobs orders;
    final ChannelGraph segment;
    ChannelGraph.Plan plan;
    ChannelMode routing;
    final List<Device> anchors = new ArrayList<>();
    final NetworkAnchors.Area anchorArea;
    final List<Device> pylons = new ArrayList<>();
    final List<Device> emitters=new ArrayList<>(), processors=new ArrayList<>();
    final List<Device> assemblers=new ArrayList<>(), providers=new ArrayList<>();
    private List<Device> sources = new ArrayList<>();
    private final List<Device> consumers=new ArrayList<>();
    final Storage storage = new Storage(this);
    String fault = "";
    private boolean powered, retired;
    NetworkView view;
    boolean wasPowered() { return powered; }
    NetworkView observe() {
        if (view==null) owner.views.add(new NetworkView(this));
        return view;
    }
    Object supplyGroup() { return sources; }
    void retire() {
        retired=true;
        if (orders!=null) for (var provider:providers) provider.cells().revise();
    }
    private double demand;
    private int lastAllocation=-1;
    private long channelHops;
    double channelPower() { return live() ? channelHops*(20.0/128)*LatticeSettings.usage().multiplier() : 0; }
    private int fraction;
    private int usageCredit;
    private int firstCell;
    int nextAssembler;
    private List<Device> inputs=List.of();
    Interworld.Circuit circuit;
    List<Grid> powerLinks=List.of();

    private boolean linkedPower() {
        for (var contact:powerLinks) if (!contact.plan.bridges().isEmpty()) return true;
        return false;
    }
    GridDiagnostics.Timing timing;
    long powerNanos;
    String mode() { return routing.label(); }

    String channelSummary(int assigned,int total,boolean linked) {
        if (!fault.isEmpty()) return fault;
        String counts=assigned+" / "+total+" channels";
        if (plan.override()==null) return counts+(linked ? " across links" : " assigned here");
        return counts+"   /   "+switch (routing) {
            case DEFAULT -> "Fixed x1";
            case INFINITE -> "No cap";
            default -> "Fixed "+mode();
        };
    }

    Grid(World world, Networks owner, List<Device> nodes, Map<Device, List<Device>> edges) {
        this.owner = owner;
        this.revision = owner.revision;
        this.world = world;
        this.nodes = nodes;
        Grid previous=nodes.getFirst().grid;
        Grid priorNetwork=null;
        for (Device d : nodes) {
            // A changed route invalidates its ports, but adding a device to the
            // same network must not earn its channel milestone a second time.
            // When merging, prefer the powered grid, then the larger grid.
            Grid former=d.grid;
            if (former!=null && former!=priorNetwork && former.owner==owner
                    && (priorNetwork==null || (former.powered!=priorNetwork.powered
                        ? former.powered : former.nodes.size()>priorNetwork.nodes.size())))
                priorNetwork=former;
            d.grid = this;
            if ((d.controller() || d.kind.equals("Energy_Acceptor")) && d.power!=null) d.power.inlet=d;
            d.channel = !d.takesChannel();
            d.used = 0;
            d.emission = 0;
            d.signalSource=null;
            d.remoteSignal=null;
            if (d.publishedSignal!=null) { d.publishedSignal.value=0; d.publishedSignal=null; }
            d.localRun=false;
            if (d.ownSocket()) consumers.add(d);
            else if (d.power!=null) sources.add(d);
            if (d.rack()) racks.add(d);
            if (d.kind.equals("Level_Emitter")) emitters.add(d);
            if (d.kind.equals("Level_Emitter") || d.display()) {
                d.measuredRevision=-1;
                meters.add(d);
            }
            if (d.cpu()) processors.add(d);
            if (d.assembler()) assemblers.add(d);
            if (d.provider()) providers.add(d);
            if (d.chamber() && d.bridge==d && !Quantum.key(d.socket).isEmpty()) links.add(d);
            if (d.interfaceUnit()) interfaces.add(d);
            if (d.bus()) {
                buses.add(d);
                d.examined=null;
            }
            if (d.tunnel()) tunnels.add(d);
            if (d.anchor()) anchors.add(d);
            if (d.pylon()) pylons.add(d);
            if (d.kind.equals("Wireless_Access_Point")) radios.add(d);
        }
        for (var d:nodes) for (var hub:edges.get(d)) {
            if (hub.trunkKeys.isEmpty() || !hub.kind.equals("Network_Junction") || hub.grid==this) continue;
            hub.grid=this;
            links.add(hub);
        }
        anchorArea=anchors.isEmpty() ? null : NetworkAnchors.area(world,nodes);
        var controllers=nodes.stream().filter(Device::controller).toList();
        var rebuilt=new ChannelGraph(nodes,edges,!controllers.isEmpty() && !validControllers(controllers,edges));
        boolean unchanged=previous!=null && previous.owner==owner && previous.revision+1==revision
            && !previous.retired && previous.nodes.equals(nodes) && previous.segment.sameRouting(rebuilt);
        // More channels can wake additional endpoints. Keep an unchanged
        // bridge and its orders while the worlds publish their new capacity.
        // A narrower limit can revoke a channel, so retire the old route first.
        boolean paired=unchanged && !links.isEmpty() && previous.orders!=null
            && previous.routing.standardCapacity()<=previous.plan.mode().standardCapacity();
        // An edit on another circuit need not restart this grid's meter
        // window or renumber an otherwise identical inspection report.
        boolean retained=paired || unchanged && links.isEmpty() && previous.links.isEmpty();
        segment=retained ? previous.segment : rebuilt;
        if (segment.override!=null) saveChannelMode(segment.override);
        orders=links.isEmpty() ? null : paired ? previous.orders : new QuantumJobs();
        if (unchanged) {
            fraction=previous.fraction;
            usageCredit=previous.usageCredit;
        }
        if (priorNetwork!=null) lastAllocation=priorNetwork.lastAllocation;
        if (retained) bank=previous.bank;
        route(retained ? previous.plan : segment.isolated());
    }

    private void route(ChannelGraph.Plan next) {
        var mode=next.mode();
        if (routing==mode && next.equals(plan)) return;
        if (routing!=mode) for (var d:nodes)
            if (d.chamber() && d.status.startsWith("Linked   /")) d.status=Quantum.linkStatus(mode);
        routing=mode;
        plan=next;
        fault=segment.route(plan,nodes,mode);
        segment.updateIndicators(nodes);
        channelHops=segment.channelHops();
        LatticeTrace.route(this,channelHops);
        demand=0;
        if (!nodes.getFirst().fibre() && !nodes.getFirst().standalone()) {
            // Standby belongs to the installed devices. An idle battery
            // bank alone must hold its charge, even without a controller.
            for (var d:nodes) demand+=standby(d);
        }
    }

    /** Four game ticks per step. Base draw is independent of channel traffic.
     * Racks, tunnels and transmitters can change load without a route rebuild. */
    private static double standby(Device d) {
        var member=LatticeAddons.member(d.kind);
        if (member!=null) return d.rack() ? 0 : member.idle();
        if (d.rack() || d.tunnel() || d.anchor() || d.kind.equals("Wireless_Access_Point")) return 0;
        if (d.controller()) return 12;
        if (d.quantum()) return d.bridge==null ? 0 : 4*Quantum.ENERGY_PER_TICK;
        if (d.kind.equals("Growth_Accelerator")) return d.channel ? 4*PrismGrowth.ENERGY_PER_TICK : 0;
        if (d.pylon() || d.terminal() || d.conversion()) return 2;
        if (d.panel() || d.kind.equals("Storage_Monitor")) return .25;
        // One E per tick for standard network nodes. A formed CPU shares
        // its channel, but each installed block has its own electrical load.
        if (d.cpuPart() || d.bus() || d.emitter() || d.provider() || d.interfaceUnit() || d.io() || d.spatial()) return 4;
        return d.lab() && d.channel && d.takesChannel() ? 1 : 0;
    }

    // Remember a local rule on the physical blocks, including new members
    // after a merge. Unloaded pieces retain the policy saved with their chunk.
    boolean saveChannelMode(ChannelMode mode) {
        boolean changed=false;
        for (var d:nodes) if (d.host==null && d.channelOverride!=mode) {
            d.channelOverride=mode;
            d.persist();
            changed=true;
        }
        return changed;
    }

    boolean attached() { return !retired && owner.revision==revision; }
    boolean current() { return attached() && fault.isEmpty(); }
    boolean supplied() { return powered && attached(); }
    boolean live() { return powered && current(); }
    long id() { return nodes.getFirst().pos; }

    private static boolean validControllers(List<Device> blocks, Map<Device, List<Device>> edges) {
        var seen = new HashSet<Device>();
        var queue = new ArrayDeque<Device>();
        queue.add(blocks.getFirst());
        var positions = new HashSet<Long>();
        int minX = Integer.MAX_VALUE, minY = minX, minZ = minX;
        int maxX = Integer.MIN_VALUE, maxY = maxX, maxZ = maxX;
        while (!queue.isEmpty()) {
            Device d = queue.removeFirst();
            if (!seen.add(d)) continue;
            positions.add(d.pos);
            int x = BlockPos.x(d.pos), y = BlockPos.y(d.pos), z = BlockPos.z(d.pos);
            minX = Math.min(minX, x); minY = Math.min(minY, y); minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); maxZ = Math.max(maxZ, z);
            for (Device next : edges.get(d)) if (next.controller()) queue.add(next);
        }
        if (seen.size() != blocks.size() || Math.max(maxX-minX, Math.max(maxY-minY, maxZ-minZ)) >= 7) return false;
        for (long p : positions) {
            int pairs = 0;
            for (Direction dir : Direction.ALL) {
                if (dir.sign() > 0 && positions.contains(BlockPos.offset(p, dir))
                        && positions.contains(BlockPos.offset(p, dir.opposite()))) pairs++;
            }
            if (pairs > 1) return false;
        }
        return true;
    }

    boolean supplies(Device d) { return sources.contains(d); }

    private List<Power.Reserve> supply;
    private List<Device> bankNodes=List.of();
    private NodeBank bank;

    List<Power.Reserve> reserves() {
        // A removable fitting mirrors its buffer in the real item on this world thread.
        // Its surplus reaches the bridge through the network's stationary cells.
        if (supply==null) {
            var result=new ArrayList<Power.Reserve>();
            for (var d:sources) if (d.host==null) result.add(d.power.reserve);
            if (bank.capacity>0) result.add(bank);
            supply=List.copyOf(result);
        }
        return supply;
    }

    void refreshPower() {
        bank.persist(bankNodes);
        for (var d:sources) if (d.power.reserve.refresh() && d.attached()) d.powerChanged();
    }

    List<Power.Reserve> measuredSupply() { return measuredSupply(null); }

    List<Power.Reserve> measuredSupply(List<NetworkMeter.Parts> reports) {
        var result=new ArrayList<Power.Reserve>();
        for (var d:sources) result.add(d.power.reserve);
        if (bank.capacity>0) result.add(bank);
        if (linkedPower()) result.addAll(Interworld.power(this,reports));
        return result;
    }

    private long localEnergy() {
        long sum=bank.energy;
        for (var d:sources) sum+=d.power.getAmount();
        return sum;
    }

    long energy() {
        if (!linkedPower()) return localEnergy();
        synchronized (Interworld.class) {
            long total=localEnergy();
            for (var s:Interworld.power(this)) total+=s.available();
            return total;
        }
    }

    boolean pay(long cost) { return pay(cost,null); }

    boolean pay(long cost,Power.Ticket debits) {
        return (current() || supplied()) && cost>=0 && (cost==0 || draw(cost,false,false,debits)==cost);
    }

    void watch(PowerWatch watch) { owner.powerWatches.add(watch); }
    GridTask.Queue tasks() { return owner.tasks; }

    private void powerChanged() {
        if (!owner.powerWatches.isEmpty()) for (var watch:owner.powerWatches) watch.changed(this);
    }

    long deposit(long amount,boolean simulate) { return deposit(amount,simulate,null); }

    // The inlet has already offered this power to its own buffer. In a
    // preview that buffer is still empty, so skip it on the second pass.
    long deposit(long amount,boolean simulate,Power inlet) {
        int touched=0;
        long left=amount;
        synchronized (Interworld.class) {
            for (var d:inputs) {
                if (left==0) break;
                if (d.power!=inlet) left-=d.power.reserve.deposit(left,simulate,false);
                touched++;
            }
            if (left>0) left-=bank.deposit(left,simulate,false);
            if (left>0 && linkedPower()) for (var s:Interworld.power(this)) {
                left-=s.deposit(left,simulate,true);
                if (left==0) break;
            }
        }
        if (!simulate && left<amount) {
            powerChanged();
            bank.persist(bankNodes);
            for (int i=0;i<touched;i++) inputs.get(i).powerChanged();
        }
        return amount-left;
    }

    long draw(long cost,boolean simulate,boolean partial,Power.Ticket debits) {
        long withdrawn;
        int touched=0;
        synchronized (Interworld.class) {
            long available=localEnergy();
            List<Power.Reserve> peers=List.of();
            if (available<cost && linkedPower()) {
                peers=Interworld.power(this);
                for (var s:peers) available+=s.available();
            }
            if (available<cost && !partial) {
                // Internal jobs need an exact payment. A creative source can
                // generate a full pulse even for a transfer larger than its
                // buffer. Other mods' extraction calls still obey stored power.
                for (var d:sources) if (d.power.reserve.creative) {
                    if (!simulate) d.power.reserve.generate(cost,debits);
                    return cost;
                }
                for (var source:peers) if (source.creative) {
                    if (!simulate) source.generate(cost,debits);
                    return cost;
                }
                return 0;
            }
            withdrawn=Math.min(cost,available);
            if (simulate || withdrawn==0) return withdrawn;
            cost=withdrawn;
            for (var d:sources) {
                if (cost==0) break;
                cost-=d.power.reserve.take(cost,debits,false);
                touched++;
            }
            if (cost>0) cost-=bank.take(cost,debits,false);
            for (var s:peers) {
                if (cost==0) break;
                cost-=s.take(cost,debits,true);
            }
        }
        // Never touch ECS or fire a listener while holding the inter-world lock.
        powerChanged();
        bank.persist(bankNodes);
        for (int i=0;i<touched;i++) sources.get(i).powerChanged();
        return withdrawn;
    }

    String status(Device d) { return status(d,null); }

    String status(Device d,EnergyDisplay meter) {
        if (!fault.isEmpty()) return d.online() ? "Powered   /   "+fault : fault;
        if (d.processor!=null && !d.processor.formed()) return d.processor.error();
        if (!(d.processor==null ? d : d.processor.owner()).channel) return "No free channel";
        if (d.localRun && current()) return "Local power   /   "+d.power.getAmount()+" E   /   Grid offline";
        if (!live()) return "Offline   /   Supply power";
        String stored=meter==null ? energy()+" E" : meter.stored(energy());
        int limit=routing.limit(d.width());
        String channels=d.controller() ? d.used+" routed" : routing.factor==0 ? d.used+" channels, unlimited"
            : d.terminalTap() && d.used>limit ? "1 local + "+(d.used-1)+" routed" : d.used+" of "+limit+" channels";
        return (nodes.size()==1 ? "1 block" : nodes.size()+" blocks")+"   /   "+stored+"   /   "+channels;
    }

    int lamps(Device d) { return routing.lamps(d.width(),d.channelLoad()); }
    int lamps(Device d,int load) { return routing.lamps(d.width(),load); }

    private static boolean battery(Device d) {
        return d.kind.equals("Energy_Cell") || d.kind.equals("Dense_Energy_Cell");
    }

    // Only the electrical supply is shared. Channel routing and inventories remain local.
    void share(Grid other) {
        sources.addAll(other.sources);
        other.sources = sources;
    }

    void prepare(List<Grid> members) {
        Long generator=sources.stream().filter(d->d.kind.equals("Resonance_Generator"))
            .map(d->d.pos).min(Long::compare).orElse(null);
        var contacts=members.stream().filter(g->!g.links.isEmpty()).toList();
        var supplyKey=new Interworld.Circuit(world.getName(),generator,contacts.size()>1);
        // A fibre shares energy but keeps grids independent. Deposit into
        // cells before machine buffers, preferring the largest connected bank.
        // Spend working buffers before drawing down the reserve.
        var capacities=new java.util.HashMap<Grid,Long>();
        for (var d:sources) {
            d.power.reserve.creative=d.kind.equals("Creative_Energy_Cell");
            capacities.merge(d.grid,d.power.getCapacity(),Long::sum);
        }
        var byBank=java.util.Comparator.comparingLong((Device d)->capacities.get(d.grid)).reversed();
        var batteries=java.util.Comparator.comparing(Grid::battery);
        sources.sort(batteries.thenComparing(byBank));
        // Creative sources refill themselves. Never spend a player's crank
        // turn replacing the last step's free power.
        var charging=sources.stream().filter(d->!d.kind.equals("Creative_Energy_Cell"))
            .sorted(batteries.reversed()).toList();
        var connected=members.stream().flatMap(g->g.nodes.stream()).filter(d->!d.standalone()).toList();
        NodeBank buffer=null;
        // Even local banks record incoming and spent energy. Preserve
        // those counters only when every share still belongs to this bank.
        for (var member:members) {
            if (member.bank!=null && member.bank.matches(connected)) {
                buffer=member.bank;
                break;
            }
        }
        for (var member:members) {
            member.bankNodes=connected;
            member.bank=buffer;
            member.circuit=supplyKey;
            member.powerLinks=contacts;
            member.inputs=charging;
        }
        while (firstCell < sources.size() && !battery(sources.get(firstCell))) firstCell++;
    }

    // Close obsolete peer publications before reassigning any node shares.
    boolean retainedSupply(List<Power.Reserve> published) {
        return bank!=null && reserves().equals(published);
    }

    void attachBank() {
        if (bank!=null) return;
        bank=new NodeBank(bankNodes);
        for (var d:bankNodes) d.grid.bank=bank;
    }

    private Device activeGenerator;

    double generationCapacity(Device d) {
        if (d.kind.equals("Vibration_Chamber")) return ChamberBurn.ceiling(d)/200.0;
        return d==activeGenerator ? LatticeSettings.resonance()/50.0 : 0;
    }

    void generate() {
        bank.persist(bankNodes);
        boolean elected=circuit.generator()!=null && (powerLinks.isEmpty() || Interworld.elected(circuit));
        for (Device d : sources) {
            if (d.host!=null && d.power.reserve.refresh()) d.powerChanged();
            if (d.kind.equals("Resonance_Generator")) {
                boolean running=elected && d.pos==circuit.generator() && LatticeSettings.resonance()>0;
                ChamberBurn.display(d,running);
                if (running || d.grid.activeGenerator==d) d.grid.activeGenerator=running ? d : null;
                if (running) {
                    long total=4L*LatticeSettings.resonance()+d.residue;
                    long moved=d.power.offer(d,total/1000,false);
                    int remainder=(int)(total%1000);
                    boolean changed=moved>0 || remainder!=d.residue;
                    d.residue=remainder;
                    if (changed) d.changed();
                    d.status=moved==0 && total>=1000 ? "Full" : "Generating "+(5*moved)+" E/s";
                } else d.status="Standby";
            } else Machines.generate(d);
        }
    }

    void storeSurplus() {
        if (retired || owner.revision != revision) return;
        int target = firstCell;
        for (int i = 0; i < firstCell && target < sources.size(); i++) {
            Device input = sources.get(i);
            if (input.kind.equals("Creative_Energy_Cell")) continue;
            while (input.power.getAmount() > 0 && target < sources.size()) {
                Device cell = sources.get(target);
                long n = Power.move(input.power,cell.power);
                if (n > 0) {
                    input.changed();
                    cell.changed();
                }
                if (n==0 || cell.power.getAmount() >= cell.power.getCapacity()) target++;
            }
        }
    }

    boolean energized() { return powered || localEnergy()>0; }

    private static int rackCost(Device rack) {
        var addon=LatticeAddons.member(rack.kind);
        return (addon!=null ? addon.idle() : rack.chest() ? 4 : 8)+rack.cells().upkeep();
    }

    /** Configured standby rate in E/s. The network meter also accounts
     * for routing and active work across the grid. */
    double idleRate(Device d) {
        double step;
        if (d.rack()) step=d.channel ? rackCost(d) : 0;
        else if (d.tunnel()) step=Tunnels.idle(d);
        else if (d.anchor()) step=anchorArea.step();
        else if (d.kind.equals("Wireless_Access_Point")) step=LatticeSettings.broadcast(Handheld.boosters(d));
        else step=nodes.getFirst().fibre() || nodes.getFirst().standalone() ? 0 : standby(d);
        return step*5*LatticeSettings.usage().multiplier();
    }

    void updatePower() {
        if (!links.isEmpty()) route(Interworld.plan(this));
        else if (routing!=plan.mode()) route(plan);
        if (lastAllocation!=segment.allocated()) {
            var before=Milestone.forChannels(lastAllocation);
            lastAllocation=segment.allocated();
            var after=Milestone.forChannels(lastAllocation);
            if (after!=null && after!=before) LatticeProgress.channels(this,after);
        }
        // One E per 128 channel-hops per 20 Hz game tick. Each power step
        // covers four ticks. Carry the fraction so short cables also cost power.
        long hops=channelHops+fraction;
        long cost=hops/32;
        if (anchorArea!=null) cost+=anchorArea.step()*anchors.size();
        for (var d:racks) if (d.channel) cost+=rackCost(d);
        // A Memory Card can retune an endpoint without rebuilding the route.
        // Bill the active medium, including an idle or channel-starved socket.
        for (var d:tunnels) cost+=Tunnels.idle(d);
        // Every powered transmitter draws its configured idle cost, even if it is
        // still waiting for a route. Round once with the other grid charges.
        double idleLoad=demand;
        for (var d:radios) idleLoad+=LatticeSettings.broadcast(Handheld.boosters(d));
        boolean previous=powered;
        var bill=LatticeSettings.usage().bill(cost+(long)idleLoad,usageCredit,idleLoad-(long)idleLoad);
        // Too many devices on an ad hoc grid stops its data routes. It can
        // still pay for standby, without authorizing any job on a failed route.
        powered = attached()
            && (cost == 0 && idleLoad == 0 ? nodes.getFirst().standalone() || energy() > 0
                : bill.amount()==0 || draw(bill.amount(),false,false,null)==bill.amount());
        for (var d:consumers) {
            // Losing network power may leave individual machines running.
            // Only a Cell Chest's own cartridge is accessible in this state.
            d.localRun=false;
            if (!powered && attached() && d.channel && d.kind.equals("Growth_Accelerator")) {
                // The entire local pulse is debited on its configured interval.
                d.localRun=d.power.getAmount()>=Power.operatingCost(PrismGrowth.ENERGY_PER_TICK);
            } else if (!powered && attached() && d.channel && d.power.getAmount()>0) {
                int localCost=d.chest() ? rackCost(d) : d.kind.equals("Charger") ? 0 : d.takesChannel() ? 2 : 1;
                var idle=LatticeSettings.usage().bill(localCost,d.localCredit);
                synchronized (Interworld.class) {
                    if (d.power.reserve.available()>=idle.amount()) {
                        d.power.reserve.take(idle.amount(),null,true);
                        d.localCredit=idle.credit();
                        d.localRun=true;
                    }
                }
            }
            if (d.power.reserve.refresh() && d.attached()) d.powerChanged();
        }
        if (previous!=powered) LatticeTrace.power(this,powered);
        if (previous && !powered && !links.isEmpty()) Interworld.close(this);
        if (powered) {
            fraction=(int)(hops%32);
            usageCredit=bill.credit();
        }
    }

    private boolean restocking;

    void alertInterfaces() {
        if (!restocking && live()) owner.bufferAlerts.add(this);
    }

    private long nextRefill, checkedStock;

    void tickInterfaces() {
        if (!live()) return;
        if (stockRevision!=checkedStock || owner.stockClock>=nextRefill) restockInterfaces();
        else if (nextRefill!=Long.MAX_VALUE) owner.bufferAlerts.add(this);
    }

    void restockInterfaces() {
        if (interfaces.isEmpty()) return;
        restocking=true;
        try {
            interfaces.sort(java.util.Comparator.comparingInt((Device d)->d.priority).reversed());
            // A pending request keeps its grid on the transfer clock. A full
            // buffer sleeps until its own contents or request changes.
            nextRefill=Long.MAX_VALUE;
            for (var d:interfaces) if (d.stocking!=null)
                nextRefill=Math.min(nextRefill,d.stocking.poll(d,owner.stockClock));
            checkedStock=stockRevision;
            if (nextRefill!=Long.MAX_VALUE && live()) owner.bufferAlerts.add(this);
        } finally {
            restocking=false;
        }
    }

    void step() {
        for (Device d:buses) {
            if (d.mode==3) d.pulse=MachineSignals.take(d);
            if (d.builder!=null && d.storageBus() && d.examined!=d.face) {
                d.examined=d.face;
                LatticeProgress.inspectBus(world,d);
            }
        }
        for (Device d:nodes) if (d.provider()) ProviderRules.observe(d);
        if (orders!=null) orders.receive(this);
        Tunnels.route(this);
        if (!pylons.isEmpty()) SpatialField.display(this);
        for (var d:radios) {
            String state=d.online() ? "Broadcast" : supplied() ? "Waiting" : Blocks.DEFAULT_STATE;
            Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),state);
        }
        restockInterfaces();
        for (Device d : nodes) {
            if (d.controller()) {
                String state=!fault.isEmpty() ? "Conflict" : d.online() ? "Running"
                    : com.hytaleinfinite.api.world.Blocks.DEFAULT_STATE;
                com.hytaleinfinite.api.world.Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),state);
            }
            if (d.chest()) Paint.displayChest(world,d);
            if (d.host==null && d.panel()) {
                com.hytaleinfinite.api.world.Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
                    d.online() ? "Lit"+d.selected : com.hytaleinfinite.api.world.Blocks.DEFAULT_STATE);
            }
            if (d.host==null && d.tunnel()) {
                Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),Tunnels.state(d));
            }
            if (d.online()) {
                Machines.run(d);
                if (d.online()) LatticeAddons.step(d);
            }
            else d.emission = 0;
            if (d.io()) Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),CellIO.display(d));
            else if (d.assembler()) Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),Assembler.display(d));
            else if (d.kind.equals("Growth_Accelerator")) PrismGrowth.display(d);
            else if (d.kind.equals("Charger")) Machines.chargerDisplay(d);
            else if (d.kind.equals("Crank")) Machines.crankDisplay(d);
            else if (d.host==null && d.emitter()) Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
                d.signal()>0 ? "Active" : Blocks.DEFAULT_STATE);
        }
        publishReceipts();
    }

    void publishReceipts() {
        // A machine receipt or importer can finish a job inside a port
        // transfer. Publish the products after the callback unwinds, in the
        // same step as completion, including ordinary storage deliveries.
        for (var cpu:processors)
            if (cpu.pending==0 && cpu.reserved!=null && cpu.reserved.justReceived) JobInventory.release(cpu);
    }
}
