package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.WorldCache;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/** Worlds publish immutable subscriptions. A sender can only enqueue a message.
 * The owner rechecks connections and permissions before delivering on its own tick. */
final class RiftRadio {
    record Listener(String side,boolean rift,Set<Integer> channels,boolean rednet) {}
    private record Station(int id,List<Listener> ports,Map<String,String> hosts) {}
    record Packet(String side,boolean fromRift,int channel,String[] event) {}
    private static final WorldCache<Map<RiftRadio,Station>> WORLDS=new WorldCache<>();
    private WeakReference<Machine> local;
    private Map<RiftRadio,Station> directory;
    private final Inbox inbox=new Inbox();

    // A slow world may receive a whole turn of events between ticks. Keep the
    // previous payload budget, but let small messages fill the normal event queue.
    static final class Inbox {
        private final Map<String,Listener> routes=new HashMap<>();
        private final ArrayDeque<Packet> queue=new ArrayDeque<>();
        private int bytes;

        synchronized void publish(List<Listener> listeners) {
            routes.clear();
            for (var listener:listeners) routes.put(listener.side,listener);
            discardClosed();
        }

        synchronized Listener binding(Listener next) {
            var old=routes.get(next.side);
            return next.equals(old)?old:next;
        }

        synchronized void detach(String side) {
            if (routes.remove(side)!=null) discardClosed();
        }

        private void discardClosed() {
            queue.removeIf(packet->{
                var port=routes.get(packet.side);
                if (port!=null && port.channels.contains(packet.channel) && (packet.fromRift || port.rift)) return false;
                bytes-=packet.event[4].length();
                return true;
            });
        }

        synchronized boolean offer(Listener port,boolean rift,int channel,int reply,String data) {
            // Compare subscription identity. A stale sender can race unplugging
            // a radio and installing another one tuned to the same channel.
            if (routes.get(port.side)!=port || !(rift || port.rift) || !port.channels.contains(channel)
                || queue.size()>=MachineEvents.CAPACITY || data.length()>2*Wire.PACKET_BYTES-bytes) return false;
            queue.addLast(new Packet(port.side,rift,channel,
                new String[]{"modem_message",port.side,""+channel,""+reply,data}));
            bytes+=data.length();
            return true;
        }

        synchronized int size() { return queue.size(); }
        synchronized Packet peek() { return queue.peekFirst(); }
        synchronized Packet poll() {
            var packet=queue.pollFirst();
            if (packet!=null) bytes-=packet.event[4].length();
            return packet;
        }
    }

    static boolean rift(Devices.Port p) { return p.module().equals("Glyph_Rift_Radio") || p.glyph().kind.equals("Rift_Radio"); }
    static boolean wireless(Devices.Port p) {
        return p!=null && p.glyph()!=null && p.modem() && !p.glyph().wired();
    }

    void update(World w,Machine m,Map<String,Devices.Port> ports) {
        var list=new ArrayList<Listener>();
        ports.forEach((side,p)->{
            if (!wireless(p)) return;
            var channels=m.channels.getOrDefault(side,Set.of());
            boolean active=m.rednet.contains(side);
            if (active || !channels.isEmpty()) list.add(inbox.binding(new Listener(side,rift(p),Set.copyOf(channels),active)));
        });
        if (list.isEmpty()) { close(); return; }
        if (local==null) local=new WeakReference<>(m);
        if (directory==null) directory=WORLDS.computeIfAbsent(w,unused->new ConcurrentHashMap<>());
        inbox.publish(list);
        directory.put(this,new Station(m.node.id(),List.copyOf(list),Map.copyOf(m.hosts)));
    }

    // Snapshot only active listeners in this world. Rechecking a port can remove
    // its subscription during a send. Never dereference a peer on another world.
    static void listeners(World world,Set<Machine> peers) {
        var stations=WORLDS.get(world);
        if (stations==null) return;
        for (var radio:stations.keySet()) {
            var owner=radio.local.get();
            if (owner!=null) peers.add(owner);
        }
    }

    void detach(String side) { inbox.detach(side); }

    void close() {
        if (directory!=null) {
            directory.remove(this);
            directory=null;
            inbox.publish(List.of());
        }
    }

    void receive(World world,Machine owner) {
        int count=inbox.size();
        if (count==0) return;
        var ports=Devices.find(world,owner);
        for (int n=0;n<count;n++) {
            Packet msg=inbox.peek();
            if (msg==null) return;
            var p=ports.get(msg.side);
            if (wireless(p) && (msg.fromRift || rift(p)) &&
                owner.channels.getOrDefault(msg.side,Set.of()).contains(msg.channel) && !owner.offer(msg.event)) break;
            inbox.poll();
        }
    }

    private static void visit(World here,BiConsumer<RiftRadio,Station> action) {
        for (var peer:Universe.get().getWorlds().values()) {
            if (peer==here || !peer.isAlive()) continue;
            var directory=WORLDS.get(peer);
            if (directory!=null) directory.forEach(action);
        }
    }

    static void transmit(World w,Devices.Port sender,int channel,int reply,String data) {
        if (!wireless(sender)) return;
        boolean rift=rift(sender);
        visit(w,(radio,station)->{
            for (var port:station.ports) if ((rift || port.rift) && port.channels.contains(channel))
                radio.inbox.offer(port,rift,channel,reply,data);
        });
    }

    static void lookup(World world,Machine m,Map<String,Devices.Port> ports,String[] q,List<String> ids) {
        var radios=m.rednet.stream().map(ports::get).filter(RiftRadio::wireless).toList();
        if (radios.isEmpty()) return;
        boolean rift=radios.stream().anyMatch(RiftRadio::rift);
        String key=q[2];
        visit(world,(radio,station)->{
            for (var port:station.ports) if (port.rednet && (rift || port.rift)) {
                if (station.hosts.containsKey(key) &&
                        (Boolean.parseBoolean(Machine.arg(q,4)) || station.hosts.get(key).equals(q[3]))) ids.add(""+station.id);
                break;
            }
        });
    }
}
