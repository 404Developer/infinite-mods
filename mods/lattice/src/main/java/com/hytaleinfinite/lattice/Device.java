package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Persistent block state. Routes, electrical status and the resolved ports live only
 * as long as the loaded component. No global inventory or cross-world position keys. */
public final class Device implements Component<ChunkStore>, ItemPorts, FluidPorts {
    static ComponentType<ChunkStore, Device> type;
    static final BuilderCodec<Device> CODEC = BuilderCodec.builder(Device.class, Device::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (d,v) -> d.kind = v, d -> d.kind).add()
        .append(new KeyedCodec<>("Builder",Codec.UUID_STRING),(d,v)->d.builder=v,d->d.builder).add()
        .append(StockLayout.KEY,(d,v)->d.stockLayout=StockLayout.read(v),d->StockLayout.data(d.stockLayout)).add()
        .append(new KeyedCodec<>("EncodingDraft",EncodingDraft.CODEC),(d,v)->d.encoding=v,d->d.encoding).add()
        .append(new KeyedCodec<>("FeedMicros",Codec.INTEGER),(d,v)->d.feedMicros=Math.clamp(v,0,999999),d->d.feedMicros).add()
        .append(new KeyedCodec<>("LocalCharge",Codec.INTEGER),(d,v)->d.local.load(v),d->d.local.saved()).add()
        .append(new KeyedCodec<>("Research",Research.CODEC),(d,v)->d.research=v,d->d.research).add()
        .append(new KeyedCodec<>("AwaitPulse",Codec.BOOLEAN),(d,v)->d.waitPulse=v,d->d.waitPulse || d.offer!=null && d.offer.locked()).add()
        .append(new KeyedCodec<>("LastDispatch",Codec.UUID_STRING),(d,v)->d.lastDispatch=v,d->d.lastDispatch).add()
        .append(new KeyedCodec<>("LinkedTarget",Codec.LONG),(d,v)->d.linkedTarget=v,d->d.linkedTarget).add()
        .append(new KeyedCodec<>("LinkedClaim",Codec.UUID_STRING),(d,v)->d.linkedClaim=v,d->d.linkedClaim).add()
        .append(new KeyedCodec<>("SettledClaims",new com.hypixel.hytale.codec.codecs.array.ArrayCodec<>(Codec.UUID_STRING,java.util.UUID[]::new)),
            (d,v)->d.settled=SettledClaims.history(List.of(v)),d->d.settled.isEmpty() ? null : d.settled.toArray(java.util.UUID[]::new)).add()
        .append(new KeyedCodec<>("Dispatches",DispatchRecord.CODEC),(d,v)->d.dispatched=List.of(v),
            d->d.dispatched.isEmpty() ? null : d.dispatched.toArray(DispatchRecord[]::new)).add()
        .append(new KeyedCodec<>("LinkedDue",JobInventory.CODEC),(d,v)->d.linkedDue=v,d->d.linkedDue).add()
        .append(new KeyedCodec<>("AwaitProduct",ItemStack.CODEC),(d,v)->d.waitProduct=v,d->d.waitProduct).add()
        .append(new KeyedCodec<>("NextFace",Codec.INTEGER),(d,v)->d.cursor=Math.clamp(v,0,5),d->d.provider() ? d.cursor : 0).add()
        .append(new KeyedCodec<>("AssemblyReceipt",Codec.STRING),(d,v)->d.assemblyReceipt=v,d->d.assemblyReceipt.isEmpty() ? null : d.assemblyReceipt).add()
        .append(new KeyedCodec<>("ReceiptPort",Codec.STRING),(d,v)->d.receiptPort=v,d->d.receiptPort).add()
        .append(new KeyedCodec<>("LinkedProcess",QuantumProcess.CODEC),(d,v)->d.transit=v,
            d->d.transit==null ? null : d.transit.snapshot()).add()
        .append(new KeyedCodec<>("SharedWork",SharedWork.CODEC),(d,v)->d.sharedWork=v,d->d.sharedWork).add()
        .append(new KeyedCodec<>("ProviderCargo",ProviderCargo.LIST),(d,v)->{ for (var part:v) if (part.shipment()) d.cargo.add(part); },
            d->d.cargo.isEmpty() ? null : d.cargo.toArray(ProviderCargo[]::new)).add()
        .append(new KeyedCodec<>("AssemblyDelivery",AssemblyDelivery.CODEC),(d,v)->d.assembly=v,d->d.assembly).add()
        .append(new KeyedCodec<>("Schedule",JobProgress.CODEC),(d,v)->d.schedule=v,d->d.pending>0 ? d.schedule : null).add()
        .append(new KeyedCodec<>("Expected",JobInventory.CODEC),(d,v)->d.expected=v,d->d.expected).add()
        .append(new KeyedCodec<>("OrderNotice",JobNotice.CODEC),(d,v)->d.notice=v,d->d.notice).add()
        .append(new KeyedCodec<>("Reserved",JobInventory.CODEC),(d,v)->d.reserved=v,d->d.reserved).add()
        .append(new KeyedCodec<>("Stocking",Stocking.CODEC),(d,v)->d.stocking=v,d->d.stocking).add()
        .append(new KeyedCodec<>("Parts",Codec.BSON_DOCUMENT),CableBus::load,CableBus::save).add()
        .append(new KeyedCodec<>("PatternViews",SimpleItemContainer.CODEC),(d,v)->d.patternViews=v,d->d.patternViews).add()
        .append(new KeyedCodec<>("CraftGrid",SimpleItemContainer.CODEC),(d,v)->d.tray=v,d->d.tray).add()
        .append(new KeyedCodec<>("Bays", SimpleItemContainer.CODEC), (d,v) -> d.bays = v, Device::saveBays).add()
        .append(new KeyedCodec<>("Result", SimpleItemContainer.CODEC), (d,v) -> d.result = v, d -> d.result).add()
        .append(new KeyedCodec<>("Card", SimpleItemContainer.CODEC), (d,v) -> {
            d.card=v;
            // Older worlds did not save an overflow policy. Leave a previously
            // installed card paused until its owner opts in or fits it again.
            if (d.storageBus() && d.has("Void")) d.voidOverflow=null;
        }, d -> d.card).add()
        .append(new KeyedCodec<>("VoidOverflow",Codec.BOOLEAN),(d,v)->d.voidOverflow=v,
            d->d.storageBus() && d.has("Void") ? d.voidOverflow : null).add()
        .append(new KeyedCodec<>("Eject",Codec.BOOLEAN),(d,v)->d.eject=v,d->d.eject).add()
        .append(new KeyedCodec<>("WatchIncoming",Codec.BOOLEAN),(d,v)->d.watchIncoming=v,
            d->d.watchIncoming ? true : null).add()
        .append(new KeyedCodec<>("AdaptiveTransfers",Codec.BOOLEAN),(d,v)->d.adaptive=v,
            d->TransferBus.mixed(d) ? d.adaptive : null).add()
        .append(new KeyedCodec<>("ChargerFraction",Codec.INTEGER),(d,v)->d.chargerFraction=Math.clamp(v,0,999_999),
            d->d.chargerFraction==0 ? null : d.chargerFraction).add()
        .append(new KeyedCodec<>("TransferCredit",Codec.INTEGER),(d,v)->d.transferCredit=Math.clamp(v,0,999_999),
            d->d.transferCredit==0 ? null : d.transferCredit).add()
        .append(new KeyedCodec<>("TransferLimit",Codec.INTEGER),(d,v)->d.transferLimit=Math.clamp(v,0,32000),d->d.transferLimit).add()
        .append(new KeyedCodec<>("Durability",Codec.INTEGER),(d,v)->d.durability=Math.clamp(v,0,99),d->d.durability).add()
        .append(new KeyedCodec<>("NextSample",Codec.INTEGER),(d,v)->d.selected=Math.clamp(v,0,62),d->TransferBus.exporter(d) ? d.selected : 0).add()
        .append(new KeyedCodec<>("Access",Codec.INTEGER),(d,v)->d.access=Math.clamp(v,0,2),d->d.access).add()
        .append(new KeyedCodec<>("Unfiltered",Codec.BOOLEAN),(d,v)->d.unfiltered=v,d->d.unfiltered).add()
        .append(new KeyedCodec<>("ShowAllStock",Codec.BOOLEAN),(d,v)->d.showAllStock=v,d->d.showAllStock).add()
        .append(new KeyedCodec<>("SidedCells",Codec.BOOLEAN),(d,v)->d.sidedCells=v,d->d.sidedCells).add()
        .append(new KeyedCodec<>("SeparateCell",Codec.BOOLEAN),(d,v)->d.separateCell=v,d->d.separateCell ? true : null).add()
        .append(new KeyedCodec<>("TransferWhenFull",Codec.BOOLEAN),(d,v)->d.transferWhenFull=v,d->d.transferWhenFull).add()
        .append(new KeyedCodec<>("PendingPulses",Codec.INTEGER),(d,v)->d.pendingPulses=Math.clamp(v,0,MachineSignals.MAX),d->d.pendingPulses==0 ? null : d.pendingPulses).add()
        .append(new KeyedCodec<>("SignalHigh",Codec.BOOLEAN),(d,v)->d.signalWasHigh=v,d->d.offer!=null && d.offer.locked() ? d.offer.high : d.signalWasHigh).add()
        .append(new KeyedCodec<>("Samples",CellRules.SAMPLES),(d,v)->d.extra.addAll(List.of(v)),d->d.extra.toArray(ItemStack[]::new)).add()
        .append(new KeyedCodec<>("Filter", ItemStack.CODEC), (d,v) -> d.filter = v, d -> d.filter).add()
        .append(new KeyedCodec<>("TunnelFraction",Codec.INTEGER),
            (d,v)->d.tunnelFraction=Math.clamp(v,0,Tunnels.UNIT-1),d->d.tunnelFraction==0 ? null : d.tunnelFraction).add()
        .append(new KeyedCodec<>("Tuning",Codec.STRING),(d,v)->d.tuning=LatticeAddons.medium(v) ? v : "",d->d.tuning).add()
        .append(new KeyedCodec<>("Face", Codec.INTEGER), (d,v) -> d.face = Direction.ALL[Math.clamp(v,0,5)], d -> d.face.ordinal()).add()
        .append(new KeyedCodec<>("ChannelOverride", Codec.STRING),
            (d,v)->d.channelOverride=ChannelMode.valueOf(v.strip().toUpperCase(java.util.Locale.ROOT)),
            d->d.channelOverride==null ? null : d.channelOverride.label()).add()
        .append(new KeyedCodec<>("Priority", Codec.INTEGER), (d,v) -> d.priority = v, d -> d.priority).add()
        .append(new KeyedCodec<>("Threshold",Codec.LONG),(d,v)->d.largeThreshold=v>Integer.MAX_VALUE ? v : 0,
            d->d.largeThreshold==0 ? null : d.largeThreshold).add()
        .append(new KeyedCodec<>("Setting", Codec.INTEGER), (d,v) -> d.setting = Math.max(0,v), d -> d.setting).add()
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (d,v) -> d.mode = Math.clamp(v,0,d.bus() ? 3 : 2), d -> d.mode).add()
        .append(new KeyedCodec<>("Address", Codec.STRING), (d,v) -> d.address = v, d -> d.address).add()
        .append(new KeyedCodec<>("Process", Codec.STRING), (d,v) -> d.process = v, d -> d.process).add()
        .append(new KeyedCodec<>("Job", Codec.STRING), (d,v) -> d.job = v, d -> d.job).add()
        .append(new KeyedCodec<>("JobSuspended",Codec.BOOLEAN),(d,v)->d.suspended=v,
            d->d.pending>0 && d.suspended ? Boolean.TRUE : null).add()
        .append(new KeyedCodec<>("Pending", Codec.INTEGER), (d,v) -> d.pending = Math.max(0,v), d -> d.pending).add()
        .append(new KeyedCodec<>("Destination", Codec.LONG), (d,v) -> d.destination = v, d -> d.destination).add()
        .append(new KeyedCodec<>("DispatchTargets", Codec.LONG_ARRAY), (d,v) -> {
            if (v.length>4096) throw new IllegalArgumentException("Too many processing batches");
            d.dispatchTargets=v.length>1 ? v : null;
        }, d -> d.dispatchTargets).add()
        .append(new KeyedCodec<>("ChamberBurn",ChamberBurn.CODEC),(d,v)->d.burn=v,d->d.burn).add()
        .append(new KeyedCodec<>("ResonanceFraction",Codec.INTEGER),(d,v)->d.residue=Math.clamp(v,0,999),
            d->d.residue==0 ? null : d.residue).add()
        .append(new KeyedCodec<>("PressStroke",Codec.INTEGER),(d,v)->d.stroke=Math.clamp(v,0,16),d->d.stroke==0 ? null : d.stroke).add()
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (d,v) -> d.progress = Math.max(0,v), d -> d.progress).add()
        .build();

    String kind = "";
    java.util.UUID builder;
    private String tuning="";
    int stroke;
    // Transient feedback. Restarting never replays a completed strike.
    long nextMotorSound;
    boolean pressNeedsPower;
    InscriberCycle.Selection selection;
    int tunnelFraction;
    private long registration;
    private int registeredFrequency;
    private String registeredMedium;
    private static final java.util.concurrent.atomic.AtomicLong REGISTRATIONS=new java.util.concurrent.atomic.AtomicLong();

    // Use one clock for all worlds. Moving an endpoint to a different group
    // registers it again. Power, traffic and light changes leave its turn alone.
    long inputOrder() {
        if (mode!=0 || setting==0) return registration=0;
        if (registration==0 || registeredFrequency!=setting || !medium().equals(registeredMedium)) {
            registeredMedium=medium();
            registeredFrequency=setting;
            registration=REGISTRATIONS.incrementAndGet();
        }
        return registration;
    }
    ChamberBurn burn;
    int residue;
    EmitterPattern order;
    com.hypixel.hytale.server.core.universe.PlayerRef labRun;
    boolean lab() { return kind.startsWith("Lab_"); }
    boolean swapPending;
    private SimpleItemContainer bays, result, card, tray, patternViews;
    Research research;
    EncodingDraft encoding;
    StockLayout stockLayout;
    public boolean researcherPresent() { return Researcher.present(this); }
    public String invite() { return Researcher.toggle(this); }
    JobInventory reserved,expected;
    JobProgress schedule;
    final List<ProviderCargo> cargo=new ArrayList<>();
    AssemblyDelivery assembly;
    SharedWork sharedWork;
    JobNotice notice;
    QuantumProcess transit;
    String receiptPort="",assemblyReceipt="";
    QuantumWorkshop.Offer offer;
    boolean waitPulse;
    ItemStack waitProduct;
    java.util.UUID lastDispatch,linkedClaim;
    // Transient scheduling history, bounded by the provider's pattern slots.
    java.util.Map<String,ProviderTurns.Ticket> turns;
    long linkedTarget;
    List<DispatchRecord> dispatched=List.of();
    java.util.Set<java.util.UUID> settled=java.util.Set.of();
    Object linkedSession; // Recheck the outstanding receipt once when either side reloads.
    JobInventory linkedDue; // Strict remote output counts only. Actual returns live in stocking.
    boolean occupied() { return pending>0 || reserved!=null || assembly!=null; }
    public int awaiting(ItemStack key) {
        var cpu=processor!=null && processor.formed() ? processor.owner() : this;
        return cpu.expected==null ? 0 : cpu.expected.count(key);
    }
    public int reserved(ItemStack key) {
        var cpu=processor!=null && processor.formed() ? processor.owner() : this;
        return cpu.reserved==null ? 0 : cpu.reserved.count(key);
    }
    Stocking stocking;
    boolean returning,dispatching;
    public int returnSlotsUsed() { return provider() ? ProviderReturns.occupied(this) : 0; }
    long inventoryRevision;
    Stocking stock() { if (stocking==null) stocking=new Stocking(); return stocking; }
    boolean interfaceUnit() { return kind.equals("Interface"); }
    // A physical port keeps its own nine slots when grid power or a channel
    // is unavailable. A retired route must never turn into a new destination.
    boolean offlineBuffer() { return grid!=null && grid.current() && !online(); }
    // 0 shares the grid while idle (legacy), 1 holds stock locally and
    // 2 exposes nine serviced slots to pipes even with no requests.
    boolean localInterface() { return interfaceUnit() && mode==1; }
    boolean buffered() { return mode==2 || !sharesStorage(); }
    boolean sharesStorage() { return mode!=1 && (stocking==null || !stocking.active()) && !offlineBuffer(); }
    boolean attached() {
        if (grid==null) return false;
        var live=Device.at(grid.world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
        return host==null ? this==live : host==live && host.part(face)==this;
    }
    /** An indexed automation view never forwards an empty buffer to the whole network. */
    public ItemPort stockSlot(int index) {
        return interfaceUnit() && index>=0 && index<Stocking.SLOTS ? new Stocking.Items(this,index) : null;
    }
    /** Detached nine-slot item and fluid request configuration, excluding physical stock. */
    public ResourceSlots stockTargets() {
        return interfaceUnit() ? stock().targets() : null;
    }
    public boolean applyStockTargets(ResourceSlots targets) {
        if (!interfaceUnit() || grid==null || !grid.world.isInThread() || !attached() || !stock().configure(targets))
            return false;
        changed();
        return true;
    }
    public boolean requestStock(int index,ItemStack sample,boolean fluid,int count) {
        if (!interfaceUnit() || !stock().request(index,sample,fluid,count)) return false;
        changed();
        return true;
    }
    ItemStack filter;
    final List<ItemStack> extra=new ArrayList<>();
    boolean signalWasHigh, pulse, eject, watchIncoming;
    boolean pulsePrimed; // Only valid for this loaded bus and the current Pulse selection.
    GridTask pulseWake,crankMotion;
    boolean nextTurn;
    int pendingPulses;
    CreativeFill creativeFill;
    boolean inscriber() { return kind.equals("Inscriber"); }
    public void watchIncoming(boolean active) {
        if (!kind.equals("Level_Emitter") || watchIncoming==active) return;
        watchIncoming=active;
        changed();
    }
    public void eject(boolean active) { eject=active; changed(); }
    int selected,transferLimit,durability;
    // Existing saves omit AdaptiveTransfers and keep the original rapid cycle.
    boolean adaptive;
    int transferPeriod,transferDelay,transferCredit,ioFlash;
    int skyTicks;
    long planeRevision=-1;
    Planes.Obstruction obstruction;
    // Short-lived model feedback. Neither field represents stored work.
    int assemblyFlash;
    boolean assemblyBlocked;
    long measured,measuredRevision=-1;
    // Keep the ordinary Setting encoding for frequencies, percentages and
    // legacy emitters. Only a larger comparator target needs a second field.
    long largeThreshold;
    public long threshold() { return emitter() && largeThreshold!=0 ? largeThreshold : setting; }
    void setThreshold(long value) {
        largeThreshold=emitter() && value>Integer.MAX_VALUE ? value : 0;
        setting=Math.clamp(value,0,Integer.MAX_VALUE);
    }
    boolean measuredFluid;
    Direction face = Direction.DOWN;
    ChannelMode channelOverride;
    int priority, setting, mode, progress, pending, access;
    boolean unfiltered,showAllStock,sidedCells,transferWhenFull;
    private boolean separateCell;
    Direction isolatedFace;
    int socketMask=Power.ALL_FACES;
    boolean directionalPower() { return Power.directional(kind); }
    int sockets(World w) { return Power.sockets(kind,w,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos)); }
    boolean connects(Direction side) {
        return side!=isolatedFace && (socketMask&(1<<side.ordinal()))!=0;
    }
    String powerHint(BlockFrame frame) {
        if (inscriber()) return "Inscriber top   /   "+frame.top()+"   Front   /   "+frame.front();
        return kind.equals("Charger") ? "Charger front   /   "+frame.front()
            : "Power caps   /   "+frame.top()+" + "+frame.top().opposite();
    }

    // A target socket can exchange resources without connecting the two grids.
    // Null means every side can connect, even if the previous target is saved.
    Direction isolatedSide() {
        return host==null && (storageBus() || tunnel() || provider() && !ProviderRules.all(this)) ? face : null;
    }
    public int priority() { return priority; }
    public void priority(int value) { priority=value; changed(); }
    public void access(int mode,boolean freeOutput) {
        access=Math.clamp(mode,0,2);
        unfiltered=freeOutput;
        changed();
    }
    boolean suspended;
    public boolean jobSuspended() {
        var cpu=processor!=null && processor.formed() ? processor.owner() : this;
        return cpu.pending>0 && cpu.suspended;
    }
    Object runId=new Object();
    String job = "", address = "", process = "";

    Grid grid;
    CraftingCpu processor;
    Device host;
    Device[] parts;
    static Device facing(World world,int x,int y,int z,Direction side) {
        var host=Device.at(world,x,y,z);
        return host!=null && host.cable() && side!=null ? host.part(side) : host;
    }
    public Device part(Direction face) { return parts==null ? null : parts[face.ordinal()]; }
    Device line;
    Device bridge;
    Quantum.Signal bridgeSignal=Quantum.Signal.EMPTY;
    boolean corner, dirtyBeforeLoad, localPair, foreignConflict;
    int mounted;
    Direction examined;
    PortObservation observation;
    ItemStack socket;
    boolean chamber() { return kind.equals("Quantum_Link"); }
    boolean quantum() { return chamber() || kind.equals("Quantum_Ring"); }
    boolean panel() { return kind.endsWith("_Panel"); }
    boolean charge() { return kind.equals("Pulse_Charge"); }
    boolean validLine;
    int pylonSides;
    boolean pylon() { return kind.equals("Spatial_Pylon"); }
    boolean io() { return kind.equals("IO_Port"); }

    Direction topFace() {
        var rotation=Blocks.rotation(grid.world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
        return Direction.UP.toWorld(rotation);
    }
    boolean spatial() { return kind.equals("Spatial_IO_Port"); }
    boolean anchor() { return kind.equals("Spatial_Anchor"); }
    NetworkAnchors.Hold hold;
    Power power;
    int feedMicros;
    boolean localRun;
    int localCredit,chargerFraction;
    boolean ownSocket() {
        return power!=null && (chest() || directionalPower());
    }
    // A direct machine input never feeds another node. An operating payment
    // can combine local power and network power, with a single rollback.
    boolean operate(long amount) {
        if (!ownSocket() || power.getAmount()==0) return grid!=null && grid.pay(amount);
        var ticket=new Power.Ticket();
        boolean paid=operate(amount,ticket);
        ticket.settle(paid);
        return paid;
    }
    boolean operate(long amount,Power.Ticket ticket) {
        if (grid==null || !grid.current() || amount<0) return false;
        long local=0;
        if (ownSocket()) synchronized (Interworld.class) {
            local=power.reserve.take(amount,ticket,true);
        }
        return local==amount || grid.pay(amount-local,ticket);
    }
    long operatingEnergy() { return grid.energy()+(ownSocket() ? power.getAmount() : 0); }
    final NodeBank.Share local=new NodeBank.Share();
    long pos, destination;
    // One address per batch in a parallel delivery. A single destination
    // keeps its original representation for existing saves.
    long[] dispatchTargets;
    int inFlight() {
        return (dispatchTargets==null ? 1 : dispatchTargets.length)+(transit==null ? 0 : transit.additional());
    }
    boolean awaitingPort(String port) {
        return receiptPort.equals(port) || transit!=null && transit.waitingAt(port);
    }
    boolean usesMachine(long target) {
        if (progress<=0 || pending<=0) return false;
        if (transit==null ? destination==target : transit.uses(target)) return true;
        if (dispatchTargets!=null) for (var address:dispatchTargets) if (address==target) return true;
        return false;
    }
    int used, emission, cursor, assemblyStarts;
    boolean charging;
    // Ephemeral cadence. The paid fractional energy is stored separately.
    ItemStack chargerInput;
    Machines.ChargeSelection chargeSelection;
    ChargerCycle chargeCycle;
    long nextChargeClick;
    boolean chargerGear,chargerExternal;
    int growthGlow; // Transient. A loaded block resumes at its normal power state.
    boolean channel, closed, transmitting;
    // Destructive input is an operator choice for this live session only.
    Condenser.Discard discard=Condenser.Discard.OFF;
    Boolean voidOverflow=Boolean.TRUE;
    boolean voiding() { return storageBus() && has("Void") && Boolean.TRUE.equals(voidOverflow); }
    ItemStack observedCartridge;
    // Computed from live carriers. These keys must never survive a reload.
    List<String> trunkKeys=List.of();
    Tunnels.Lamp lamp=Tunnels.Lamp.IDLE;
    Tunnels.LightSample lightSample;
    String status = "";

    public static Device at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public String kind() { return kind; }
    /** Player who placed this block or fitted this part. Null for unbound automation. */
    public java.util.UUID builder() { return builder; }
    public boolean online() {
        if (grid==null || !(grid.supplied() || localRun && grid.attached())) return false;
        if (processor!=null) return processor.formed() && processor.owner().channel;
        return line==null ? channel : line.channel;
    }
    public int craftingMemory() { return processor!=null && processor.formed() ? processor.memory() : 0; }
    public int craftingThreads() { return processor!=null && processor.formed() ? processor.accelerators()+1 : 0; }
    public void requests(int policy) { if (processor!=null) processor.policy(policy); }
    /** For systems on this world thread that belong to this grid. External
     * generators and cables should connect to an input through EnergyLookup. */
    public EnergyStorage networkEnergy() { return new Power.Network(this); }

    /** Subscribe to renewed availability. Removal of this device closes the watch. */
    public PowerWatch watchPower(long supplyAt,long roomAt,java.util.function.Consumer<PowerWatch.Event> listener) {
        if (grid==null || !grid.world.isInThread() || !grid.current() || !attached())
            throw new IllegalStateException("Subscribe on the world thread of an attached network device");
        var watch=new PowerWatch(this,supplyAt,roomAt,listener);
        grid.watch(watch);
        return watch;
    }
    /** Controllers display the total routed through their faces. Their own
     * block and internal controller connections consume no channels. */
    public int channels() { return used; }
    public int channelLoad() { return controller() || grid!=null && grid.segment.overLimit() ? 0 : used; }
    public int channelsTo(Device neighbor) {
        if (neighbor==null || grid==null || neighbor.grid!=grid) return -1;
        return grid.segment.traffic(grid.nodes.indexOf(this),grid.nodes.indexOf(neighbor));
    }
    public String networkStatus() { return grid==null ? "Unassigned" : grid.status(this); }

    /** Observe this local component on its world thread, even if currently unpowered. */
    public NetworkView network() {
        return grid!=null && grid.world.isInThread() && grid.attached() && attached() ? grid.observe() : null;
    }
    RackLights.Panel panel;
    public String displayedCell(int bay) { return panel==null ? "" : panel.displayed(bay); }
    CableMeters.Display meter;
    int[] armLoads;
    int drawnArms;
    java.util.Map<String,String> lampPattern=java.util.Map.of();
    /** Load on a smart cable arm, or -1 if there is no such connection. */
    public int channelLoad(Direction side) { return armLoads==null ? -1 : armLoads[side.ordinal()]; }
    public int displayedChannels(Direction side) {
        return meter==null ? -1 : meter.displayed("Arm"+side.ordinal());
    }
    public int displayedFrequency() { return AddressLights.displayed(this); }
    public int displayedChannels() { return meter==null ? -1 : meter.displayed("Hub"); }
    Device signalSource;
    Tunnels.Level publishedSignal,remoteSignal;
    public int signal() {
        if (!online()) return 0;
        if (emitter()) refreshMeter();
        if (!medium().equals("Signal_Tunnel")) return emission;
        if (mode!=1 || setting==0) return 0;
        var sender=signalSource;
        if (sender!=null) return sender.grid==grid && sender.setting==setting && sender.mode==0
            && sender.online() && sender.medium().equals("Signal_Tunnel") ? Tunnels.input(sender) : 0;
        return remoteSignal!=null && remoteSignal.frequency==setting ? remoteSignal.value : 0;
    }
    public long fuelRemaining() {
        return !kind.equals("Vibration_Chamber") ? 0 : burn==null ? 100L*progress : burn.remaining(this);
    }
    public int burnOutput() { return burn==null ? 0 : burn.output(); }
    // A correction to the battery can come through its own socket, a shared
    // power cable or a linked grid. None of these is an inventory change.
    void refreshMeter() {
        if (grid==null) return;
        if (kind.equals("Energy_Emitter")) {
            if (grid.world.isInThread() && online()) Machines.measure(this);
        } else if (measuredRevision!=grid.stockRevision) grid.refreshMeters();
    }
    public String status() {
        if (display() || emitter()) refreshMeter();
        return provider() ? ProviderRules.status(this) : status;
    }
    public int pending() { return processor!=null && processor.formed() ? processor.owner().pending : pending; }

    boolean fibre() { return kind.equals("Power_Fibre"); }
    boolean condenser() { return kind.equals("Condenser"); }
    boolean standalone() { return lab() && !kind.equals("Lab_Node") || charge() || condenser() || kind.equals("Cell_Workbench") || kind.equals("Light_Detector"); }
    boolean display() { return conversion() || kind.equals("Storage_Monitor"); }
    boolean conversion() { return kind.equals("Conversion_Monitor"); }
    boolean cable() { return kind.endsWith("_Cable"); }
    boolean controller() { return kind.equals("Controller"); }
    boolean toggle() { return kind.endsWith("Toggle_Bus"); }
    boolean chest() { return kind.equals("Cell_Chest"); }
    boolean rack() { return kind.equals("Drive") || chest() || LatticeAddons.hasRole(kind,LatticeAddons.MachineRole.CELL_RACK); }
    // Local panel access and grid membership are independent. Keep the original
    // access policy so sharing the cartridge again also restores pipe permissions.
    boolean separateCell() { return separateCell && chest(); }
    void separateCell(boolean value) {
        if (!chest() || separateCell==value) return;
        if (value && grid!=null && !grid.links.isEmpty()) Interworld.close(grid);
        separateCell=value;
        changed();
    }
    boolean localCell() { return chest() && (mode!=0 || localRun || separateCell); }
    boolean inletOnly() { return chest() && !separateCell && mode==2; }
    String chestPolicy() { return separateCell() ? "Isolated cell" : inletOnly() ? "Cell inlet only" : localCell() ? "This cell only" : "Network storage"; }
    Storage storage() { return localCell() ? new Storage(grid,this) : grid.storage; }

    /** Start an optimistic transaction on mounted cells. Use on the owning world thread. */
    public CellTransaction beginCellTransaction() { return new CellTransaction(this); }

    /** Schedule add-on work independently of the grid's power and production cadence. */
    public GridTask schedule(int min,int max,boolean sleeping,GridTask.Handler handler) {
        return schedule(min,max,(int)(((long)min+max)/2),sleeping,handler);
    }

    public GridTask schedule(int min,int max,int initial,boolean sleeping,GridTask.Handler handler) {
        if (grid==null || !grid.world.isInThread() || !attached())
            throw new IllegalStateException("Schedule on the world thread of an attached device");
        return new GridTask(grid.tasks(),this,min,max,initial,sleeping,handler);
    }
    boolean assembler() { return kind.equals("Assembler"); }
    boolean provider() { return kind.equals("Pattern_Provider") || LatticeAddons.hasRole(kind,LatticeAddons.MachineRole.PATTERN_PROVIDER); }
    boolean fabricator() { return kind.equals("Charger") || kind.equals("Inscriber"); }
    boolean views() { return kind.equals("Terminal") || kind.equals("Crafting_Terminal"); }
    boolean terminal() { return kind.endsWith("Terminal") || kind.equals("Cell_Chest"); }
    boolean terminalTap() { return host==null && kind.endsWith("Terminal"); }
    boolean storageUnit() { return kind.startsWith("Crafting_Storage_"); }
    boolean cpuPart() { return storageUnit() || kind.equals("Crafting_Monitor") || kind.equals("Crafting_Accelerator")
            || kind.equals("Crafting_Unit"); }
    boolean cpu() { return processor!=null && processor.formed() && processor.owner()==this; }
    boolean formation() { return kind.equals("Formation_Plane"); }
    boolean plane() { return kind.endsWith("_Plane"); }
    boolean excavator() { return kind.equals("Annihilation_Plane"); }
    boolean bus() { return plane() || kind.endsWith("_Bus") && !toggle(); }
    boolean storageBus() { return kind.equals("Storage_Bus"); }
    public String medium() { return tuning.isEmpty() || !tunnel() ? kind : tuning; }
    public boolean tune(ItemStack sample) { return tune(Tuning.sample(sample)); }
    boolean tune(String value) {
        if (!tunnel() || value==null || !LatticeAddons.medium(value)) return false;
        if (value.equals(medium())) return true;
        boolean previous=trunk();
        tuning=value.equals(kind) ? "" : value;
        emission=0;
        transmitting=false;
        if (grid!=null && (previous || trunk())) Networks.changed(grid.world,pos);
        changed();
        return true;
    }
    boolean trunk() { return medium().equals("Network_Tunnel"); }
    boolean transferTunnel() {
        return switch (medium()) {
            case "Item_Tunnel","Fluid_Tunnel","Power_Tunnel" -> true;
            default -> false;
        };
    }
    boolean tunnel() { return kind.endsWith("_Tunnel"); }
    boolean emitter() { return kind.endsWith("_Emitter"); }
    boolean sampling() { return bus() || emitter() || kind.equals("Cell_Workbench") || kind.endsWith("_Monitor") && !kind.equals("Crafting_Monitor"); }
    boolean takesChannel() {
        var member=LatticeAddons.member(kind);
        if (member!=null) return member.channel();
        if (cpuPart()) return cpu();
        if (quantum() || panel() || emitter()) return false;
        if (pylon()) return line==null || line==this;
        return !kind.equals("Storage_Monitor") && !kind.equals("Network_Junction") && !cable() && !fibre() && !standalone() && !kind.equals("Resonance_Generator") && !controller() && !toggle() && !fabricator() && !kind.endsWith("Energy_Cell")
            && !kind.equals("Energy_Acceptor") && !kind.equals("Vibration_Chamber") && !kind.equals("Crank")
            && !kind.equals("Growth_Accelerator") && !kind.equals("Cell_Workbench") && !kind.equals("Assembler");
    }
    int width() { return controller() || kind.equals("Network_Junction") || kind.contains("Dense") || quantum() ? 32 : 8; }

    int fittings() {
        if (bays==null || !cable()) return 0;
        int mask=0;
        // Lower six bits block connections. Facades and anchor flags occupy separate lanes.
        var inventory=bays();
        for (short i=0;i<12;i++) {
            var item=inventory.getItemStack(i);
            if (!SurfaceDisplays.accessory(item)) continue;
            mask |= 1<<i;
            if (i<6 && item.getItemId().equals("Lattice_Cable_Anchor")) mask |= 1<<(i+12);
        }
        return mask;
    }

    /** Actual visible fitting and its caption on the specified cable face.
     * These look up the current world displays, including their colour states. */
    public String displayedFace(Direction side) {
        return !cable() || grid==null || side==null ? "" : SurfaceDisplays.face(grid.world,pos,side);
    }
    public String displayedCover(Direction side) {
        return !cable() || grid==null || side==null ? "" : SurfaceDisplays.appearance(grid.world,pos,6+side.ordinal());
    }
    public String displayedLabel(Direction side) {
        return !cable() || grid==null || side==null ? "" : SurfaceDisplays.reading(grid.world,pos,side);
    }

    public String monitorCaption() {
        return grid==null || !kind.endsWith("_Monitor") || host!=null ? "" : SurfaceDisplays.reading(grid.world,pos,null);
    }

    public int visibleParts() {
        return grid==null ? 0 : SurfaceDisplays.count(grid.world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
    }

    // The pattern encoder's blank bay is an independent one-slot inventory.
    // Filtering a terminal must never occupy or feed that bay.
    SimpleItemContainer viewCells() {
        if (views()) return bays();
        if (!kind.equals("Pattern_Terminal")) return null;
        if (patternViews==null) patternViews=new SimpleItemContainer((short)5);
        return patternViews;
    }

    int bayCount() {
        if (cable()) return 12;
        if (rack()) return chest() ? 1 : 10;
        if (provider()) return 9;
        return switch (kind) {
            case "Terminal", "Crafting_Terminal" -> 5;
            case "IO_Port" -> CellIO.SLOTS;
            case "Annihilation_Plane" -> 4;
            case "Inscriber" -> 3;
            case "Assembler", "Quantum_Link", "Spatial_IO_Port", "Condenser", "Wireless_Access_Point", "Cell_Workbench", "Charger", "Pattern_Terminal", "Vibration_Chamber" -> 1;
            default -> 0;
        };
    }

    private SimpleItemContainer saveBays() {
        return bays instanceof DriveSlots cells ? cells.snapshot() : bays;
    }

    DriveSlots cells() {
        if (!(bays instanceof DriveSlots)) bays=new DriveSlots((short)bayCount(),bays);
        return (DriveSlots)bays;
    }

    /** Rechargeables and paired keys occupy individual sockets. Ordinary
     * Charger ingredients retain the normal recipe buffer. */
    private static final class Socket extends SimpleItemContainer implements Containers.Intake {
        private final boolean key;
        Socket(boolean key,SimpleItemContainer previous) {
            super((short)1);
            this.key=key;
            if (previous!=null) Containers.copy(previous,this);
        }
        @Override public int roomFor(ItemStack stack) {
            return key || Machines.chargeable(stack) ? (isEmpty() ? 1 : 0) : stack.getItem().getMaxStack();
        }
        @Override public Socket clone() { return new Socket(key,this); }
    }

    public SimpleItemContainer bays() {
        if (rack() || provider()) return cells();
        if ((chamber() || kind.equals("Charger")) && !(bays instanceof Socket)) bays=new Socket(chamber(),bays);
        if (bays == null) bays = new SimpleItemContainer((short) Math.max(1, bayCount()));
        else if (io()) bays=CellIO.expand(bays);
        else if (cable() && bays.getCapacity()<12) {
            var old=bays;
            bays=new SimpleItemContainer((short)12);
            for (short i=0;i<old.getCapacity();i++) {
                var held=old.getItemStack(i);
                if (!ItemStack.isEmpty(held)) {
                    short next=SurfaceDisplays.facade(held) && i<6 ? (short)(6+i) : i;
                    bays.setItemStackForSlot(next,held,false);
                }
            }
        }
        return bays;
    }

    public SimpleItemContainer craftingGrid() {
        if (!kind.equals("Crafting_Terminal") && !assembler()) throw new IllegalStateException(kind);
        if (tray==null) tray=new SimpleItemContainer((short)9);
        return tray;
    }

    public SimpleItemContainer result() {
        if (io()) result=CellIO.expand(result);
        else if (result == null) result = new SimpleItemContainer((short)(assembler() ? 9 : 1));
        return result;
    }

    java.util.Map<String,Integer> extensionCards() {
        if (card==null) return java.util.Map.of();
        java.util.Map<String,Integer> counts=null;
        for (short i=0;i<card.getCapacity();i++) {
            var item=card.getItemStack(i);
            if (ItemStack.isEmpty(item) || LatticeAddons.upgrade(item.getItemId())==null) continue;
            if (counts==null) counts=new java.util.LinkedHashMap<>();
            counts.merge(item.getItemId(),1,Integer::sum);
        }
        return counts==null ? java.util.Map.of() : counts;
    }

    int upgradeSlots() {
        var member=LatticeAddons.member(kind);
        if (member!=null) return member.slots();
        if (bus() || assembler()) return 5;
        if (inscriber()) return 4;
        if (kind.equals("Vibration_Chamber")) return 3;
        if (fabricator() || kind.equals("IO_Port")) return 3;
        if (interfaceUnit()) return 2;
        return 1;
    }
    public SimpleItemContainer card() {
        int slots=Math.max(1,upgradeSlots());
        if (card==null || card.getCapacity()<slots) {
            var previous=card;
            card=new SimpleItemContainer((short)slots);
            if (previous!=null) Containers.copy(previous,card);
        }
        return card;
    }

    int upgrades(String name) {
        if (card==null) return 0;
        String key="Lattice_"+name+"_Card";
        int count=0;
        for (short i=0;i<card.getCapacity();i++) {
            var fitted=card.getItemStack(i);
            if (!ItemStack.isEmpty(fitted) && key.equals(fitted.getItemId())) count++;
        }
        return count;
    }
    boolean has(String name) { return upgrades(name)>0; }

    String upgradeError(String id,int fitted) {
        var extension=LatticeAddons.upgrade(id);
        if (extension!=null) return fitted<extension.max() ? null : "Maximum upgrades";
        if (bus() && id.equals("Lattice_Speed_Card") && fitted>=4) return "Maximum speed";
        if (fitted>0 && !id.equals("Lattice_Speed_Card") && !id.equals("Lattice_Capacity_Card")
                && !id.equals("Lattice_Energy_Card")) return "Already fitted";
        return null;
    }

    String fit(ItemContainer source,short slot) { return fit(source,slot,-1); }

    String fit(ItemContainer source,short slot,int target) {
        var stack=source.getItemStack(slot);
        if (ItemStack.isEmpty(stack) || !fitsCard(stack)) return "Incompatible upgrade";
        String cardId=stack.getItemId();
        int fitted=0;
        short free=-1;
        for (short i=0;i<upgradeSlots();i++) {
            var held=card().getItemStack(i);
            if (ItemStack.isEmpty(held)) {
                if (free<0 && (target<0 || i==target)) free=i;
            } else if (held.getItemId().equals(cardId)) fitted++;
        }
        String error=upgradeError(cardId,fitted);
        if (error!=null) return error;
        if (free<0) return target<0 ? "Upgrade slots full" : "Choose an empty upgrade slot";
        if (Containers.move(source,slot,card(),free,1)!=1) return "Upgrade moved";
        changed();
        return "";
    }

    boolean fitsCard(ItemStack stack) {
        String id=stack.getItemId();
        var extension=LatticeAddons.upgrade(id);
        if (extension!=null) return upgradeSlots()>0 && extension.hosts().contains(kind);
        if (kind.equals("Cell_Workbench")) return CellRules.CARDS.contains(id) || Cell.memoryTier(stack)>0
            || CellWorkbench.panel(bays().getItemStack((short)0),stack)
            || Paint.dye(id)!=null && (ItemStack.isEmpty(bays().getItemStack((short)0)) || Cell.portable(bays().getItemStack((short)0)) || Settings.card(bays().getItemStack((short)0)));
        if (kind.equals("Vibration_Chamber")) return id.equals("Lattice_Energy_Card") || id.equals("Lattice_Speed_Card");
        if (io() && id.equals("Lattice_Signal_Card")) return true;
        if (fabricator() || io() || assembler()) return id.equals("Lattice_Speed_Card");
        if (interfaceUnit()) return id.equals("Lattice_Crafting_Card") || id.equals("Lattice_Fuzzy_Card");
        if (storageBus() && id.equals("Lattice_Void_Card")) return true;
        if (bus() && (id.equals("Lattice_Capacity_Card") || id.equals("Lattice_Signal_Card"))) return true;
        if (plane()) return kind.equals("Formation_Plane") && (id.equals("Lattice_Fuzzy_Card") || id.equals("Lattice_Inverter_Card"));
        if (kind.equals("Level_Emitter") && id.equals("Lattice_Crafting_Card")) return true;
        if (storageBus() || emitter()) return id.equals("Lattice_Fuzzy_Card") || id.equals("Lattice_Inverter_Card");
        return List.of("Lattice_Fuzzy_Card","Lattice_Speed_Card","Lattice_Inverter_Card").contains(id)
            || (kind.equals("Export_Bus") || kind.equals("Fluid_Export_Bus")) && id.equals("Lattice_Crafting_Card");
    }

    boolean accepts(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        if (cable()) return SurfaceDisplays.accessory(stack);
        if (rack()) return !Cell.view(stack) && Cell.read(stack)!=null;
        if (provider()) return Crafting.pattern(stack)!=null;
        return switch (kind) {
            case "Quantum_Link" -> !Quantum.key(stack.withQuantity(1)).isEmpty();
            case "Condenser" -> Condenser.capacity(stack) > 0;
            case "Spatial_IO_Port" -> SpatialTransfer.edge(stack)>0;
            case "Cell_Workbench" -> Settings.card(stack) || Handheld.wireless(stack) || Cell.read(stack) != null;
            case "IO_Port" -> (Cell.tier(stack)>0 || Cell.creative(stack)) && Cell.read(stack)!=null;
            case "Terminal", "Crafting_Terminal" -> Cell.view(stack) && Cell.read(stack)!=null;
            case "Assembler" -> assembly==null && sharedWork==null && Assembler.recipe(stack)!=null;
            case "Annihilation_Plane" -> PlaneRunes.accepts(stack);
            case "Wireless_Access_Point" -> stack.getItemId().equals("Lattice_Wireless_Booster");
            case "Pattern_Terminal" -> stack.getItemId().equals("Lattice_Blank_Pattern") || Crafting.encoded(stack);
            case "Charger", "Inscriber", "Vibration_Chamber" -> Machines.accepts(this, stack);
            default -> false;
        };
    }

    boolean fuzzySetting() { return bus() && has("Fuzzy"); }
    int filterLimit() { return bus() ? Math.min(63,18+9*upgrades("Capacity")) : 1; }
    List<ItemStack> activeExtras() { return extra.subList(0,Math.min(extra.size(),filterLimit()-1)); }

    boolean sameKey(ItemStack key,ItemStack stack) {
        if ((storageBus() || plane() || TransferBus.mixed(this)) && ExternalStorage.fluidKey(key)!=null) return false;
        if (!has("Fuzzy")) return key.isStackableWith(stack);
        return CellRules.similar(key,stack,bus() ? setting : durability);
    }

    boolean matches(ItemStack stack) {
        if (ItemStack.isEmpty(filter)) return true;
        boolean hit=sameKey(filter,stack);
        if (!hit && !extra.isEmpty()) for (var key:activeExtras()) if (sameKey(key,stack)) { hit=true; break; }
        return hit!=has("Inverter");
    }

    private boolean duplicateSample(ItemStack stored,ItemStack offered) {
        if (stored.isStackableWith(offered)) return true;
        String id=ExternalStorage.fluidKey(stored);
        return id!=null && id.equals(ExternalStorage.fluidKey(offered));
    }

    public boolean addSample(ItemStack sample) {
        if (!Cell.storable(sample)) return false;
        if (!bus() || ItemStack.isEmpty(filter)) {
            filter=sample.withQuantity(1);
            if (!kind.equals("Cell_Workbench")) extra.clear();
        } else {
            if (extra.size()>=filterLimit()-1 || duplicateSample(filter,sample) || extra.stream().anyMatch(k->duplicateSample(k,sample))) return false;
            extra.add(sample.withQuantity(1));
        }
        changed();
        return true;
    }

    ItemStack nextSample() {
        if (!bus() || extra.isEmpty()) return filter;
        int index=Math.floorMod(selected++,Math.min(extra.size()+1,filterLimit()));
        return index==0 ? filter : extra.get(index-1);
    }

    /** For standalone Pattern Providers a null side selects All sides. */
    public void configure(Direction side, ItemStack sample, int threshold, int policy) {
        configure(side,sample,(long)threshold,policy);
    }

    public void configure(Direction side, ItemStack sample, long threshold, int policy) {
        if (host==null && side!=null) face = side;
        if (provider()) unfiltered=host==null && side==null;
        filter = ItemStack.isEmpty(sample) ? null : sample.withQuantity(1);
        if (provider() && setting!=threshold) ProviderRules.reset(this);
        setThreshold(threshold);
        extra.clear();
        mode = Math.clamp(policy, 0, bus() && has("Signal") ? 3 : bus() || condenser() || chest() || interfaceUnit() ? 2 : 1);
        discard = Condenser.Discard.OFF;
        creativeFill=null;
        if (grid != null && (cable() || trunk() || kind.equals("Quantum_Link"))) Networks.changed(grid.world,pos);
        changed();
    }

    /** Polling period in twentieths of a second. Zero while disabled, starting or pulsed. */
    public int transferPeriod() {
        if (trunk() || storageBus()) return observation!=null && online() ? observation.period() : 0;
        if (tunnel()) return lightSample!=null && online() ? lightSample.interval() : 0;
        if (kind.equals("Vibration_Chamber")) return burn==null ? 0 : burn.period();
        if (interfaceUnit()) return online() && mode!=1 ? transferPeriod : 0;
        if (excavator()) return online() && mode!=3 ? transferPeriod : 0;
        if (io()) return online() && !MachineSignals.armed(this) ? transferPeriod : 0;
        if (inscriber()) return online() && eject ? transferPeriod : 0;
        if (!TransferBus.mixed(this)) return 0;
        return adaptive && mode!=3 ? transferPeriod : 0;
    }
    public boolean adaptiveTransfers() { return adaptive && TransferBus.mixed(this); }
    public void adaptiveTransfers(boolean enabled) {
        if (!TransferBus.mixed(this) || adaptive==enabled) return;
        adaptive=enabled;
        transferDelay=transferPeriod=0;
        changed();
    }

    public int pressStroke() { return stroke; }
    public int processingSteps() { return sharedWork!=null ? sharedWork.progress : fabricator() || assembler() ? progress : 0; }
    /** Condenser credit in thousandths of a unit. One item contributes 1000 and one mB contributes 8. */
    public int condenserCredit() { return condenser() ? progress : 0; }

    public void changed() { changed(false); }

    // A linked edit already advanced the bank's revision under its write lock.
    // Notify the owning grid once without invalidating the editor's new snapshot.
    void refreshPatterns() {
        if (cells().refresh() && attached()) changed(true);
    }

    private void changed(boolean linkedEdit) {
        if (discard==Condenser.Discard.EXCESS && bays().isEmpty()) discard=Condenser.Discard.OFF;
        if (creativeFill!=null) CreativeFill.active(this);
        if (tunnel()) inputOrder();
        if (lightSample!=null) lightSample=null;
        observation=null;
        if (storageBus() && !has("Void")) voidOverflow=Boolean.TRUE;
        if (kind.equals("Cell_Workbench")) CellWorkbench.inserted(this);
        if (excavator() || inscriber() && transferPeriod>0 && !bays().isEmpty()) transferDelay=transferPeriod=0;
        if (progress>0 && fabricator()) Machines.validateOperation(this);
        if (progress>0 && assembler() && assembly==null) Assembler.validate(this);
        if (host!=null && power!=null) MountedPower.save(this);
        if (offer!=null) QuantumWorkshop.retire(this);
        // A high threshold output does not authorize delivery to a newly
        // configured farm. Only assert again after the new mode has run.
        if (emitter()) emission=0;
        if (bus() || io()) MachineSignals.configured(this);
        if (!linkedEdit && provider() && bays instanceof DriveSlots slots) slots.revise();
        inventoryRevision++;
        if (grid==null) { dirtyBeforeLoad=true; return; }
        if (rack() || storageBus() || interfaceUnit()) grid.stockChanged();
        if (display() || emitter()) measuredRevision=-1;
        if (interfaceUnit()) {
            InterfaceOrders.changed(this);
            if (mode!=1 && stocking!=null && stocking.active()) grid.alertInterfaces();
        }
        var target=isolatedSide();
        if (isolatedFace!=target) {
            if (linked(isolatedFace) || linked(target)) Networks.changed(grid.world,pos);
            isolatedFace=target;
        }
        if (chamber() && socket!=bays().getItemStack((short)0)) Networks.socketChanged(this);
        if (cable() && (CableBus.sync(this,grid.world) || mounted!=fittings())) Networks.changed(grid.world,pos);
        persist();
    }

    void powerChanged() {
        if (host!=null) MountedPower.save(this);
        persist();
    }

    void persist() {
        if (grid==null) { dirtyBeforeLoad=true; return; }
        BlockEntities.markChanged(grid.world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private boolean linked(Direction side) {
        if (side==null) return false;
        long target=BlockPos.offset(pos,side);
        return Device.at(grid.world,BlockPos.x(target),BlockPos.y(target),BlockPos.z(target))!=null;
    }

    // Invalidate cached handles after the spatial port detaches its snapshot.
    void detachCargo() {
        if (bays!=null) bays.clear();
        if (card!=null) card.clear();
        if (result!=null) result.clear();
        if (tray!=null) tray.clear();
        if (patternViews!=null) patternViews.clear();
        if (parts!=null) for (var part:parts) if (part!=null) part.detachCargo();
        grid=null;
    }

    // Finish or revoke a pending cross-world transfer before reading the
    // inventory that will be scattered when this provider is removed.
    void retireProvider() {
        if (!provider() || grid==null || grid.links.isEmpty()) return;
        Interworld.close(grid);
        cells().revise();
    }

    List<ItemStack> breakDrops() {
        // Revoke published storage before collecting its contents. Ordinary
        // enumeration stays read-only. Spatial lifts already call Networks.changed.
        if (grid!=null && rack() && !grid.links.isEmpty()) Interworld.close(grid);
        retireProvider();
        if (parts!=null) for (var part:parts) if (part!=null) part.retireProvider();
        // The first member removed from a formed CPU owns the refund. Detach
        // the job from its storage member before a second removal can see it.
        if (grid==null || com.hytaleinfinite.api.world.StorageTransfer.moving(grid.world,pos)) return drops();
        if (processor==null || !processor.formed()) return drops(grid.world);
        var owner=processor.owner();
        if (owner.processor!=processor || !owner.occupied()) return drops(grid.world);
        var refund=new ArrayList<ItemStack>();
        if (owner.reserved!=null) owner.reserved.drops(refund);
        if (owner.transit!=null) owner.transit.drops(refund,grid.world);
        owner.reserved=owner.expected=null;
        owner.schedule=null;
        owner.transit=null;
        owner.notice=null;
        owner.job=owner.process=owner.receiptPort=owner.assemblyReceipt=owner.status="";
        owner.dispatchTargets=null;
        owner.pending=owner.progress=0;
        if (owner!=this) owner.persist();
        refund.addAll(drops());
        return refund;
    }

    List<ItemStack> drops() { return drops(null); }

    private List<ItemStack> drops(World removedFrom) {
        List<ItemStack> all = new ArrayList<>();
        if (bays != null) all.addAll(Containers.stacks(bays));
        if (result != null) all.addAll(Containers.stacks(result));
        if (card != null) all.addAll(Containers.stacks(card));
        if (tray!=null) all.addAll(Containers.stacks(tray));
        if (patternViews!=null) all.addAll(Containers.stacks(patternViews));
        if (stocking!=null) stocking.drops(all);
        if (reserved!=null) reserved.drops(all);
        if (transit!=null) transit.drops(all,removedFrom);
        for (var part:cargo) part.drops(all);
        if (assembly!=null) assembly.drops(all);
        if (parts!=null) for (var part:parts) if (part!=null) all.addAll(part.drops());
        return all;
    }

    @Override public ItemPort port(Direction side) {
        if (cable() && side!=null && part(side)!=null) return part(side).port(side);
        if (kind.equals("Lab_Supply")) return Laboratory.port(this);
        if (chamber()) return Quantum.port(this);
        if (provider()) return Processing.inlet(this);
        if (medium().equals("Item_Tunnel")) return TunnelPorts.items(this,side);
        if (assembler()) return new Assembler(this);
        if (condenser()) return new Condenser(this);
        if (inscriber()) return new PressPort(this,side);
        if (interfaceUnit()) return new Stocking.Items(this);
        if (rack()) return chest() && !RackPort.front(this,side) ? new RackPort.Contents(this,side) : new RackPort(this,side);
        if (io()) return new CellIO.Port(this,side);
        if (!fabricator() && !kind.equals("Vibration_Chamber") && !spatial()) return null;
        return new ItemPort() {
            @Override public boolean canInsertAll(List<ItemStack> stacks) {
                return stacks.stream().allMatch(Device.this::accepts) && ContainerPort.of(bays()).canInsertAll(stacks);
            }
            @Override public int insert(ItemStack stack, boolean simulate) {
                int n = accepts(stack) ? ContainerPort.of(bays()).insert(stack, simulate) : 0;
                if (!simulate && n > 0) changed();
                return n;
            }
            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
                var out = ContainerPort.of(result()).extract(max, filter, simulate);
                if (!simulate && !ItemStack.isEmpty(out)) changed();
                return out;
            }
        };
    }

    @Override public FluidPort fluidPort(Direction side) {
        if (cable() && side!=null && part(side)!=null) return part(side).fluidPort(side);
        if (provider()) return new ProcessFluids.Inlet(this);
        if (medium().equals("Fluid_Tunnel")) return TunnelPorts.fluids(this,side);
        if (condenser()) return new Condenser(this).fluids();
        if (interfaceUnit()) return new Stocking.Tank(this,-1);
        if (!chest() || RackPort.front(this,side)) return null;
        return TerminalTransfer.inlet(this,new Liquid(this,FluidContainers.fluid(filter),side));
    }

    @Override public List<FluidPort> fluidPorts(Direction side) {
        if (cable() && side!=null && part(side)!=null) return part(side).fluidPorts(side);
        if (interfaceUnit() && buffered()) return Stocking.reservoirs(this);
        return FluidPorts.super.fluidPorts(side);
    }

    /** A pipe reads one selected fluid. An unfiltered inlet can accept every stored type. */
    record Liquid(Device device,String selected,Direction side,Storage scope) implements FluidPort {
        Liquid(Device device,String selected,Direction side) { this(device,selected,side,null); }
        private Storage stock() { return scope==null ? device.storage() : scope; }
        Liquid(Device device,String selected) { this(device,selected,null); }
        private boolean live() {
            return device.online() && (side==null || device.attached() && !RackPort.front(device,side));
        }
        @Override public String fluid() {
            if (!live()) return "";
            if (!selected.isEmpty()) return amount() > 0 ? selected : "";
            return stock().firstFluid();
        }
        @Override public int amount() {
            if (!live()) return 0;
            String id = selected.isEmpty() ? fluid() : selected;
            return IndexEntry.knownFluid(id) ? stock().volume(id) : 0;
        }
        @Override public int capacity() {
            if (!live()) return 0;
            String id = selected.isEmpty() ? fluid() : selected;
            return Math.clamp((long) amount() + insert(id.isEmpty() ? "Water" : id, Integer.MAX_VALUE, true), 0, Integer.MAX_VALUE);
        }
        @Override public int insert(String id, int n, boolean simulate) {
            return live() && (selected.isEmpty() || selected.equals(id))
                ? stock().transfer(id, n, true, simulate) : 0;
        }
        @Override public int extract(String id, int n, boolean simulate) {
            return live() && (selected.isEmpty() || selected.equals(id))
                ? stock().transfer(id, n, false, simulate) : 0;
        }
    }

    @Override public Device clone() {
        Device d = new Device();
        d.kind = kind;
        d.builder=builder;
        d.local.load(local.saved());
        d.feedMicros=feedMicros;
        d.tuning=tuning;
        d.tunnelFraction=tunnelFraction;
        d.burn=burn==null ? null : burn.copy();
        d.residue=residue;
        CableBus.copy(this,d);
        if (stocking!=null) d.stocking=stocking.copy(true);
        d.encoding=encoding;
        d.stockLayout=stockLayout;
        if (research!=null) d.research=research.copy();
        if (reserved!=null) d.reserved=reserved.copy();
        d.notice=notice;
        if (transit!=null) d.transit=transit.snapshot();
        if (expected!=null) d.expected=expected.copy();
        if (schedule!=null && pending>0) d.schedule=schedule.copy();
        if (assembly!=null) d.assembly=assembly.copy();
        if (sharedWork!=null) d.sharedWork=sharedWork.copy();
        d.receiptPort=receiptPort;
        d.assemblyReceipt=assemblyReceipt;
        d.waitPulse=waitPulse || offer!=null && offer.locked();
        d.waitProduct=waitProduct;
        d.lastDispatch=lastDispatch;
        d.linkedTarget=linkedTarget;
        d.dispatched=dispatched;
        d.linkedClaim=linkedClaim;
        d.settled=settled;
        d.linkedDue=linkedDue==null ? null : linkedDue.copy();
        if (provider()) d.cursor=cursor;
        if (bays != null) Containers.copy(saveBays(), d.bays());
        if (result != null) Containers.copy(result, d.result());
        if (card != null) Containers.copy(card, d.card());
        if (tray!=null) Containers.copy(tray,d.craftingGrid());
        if (patternViews!=null) Containers.copy(patternViews,d.viewCells());
        d.filter = filter;
        d.extra.addAll(extra);
        d.face = face;
        d.channelOverride=channelOverride;
        d.priority = priority;
        d.access=access;
        d.selected=selected;
        d.transferLimit=transferLimit;
        d.transferCredit=transferCredit;
        d.chargerFraction=chargerFraction;
        d.adaptive=adaptive;
        d.durability=durability;
        d.unfiltered=unfiltered;
        d.showAllStock=showAllStock;
        d.sidedCells=sidedCells;
        d.transferWhenFull=transferWhenFull;
        d.separateCell=separateCell;
        d.setting = setting;
        d.largeThreshold = largeThreshold;
        d.mode = mode;
        d.pendingPulses=pendingPulses;
        d.signalWasHigh = offer!=null && offer.locked() ? offer.high : signalWasHigh;
        d.eject = eject;
        d.voidOverflow=voidOverflow;
        d.watchIncoming = watchIncoming;
        d.progress = progress;
        d.stroke = stroke;
        d.destination = destination;
        for (var part:cargo) d.cargo.add(part.copy());
        d.dispatchTargets=dispatchTargets==null ? null : dispatchTargets.clone();
        d.job = job;
        d.process = process;
        d.address = address;
        d.pending = pending;
        d.suspended=jobSuspended();
        return d;
    }
}
