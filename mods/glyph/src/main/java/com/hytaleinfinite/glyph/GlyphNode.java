package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.*;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Only durable hardware is encoded. Programs restart from startup.lua after a reload. */
public final class GlyphNode implements Component<ChunkStore>, ItemPorts {
    static ComponentType<ChunkStore,GlyphNode> type;
    public static final BuilderCodec<GlyphNode> CODEC = BuilderCodec.builder(GlyphNode.class,GlyphNode::new)
        .append(new KeyedCodec<>("Kind",Codec.STRING),(d,v)->d.kind=v,d->d.kind).add()
        .append(Drive.KEY,(d,v)->d.drive=v,d->d.drive).add()
        .append(new KeyedCodec<>("Contents",SimpleItemContainer.CODEC),(d,v)->d.bay=v,GlyphNode::savedBay).add()
        .append(new KeyedCodec<>("PressPage",Codec.STRING_ARRAY),(d,v)->d.page=Devices.Page.read(v),
            d->d.page==null?new String[0]:d.page.save()).add()
        .append(new KeyedCodec<>("PressColour",Codec.INTEGER),(d,v)->d.pressColour=v&15,d->d.pressColour).add()
        .append(new KeyedCodec<>("Active",Codec.BOOLEAN),(d,v)->d.active=v,d->d.active).add()
        .append(new KeyedCodec<>("AutoStart",Codec.BOOLEAN),(d,v)->d.autoStart=v,d->d.autoStart).add()
        .append(new KeyedCodec<>("HiddenFaces",Codec.INTEGER),(d,v)->d.hiddenFaces=v&63,d->d.hiddenFaces).add()
        .append(new KeyedCodec<>("PortNames",Codec.STRING_ARRAY),(d,v)->d.portNames=v.length==6?v:null,
            d->d.portNames==null?new String[0]:d.portNames).add()
        .append(new KeyedCodec<>("FittedCable",Codec.BOOLEAN),(d,v)->d.fittedCable=v,d->d.fittedCable).add()
        .append(new KeyedCodec<>("OpenPage",Codec.INTEGER),(d,v)->d.openPage=Math.clamp(v,0,Prints.LIMIT-1),d->d.openPage).add()
        .append(new KeyedCodec<>("Operator",Codec.STRING),(d,v)->d.operator=v,d->d.operator).add()
        // Only the placed block is saved with approval. Drive is the transferable item data.
        .append(new KeyedCodec<>("RunicApproval",Codec.STRING_ARRAY),(d,v)->d.approval=Directives.Approval.read(v),
            d->d.approval==null?new String[0]:d.approval.save()).add()
        .append(new KeyedCodec<>("Directive",Codec.STRING),(d,v)->d.directive=Machine.clipped(v,512),d->d.directive).add()
        .append(new KeyedCodec<>("Selected",Codec.INTEGER),(d,v)->d.selected=Math.clamp(v,0,15),d->d.selected).add()
        .append(new KeyedCodec<>("Screen",Codec.STRING),(d,v)->d.screen=v,d->d.monitor() || d.sign()?d.screen:"").add()
        .append(new KeyedCodec<>("Ink",Codec.STRING),(d,v)->d.ink=v,d->d.monitor()?d.ink:"").add()
        .append(new KeyedCodec<>("Paper",Codec.STRING),(d,v)->d.paper=v,d->d.monitor()?d.paper:"").add()
        .append(new KeyedCodec<>("PanelScale",Codec.INTEGER),(d,v)->d.scale=Math.clamp(v,1,10),d->d.scale).add()
        .append(new KeyedCodec<>("PanelLayout",Codec.INTEGER),(d,v)->d.panelLayout=v,d->d.panelLayout).add()
        .append(new KeyedCodec<>("FineGrid",Codec.BOOLEAN),(d,v)->d.fineGrid=v,d->d.fineGrid).add()
        .append(new KeyedCodec<>("Palette",Codec.STRING),(d,v)->{ if (GlyphPalette.valid(v)) d.palette=v; },d->d.palette).add()
        .append(new KeyedCodec<>("PanelTones",Codec.STRING),(d,v)->d.tones=DisplayTones.load(v),
            d->d.tones.encoded()).add()
        .append(new KeyedCodec<>("PanelPen",Codec.INT_ARRAY),(d,v)->d.pen=DisplayWall.Pen.read(v),
            d->d.monitor()?d.pen.save():new int[0]).add()
        .afterDecode(d -> {
            // Saves before wall layouts were recorded always used the fine grid.
            if (d.monitor() && d.panelLayout==0 && !d.screen.isEmpty()) d.fineGrid=true;
            if (d.monitor()) d.pen.restore(d);
        })
        .build();

    String kind="", operator="", screen="", ink="", paper="", directive="";
    String palette=GlyphPalette.NATIVE;
    DisplayTones tones=DisplayTones.EMPTY;
    int scale=2, cursor=-1, cursorInk, panelLayout;
    boolean checkWall;
    long retryWall;
    DisplayWall.Pen pen=DisplayWall.Pen.DEFAULT;
    boolean active, moving, fineGrid, fittedCable;
    boolean autoStart, startPending;
    Drive drive;
    private SimpleItemContainer bay;
    int selected, animation, outputs, hiddenFaces, cableMask=-1;
    long creativeBreakTick=Long.MIN_VALUE;
    private int pose=-1,stroke;
    private String[] portNames;
    final int[] bundled=new int[6];
    long pos, lastTick=Long.MIN_VALUE;
    Machine machine;
    Directives.Approval approval;
    ComputerDirectory.Identity identity;
    java.util.Set<Integer> channels;
    private java.util.Set<Machine> clients;

    void listen(Machine m) {
        if (clients==null) clients=new java.util.HashSet<>();
        clients.add(m);
    }

    void leave(Machine m) {
        if (clients!=null) clients.remove(m);
    }

    // Discovery can invalidate a listener as soon as a claim or port changes.
    List<Machine> listeners() { return clients==null?List.of():List.copyOf(clients); }
    final java.util.Map<String,ChimeStream> chimes=new java.util.HashMap<>();
    Glass.Frame frame;
    DisplayUpdates.Pending waitingScreen;
    private int glassState=-1;
    private ItemStack mounted;
    private long diskWriteTick=Long.MIN_VALUE;

    DiskTray.Writer writer(World world,ItemStack saved,Drive disk,String token,String path,int capacity) {
        if (!(bay instanceof DiskTray tray)) return null;
        var writer=tray.begin(saved,disk,token,path,capacity);
        if (writer!=null) diskWriteTick=world.getTick();
        return writer;
    }
    private String mediumId;
    private FileLinks mediumFiles;
    private PrintFrame printFrame;
    int openPage;
    Runnable savePocket;
    Handheld.Handle holder;
    ScriptStand mount;
    private ScriptStand lectern;
    String failure="";
    Devices.Page page;
    int pressColour=15;

    public static GlyphNode at(World world,int x,int y,int z) { return BlockEntities.get(type,world,x,y,z); }
    static GlyphNode at(World world,long pos) { return at(world,x(pos),y(pos),z(pos)); }
    public boolean rover() { return kind.endsWith("Rover"); }
    boolean computer() { return rover() || kind.endsWith("Terminal"); }
    boolean monitor() { return kind.endsWith("Display"); }
    boolean radio() { return kind.equals("Radio") || kind.equals("Rift_Radio"); }
    boolean sign() { return kind.equals("Copper_Sign"); }
    boolean stand() { return kind.equals("Script_Stand"); }
    boolean picture() { return stand() || kind.equals("Print_Frame"); }
    ScriptStand desk() {
        if (lectern==null) lectern=new ScriptStand(this);
        return lectern;
    }
    public GlyphNode mountedPocket(World world) { return lectern==null?null:lectern.device(world); }
    PrintFrame exhibit() {
        if (printFrame==null) printFrame=new PrintFrame();
        return printFrame;
    }
    boolean glass() { return monitor() || kind.endsWith("Terminal") && !pocket(); }
    boolean pocket() { return kind.contains("Pocket"); }
    boolean runic() { return kind.equals("Runic_Terminal"); }
    boolean gilded() { return runic() || kind.startsWith("Gilded"); }
    boolean cable() { return kind.equals("Data_Cable"); }
    boolean plate() { return kind.equals("Link_Plate"); }
    boolean wired() { return cable() || link(); }
    boolean link() { return kind.equals("Link_Port") || plate(); }
    boolean shares(int index) {
        return (!plate() || fittedCable && index==Direction.DOWN.ordinal()) && (hiddenFaces&(1<<index))==0;
    }
    boolean shares(World world,Direction face) {
        if (plate()) return face==LinkPlate.mount(world,pos) && shares(0);
        return shares(face.toLocal(Blocks.rotation(world,x(pos),y(pos),z(pos))).ordinal());
    }

    // Names belong to a socket, not to block coordinates or a viewing computer.
    String address(World w,Direction face,String types) {
        int index=plate()?0:face.toLocal(Blocks.rotation(w,x(pos),y(pos),z(pos))).ordinal();
        if (portNames==null) portNames=new String[]{"","","","","",""};
        int space=types.indexOf(' ');
        String type=space<0?types:types.substring(0,space);
        String saved=portNames[index];
        if (saved!=null && saved.lastIndexOf('_')==type.length() && saved.startsWith(type)) {
            try {
                int id=Integer.parseInt(saved.substring(type.length()+1));
                if (id>=0) {
                    DeviceNumbers.observe("peripheral."+type,id);
                    return saved;
                }
            } catch (NumberFormatException ignored) {}
        }
        portNames[index]=type+"_"+DeviceNumbers.next("peripheral."+type);
        changed(w);
        return portNames[index];
    }

    void toggleShare(World world,int index) {
        if (!link() || index<0 || index>=6 || plate() && index!=Direction.DOWN.ordinal()) return;
        hiddenFaces^=1<<index;
        changed(world);
        animate(world,0);
    }

    void transmit(World world) {
        if (animation==0 && (link() || kind.equals("Radio"))) animate(world,0);
    }

    boolean tuned() { return channels!=null && !channels.isEmpty(); }

    private void updateLamps(World world) {
        int state=tuned()?1:0;
        if (pose==state || GlyphNode.at(world,pos)!=this) return;
        if (plate() && fittedCable) {
            // A wired plate has a distinct hitbox and model for every set of neighbours.
            if (cableMask<0) return;
            if (!Blocks.setState(world,x(pos),y(pos),z(pos),LinkPlate.state(this,cableMask))) return;
        } else if (!Blocks.setState(world,x(pos),y(pos),z(pos),state==0?Blocks.DEFAULT_STATE:"Listening")) return;
        pose=state;
    }
    boolean dock() { return kind.equals("Disk_Dock"); }
    FileLinks mediaFiles(Drive drive) {
        String item=inventory().getItemStack((short)0).getItemId();
        String id=(DiskColours.writable(item)?"Glyph_Disk":item)+"/"+drive.serial;
        if (!id.equals(mediumId)) {
            mediumId=id;
            mediumFiles=new FileLinks();
        }
        return mediumFiles;
    }
    void forgetMedium() {
        mediumId=null;
        mediumFiles=null;
    }
    boolean occupied(int first,int end) {
        if (bay!=null) for (short i=(short)first;i<end;i++)
            if (!ItemStack.isEmpty(bay.getItemStack(i))) return true;
        return false;
    }
    private void updateTray(World world) {
        int state;
        String name;
        if (dock()) {
            // Only bytes changed. Reading the tray again for its lamp in this
            // same tick would force the writer to remount after each byte.
            if (diskWriteTick==world.getTick()) return;
            state=!occupied(0,1)?0:Devices.medium(bay.getItemStack((short)0))?1:2;
            // A fresh Disk gains its identity in a standalone Dock, even before a Terminal boots.
            var stack=state==1?bay.getItemStack((short)0):null;
            if (stack==null) forgetMedium();
            if (stack!=mounted) {
                if (stack!=null && DiskColours.writable(stack.getItemId())) Devices.disk(world,this);
                mounted=state==1?bay.getItemStack((short)0):null;
            }
            name=state==1?"Loaded":"Invalid";
            int ink=stack==null?0:DiskColours.index(stack.getItemId());
            if (ink>0 && ink!=12) {
                state=2+ink;
                name="Loaded"+ink;
            }
        } else {
            // inventory() migrates old eight-slot trays before we look at the two rows.
            if (bay!=null && bay.getCapacity()!=PRESS_SIZE) inventory();
            state=(occupied(1,PRESS_OUTPUT)?1:0) | (occupied(PRESS_OUTPUT,PRESS_SIZE)?2:0);
            name=state==1?"Paper":state==2?"Printed":"Both";
        }
        if (pose==state) return;
        if (!Blocks.setState(world,x(pos),y(pos),z(pos),state==0?Blocks.DEFAULT_STATE:name)) return;
        if (dock() && state!=0 && state!=2 && pose>=0) animate(world,0);
        pose=state;
    }
    boolean press() { return kind.equals("Press"); }
    static final short PRESS_OUTPUT=7, PRESS_SIZE=13;
    int slots() { return rover()?16:press()?PRESS_SIZE:dock() || picture()?1:0; }
    public String screen() { return screen; }

    /** Glyph 10 is drawable. Only the extra byte between fixed-width rows is a separator. */
    String[] lines() { return lines(screen,ink); }
    String[] lines(String screen,String ink) {
        // A Frame may omit a trailing run of black ink in its saved pigment string.
        int cells=picture() && screen.length()==21*26-1?21*25:ink.length();
        int height=screen.length()-cells+1;
        if (height<=0 || height>255 || cells==0 || cells%height!=0) return screen.split("\n",-1);
        int width=cells/height;
        var lines=new String[height];
        for (int row=0,at=0;row<height;row++,at+=width+1)
            lines[row]=screen.substring(at,at+width);
        return lines;
    }
    public String palette() { return palette; }
    public String status() { return machine!=null ? machine.ready?"Ready":"Running" : failure.isEmpty()?"Off":failure; }
    public int id() { return drive==null?-1:drive.serial; }
    public int fuel() { return drive==null?0:drive.fuel; }
    public int output(Direction face) { return outputs >>> (4*face.ordinal()) & 15; }
    public String file(String name) { return drive==null?null:drive.read(Drive.clean(name)); }

    private SimpleItemContainer savedBay() {
        if (bay instanceof DiskTray tray) tray.finish();
        return bay;
    }

    public SimpleItemContainer inventory() {
        if (dock() && !(bay instanceof DiskTray)) bay=bay==null?new DiskTray():new DiskTray(bay);
        if (bay==null) bay=new SimpleItemContainer((short)slots());
        else if (press() && bay.getCapacity()==8) {
            // Preserve the old ink/paper stacks and shift the six output slots together.
            var expanded=new SimpleItemContainer(PRESS_SIZE);
            for (short i=0;i<8;i++) {
                var stack=bay.getItemStack(i);
                if (!ItemStack.isEmpty(stack)) expanded.setItemStackForSlot((short)(i<2?i:i+5),stack,false);
            }
            bay=expanded;
        }
        return bay;
    }

    boolean accepts(int slot,ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        if (rover()) return true;
        String id=stack.getItemId();
        if (dock()) return Devices.medium(stack);
        if (stand()) return stack.getQuantity()==1 && (Handheld.pocket(id) || Prints.pages(stack).length>0);
        if (picture()) return stack.getQuantity()==1 && (RoverItem.supports(id) || Prints.pages(stack).length>0);
        return press() && (slot==0 && id.equals("Glyph_Ink") || slot>=1 && slot<PRESS_OUTPUT
            && (id.equals("Glyph_Paper") || id.equals("Glyph_Print")));
    }

    @Override public ItemPort port(Direction side) {
        if (slots()==0) return null;
        if (rover()) return ContainerPort.of(inventory());
        return trayPort(press()?side:null,false);
    }

    /** Physical chutes use the touched face. Inventory peripherals address the whole tray.
     * A general collector sees finished work. A directed pull can recover the matching input. */
    private ItemPort trayPort(Direction side,boolean productsOnly) {
        boolean press=press();
        short first=!press || side==null?0:side==Direction.UP?1:side==Direction.DOWN?PRESS_OUTPUT:0;
        short end=!press?1:side==null || side==Direction.DOWN?PRESS_SIZE:side==Direction.UP?PRESS_OUTPUT:1;
        short inputEnd=press && end>PRESS_OUTPUT?PRESS_OUTPUT:end;
        short takeFrom=press && (side==null || productsOnly)?PRESS_OUTPUT:first;
        return new ItemPort() {
            @Override public boolean canInsert() { return first<inputEnd; }
            @Override public boolean canExtract() { return takeFrom<end; }
            @Override public ItemPort outputsOnly() {
                return takeFrom==first && press && first<PRESS_OUTPUT ? trayPort(side,true) : this;
            }
            @Override public int insert(ItemStack stack,boolean simulate) {
                if (ItemStack.isEmpty(stack)) return 0;
                int remaining=stack.getQuantity();
                for (short slot=first;remaining>0 && slot<inputEnd;slot++) {
                    if (!accepts(slot,stack)) continue;
                    remaining-=Inventory.insert(inventory(),slot,stack,remaining,simulate);
                }
                return stack.getQuantity()-remaining;
            }
            @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
                for (short i=takeFrom;i<end && max>0;i++) {
                    var item=inventory().getItemStack(i);
                    if (ItemStack.isEmpty(item) || !filter.test(item)) continue;
                    int n=Math.min(max,item.getQuantity());
                    if (simulate || inventory().removeItemStackFromSlot(i,n).succeeded()) return item.withQuantity(n);
                }
                return null;
            }
        };
    }

    List<ItemStack> drops() {
        if (moving) return List.of();
        if (plate() && fittedCable) return List.of(new ItemStack(LinkPlate.CABLE));
        var items=bay==null?List.<ItemStack>of():Containers.stacks(bay);
        if (page==null) return items;
        var all=new java.util.ArrayList<>(items);
        all.add(page.item());
        return all;
    }

    void changed(World world) {
        if (drive!=null && computer()) drive.backup();
        if (savePocket!=null) savePocket.run();
        else BlockEntities.markChanged(world,x(pos),y(pos),z(pos));
    }

    void ensureDrive(World world) {
        if (drive==null) drive=new Drive();
        if (drive.assign(false) || !drive.configured) {
            Equipment.configure(this);
            changed(world);
        }
    }

    public void save(World world,String path,String data) {
        ensureDrive(world);
        String clean=Drive.clean(path);
        if (clean.isEmpty()) throw new IllegalArgumentException("Choose a file name");
        if (clean.equals("rom") || clean.startsWith("rom/")) throw new IllegalArgumentException("Read-only drive");
        drive.put(clean,data,Drive.INTERNAL);
        changed(world);
    }

    public boolean autoStart() { return autoStart; }

    /** The setting belongs to the placed machine, never the dropped drive. */
    public void autoStart(World world,boolean enabled) {
        if (!computer() || pocket() || enabled && runic() && approval==null) return;
        autoStart=enabled;
        startPending=enabled && !active;
        changed(world);
    }

    public void boot(World world,UUID actor) {
        if (!computer()) return;
        startPending=false;
        stop();
        ensureDrive(world);
        if (actor!=null) operator=actor.toString();
        active=true;
        failure=screen=ink=paper="";
        palette=GlyphPalette.NATIVE;
        cursor=-1;
        machine=new Machine(world,this,actor);
        if (glass()) animate(world,0);
        changed(world);
    }

    public void powerOff(World world) { stop(); active=false; startPending=false; screen=""; changed(world); }
    void stop() {
        if (bay instanceof DiskTray tray) tray.finish();
        if (lectern!=null) lectern.close();
        chimes.values().forEach(ChimeStream::stop);
        chimes.clear();
        if (machine!=null) machine.close();
        machine=null;
        outputs=0;
        java.util.Arrays.fill(bundled,0);
    }

    /** Publish a read-only group of Latin-1 files on the powered machine.
     * Call on its world thread and close the registration to unmount. */
    public Peripherals.Registration mount(String name,java.util.Map<String,String> files) {
        if (machine==null) throw new IllegalStateException("Power on first");
        return machine.mount(name,files);
    }

    public boolean event(String... args) { return machine!=null && machine.offer(args); }

    void copyTo(GlyphNode d) {
        d.kind=kind;
        d.drive=drive==null?null:drive.copy();
        d.active=active;
        d.autoStart=autoStart;
        d.hiddenFaces=hiddenFaces;
        d.portNames=portNames==null?null:portNames.clone();
        d.fittedCable=fittedCable;
        d.openPage=openPage;
        d.page=page==null?null:Devices.Page.read(page.save());
        d.pressColour=pressColour;
        d.operator=operator;
        d.approval=approval;
        d.directive=directive;
        d.selected=selected;
        d.screen=screen;
        d.ink=ink;
        d.paper=paper;
        d.scale=scale;
        d.panelLayout=panelLayout;
        d.fineGrid=fineGrid;
        d.palette=palette;
        d.tones=tones;
        d.cursor=cursor;
        d.cursorInk=cursorInk;
        d.pen=pen;
        if (bay!=null) d.bay=bay.clone();
    }

    @Override public GlyphNode clone() {
        var d=new GlyphNode();
        copyTo(d);
        return d;
    }

    void animate(World world,int stroke) {
        this.stroke=stroke;
        if (rover()) {
            animation=Rover.actionTicks(world)+1;
            animateRover(world);
        } else animation=Math.max(1,world.getTps()/2);
    }

    private boolean listening(int form,String side) {
        if (machine==null || form!=6 && form!=7) return false;
        var open=machine.channels.get(side);
        return open!=null && !open.isEmpty();
    }

    private void animateRover(World world) {
        int left=Equipment.form(drive.left),right=Equipment.form(drive.right);
        int nextPose=(drive.finish()<<8)|(left<<4)|right;
        int x=x(pos),y=y(pos),z=z(pos);
        var frames=BlockFrames.of(world);
        int lights=(listening(left,"left")?1:0) | (listening(right,"right")?2:0);
        int idle=63+32*lights;
        int bank=(right+(drive.inverted()?11:0))*256;
        if (pose==nextPose && animation==0 && frames.frame(x,y,z)==bank+idle) return;
        if ((pose<0 || pose>>4!=nextPose>>4) &&
            !Blocks.setState(world,x,y,z,RoverCoat.rig(drive.finish(),left))) return;
        pose=nextPose;
        if (animation>0) animation--;
        // Hold inside the visibility interval. Its first frame can show the previous tool
        // on a newly streamed block. Both arms and the tracks are at rest between strokes.
        float frame=animation==0 ? idle : stroke*32+30f*(1f-animation/(float)Rover.actionTicks(world));
        frames.hold(x,y,z,bank+frame);
        if (animation==0) stroke=0;
    }

    void tick(World world,long position) {
        if (lastTick==world.getTick()) return;
        lastTick=world.getTick();
        pos=position;
        for (var stream:chimes.values()) stream.tick(world,this);
        if (press() || dock()) updateTray(world);
        if (picture()) exhibit().sync(world,this);
        if (stand()) desk().tick(world);
        if (checkWall && world.getTick()>=retryWall) DisplayWall.validate(world,this);
        if (rover() && drive!=null && drive.configured) animateRover(world);
        else if (animation>0) {
            var frames=BlockFrames.of(world);
            animation=Math.max(0,animation-1);
            frames.hold(x(pos),y(pos),z(pos),animation==0?0:30f*(1f-animation/(float)Math.max(1,world.getTps()/2)));
            if (animation==0) frames.letGo(x(pos),y(pos),z(pos));
        }
        if ((cable() || plate()) && (cableMask<0 && (cable() || fittedCable) || Math.floorMod(pos+lastTick,10)==0))
            LinkPlate.refresh(world,this);
        if (link() || radio()) updateLamps(world);
        // One attempt per load. A shutdown or failed startup must not spin.
        if (startPending) {
            startPending=false;
            if (!active && autoStart && !pocket() && (!runic() || approval!=null)) boot(world,null);
        }
        if (computer() && active) {
            if (machine==null) boot(world,null);
            machine.tick(world);
        }
        if (glass()) {
            var tile=monitor()?DisplayWall.tile(this):null;
            int state=screen.isEmpty()?0:tile==null?1:1+tile.joins();
            if (state!=glassState) {
                String key=state==0?Blocks.DEFAULT_STATE:state==1?"Live":"Wall"+(state-1);
                if (Blocks.setState(world,x(pos),y(pos),z(pos),key)) glassState=state;
            }
            if (state==0) frame=null;
        }
    }
}
