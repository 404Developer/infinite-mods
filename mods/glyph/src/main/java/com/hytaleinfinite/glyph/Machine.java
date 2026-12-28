package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.ComputerMetrics.Metric.*;

/** Only the owning world thread touches blocks, players and inventories. */
final class Machine {
    private final RuntimePool.Session session;
    private final WorldWork work=new WorldWork();
    private final MachineEvents events=new MachineEvents();
    private final MachineTimers timers=new MachineTimers();
    private final Map<Integer,Long> alarms=new LinkedHashMap<>();
    private int nextAlarm;
    private final Inputs localSignals=new Inputs();
    private Map<GlyphNode,Inputs> relays=Map.of();
    private static final boolean BUNDLE_DRIVER=GlyphPlugin.hasMethod(SignalInputs.class,
        "bundled",World.class,long.class,Direction.class);
    private long ticks;
    private long nextStroke;
    private int commandId;
    private record Command(int id,String[] request) {}
    private final ArrayDeque<Command> commands=new ArrayDeque<>();
    private String[] completion;
    private boolean afterStroke;
    boolean collecting;
    void finishDrops() {
        collecting=false;
        if (!closed && node.machine==this) publishSlots();
    }
    private volatile boolean closed;
    private final java.util.concurrent.atomic.AtomicBoolean filesChanged=new java.util.concurrent.atomic.AtomicBoolean();
    private CompletableFuture<String[]> pending;
    private Keyboard keyboard;
    ChimeBatch sounds;
    private boolean waiting;
    // Boot, filesystem work and completion can all temporarily leave the
    // shell busy. Only a guest waiting for events needs a program screen.
    boolean interactive() { return !ready && (reading || waiting); }
    private String filter="";
    boolean ready;
    boolean reading;
    boolean tabs=true;
    String editor;
    Console focused;
    String promptText="";
    long promptEdit;
    GlyphNode node;
    final Map<String,Set<Integer>> channels=new HashMap<>();
    final Set<String> rednet=new LinkedHashSet<>();
    final Map<String,String> hosts=new HashMap<>();
    final RiftRadio radio=new RiftRadio();
    // A closed editor never needs another notification, even if Lua keeps its batch.
    final Map<ProgramBuffer,String> unclaimed=new WeakHashMap<>();
    long nextReceipt;
    private Web web;
    private Map<String,Attachment> attached=new LinkedHashMap<>();
    private boolean discovered;
    private Map<String,String> disks=Map.of();
    private final Map<Long,String> mountNames=new HashMap<>();
    private final FileLinks localFiles=new FileLinks();
    private volatile DiskTray.Writer mediaWriter;
    private final Map<String,Drive> extensions=new java.util.concurrent.ConcurrentHashMap<>();

    Peripherals.Registration mount(String name,Map<String,String> files) {
        if (!name.matches("[A-Za-z0-9_-]{1,64}") || name.equals("rom") || name.matches("disk[0-9]*")
                || node.drive.exists(name)) throw new IllegalArgumentException("Invalid or occupied mount");
        Drive volume=new Drive();
        files.forEach((path,bytes)->{
            String clean=Drive.clean(path);
            if (clean.isEmpty() || !clean.equals(path)) throw new IllegalArgumentException("Invalid mounted path");
            volume.put(clean,Objects.requireNonNull(bytes),Wire.MAX_VOLUME);
        });
        if (extensions.putIfAbsent(name,volume)!=null) throw new IllegalArgumentException("Occupied mount");
        return ()->extensions.remove(name,volume);
    }
    private record Medium(FileLinks files,long generation) {}
    private final Map<Long,Medium> mounted=new HashMap<>();
    private long nextMount;
    private static final String DEFAULT_SETTINGS=System.getProperty("infinite.glyph.defaultComputerSettings","");
    private static final int FILE_LIMIT=Math.max(0,Integer.getInteger("infinite.glyph.maximumOpenFiles",128));
    private Map<String,Integer> walls=Map.of();
    private final ItemStack[] cargo;
    private record Slots(int selected,String fuel,String limit,ItemStack[] stacks,int[] space,String[][] items) {
        String[] get(String[] q) {
            return switch (q[1]) {
                case "getSelectedSlot" -> result(selected+1);
                case "getFuelLevel" -> result(fuel);
                case "getFuelLimit" -> result(limit);
                case "getItemCount","getItemDetail","getItemSpace" -> {
                    int i=integer(q,2,selected+1,1,16)-1;
                    yield switch (q[1]) {
                        case "getItemDetail" -> Boolean.parseBoolean(arg(q,3))?null:items[i];
                        case "getItemCount" -> result(stacks[i]==null?0:stacks[i].getQuantity());
                        default -> result(space[i]);
                    };
                }
                default -> null;
            };
        }
    }
    private volatile Slots slots;
    private volatile String[] directory;
    private volatile Map<String,String[]> properties;
    private void publishSlots() {
        if (cargo==null) return;
        var old=slots;
        var stacks=new ItemStack[16];
        int[] space=new int[16];
        var items=new String[16][];
        for (short i=0;i<16;i++) {
            var s=stacks[i]=cargoSlot(i);
            space[i]=s==null?100:s.getItem().getMaxStack()-s.getQuantity();
            items[i]=old!=null && old.stacks[i]==s?old.items[i]:Inventory.summary(s);
        }
        slots=new Slots(node.selected,Rover.fuelDisplay(node),Rover.needsFuel()?Integer.toString(Rover.fuelLimit(node)):"unlimited",
            stacks,space,items);
    }

    final Directives directives;
    private final LuaApis.Index libraries=LuaApis.snapshot();
    Machine(World world,GlyphNode node,UUID actor) {
        this.node=node;
        directives=new Directives(world,this,actor);
        cargo=node.rover()?new ItemStack[16]:null;
        if (cargo!=null) snapshotCargo();
        if (node.identity==null) node.identity=new ComputerDirectory.Identity();
        session=new RuntimePool.Session(this);
        var screen=TerminalViewport.size(node);
        pending=timers.follow(session,RuntimePool.request(session,1,""+node.id(),node.kind,node.drive.label,
            GlyphPalette.NATIVE,""+FILE_LIMIT,libraries.description(),DEFAULT_SETTINGS,
            ""+screen.width(),""+screen.height(),""+Web.ENABLED,""+node.drive.hasLabel()),16);
    }

    private Runnable danceAudio;
    private int danceId;

    int accompany(ChimeStream stream) {
        finishDance(danceId);
        danceAudio=stream.stopCurrentPlayback();
        return ++danceId;
    }

    void finishDance(int id) {
        if (id!=danceId || danceAudio==null) return;
        danceAudio.run();
        danceAudio=null;
    }

    void close() {
        synchronized (this) { closed=true; node.drive.backup(); }
        finishDance(danceId);
        work.close();
        events.close();
        directives.close();
        for (var attachment:attached.values()) if (attachment.hardware!=null) attachment.hardware.leave(this);
        radio.close();
        if (web!=null) web.close();
        RuntimePool.request(session,0);
    }

    static String[] result(Object... values) {
        String[] response=new String[values.length+1];
        response[0]="OK";
        for (int i=0;i<values.length;i++) response[i+1]=String.valueOf(values[i]);
        return response;
    }

    static String[] strings(Collection<String> values) {
        return result(values.toArray());
    }

    static String arg(String[] args,int i) { return i<args.length ? args[i] : ""; }
    static int integer(String[] args,int i,int fallback,int min,int max) {
        String s=arg(args,i);
        int n=s.isEmpty()?fallback:Integer.parseInt(s);
        if (n<min || n>max) throw new IllegalArgumentException("Expected "+min+" to "+max);
        return n;
    }

    static String clipped(String s,int n) { return s.substring(0,Math.min(n,s.length())); }
    static int size(String[] event) {
        int n=0;
        for (String value:event) n+=value.length();
        return n;
    }
    boolean offer(String... event) { return events.offer(event); }

    boolean input(String line) {
        if (ready || reading || "line".equals(filter)) return offer("line",line);
        if (line.length()<=64 && events.canType(line.length())) {
            for (char c:line.toCharArray()) type(c);
            key(257,null);
        } else offer("paste",line);
        return offer("line",line);
    }

    void type(char c) {
        if (c<32 || c>255) return;
        key(HeldKeys.code(c),String.valueOf(c));
    }

    void key(int code,String text) {
        if (keyDown(code,text,false)) keyUp(code);
    }

    boolean keyDown(int code,String text,boolean repeat) { return events.keyDown(code,text,repeat); }

    void keyUp(int code) { events.keyUp(code); }

    private record Attachment(String types,GlyphNode hardware,String module,String methods,long endpoint) {
        Attachment(Devices.Port port) {
            // A fitted tool travels with its machine. A block has a distinct identity even
            // when another of the same kind is placed on the very same face.
            this(port.types(),port.module().isEmpty()?port.glyph():null,port.module(),
                port.methods(),port.extension()==null?0:port.pos());
        }
    }

    private void detached(String side) {
        if (channels.remove(side)!=null) radio.detach(side);
        var hardware=attached.get(side).hardware;
        if (hardware!=null) hardware.leave(this);
        rednet.remove(side);
        offer("peripheral_detach",side);
    }

    Map<String,Devices.Port> connections(World world,Map<String,Devices.Port> ports) {
        var now=new LinkedHashMap<String,Attachment>();
        ports.forEach((name,p)->now.put(name,new Attachment(p)));
        if (!now.equals(attached) || properties==null) {
            attached.forEach((side,old)->{ if (!old.equals(now.get(side))) detached(side); });
            // Existing hardware is available at boot. Only later changes are attach events.
            if (discovered) now.forEach((side,type)->{ if (!type.equals(attached.get(side))) offer("peripheral",side); });
            ports.forEach((side,p)->{
                if (p.glyph()==null) return;
                boolean modem=p.modem();
                if (p.module().isEmpty() && (modem || p.types().equals("speaker"))) p.glyph().listen(this);
                if (modem) Modems.connect(this,side,p);
            });
            var snapshot=new HashMap<String,String[]>();
            now.forEach((name,info)->snapshot.put(name,result(info.types,info.methods)));
            properties=Map.copyOf(snapshot);
            directory=null;
            attached=now;
            snapshotRadios();
            radio.update(world,this,ports);
        }
        if (!discovered && properties==null) properties=Map.of();
        discovered=true;
        return ports;
    }

    void refit(World world,String side) {
        var stream=node.chimes.remove(side);
        if (stream!=null) stream.stop();
        if (attached.containsKey(side)) {
            detached(side);
            attached.remove(side);
        }
        var ports=Devices.find(world,this);
        radio.update(world,this,ports);
    }

    boolean allows(World w,long p,Direction face,MachinePermissions.Kind kind,ItemStack hand,String product) {
        var type=Blocks.type(w,x(p),y(p),z(p));
        if (type==null) return false;
        if (!MachinePermissions.registered()) return true;
        UUID player=node.operator.isBlank()?null:UUID.fromString(node.operator);
        return MachinePermissions.check(new MachinePermissions.Contact(w,player,x(p),y(p),z(p),face,kind,
            "Glyph_"+node.kind,type,ItemStack.isEmpty(hand)?ItemStack.EMPTY:hand,product))!=MachinePermissions.Decision.DENY;
    }

    boolean accessible(World w,long p,Direction face) {
        return allows(w,p,face,MachinePermissions.Kind.USE,ItemStack.EMPTY,"");
    }

    private static long time(World w) {
        return w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime().toEpochMilli();
    }

    // Each computer needs its own edge history. Several computers can listen to one relay.
    // One snapshot per tick. On the worker use model-space inputs and
    // read-your-writes outputs. Only apply edits on the world thread.
    private final int[] directions=new int[6],signalBundles=new int[6];
    private int signalOutputs;
    private boolean sampled,signalDirty;
    private synchronized void flushSignals() {
        if (!signalDirty) return;
        signalDirty=false;
        node.outputs=signalOutputs;
        System.arraycopy(signalBundles,0,node.bundled,0,6);
    }
    private synchronized boolean sample(World w) {
        flushSignals();
        boolean changed=localSignals.changed(w,node);
        for (int i=0;i<6;i++) directions[i]=Devices.face(w,node,Devices.SIDES.get(i)).ordinal();
        signalOutputs=node.outputs;
        System.arraycopy(node.bundled,0,signalBundles,0,6);
        sampled=true;
        return changed;
    }
    private String[] fastSignal(String[] q) {
        if (!sampled || !q[1].isEmpty()) return null;
        int face=Devices.SIDES.indexOf(q[3]);
        if (face<0) return null;
        int side=directions[face], input=localSignals.relative?(face>=4?9-face:face):side;
        return switch(q[2]) {
            case "getInput" -> result(localSignals.levels>>>(4*input)&15);
            case "getBundledInput" -> result(localSignals.colours[input]);
            case "getOutput" -> result(signalOutputs>>>(4*side)&15);
            case "getBundledOutput" -> result(signalBundles[side]);
            case "set" -> {
                int v=integer(q,4,0,0,15);
                signalOutputs=signalOutputs & ~(15<<(4*side)) | v<<(4*side);
                signalDirty=true;
                yield result(0);
            }
            case "bundle" -> {
                signalBundles[side]=integer(q,4,0,0,65535);
                signalDirty=true;
                yield result(0);
            }
            default -> null;
        };
    }

    private record RadioPort(Attachment attachment,Set<Integer> open) {}
    private record Datagram(Attachment source,String[] request) {}
    private Map<String,RadioPort> radios=Map.of();
    private final Deque<Datagram> outbox=new ArrayDeque<>();
    private int buffered;
    synchronized void snapshotRadios() {
        if (channels.isEmpty()) { radios=Map.of(); return; }
        var copy=new HashMap<String,RadioPort>();
        channels.forEach((name,open)->copy.put(name,new RadioPort(attached.get(name),Set.copyOf(open))));
        radios=Map.copyOf(copy);
    }
    private String[] fastModem(String[] q) {
        var sender=radios.get(q[1]);
        if (sender==null) return null;
        if (q[2].equals("isOpen")) return result(sender.open.contains(Modems.channel(q[3])));
        if (!q[2].equals("transmit") || outbox.size()>=64 || buffered+q[5].length()>1_048_576) return null;
        Modems.channel(q[3]); Modems.channel(q[4]);
        outbox.add(new Datagram(sender.attachment,q));
        buffered+=q[5].length();
        return result();
    }
    // Re-resolve the sender before delivery. Never transmit via a new block
    // occupying a detached port or across a newly protected claim.
    private boolean drain(World w) {
        while (true) {
            Datagram datagram;
            synchronized (this) {
                if (outbox.isEmpty()) return true;
                if (!work.start()) return false;
                datagram=outbox.removeFirst();
                buffered-=datagram.request[5].length();
            }
            long start=System.nanoTime();
            try {
                String[] q=datagram.request;
                var port=Devices.find(w,this).get(q[1]);
                if (port!=null && port.modem() && new Attachment(port).equals(datagram.source))
                    Modems.call(w,this,port,q);
            } finally {
                long duration=System.nanoTime()-start;
                session.metrics().add(PERIPHERAL,duration);
                work.finish(duration);
            }
        }
    }

    private final class Inputs {
        private boolean relative;
        private int levels;
        private final int[] colours=new int[6];
        boolean changed(World w,GlyphNode target) {
            long position=target.pos;
            // Input edges on a Rover are relative to the driver even during a turn in place.
            var rotation=target.rover()?Blocks.rotation(w,x(position),y(position),z(position)):null;
            relative=rotation!=null;
            int mask=0;
            boolean changed=false;
            for (Direction local:Direction.ALL) {
                Direction side=rotation==null?local:local.toWorld(rotation);
                int i=local.ordinal();
                mask|=SignalInputs.level(w,x(position),y(position),z(position),side)<<(4*i);
                int bits=bundled(w,position,side);
                if (colours[i]!=bits) {
                    colours[i]=bits;
                    changed=true;
                }
            }
            if (mask==levels) return changed;
            levels=mask;
            return true;
        }
    }

    // Remember only mount names, never permission decisions or inventory references.
    // Ejecting one Disk must not silently redirect an open path on another.
    Map<String,GlyphNode> assignMounts(Map<Long,GlyphNode> present) {
        mountNames.keySet().retainAll(present.keySet());
        mounted.keySet().retainAll(present.keySet());
        var result=new LinkedHashMap<String,GlyphNode>();
        int next=1;
        for (var entry:present.entrySet()) {
            String name=mountNames.get(entry.getKey());
            if (name==null) {
                do {
                    name=next==1?"disk":"disk"+next;
                    next++;
                } while (node.drive.exists(name) || mountNames.containsValue(name));
                mountNames.put(entry.getKey(),name);
            }
            result.put(name,entry.getValue());
        }
        return result;
    }

    void ejected(GlyphNode dock) {
        dock.forgetMedium();
        mounted.remove(dock.pos);
        mountNames.remove(dock.pos);
    }

    private ItemStack cargoSlot(short slot) {
        var stack=node.inventory().getItemStack(slot);
        return ItemStack.isEmpty(stack)?null:stack;
    }

    private void snapshotCargo() {
        for (short i=0;i<cargo.length;i++) cargo[i]=cargoSlot(i);
    }

    private void poll(World w) {
        ticks++;
        if (web!=null) web.poll(this);
        directives.poll();
        timers.tick(w.getTps());
        if (!alarms.isEmpty()) {
            long now=time(w);
            alarms.entrySet().removeIf(e->e.getValue()<=now && offer("alarm",""+e.getKey()));
        }
        // Slot changes within one tick share a notification. Keep the last delivered
        // snapshot until a full queue has room, so a waiting program can still wake.
        if (cargo!=null) for (short i=0;i<cargo.length;i++) {
            if (Objects.equals(cargo[i],cargoSlot(i))) continue;
            if (offer("turtle_inventory")) { snapshotCargo(); publishSlots(); }
            break;
        }
        {
            var ports=Devices.find(w,this);
            var media=new LinkedHashMap<String,String>();
            var present=new LinkedHashMap<Long,GlyphNode>();
            var panels=new LinkedHashMap<String,Integer>();
            var watched=new IdentityHashMap<GlyphNode,Inputs>();
            ports.forEach((name,p)->{
                if (p.glyph()!=null && p.glyph().kind.equals("Signal_Relay")) {
                    var previous=relays.get(p.glyph());
                    watched.put(p.glyph(),previous==null?new Inputs():previous);
                }
                if (p.wall()!=null) {
                    int geometry=p.wall().signature();
                    panels.put(name,geometry);
                    if (walls.getOrDefault(name,geometry)!=geometry) offer("monitor_resize",name);
                }
                if (p.glyph()!=null && p.glyph().dock()) {
                    var disk=Devices.disk(w,p.glyph());
                    if (disk!=null) {
                        media.put(name,volumeKey(p.glyph(),disk));
                        present.put(p.glyph().pos,p.glyph());
                    }
                }
            });
            disks.forEach((side,id)->{ if (!id.equals(media.get(side))) offer("disk_eject",side); });
            media.forEach((side,id)->{ if (!id.equals(disks.get(side))) offer("disk",side); });
            assignMounts(present);
            disks=media;
            relays=watched;
            walls=panels;
        }
        if (!node.pocket()) {
            boolean changed=sample(w);
            for (var entry:relays.entrySet()) {
                var relay=entry.getKey();
                if (GlyphNode.at(w,relay.pos)==relay && accessible(w,relay.pos,Direction.DOWN))
                    changed|=entry.getValue().changed(w,relay);
            }
            if (changed) offer("redstone");
        }
        radio.receive(w,this);
    }

    void tick(World w) {
        try {
            step(w);
        } catch (RuntimeException failure) {
            // A failing peripheral must not stall the world tick or leave its computer waiting forever.
            FailureReport.log(System.getLogger(Machine.class.getName()),System.Logger.Level.ERROR,
                "Stopping Glyph computer #"+node.id(),failure);
            node.powerOff(w);
            node.failure="Device error. Check the server log and reboot.";
        }
    }

    private void step(World w) {
        if ((!node.pocket() || node.mount!=null) && !accessible(w,node.pos,Direction.DOWN)) {
            node.powerOff(w);
            node.failure="Access denied";
            return;
        }
        if (slots==null && cargo!=null) publishSlots();
        if (filesChanged.getAndSet(false)) node.changed(w);
        poll(w);
        if (!drain(w)) return;
        runCommand(w);
        if (closed) return;
        var blocks=directives.takeInspection();
        if (blocks!=null) {
            pending=timers.follow(session,RuntimePool.request(session,2,blocks),16);
            return;
        }
        // Requests from one slice frequently arrive just behind the reply.
        // Charge even the bounded hand-off time to both world budgets. Never
        // block on a pipe or an unfinished future on the world thread.
        for (int burst=0;burst<128 && !closed;burst++) {
            if (pending!=null && !pending.isDone()) break;
            if (!drain(w)) break;
            flushSignals();
            advance(w);
            if (pending==null || deferred || closed) break;
            if (!pending.isDone()) {
                if (!work.start()) break;
                long start=System.nanoTime();
                while (!pending.isDone() && System.nanoTime()-start<180_000L) Thread.onSpinWait();
                work.finish(System.nanoTime()-start);
                if (!pending.isDone()) break;
            }
        }
    }

    private boolean deferred;
    private void advance(World w) {
        deferred=false;
        boolean pollOnly=false;
        if (pending!=null && pending.isDone()) {
            String[] q=pending.join();
            if (keyboard!=null) {
                keyboard.publish(this);
                keyboard=null;
            }
            if (!q[0].equals("file") && !q[0].equals("signal")) busySince=0;
            String[] reply;
            try {
                switch (q[0]) {
                    case "error","halt" -> {
                        node.powerOff(w);
                        node.failure=arg(q,1);
                        return;
                    }
                    case "reboot" -> { node.boot(w,null); return; }
                    case "wait","poll" -> {
                        waiting=true;
                        filter=arg(q,1);
                        pollOnly=q[0].equals("poll");
                        reply=null;
                    }
                    case "rover" -> {
                        if (Rover.queued(q)) {
                            if (commands.size()>16) reply=result("false","Too many ongoing turtle commands");
                            else {
                                commands.add(new Command(++commandId,q));
                                reply=result("queued",commandId);
                            }
                        } else if (WorldWork.required(q) && !work.start()) {
                            deferred=true;
                            return;
                        } else reply=measured(w,q,WorldWork.required(q));
                    }
                    default -> {
                        // While deferred, keep the completed request and poll input as usual.
                        boolean game=WorldWork.required(q);
                        if (game && !work.start()) { deferred=true; return; }
                        reply=measured(w,q,game);
                    }
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                reply=new String[]{"ERR",clipped(String.valueOf(e.getMessage()),160)};
            }
            pending=null;
            if (node.machine!=this) return;
            if (reply!=null) {
                pending=RuntimePool.request(session,2,reply);
                if (sounds!=null) {
                    pending=sounds.follow(session,q[1],pending,16);
                    sounds=null;
                }
                pending=local(timers.follow(session,pending,16),512);
            }
        }
        if (waiting && (!commands.isEmpty() || completion!=null)) runCommand(w);
        if (closed) return;
        if (waiting && !events.hasTimer()) timers.deliver(this);
        while (waiting) {
            var event=events.poll();
            if (event==null) break;
            if (!filter.isEmpty() && !filter.equals(event[0]) && !"terminate".equals(event[0]) &&
                !event[0].equals("monitor_resize") && !event[0].equals("peripheral_detach") && !event[0].equals("glyph_tab") &&
                !event[0].equals("web_response") && !event[0].equals("websocket_closed") &&
                // The resident rednet service needs its expiry timer even
                // while a program waits exclusively for another event.
                !event[0].equals("timer") &&
                !(event[0].equals("modem_message") && rednet.contains(arg(event,1)))) continue;
            waiting=false;
            var response=event[0].equals("web_response") && web!=null
                ?web.deliver(session,event):RuntimePool.request(session,2,result((Object[])event));
            if (event[0].equals("peripheral") || event[0].equals("peripheral_detach"))
                response=events.follow(session,response,31);
            if ((ready || reading) && MachineEvents.keyboard(event[0]))
                keyboard=new Keyboard(TerminalViewport.size(node),mountNames.values());
            pending=local(timers.follow(session,response,16),512,keyboard);
        }
        if (waiting && pollOnly) {
            waiting=false;
            pending=local(RuntimePool.request(session,2,result()),512);
        }
    }

    // Execute a command exactly once, even if the queue fills before its result
    // can be delivered. The animation gates the next command, never the VM.
    private synchronized void runCommand(World w) {
        if (completion==null && ticks>=nextStroke && !commands.isEmpty() && work.start()) {
            Command command=commands.remove();
            String[] r;
            try { r=measured(w,command.request,true); }
            catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                r=result(false,clipped(String.valueOf(e.getMessage()),160));
            }
            if (!closed && !node.pocket() && sample(w)) afterStroke=true;
            completion=new String[r.length+2];
            completion[0]="turtle_response";
            completion[1]=Integer.toString(command.id);
            completion[2]=command.request[1];
            System.arraycopy(r,1,completion,3,r.length-1);
        }
        if (completion!=null && !collecting && offer(completion)) completion=null;
        // A turn can change every local face. Finish the command before
        // delivering its input edge to programs waiting on the new heading.
        if (completion==null && afterStroke && offer("redstone")) afterStroke=false;
    }

    // Private file and signal requests are synchronous from Lua's point of view.
    // A hand-off at the end of a batch is not a program yield. Limit only an
    // uninterrupted run of these calls, never time spent waiting for world work.
    private long busySince;
    private void checkPolling(String kind) {
        if (!kind.equals("file") && !kind.equals("signal")) { busySince=0; return; }
        long now=System.nanoTime();
        if (busySince==0) busySince=now;
        else if (now-busySince>=java.util.concurrent.TimeUnit.SECONDS.toNanos(7)) {
            busySince=0;
            throw new IllegalArgumentException(Wire.TIMEOUT);
        }
    }

    // Handle IDs belong to one session. A deleted file must never be recreated
    // by a stale handle, and a rename must follow the original file.
    synchronized int writeHandle(String token,int offset,String part) {
        if (closed) return Wire.CLOSED;
        long start=System.nanoTime();
        try {
            timers.wrote();
            checkPolling("file");
            if (offset< -1 || offset>Wire.MAX_VOLUME) throw new IllegalArgumentException("Out of space");
            if (token.startsWith("media/")) {
                var writer=mediaWriter;
                return writer==null?Wire.RECHECK:writer.write(token,offset,part);
            }
            var drive=node.drive;
            String prefix="internal/"+drive.serial+"/";
            if (!token.startsWith(prefix)) return Wire.CLOSED;
            String path=localFiles.path(token.substring(prefix.length()));
            if (path==null) return Wire.CLOSED;
            int end=drive.update(path,offset,part,Drive.INTERNAL);
            if (end>=0 && !part.isEmpty()) filesChanged.set(true);
            return end;
        } catch (IllegalArgumentException denied) {
            throw new IllegalArgumentException(fileError(denied.getMessage()));
        } finally {
            long duration=System.nanoTime()-start;
            session.metrics().add(FS,duration);
            session.metrics().add(SERVER_TASKS,duration);
        }
    }

    // A typed letter spans key, char, draft, screen and key_up. Let the worker
    // finish that sequence without a world-tick round trip at each boundary.
    // Only the world thread publishes the result, after joining its future.
    private static final class Keyboard {
        final TerminalViewport.Size size;
        final Set<String> mounts;
        int left=12, edits;
        String draft;
        DisplayWall.TerminalImage image;

        Keyboard(TerminalViewport.Size size,Collection<String> mounts) {
            this.size=size;
            this.mounts=Set.copyOf(mounts);
        }

        void publish(Machine machine) {
            if (draft!=null) {
                machine.promptText=draft;
                machine.promptEdit+=edits;
            }
            if (image!=null) image.apply(machine.node);
        }
    }

    // The VM worker may service its private disk and immutable ROM. Never touch
    // removable media, discover devices or mutate world data on this thread.
    private CompletableFuture<String[]> local(CompletableFuture<String[]> future,int left) {
        return local(future,left,null);
    }

    private CompletableFuture<String[]> local(CompletableFuture<String[]> future,int left,Keyboard keys) {
        if (left==0) return future;
        return future.thenCompose(q->{
            String[] reply;
            synchronized (this) {
                if (closed) return CompletableFuture.completedFuture(q);
                try {
                    checkPolling(q[0]);
                    // Give consecutive timers the same registration tick even
                    // when this turn began with private file or signal work.
                    if (q[0].equals("timer")) {
                        int batch=Math.min(left,16);
                        return local(timers.follow(session,future,batch),left-batch,keys);
                    }
                    reply=switch (q[0]) {
                        case "wait" -> {
                            // Stop at any filter, unrelated event, poll or game request.
                            if (keys==null || !arg(q,1).isEmpty() || keys.left--<=0) yield null;
                            var next=events.nextKey();
                            yield next==null?null:result((Object[])next);
                        }
                        case "promptDraft","promptEdit" -> {
                            if (keys==null) yield null;
                            keys.draft=clipped(arg(q,1),16384);
                            if (q[0].equals("promptEdit")) keys.edits++;
                            yield result();
                        }
                        case "paint" -> {
                            if (keys==null) yield null;
                            keys.image=DisplayWall.terminalImage(keys.size,q);
                            yield result();
                        }
                        case "cancel","clock" -> timers.call(q);
                        case "rover" -> slots==null?null:slots.get(q);
                        case "signal" -> fastSignal(q);
                        case "peripheral" -> fastModem(q);
                        case "devices" -> {
                            if (q.length==1) yield directory;
                            var ports=properties;
                            yield ports==null?null:ports.getOrDefault(q[1],result());
                        }
                        case "date","timestamp" -> Timekeeping.call(q);
                        case "epoch" -> q[1].equals("ingame")?null:result(Timekeeping.epoch(q[1],0));
                        case "file" -> {
                            String path=Drive.clean(q[2]);
                            // Autocomplete needs the root directory, never a live disk handle.
                            if (keys!=null && path.isEmpty() && q[1].equals("entries")) {
                                var names=new HashSet<>(keys.mounts);
                                names.addAll(extensions.keySet());
                                yield node.drive.entries("",names);
                            }
                            if (path.isEmpty() || path.startsWith("disk") || q[1].equals("move") || q[1].equals("copy")
                                    || arg(q,3).startsWith("media/")) yield null;
                            synchronized (node.drive) { yield measured(null,q,false); }
                        }
                        default -> null;
                    };
                } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                    reply=new String[]{"ERR",clipped(String.valueOf(e.getMessage()),160)};
                }
                if (reply==null) {
                    busySince=0;
                    return CompletableFuture.completedFuture(q);
                }
                return local(RuntimePool.request(session,2,reply),left-1,keys);
            }
        });
    }

    private String[] measured(World w,String[] q,boolean game) {
        long start=System.nanoTime();
        try {
            var reply=dispatch(w,q);
            if (w!=null && cargo!=null && !closed) publishSlots();
            if (w!=null && q[0].equals("signal") && q[1].isEmpty() && !node.pocket()) sample(w);
            return reply;
        }
        finally {
            long duration=System.nanoTime()-start;
            if (game) work.finish(duration);
            var metrics=session.metrics();
            metrics.add(SERVER_TASKS,duration);
            switch (q[0]) {
                case "file" -> metrics.add(FS,duration);
                case "peripheral","library" -> metrics.add(PERIPHERAL,duration);
                case "rover" -> { if (Rover.queued(q)) metrics.add(TURTLE_OPS,1); }
            }
        }
    }

    private String[] dispatch(World w,String[] q) {
        return switch (q[0]) {
            case "tabs" -> { tabs=Boolean.parseBoolean(arg(q,1)); yield result(); }
            case "ready","busy" -> {
                ready=q[0].equals("ready");
                if (!ready) promptText="";
                yield result();
            }
            case "received" -> { unclaimed.values().remove(arg(q,1)); yield result(); }
            case "reading" -> { reading=Boolean.parseBoolean(q[1]); yield result(); }
            case "web" -> {
                if (web==null) web=new Web(session.metrics());
                yield web.call(q);
            }
            case "paint" -> {
                DisplayWall.terminalImage(TerminalViewport.size(node),q).apply(node);
                yield result();
            }
            case "editor" -> { editor=Drive.clean(q[1]); yield result(); }
            case "promptEdit","promptDraft" -> {
                promptText=clipped(arg(q,1),16384);
                if (q[0].equals("promptEdit")) promptEdit++;
                yield result();
            }
            case "document" -> {
                yield result(focused!=null && focused.document(this,Drive.clean(q[1]),q[2]));
            }
            case "label" -> {
                node.drive.setLabel(q.length>1?q[1]:null);
                node.changed(w);
                yield node.drive.hasLabel()?result(node.drive.label):result();
            }
            case "clock","timer","cancel" -> timers.call(q);
            case "epoch" -> result(Timekeeping.epoch(q[1],time(w)),1000.0/w.getTps());
            case "date","timestamp" -> Timekeeping.call(q);
            case "alarm" -> {
                double hours=Double.parseDouble(q[1]);
                if (!Double.isFinite(hours) || hours<0 || hours>=24) throw new IllegalArgumentException("Number out of range");
                int id=nextAlarm++;
                long now=time(w);
                long due=now-Math.floorMod(now,86400000)+(long)(hours*3600000);
                alarms.put(id,due>now?due:due+86400000);
                yield result(id);
            }
            case "cancelAlarm" -> {
                alarms.remove((int)(long)Double.parseDouble(q[1]));
                yield result();
            }
            case "file" -> guestFile(w,q);
            case "commands" -> directives.call(w,q,session.metrics());
            case "devices" -> {
                if (q.length==1) yield directory=Devices.directory(w,this);
                // A saved Lua method still targets this name, even after a device swap.
                var port=Devices.find(w,this).get(q[1]);
                yield port==null?result():result(port.types(),port.methods());
            }
            case "peripheral" -> Devices.call(w,this,q);
            case "library" -> libraries.call(node.id(),q);
            case "signal" -> signal(w,q);
            case "rover" -> {
                int fuel=node.fuel();
                var response=Rover.act(w,this,q);
                if (Rover.queued(q)) { properties=null; directory=null; radios=Map.of(); }
                if ("true".equals(arg(response,1)) && Rover.timed(q)
                        && (!q[1].equals("refuel") || node.fuel()!=fuel)) nextStroke=ticks+Rover.actionTicks(w);
                yield response;
            }
            case "pocket" -> Equipment.pocket(w,this,q);
            case "rednet","locate" -> Modems.message(w,this,q);
            default -> throw new IllegalArgumentException("Unknown request");
        };
    }

    private int bundled(World w,long position,Direction side) {
        long neighbour=offset(position,side);
        int bits;
        if (BUNDLE_DRIVER && SignalInputs.hasDriver()) {
            bits=SignalInputs.bundled(w,position,side);
        } else {
            var other=GlyphNode.at(w,neighbour);
            bits=other==null?0:other.bundled[side.opposite().ordinal()];
        }
        return bits!=0 && accessible(w,neighbour,side)?bits:0;
    }

    private String[] signal(World w,String[] q) {
        GlyphNode target=q[1].isEmpty()?node:Devices.resolve(w,this,q[1]).glyph();
        if (target==null || target.pocket() || target!=node && !target.kind.equals("Signal_Relay"))
            throw new IllegalArgumentException("No signal interface");
        Direction side=Devices.face(w,target,q[3]);
        int shift=side.ordinal()*4;
        long p=target.pos;
        return switch (q[2]) {
            case "getInput" -> result(SignalInputs.level(w,x(p),y(p),z(p),side));
            case "getOutput" -> result(target.output(side));
            case "set" -> {
                target.outputs=(target.outputs & ~(15<<shift)) | integer(q,4,0,0,15)<<shift;
                yield result(0);
            }
            case "bundle" -> { target.bundled[side.ordinal()]=integer(q,4,0,0,65535); yield result(0); }
            case "getBundledOutput" -> result(target.bundled[side.ordinal()]);
            case "getBundledInput" -> result(bundled(w,p,side));
            default -> throw new IllegalArgumentException("Unknown signal method");
        };
    }

    String edit(World world,String path,String source) {
        String[] result=file(world,new String[]{"fs",source==null?"load":"save",path,source});
        return arg(result,1);
    }

    record Draft(String volume,String text) {}
    Draft draft(World world,String path) {
        var target=locate(world,Devices.mounts(world,this),path,true);
        if (target.volume.directory(target.path)) throw new IllegalArgumentException("Choose a file");
        if (target.volume.readOnly(target.path)) throw new IllegalArgumentException("Read-only file");
        return new Draft(volumeKey(target.dock,target.volume),target.volume.read(target.path));
    }

    synchronized void saveDraft(World world,String path,Draft before,String text) {
        if (!before.equals(draft(world,path)))
            throw new IllegalArgumentException("File or disk changed. Copy your draft before reopening.");
        edit(world,path,text);
    }

    private record Location(Drive volume,GlyphNode dock,String path,boolean readOnly) {}

    private Location locate(World world,Map<String,GlyphNode> mounts,String path,boolean writable) {
        String prefix=path.split("/",2)[0];
        var extension=extensions.get(prefix);
        if (extension!=null) {
            if (writable) throw new IllegalArgumentException("Read-only drive");
            return new Location(extension,null,path.substring(Math.min(path.length(),prefix.length()+1)),true);
        }
        boolean rom=prefix.equals("rom");
        var dock=mounts.get(prefix);
        if (dock==null && !rom) return new Location(node.drive,null,path,false);
        boolean readOnly=rom || Devices.capacity(dock)==0;
        if (readOnly && writable) throw new IllegalArgumentException("Read-only drive");
        var disk=rom?Rom.volume(node):Devices.disk(world,dock);
        if (disk==null) throw new IllegalArgumentException("Disk removed");
        return new Location(disk,dock,path.substring(Math.min(path.length(),prefix.length()+1)),readOnly);
    }

    private void commit(World w,Location location,Drive disk) {
        if (location.readOnly) throw new IllegalArgumentException("Read-only drive");
        if (location.dock!=null) Devices.storeDisk(w,location.dock,disk);
        else { node.drive=disk; node.changed(w); }
    }

    String protect(World world,String name,boolean enable,java.util.function.Predicate<GlyphNode> permitted) {
        String path=Drive.clean(name);
        if (path.isEmpty() && !name.equals("/")) throw new IllegalArgumentException("Choose a file, a directory or /");
        Location loc=locate(world,Devices.mounts(world,this),path,true);
        if (loc.dock!=null && !permitted.test(loc.dock)) throw new IllegalArgumentException("Dock access denied");
        if (loc.volume.protect(loc.path,enable)) commit(world,loc,loc.volume);
        return loc.volume.readOnly(loc.path)?"Read-only":"Writable";
    }

    private String[] transfer(World w,String from,String to,boolean move) {
        var mounts=Devices.mounts(w,this);
        Location src=locate(w,mounts,from,move),dst=locate(w,mounts,to,true);
        // The computer root contains its mount points, including a newly inserted Disk.
        if (from.isEmpty() && dst.dock!=null && !dst.volume.exists(dst.path))
            throw new IllegalArgumentException("Recursive copy");
        boolean same=src.dock==dst.dock && !src.readOnly;
        var next=src.volume.transfer(src.path,same?src.volume:dst.volume,dst.path,Devices.capacity(dst.dock),move);
        commit(w,dst,next);
        if (move && !same) {
            src.volume.delete(src.path);
            commit(w,src,src.volume);
        }
        if (move) links(src.dock,src.volume).relocate(src.path,same?dst.path:null);
        return result();
    }

    private static String fileError(String message) {
        return switch (message) {
            case "Drive full" -> "Out of space";
            case "Read-only drive","Cannot delete root" -> "Access denied";
            default -> message;
        };
    }

    /** Lua reports paths from the computer's root, including a removable drive prefix. */
    private String[] guestFile(World w,String[] q) {
        try { return file(w,q); }
        catch (IllegalArgumentException failure) {
            String op=q[1],path=q[2],message=failure.getMessage();
            if (op.equals("copy") && (message.equals("Read-only drive") || message.equals("Already exists")))
                path=q[3];
            message=switch (message) {
                case "File not found" -> "No such file";
                case "Parent is a file" -> "Not a directory";
                case "Already exists","Name already in use" -> "File exists";
                case "Is a directory" -> arg(q,3).startsWith("r")?"Not a file":"Cannot write to directory";
                case "Recursive copy" -> "Can't "+op+" a directory inside itself";
                case "Invalid file name" -> "Invalid Path";
                default -> fileError(message);
            };
            throw new IllegalArgumentException(op.equals("move") || op.equals("update")?message:"/"+path+": "+message);
        }
    }

    private String[] file(World w,String[] q) {
        String op=q[1],path=Drive.clean(q[2]);
        if (op.equals("move") || op.equals("copy")) return transfer(w,path,Drive.clean(q[3]),op.equals("move"));
        String prefix=path.split("/",2)[0];
        Drive extension=extensions.get(prefix);
        if (extension!=null) return Rom.readOnly(extension,prefix,
            path.substring(Math.min(path.length(),prefix.length()+1)),op,arg(q,3));
        if (prefix.equals("rom")) return Rom.request(node,path.length()<=3?"":path.substring(4),op,arg(q,3));
        var mounts=w==null?Map.<String,GlyphNode>of():Devices.mounts(w,this);
        boolean handle=op.equals("valid") || op.equals("refresh") || op.equals("update");
        // An old internal path can become the name of a new mount after a rename.
        GlyphNode dock=handle && q[3].startsWith("internal/")?null:mounts.get(prefix);
        Drive drive=dock==null?node.drive:Devices.disk(w,dock);
        if (drive==null) throw new IllegalArgumentException("Disk removed");
        if (dock!=null) path=path.substring(Math.min(path.length(),prefix.length()+1));
        int capacity=Devices.capacity(dock);
        if (handle) {
            String volume=volumeKey(dock,drive);
            if (capacity==0) {
                if (!volume.equals(q[3])) return result("closed");
            } else {
                if (!q[3].startsWith(volume+"/")) return result("closed");
                path=links(dock,drive).path(q[3].substring(volume.length()+1));
                if (path==null) return result("closed");
            }
            if (op.equals("valid")) return result("ok");
            if (op.equals("refresh")) {
                String content=drive.read(path);
                return content==null?result("closed"):result("ok",content);
            }
        }
        if (capacity==0) {
            var reply=Rom.readOnly(drive,prefix,path,op,arg(q,3));
            if (op.equals("open")) reply[2]=volumeKey(dock,drive);
            return reply;
        }
        if (op.equals("update")) {
            int end=drive.update(path,integer(q,4,0,-1,Wire.MAX_VOLUME),q[5],capacity);
            if (end<0) return result("closed");
            if (!q[5].isEmpty()) {
                if (w==null) filesChanged.set(true);
                else if (dock==null) node.changed(w);
                else {
                    var saved=Devices.storeDisk(w,dock,drive);
                    mediaWriter=dock.writer(w,saved,drive,q[3],path,capacity);
                }
            }
            return result("ok",end);
        }
        switch (op) {
            case "load","save","create" -> {
                if (op.equals("create") && drive.exists(path)) throw new IllegalArgumentException("File already exists");
                if (dock==null && prefix.matches("disk[0-9]*") && !drive.exists(prefix))
                    throw new IllegalArgumentException("Disk not mounted");
                if (op.equals("load")) {
                    String contents=drive.read(path);
                    if (contents==null) throw new IllegalArgumentException("File not found");
                    return result(contents);
                }
                if (path.isEmpty()) throw new IllegalArgumentException("Choose a file name");
                drive.put(path,q[3],capacity);
            }
            case "entries" -> {
                if (dock!=null || !path.isEmpty()) return drive.entries(path,null);
                var names=new HashSet<>(mounts.keySet());
                names.addAll(extensions.keySet());
                return drive.entries(path,names);
            }
            case "list" -> {
                var items=drive.list(path);
                if (dock==null && path.isEmpty()) { items.add("rom"); items.addAll(mounts.keySet()); items.addAll(extensions.keySet()); }
                return strings(items);
            }
            case "drive" -> {
                if (!drive.exists(path)) return result();
                return result(dock==null?"hdd":prefix);
            }
            case "free" -> { return result(Math.max(0,capacity-drive.used())); }
            case "capacity" -> { return result(capacity); }
            case "size" -> {
                if (!drive.exists(path)) throw new IllegalArgumentException("File not found");
                return result(drive.size(path));
            }
            case "attributes" -> { return drive.attributes(path,false); }
            case "dir" -> { return result(drive.directory(path)); }
            case "exists" -> { return result(drive.exists(path)); }
            case "readonly" -> { return result(drive.readOnly(path)); }
            case "delete" -> drive.delete(path);
            case "mkdir" -> drive.put(path,null,capacity);
            case "write" -> {
                if (!q[4].equals(volumeKey(dock,drive))) throw new IllegalArgumentException("Disk changed");
                drive.put(path,q[3],capacity);
            }
            case "open" -> {
                if (!q[3].equals("r") && !q[3].equals("rb")) drive.requireWritable(path);
                if (drive.directory(path)) throw new IllegalArgumentException("Is a directory");
                String contents=q[3].startsWith("w")?null:drive.read(path);
                if (q[3].startsWith("r") && contents==null) throw new IllegalArgumentException("File not found");
                if (contents!=null && !q[3].startsWith("w")) return opened(dock,drive,path,contents,capacity);
                drive.put(path,"",capacity);
            }
            default -> throw new IllegalArgumentException("Unknown file operation");
        }
        if (dock!=null) Devices.storeDisk(w,dock,drive);
        else if (w==null) filesChanged.set(true);
        else node.changed(w);
        if (op.equals("delete")) links(dock,drive).relocate(path,null);
        return op.equals("open")?opened(dock,drive,path,"",capacity):result();
    }

    private FileLinks links(GlyphNode dock,Drive drive) {
        return dock==null?localFiles:dock.mediaFiles(drive);
    }

    private String[] opened(GlyphNode dock,Drive drive,String path,String data,int capacity) {
        return result(data,volumeKey(dock,drive)+"/"+links(dock,drive).open(path),capacity);
    }

    private String volumeKey(GlyphNode dock,Drive drive) {
        if (dock==null) return "internal/"+drive.serial;
        // Reinserting a disk with the same number must never revive an old handle.
        var files=dock.mediaFiles(drive);
        var previous=mounted.get(dock.pos);
        if (previous==null || previous.files!=files) {
            previous=new Medium(files,++nextMount);
            mounted.put(dock.pos,previous);
        }
        return "media/"+previous.generation;
    }
}
