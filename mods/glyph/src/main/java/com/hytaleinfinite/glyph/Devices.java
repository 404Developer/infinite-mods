package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.*;
import com.hytaleinfinite.api.fluid.*;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** Resolve ports at the instant of each call. Never retain a removed machine's inventory. */
final class Devices {
    private Devices() {}
    static final List<String> SIDES=List.of("bottom","top","back","front","left","right");
    static Direction face(World w,GlyphNode node,String name) {
        int i=SIDES.indexOf(name);
        if (i<0) throw new IllegalArgumentException("Unknown side "+name);
        // Terminal sides are read facing the screen. Rovers and relays look outwards.
        Direction local=Direction.ALL[i];
        if (local.axis()==0 && (node.rover() || node.kind.equals("Signal_Relay"))) local=local.opposite();
        return local.toWorld(Blocks.rotation(w,x(node.pos),y(node.pos),z(node.pos)));
    }

    record Port(long pos,String types,GlyphNode glyph,ItemPort items,List<FluidPort> fluids,EnergyStorage power,
                String module,Peripherals.Device extension,DisplayWall wall) {
        Port { if (fluids==null) fluids=List.of(); }
        Port(long pos,String types,GlyphNode glyph,ItemPort items,List<FluidPort> fluids,EnergyStorage power,String module,
             Peripherals.Device extension) {
            this(pos,types,glyph,items,fluids,power,module,extension,null);
        }
        Port(long pos,String types,GlyphNode glyph,ItemPort items,List<FluidPort> fluids,EnergyStorage power,String module) {
            this(pos,types,glyph,items,fluids,power,module,null);
        }
        boolean modem() { return types.equals("modem") || types.startsWith("modem "); }
        String methods() { return GenericMethods.directory(types,extension==null?"":extension.names()); }
    }
    private static Port probe(World w,Machine m,long p,Direction facing) {
        if (p==m.node.pos || !m.accessible(w,p,facing)) return null;
        long base=Blocks.base(w,x(p),y(p),z(p));
        if (base!=p && !m.accessible(w,base,facing)) return null;
        var port=describe(w,p,facing);
        if (port==null || port.glyph==null || !port.glyph.monitor()) return port;
        var wall=DisplayWall.find(w,m,port);
        return wall==null?null:new Port(p,port.types,port.glyph,port.items,port.fluids,port.power,port.module,port.extension,wall);
    }

    // The computer or the person viewing a Link Port checks access first.
    static Port describe(World w,long p,Direction facing) {
        int x=x(p),y=y(p),z=z(p);
        if (Blocks.isClear(Blocks.type(w,x,y,z))) return null;
        GlyphNode d=GlyphNode.at(w,p);
        if (d!=null && (d.runic() || d.cable() || d.sign() || MakerHeads.head(d.kind)
                || d.kind.equals("Rune_Relay") && !Directives.RELAYS
                || d.plate() && LinkPlate.mount(w,p)!=facing.opposite())) return null;
        var types=new ArrayList<String>();
        if (d!=null) {
            String primary=switch (d.kind) {
                case "Link_Port","Link_Plate","Radio","Rift_Radio" -> "modem";
                case "Press" -> "printer";
                case "Chime" -> "speaker";
                case "Disk_Dock" -> "drive";
                case "Signal_Relay" -> "redstone_relay";
                case "Rune_Relay" -> "command";
                default -> d.monitor()?"monitor":d.rover()?"turtle":"computer";
            };
            if (!d.picture()) types.add(primary);
            if (d.link()) types.add("peripheral_hub");
        }
        var side=facing.opposite();
        var extension=d==null?Peripherals.find(w,x,y,z,side):null;
        if (extension!=null) types.add(extension.type());
        var items=GenericMethods.INVENTORY?ItemLookup.find(w,x,y,z,d!=null && d.press()?null:side):null;
        List<FluidPort> fluids=GenericMethods.FLUID_STORAGE?FluidLookup.findAll(w,x,y,z,side):List.of();
        var power=GenericMethods.ENERGY_STORAGE?EnergyLookup.find(w,x,y,z,side):null;
        if (items!=null) {
            types.add("inventory");
            // An extra view of the same stock keeps the address of the existing inventory.
            if (d==null && extension==null) {
                extension=Peripherals.inventory(w,x,y,z,side);
                if (extension!=null) types.add(extension.type());
            }
        }
        if (power!=null) types.add("energy_storage");
        if (!fluids.isEmpty()) types.add("fluid_storage");
        if (GenericMethods.SPEED && KineticNetworks.of(w).node(x,y,z)!=null) types.add("kinetic");
        if (d==null && !types.isEmpty()) {
            long base=Blocks.base(w,x,y,z);
            var block=Blocks.type(w,x(base),y(base),z(base));
            if (block!=null) {
                String id=Blocks.withoutState(block).getId();
                if (!types.contains(id)) types.add(id);
            }
        }
        return types.isEmpty()?null:new Port(p,String.join(" ",types),d,items,fluids,power,"",extension);
    }

    static Map<Long,Integer> distances(World w,Machine m,long start) {
        var visited=new LinkedHashMap<Long,Integer>();
        ArrayDeque<Long> queue=new ArrayDeque<>();
        visited.put(start,0);
        queue.add(start);
        // Follow each accessible loaded block once. A long run must not appear
        // disconnected simply because its entrance was far from the machine.
        while (!queue.isEmpty()) {
            long p=queue.removeFirst();
            var current=GlyphNode.at(w,p);
            for (Direction dir:Direction.ALL) {
                long next=offset(p,dir);
                if (visited.containsKey(next) || !LinkPlate.connects(w,current,dir)) continue;
                var d=GlyphNode.at(w,next);
                if (LinkPlate.connects(w,d,dir.opposite()) && m.accessible(w,next,dir)) {
                    visited.put(next,visited.get(p)+1);
                    queue.add(next);
                }
            }
        }
        return visited;
    }

    static Map<String,Port> remote(World w,Machine m,Set<Long> links,Long entrance) {
        var found=new LinkedHashMap<String,Port>();
        for (long p:links) {
            var port=GlyphNode.at(w,p);
            if (port==null || port.cable()) continue;
            for (Direction dir:Direction.ALL) {
                if (!port.shares(w,dir)) continue;
                long adjacent=offset(p,dir);
                // The host is local to this entrance. A second port may independently share it.
                var target=adjacent==m.node.pos && (entrance==null || p!=entrance) && m.accessible(w,adjacent,dir)
                    ?describe(w,adjacent,dir):probe(w,m,adjacent,dir);
                if (target==null || target.glyph!=null && target.glyph.wired()) continue;
                found.putIfAbsent(port.address(w,dir,target.types),target);
            }
        }
        return expandHubs(found);
    }

    private static Map<String,Port> expandHubs(Map<String,Port> found) {
        if (found.values().stream().noneMatch(p->p.extension!=null && !p.extension.remotes().isEmpty())) return found;
        for (var port:List.copyOf(found.values())) {
            if (port.extension==null) continue;
            for (var entry:new TreeMap<>(port.extension.remotes()).entrySet()) {
                var child=entry.getValue();
                found.putIfAbsent(entry.getKey(),new Port(port.pos,child.type(),null,null,null,null,"",child));
            }
        }
        return found;
    }

    static Map<String,Port> find(World w,Machine m) {
        return m.connections(w,discover(w,m,null));
    }

    private static Map<String,Port> discover(World w,Machine m,Map<Long,Set<String>> routes) {
        Map<String,Port> found=new LinkedHashMap<>();
        GlyphNode node=m.node;
        if (node.pocket()) {
            var back=Equipment.port(node,"back");
            if (back!=null) found.put("back",back);
            if (node.mount==null) return found;
        }
        var starts=new ArrayList<Long>();
        for (String name:SIDES) {
            if (node.pocket() && !name.equals("bottom")) continue;
            var fitted=Equipment.port(node,name);
            if (fitted!=null) { found.put(name,fitted); continue; }
            Direction dir=face(w,node,name);
            Port port=probe(w,m,offset(node.pos,dir),dir);
            if (port!=null) {
                found.put(name,port);
                if (port.glyph!=null && port.glyph.wired()) starts.add(port.pos);
            }
        }
        Set<Long> seen=new HashSet<>();
        for (long start:starts) {
            if (seen.contains(start)) continue;
            var links=distances(w,m,start).keySet();
            seen.addAll(links);
            // Normally a single union suffices. Listing needs the view from
            // each connected hub, since a host is hidden only at its own port.
            var entrances=starts.stream().filter(links::contains).toList();
            if (routes==null) {
                remote(w,m,links,entrances.size()==1?start:null).forEach(found::putIfAbsent);
            } else {
                for (long entrance:entrances) {
                    var visible=remote(w,m,links,entrance);
                    routes.put(entrance,visible.keySet());
                    visible.forEach(found::putIfAbsent);
                }
            }
        }
        return expandHubs(found);
    }

    // This is the public scan order. Keep physical face indices and existing
    // mount assignments independent of how Lua visits a wired network.
    private static final List<String> SCAN=List.of("bottom","top","back","front","right","left");

    static String[] directory(World w,Machine m) {
        var routes=new HashMap<Long,Set<String>>();
        var ports=m.connections(w,discover(w,m,routes));
        var list=new StringBuilder();
        for (String face:SCAN) {
            var direct=ports.get(face);
            if (direct==null) continue;
            append(list,face,direct);
            if (direct.glyph!=null && direct.glyph.link()) {
                for (String remote:routes.get(direct.pos)) append(list,remote,ports.get(remote));
            } else if (direct.extension!=null && !direct.extension.remotes().isEmpty()) {
                for (String remote:new TreeSet<>(direct.extension.remotes().keySet()))
                    append(list,remote,ports.get(remote));
            }
        }
        return result(list);
    }

    private static void append(StringBuilder list,String name,Port port) {
        list.append(name).append('\t').append(port.types).append('\t').append(port.methods()).append('\n');
        if (list.length()>Wire.BYTES-32) throw new IllegalArgumentException("Peripheral directory too large");
    }

    static Port resolve(World w,Machine m,String name) {
        var port=find(w,m).get(name);
        if (port==null) throw new IllegalArgumentException("No peripheral on "+name);
        return port;
    }

    static boolean medium(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity()!=1) return false;
        String id=stack.getItemId();
        return DiskColours.writable(id) || id.equals(ArchiveDisk.ID)
            || id.equals("Glyph_Pocket_Terminal") || id.equals("Glyph_Gilded_Pocket_Terminal")
            || RoverHardware.known(id) && (id.endsWith("Terminal") || id.endsWith("Rover"));
    }

    static int capacity(GlyphNode dock) {
        if (dock==null) return Drive.INTERNAL;
        var stack=dock.inventory().getItemStack((short)0);
        if (!medium(stack)) throw new IllegalArgumentException("Media removed");
        if (DiskColours.writable(stack.getItemId())) return Drive.FLOPPY;
        return stack.getItemId().equals(ArchiveDisk.ID)?0:Drive.INTERNAL;
    }

    static Drive disk(World w,GlyphNode d) {
        var stack=d.inventory().getItemStack((short)0);
        if (!medium(stack)) return null;
        if (stack.getItemId().equals(ArchiveDisk.ID)) return Rom.archive();
        Drive disk=stack.getFromMetadataOrNull(Drive.KEY);
        if (disk==null) disk=new Drive();
        if (disk.assign(DiskColours.writable(stack.getItemId()))) storeDisk(w,d,disk);
        return disk;
    }

    static ItemStack storeDisk(World w,GlyphNode dock,Drive disk) {
        var bay=dock.inventory();
        var stack=bay.getItemStack((short)0);
        if (!medium(stack)) throw new IllegalArgumentException("Media removed");
        if (stack.getItemId().equals(ArchiveDisk.ID)) throw new IllegalArgumentException("Read-only drive");
        var updated=disk.attach(stack);
        // Editing the startup program in a Dock requires an explicit boot by its next holder.
        if (stack.getItemId().contains("Pocket")) updated=updated.withMetadata(Handheld.WAKE,"");
        if (!bay.replaceItemStackInSlot((short)0,stack,updated).succeeded()) throw new IllegalArgumentException("Media moved");
        dock.changed(w);
        return updated;
    }

    static Map<String,GlyphNode> mounts(World w,Machine m) {
        var present=new LinkedHashMap<Long,GlyphNode>();
        for (var port:find(w,m).values()) {
            var d=port.glyph;
            if (d!=null && d.dock() && !present.containsKey(d.pos) && disk(w,d)!=null) present.put(d.pos,d);
        }
        return m.assignMounts(present);
    }

    static String[] call(World w,Machine m,String[] q) {
        var visible=find(w,m);
        Port port=visible.get(q[1]);
        if (port==null) throw new IllegalArgumentException("No peripheral on "+q[1]);
        String action=q[2];
        if (port.extension!=null) {
            if (action.equals("invoke")) return port.extension.invoke(m.node.id(),q);
            if (action.equals("getNamesRemote")) {
                var names=new TreeSet<String>();
                port.extension.remotes().forEach((name,device)->{
                    var child=visible.get(name);
                    if (child!=null && child.pos==port.pos && child.extension==device) names.add(name);
                });
                return result(String.join(" ",names));
            }
        }
        GlyphNode d=port.glyph;
        if (!GenericMethods.allowed(action)) throw new IllegalArgumentException("No such method");
        if (port.items!=null && GenericMethods.inventoryAction(action)) return Inventory.call(w,m,port,q);
        if (port.power!=null && action.equals("getEnergy")) return result(port.power.getAmount());
        if (port.power!=null && action.equals("getEnergyCapacity")) return result(port.power.getCapacity());
        if (!port.fluids.isEmpty() && action.equals("tanks")) return Inventory.tanks(port);
        if (!port.fluids.isEmpty() && (action.equals("pushFluid") || action.equals("pullFluid")))
            return Inventory.liquid(w,port,visible.get(q[3]),q);
        if (action.equals("getSpeed") && port.types.contains("kinetic"))
            return result(KineticNetworks.of(w).speed(x(port.pos),y(port.pos),z(port.pos)));
        if (d==null) throw new IllegalArgumentException("No such method");
        if (port.modem()) return Modems.call(w,m,port,q);
        if (port.module.equals("Glyph_Chime")) return play(w,m,d,q,q[1]);
        if (port.module.equals("Bench_WorkBench") && action.equals("craft"))
            return Workbench.craft(w,d,new String[]{"rover","craft",arg(q,3),arg(q,4)});
        if (!port.module.isEmpty()) throw new IllegalArgumentException("Unknown upgrade operation");
        if (d.monitor() && action.equals("isColor")) return result(d.gilded());
        if (port.wall!=null && action.equals("panel")) return DisplayBatch.apply(w,port.wall,q);
        if (d.kind.equals("Rune_Relay")) return switch(action) {
            case "getCommand" -> result(d.directive);
            case "setCommand" -> {
                if (arg(q,3).length()>512) throw new IllegalArgumentException("Command too long");
                d.directive=arg(q,3);
                d.changed(w);
                yield result();
            }
            case "runCommand" -> m.directives.submit(w,d,d.directive);
            default -> throw new IllegalArgumentException("Unknown relay method");
        };
        if (d.dock()) {
            Drive disk=disk(w,d);
            if (action.equals("isDiskPresent")) return result(d.occupied(0,1));
            if (action.equals("hasData")) return result(disk!=null);
            if (action.equals("ejectDisk")) {
                d.chimes.values().forEach(ChimeStream::stop);
                var stack=d.port(null).extract(Integer.MAX_VALUE,s->true,false);
                if (!ItemStack.isEmpty(stack)) {
                    DroppedItems.drop(w,x(d.pos)+.5,y(d.pos)+1.1,z(d.pos)+.5,stack);
                    m.ejected(d);
                    d.changed(w);
                }
                return result();
            }
            if (action.equals("stopAudio")) {
                d.chimes.values().forEach(ChimeStream::stop);
                return result();
            }
            if (action.equals("hasAudio")) return result(disk!=null && disk.audioFile()!=null);
            // Return no fields for absent media. A readable Disk can have an empty title.
            if (disk==null) return switch (action) {
                case "getMountPath","getDiskID" -> result("");
                default -> result();
            };
            return switch (action) {
                case "getAudioTitle" -> {
                    String path=disk.audioFile();
                    if (path==null) yield result("");
                    yield result(disk.label.isBlank()?path.substring(path.lastIndexOf('/')+1,path.length()-6):disk.label);
                }
                case "playAudio" -> {
                    String path=disk.audioFile();
                    if (path!=null) {
                        var stream=d.chimes.computeIfAbsent("",unused->new ChimeStream());
                        stream.playDisk(d,disk.read(path));
                        if (m.node.rover() && arg(q,3).equals("dance")) yield result(m.accompany(stream));
                    }
                    yield result();
                }
                // A mounted computer keeps its own serial, even if its quota matches a Disk's.
                case "getDiskID" -> DiskColours.writable(d.inventory().getItemStack((short)0).getItemId())
                    ?result(disk.serial):result("");
                case "getDiskLabel" -> result(disk.label,disk.hasLabel());
                case "setDiskLabel" -> {
                    if (capacity(d)==0) throw new IllegalArgumentException("Disk label cannot be changed");
                    disk.setLabel(q.length>3?q[3]:null);
                    storeDisk(w,d,disk);
                    yield result();
                }
                case "getMountPath" -> result(mounts(w,m).entrySet().stream().filter(e->e.getValue()==d)
                    .map(Map.Entry::getKey).findFirst().orElse(""));
                default -> throw new IllegalArgumentException("Unknown dock command");
            };
        }
        if (d.press()) return print(w,d,q);
        if (d.kind.equals("Chime")) return play(w,m,d,q,"");
        if (d.computer()) {
            d.ensureDrive(w);
            return switch (action) {
                case "getID" -> result(d.id());
                case "getLabel" -> d.drive.hasLabel()?result(d.drive.label):result();
                case "isOn" -> result(d.active);
                case "shutdown" -> { d.powerOff(w); yield result(); }
                case "turnOn","reboot" -> {
                    if (action.equals("reboot") || !d.active) {
                        d.operator=m.node.operator;
                        d.boot(w,null);
                    }
                    yield result();
                }
                default -> throw new IllegalArgumentException("Unknown computer command");
            };
        }
        throw new IllegalArgumentException("Method unavailable");
    }

    static final class Page {
        String title="";
        final char[][] rows=new char[21][25];
        final char[] inks=new char[21*25];
        final int colour;
        int x=1,y=1;

        Page(String prior,String tones,int colour) {
            this.colour=colour;
            Arrays.fill(inks,'f');
            tones.getChars(0,Math.min(inks.length,tones.length()),inks,0);
            String[] lines=prior==null?new String[0]:prior.split("\n",rows.length+2);
            if (lines.length>0) title=clipped(lines[0],32);
            for (int i=0;i<rows.length;i++) {
                Arrays.fill(rows[i],' ');
                if (i+1<lines.length) {
                    String line=lines[i+1];
                    line.getChars(0,Math.min(rows[i].length,line.length()),rows[i],0);
                }
            }
        }

        static Page read(String[] saved) {
            if (saved==null || saved.length!=3 && saved.length!=5) return null;
            var page=new Page(saved[2],saved.length==5?saved[3]:"",saved.length==5?GlyphPalette.index(saved[4],0,15):15);
            try {
                page.x=Integer.parseInt(saved[0]);
                page.y=Integer.parseInt(saved[1]);
            } catch (NumberFormatException invalid) { page.x=page.y=1; }
            return page;
        }

        String[] save() { return new String[]{""+x,""+y,text(),tones(),Integer.toHexString(colour)}; }
        String tones() {
            int n=inks.length;
            while (n>0 && inks[n-1]=='f') n--;
            return new String(inks,0,n);
        }
        ItemStack item() {
            return Prints.withInks(new ItemStack("Glyph_Print").withMetadata(Drive.PAGE,text()),new String[]{tones()});
        }
        String text() {
            var s=new StringBuilder(title);
            for (var row:rows) {
                s.append('\n');
                int end=row.length;
                while (end>0 && row[end-1]==' ') end--;
                s.append(row,0,end);
            }
            while (!s.isEmpty() && s.charAt(s.length()-1)=='\n') s.setLength(s.length()-1);
            return s.toString();
        }
    }

    private static boolean finish(World w,GlyphNode d) {
        var tray=d.inventory();
        for (short slot=GlyphNode.PRESS_OUTPUT;slot<GlyphNode.PRESS_SIZE;slot++) {
            if (!ItemStack.isEmpty(tray.getItemStack(slot))) continue;
            if (!tray.setItemStackForSlot(slot,d.page.item(),false).succeeded()) return false;
            d.page=null;
            d.animate(w,0);
            d.changed(w);
            return true;
        }
        return false;
    }

    private static String[] print(World w,GlyphNode d,String[] q) {
        var tray=d.inventory();
        if (q[2].equals("getInkColor")) return result(1<<d.pressColour);
        if (q[2].equals("setInkColor")) {
            int code=integer(q,3,0,1,32768);
            if (Integer.bitCount(code)!=1) throw new IllegalArgumentException("Choose one ink colour");
            d.pressColour=Integer.numberOfTrailingZeros(code);
            d.changed(w);
            return result();
        }
        if (q[2].equals("newPage") || q[2].equals("getInkLevel") || q[2].equals("getPaperLevel")) {
            var ink=tray.getItemStack((short)0);
            int supply=d.accepts(0,ink)?ink.getQuantity():0;
            if (q[2].equals("getInkLevel")) return result(supply);
            short first=0;
            int count=0;
            for (short i=1;i<GlyphNode.PRESS_OUTPUT;i++) {
                var stack=tray.getItemStack(i);
                if (!d.accepts(i,stack)) continue;
                if (first==0) first=i;
                count+=stack.getQuantity();
            }
            if (q[2].equals("getPaperLevel")) return result(count);
            if (supply==0 || first==0 || d.page!=null && !finish(w,d)) return result(false);
            var sheet=tray.getItemStack(first);
            var page=new Page(sheet.getFromMetadataOrNull(Drive.PAGE),Prints.inks(sheet,1)[0],d.pressColour);
            if (!tray.removeItemStackFromSlot((short)0,1).succeeded()) return result(false);
            if (!tray.removeItemStackFromSlot(first,1).succeeded()) {
                tray.setItemStackForSlot((short)0,ink,false);
                return result(false);
            }
            d.page=page;
            d.changed(w);
            return result(true);
        }
        Page page=d.page;
        if (page==null) throw new IllegalArgumentException("Page not started");
        switch (q[2]) {
            case "getPageSize" -> { return result(25,21); }
            case "setPageTitle" -> page.title=TerminalAlphabet.label(q[3]);
            case "setCursorPos" -> { page.x=Integer.parseInt(q[3]); page.y=Integer.parseInt(q[4]); }
            case "getCursorPos" -> { return result(page.x,page.y); }
            case "write" -> {
                for (char c:q[3].toCharArray()) {
                    if (page.x>0 && page.x<=25 && page.y>0 && page.y<=21) {
                        page.rows[page.y-1][page.x-1]=Prints.store(c);
                        page.inks[25*(page.y-1)+page.x-1]=Character.forDigit(page.colour,16);
                    }
                    if (page.x<Integer.MAX_VALUE) page.x++;
                }
            }
            case "endPage" -> { return result(finish(w,d)); }
            default -> throw new IllegalArgumentException("Unknown press command");
        }
        d.changed(w);
        return result();
    }

    private static String[] play(World w,Machine m,GlyphNode d,String[] q,String socket) {
        var channel=d.chimes.computeIfAbsent(socket,k->new ChimeStream());
        channel.advance(w,d);
        if (q[2].equals("stop")) { channel.stop(); if (!d.computer()) d.animation=1; return result(); }
        if (q[2].equals("playAudio")) return result(channel.offer(q));
        if (!q[2].equals("playNote") && !q[2].equals("playSound"))
            throw new IllegalArgumentException("Unknown sound command");
        m.sounds=channel.sounds(w);
        return m.sounds.add(q);
    }
}
