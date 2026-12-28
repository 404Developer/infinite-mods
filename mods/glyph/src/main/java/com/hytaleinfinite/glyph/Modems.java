package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.*;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** Data cables and radio traffic stay in loaded worlds. No host network access. */
public final class Modems {
    private Modems() {}
    private record Link(Machine target,String side,double distance) {}
    private static final int BROADCAST=65535, REPEAT=65533, ID_CHANNELS=65500;

    // Each placed modem owns one live channel list, including all six faces of a
    // Link Port. A refittable device instead belongs to one hand or Pocket slot.
    static void connect(Machine m,String side,Devices.Port port) {
        if (port.module().isEmpty()) {
            var block=port.glyph();
            if (block.channels==null) block.channels=new HashSet<>();
            m.channels.put(side,block.channels);
        } else m.channels.computeIfAbsent(side,unused->new HashSet<>());
        rednet(m,side,m.channels.get(side));
    }

    private static void rednet(Machine m,String side,Set<Integer> open) {
        if (open.contains(BROADCAST) && open.contains(m.node.id()%ID_CHANNELS)) m.rednet.add(side);
        else m.rednet.remove(side);
    }

    private static void changed(World w,Machine m,Devices.Port port) {
        for (var listener:port.module().isEmpty()?port.glyph().listeners():List.of(m)) {
            var ports=Devices.find(w,listener);
            listener.channels.forEach((side,open)->rednet(listener,side,open));
            listener.snapshotRadios();
            listener.radio.update(w,listener,ports);
        }
    }

    static int channel(String value) {
        int number=(int)(long)Double.parseDouble(value);
        if (number<0 || number>65535) throw new IllegalArgumentException("Expected number in range 0-65535");
        return number;
    }

    public static double range(int y) {
        return RadioRange.SERVER.clear(y);
    }

    private static List<Link> links(World w,Machine source,String side,Devices.Port sender) {
        Set<Machine> peers=new LinkedHashSet<>();
        boolean wire=sender.glyph().wired();
        var network=wire?Devices.distances(w,source,sender.pos()):Map.<Long,Integer>of();
        if (wire) {
            for (long pos:network.keySet()) {
                var port=GlyphNode.at(w,pos);
                if (port!=null && port.link()) peers.addAll(port.listeners());
            }
        } else RiftRadio.listeners(w,peers);
        if (source.channels.size()>1) peers.add(source);
        else peers.remove(source);
        var targets=new ArrayList<Link>();
        double radius=wire || RiftRadio.rift(sender)?0:RadioRange.SERVER.range(w,sender.pos());
        for (Machine peer:peers) {
            var node=peer.node;
            if (node.machine!=peer) continue;
            if (node.holder!=null) {
                if (!node.holder.valid()) continue;
            } else if (node.mount!=null) {
                if (!node.mount.present(w,node)) continue;
            } else if (GlyphNode.at(w,node.pos)!=node) continue;
            if (peer.channels.values().stream().allMatch(Set::isEmpty)) continue;
            for (var entry:Devices.find(w,peer).entrySet()) {
                var receiver=entry.getValue();
                if (!receiver.modem() || receiver.glyph()==null || receiver.glyph().wired()!=wire) continue;
                // The same radio cannot hear itself through an alias. A Link Port
                // has a separate transmitter on each face, even on one block.
                if (receiver.glyph()==sender.glyph()) {
                    if (wire) {
                        if (peer==source || sender.glyph().plate()) continue;
                    } else if (sender.module().isEmpty() || entry.getKey().equals(side)) continue;
                }
                if (wire) {
                    var hops=network.get(receiver.pos());
                    // Count both endpoint leads in addition to the shortest cable path.
                    if (hops!=null) targets.add(new Link(peer,entry.getKey(),hops+2));
                    continue;
                }
                double dx=x(sender.pos())-x(receiver.pos()),dy=y(sender.pos())-y(receiver.pos()),dz=z(sender.pos())-z(receiver.pos());
                double dist=Math.sqrt(dx*dx+dy*dy+dz*dz);
                if (RiftRadio.rift(sender) || RiftRadio.rift(receiver) || dist<=radius ||
                        dist<=RadioRange.SERVER.range(w,receiver.pos()))
                    targets.add(new Link(peer,entry.getKey(),dist));
            }
        }
        return targets;
    }

    static String[] call(World w,Machine m,Devices.Port p,String[] q) {
        var channels=m.channels.get(q[1]);
        if (channels==null) throw new IllegalArgumentException("No such modem: "+q[1]);
        if (q[2].equals("isWireless")) return result(!p.glyph().wired());
        if (q[2].equals("getPosition")) return result(x(p.pos()),y(p.pos()),z(p.pos()));
        if (q[2].equals("getRange")) return result(p.glyph().wired()?0:RiftRadio.rift(p)?-1:RadioRange.SERVER.range(w,p.pos()));
        if (q[2].equals("closeAll")) {
            channels.clear();
            changed(w,m,p);
            return result();
        }
        if (q[2].equals("getNameLocal") || q[2].equals("getNamesRemote")) {
            if (!p.glyph().wired()) throw new IllegalArgumentException("A Link Port is required");
            if (q[2].equals("getNameLocal")) {
                if (m.node.runic()) return result();
                for (Direction dir:Direction.ALL) if (offset(p.pos(),dir)==m.node.pos && p.glyph().shares(w,dir))
                    return result(p.glyph().address(w,dir,m.node.rover()?"turtle":"computer"));
                return result();
            }
            return result(String.join(" ",Devices.remote(w,m,Devices.distances(w,m,p.pos()).keySet(),p.pos()).keySet()));
        }
        int channel=channel(q[3]);
        switch (q[2]) {
            case "open" -> {
                if (channels.size()>=128 && !channels.contains(channel)) throw new IllegalArgumentException("Too many open channels");
                channels.add(channel);
            }
            case "isOpen" -> { return result(channels.contains(channel)); }
            case "close" -> channels.remove(channel);
            case "transmit" -> {
                int reply=channel(q[4]);
                if (q[5].length()>Wire.PACKET_BYTES) throw new IllegalArgumentException("Message too large");
                p.glyph().transmit(w);
                for (Link link:links(w,m,q[1],p)) if (link.target.channels.getOrDefault(link.side,Set.of()).contains(channel))
                    link.target.offer("modem_message",link.side,""+channel,""+reply,q[5],""+link.distance);
                RiftRadio.transmit(w,p,channel,reply,q[5]);
                return result();
            }
            default -> throw new IllegalArgumentException("Unknown modem command");
        }
        changed(w,m,p);
        return result();
    }

    private static String[] send(World world,Machine m,Map<String,Devices.Port> ports,int recipient,String packet) {
        if (packet.length()>Wire.PACKET_BYTES) throw new IllegalArgumentException("Message too large");
        int channel=recipient==BROADCAST?BROADCAST:recipient%ID_CHANNELS;
        int reply=m.node.id()%ID_CHANNELS;
        for (String side:m.rednet) {
            var port=ports.get(side);
            port.glyph().transmit(world);
            var targets=links(world,m,side,port);
            for (int address:new int[]{channel,REPEAT}) {
                for (var link:targets) {
                    if (link.target.channels.getOrDefault(link.side,Set.of()).contains(address))
                        link.target.offer("modem_message",link.side,""+address,""+reply,packet,""+link.distance);
                }
                RiftRadio.transmit(world,port,address,reply,packet);
            }
        }
        return result(!m.rednet.isEmpty());
    }

    static String[] message(World w,Machine m,String[] q) {
        var ports=Devices.find(w,m);
        if (q[0].equals("locate")) {
            long p=m.node.pos;
            if (ports.values().stream().noneMatch(RiftRadio::wireless)) return result();
            return result(x(p),y(p),z(p));
        }
        String key=arg(q,2);
        m.rednet.removeIf(side->!ports.containsKey(side) || !ports.get(side).modem());
        switch (q[1]) {
            case "open" -> {
                if (!m.channels.containsKey(key))
                    throw new IllegalArgumentException("No such modem: "+key);
                var channels=m.channels.get(key);
                try {
                    for (int channel:new int[]{m.node.id()%ID_CHANNELS,BROADCAST}) {
                        if (channels.size()>=128 && !channels.contains(channel))
                            throw new IllegalArgumentException("Too many open channels");
                        channels.add(channel);
                    }
                } finally { changed(w,m,ports.get(key)); }
                return result();
            }
            case "close" -> {
                if (q.length>2 && !m.channels.containsKey(key))
                    throw new IllegalArgumentException("No such modem: "+key);
                for (var side:q.length==2?Set.copyOf(m.rednet):Set.of(key)) {
                    var open=m.channels.get(side);
                    if (open!=null) { open.remove(BROADCAST); open.remove(m.node.id()%ID_CHANNELS); }
                    changed(w,m,ports.get(side));
                }
                return result();
            }
            case "isOpen" -> { return result(q.length==2?!m.rednet.isEmpty():m.rednet.contains(key)); }
            case "host" -> {
                m.hosts.put(key,q[3]);
            }
            case "unhost" -> m.hosts.remove(key);
            case "send" -> { return send(w,m,ports,integer(q,2,-1,0,Integer.MAX_VALUE),q[3]); }
            case "lookup" -> {
                var seen=new HashSet<Machine>();
                var ids=new ArrayList<String>();
                boolean all=Boolean.parseBoolean(arg(q,4));
                if (!all && arg(q,3).equals("localhost")) return m.hosts.containsKey(key)?result(m.node.id()):result();
                if (m.hosts.containsKey(key) && (all || m.hosts.get(key).equals(q[3]))) ids.add(""+m.node.id());
                seen.add(m);
                for (String side:m.rednet) for (Link link:links(w,m,side,ports.get(side))) {
                    var peer=link.target;
                    if (!peer.rednet.contains(link.side) || !seen.add(peer)) continue;
                    if (peer.hosts.containsKey(key) && (all || peer.hosts.get(key).equals(q[3])))
                        ids.add(""+peer.node.id());
                }
                RiftRadio.lookup(w,m,ports,q,ids);
                return strings(ids);
            }
            default -> throw new IllegalArgumentException("Unknown radio command");
        }
        m.radio.update(w,m,ports);
        return result();
    }
}
