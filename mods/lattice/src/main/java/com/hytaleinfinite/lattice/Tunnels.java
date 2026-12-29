package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One sender per medium and frequency. Only relay between active endpoints on
 * this grid. Consumers share a sender budget, rotating the first choice. */
final class Tunnels {
    private Tunnels() {}

    // One millionth of an E per 125 mB can be billed without rounding away
    // small transfers. Keep the unfinished fraction on the paying endpoint.
    static final int UNIT=125_000_000;

    /** Four game ticks per service step. This is separate from the delivery charge. */
    static int idle(Device port) {
        return switch (port.medium()) {
            case "Signal_Tunnel","Light_Tunnel" -> 2;
            default -> 8;
        };
    }

    static void charge(Device port,long moved) {
        if (moved<=0 || port.grid==null) return;
        long rate=Math.round(LatticeSettings.tunnelRate(port.medium())*LatticeSettings.usage().multiplier());
        if (rate==0) return;
        // A custom operating rate can exceed one E per unit. Keep both
        // remainders below UNIT so large power shipments cannot wrap around.
        long whole=rate/UNIT, fraction=rate%UNIT;
        long partial=moved%UNIT*fraction+port.tunnelFraction;
        long tail=moved/UNIT*fraction+partial/UNIT;
        long due=whole>(Long.MAX_VALUE-tail)/moved ? Long.MAX_VALUE : whole*moved+tail;
        int remaining=(int)(partial%UNIT);
        if (remaining!=port.tunnelFraction) {
            port.tunnelFraction=remaining;
            port.changed();
        }
        // The receiving machine has already accepted the delivery. Exhausted
        // supply pauses the line on its next power check, never duplicates cargo.
        if (due>0 && !port.grid.pay(due)) port.grid.pay(Math.min(due,port.grid.energy()));
    }

    enum Lamp { IDLE, SEND, RECEIVE, CLASH }

    static String state(Device d) {
        var medium=d.medium();
        if (medium.equals("Light_Tunnel") && d.emission>0) return "Glow"+d.emission;
        return switch (d.lamp) {
            case SEND -> "Send_"+medium;
            case RECEIVE -> "Receive_"+medium;
            case CLASH -> "Clash_"+medium;
            case IDLE -> medium.equals(d.kind) ? com.hytaleinfinite.api.world.Blocks.DEFAULT_STATE : "Tuned_"+medium;
        };
    }

    private record Link(String medium, int frequency) {}

    /** Remote readers share only a level, never the sender's world or device. */
    static final class Level {
        final int frequency;
        volatile int value;
        Level(Device d) { frequency=d.setting; value=input(d); }
    }

    static int input(Device d) {
        return SignalInputs.level(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),d.face);
    }

    static Level publish(Device d) {
        if (d.publishedSignal==null || d.publishedSignal.frequency!=d.setting) {
            if (d.publishedSignal!=null) d.publishedSignal.value=0;
            d.publishedSignal=new Level(d);
        }
        return d.publishedSignal;
    }

    static void sample(Device d) {
        var signal=d.publishedSignal;
        if (signal!=null) signal.value=d.mode==0 && d.setting==signal.frequency && d.online()
            && d.medium().equals("Signal_Tunnel") ? input(d) : 0;
    }

    static long newest(Device member,List<BridgePorts.Socket> remote) {
        long order=0;
        for (var port:member.grid.tunnels)
            if (port.mode==0 && port.setting==member.setting && port.medium().equals(member.medium()) && port.online())
                order=Math.max(order,port.inputOrder());
        for (var socket:remote) if (socket.matches(member)) order=Math.max(order,socket.order);
        return order;
    }

    static void route(Grid grid) {
        if (grid.tunnels.isEmpty()) return;
        Map<Link,List<Device>> groups = new LinkedHashMap<>();
        for (Device d : grid.tunnels) {
            d.emission = 0;
            d.signalSource=null;
            d.remoteSignal=null;
            d.lamp=Lamp.IDLE;
            if (!d.online() || d.setting == 0) {
                d.lightSample=null;
                d.status = d.setting == 0 ? "Choose a frequency" : "Offline";
                continue;
            }
            groups.computeIfAbsent(new Link(d.medium(),d.setting), k -> new ArrayList<>()).add(d);
        }
        var linked=BridgePorts.linked(grid);
        for (var devices : groups.values()) {
            var member=devices.getFirst();
            long order=newest(member,linked);
            Device sender=null;
            for (var d:devices) if (d.mode==0) {
                if (d.inputOrder()==order) sender=d;
                else {
                    d.lightSample=null;
                    d.status="Standby / Newer sender";
                    d.lamp=Lamp.CLASH;
                }
            }
            var targets=devices.stream().filter(d->d.mode==1).toList();
            if (sender==null) {
                var source=order==0 ? null : linked.stream().filter(p->p.order==order && p.matches(member)).findFirst().orElse(null);
                for (var d:targets) {
                    if (source==null) {
                        d.lightSample=null;
                        d.status="No sender";
                        continue;
                    }
                    d.lightSample=null;
                    d.lamp=Lamp.RECEIVE;
                    d.status="Linked";
                    LatticeAddons.deliver(d,source.extension);
                    if (source.medium.equals("Signal_Tunnel")) d.remoteSignal=source.signal;
                    else if (source.medium.equals("Light_Tunnel")) illuminate(d,source.value);
                }
                continue;
            }
            var distant=linked.stream().filter(p->p.mode==1 && p.matches(member)).toList();
            int receivers=targets.size()+distant.size();
            if (receivers>0) sender.lamp=Lamp.SEND;
            sender.status = receivers + " receivers"+(sender.transferTunnel() && sender.eject ? "   /   Direct only" : "");
            var extension=targets.isEmpty() ? null : LatticeAddons.sample(sender);
            int brightness=0;
            if (sender.medium().equals("Light_Tunnel") && receivers>0) {
                if (sender.lightSample==null) sender.lightSample=new LightSample();
                brightness=sender.lightSample.read(sender);
            } else sender.lightSample=null;
            int limit = sender.eject ? 0 : switch (sender.medium()) {
                case "Item_Tunnel" -> 64;
                case "Fluid_Tunnel" -> 2000;
                case "Power_Tunnel" -> 4096;
                default -> 0;
            };
            for (int i=0; i<receivers; i++) {
                int index=(sender.cursor+i)%receivers;
                if (index>=targets.size()) {
                    if (limit>0) {
                        var remote=distant.get(index-targets.size());
                        int moved=move(sender,remote.end(grid.world),limit,null);
                        charge(sender,moved);
                        limit-=moved;
                    }
                    continue;
                }
                var out=targets.get(index);
                out.lightSample=null;
                out.lamp=Lamp.RECEIVE;
                out.status = "Linked";
                LatticeAddons.deliver(out,extension);
                if (sender.medium().equals("Light_Tunnel")) {
                    illuminate(out,brightness);
                } else if (sender.medium().equals("Signal_Tunnel")) {
                    out.signalSource=sender;
                } else if (limit>0) {
                    int moved=move(sender,new TunnelPorts.End(out),limit,out);
                    charge(sender,moved);
                    limit-=moved;
                }
            }
            if (receivers>0) sender.cursor=(sender.cursor+1)%receivers;
        }
    }

    // One sample per source feeds every receiver. Ambient sky and spread
    // can change without a block update, while placing a lamp at the face
    // must wake even a sender that reached its maximum polling interval.
    static final class LightSample {
        private int level, interval, delay;
        private BlockType source;

        int interval() { return interval; }

        int read(Device d) {
            long pos=BlockPos.offset(d.pos,d.face);
            var block=Blocks.type(d.grid.world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
            if (interval==0 || block!=source) {
                source=block;
                level=light(d.grid.world,pos);
                delay=interval=LatticeSettings.lightPolling().period(true);
            }
            return level;
        }

        void tick(Device d,int ticks) {
            delay-=ticks;
            if (delay>0) return;
            var rates=LatticeSettings.lightPolling();
            int next=light(d.grid.world,BlockPos.offset(d.pos,d.face));
            boolean changed=next!=level;
            interval=changed ? rates.period(true) : rates.adjust(interval,false);
            level=next;
            // If a slow world tick spans several sample boundaries, the
            // world still has just one light field to read.
            delay=interval-(int)(-(long)delay%interval);
            if (!changed) return;
            // The sensor can change between routing steps. Update the current
            // paired housings together without moving other tunnel traffic.
            var grid=d.grid;
            for (var out:grid.tunnels) {
                if (out.lamp!=Lamp.RECEIVE || out.mode!=1 || out.setting!=d.setting
                        || !out.medium().equals("Light_Tunnel") || !out.online()) continue;
                illuminate(out,level);
                if (out.host==null)
                    Blocks.setState(grid.world,BlockPos.x(out.pos),BlockPos.y(out.pos),BlockPos.z(out.pos),state(out));
            }
        }
    }

    private static void illuminate(Device out,int level) {
        out.emission=level;
        out.status="Received   /   "+level+" light";
    }

    static int light(World world,long pos) {
        return LightReading.at(world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos)).level();
    }

    private static int move(Device sender,TunnelPorts.End end,int max,Device out) {
        var world = sender.grid.world;
        long from = BlockPos.offset(sender.pos,sender.face), to = end.position();
        if (out!=null && from==to) return 0;
        int x = BlockPos.x(from), y = BlockPos.y(from), z = BlockPos.z(from);
        var a = sender.face.opposite();
        return switch (sender.medium()) {
            case "Item_Tunnel" -> {
                var source = ItemLookup.find(world,x,y,z,a);
                var target = end.item();
                if (source == null || target == null || source.storageBase(from) == target.storageBase(to)) yield 0;
                yield Machines.move(world,sender.pos,source.outputsOnly(),target,max,s -> true);
            }
            case "Fluid_Tunnel" -> {
                int total = 0;
                for (var source : FluidLookup.findAll(world,x,y,z,a)) {
                    for (var target : end.tanks())
                        total += FluidLookup.move(source,target,max-total);
                }
                yield total;
            }
            case "Power_Tunnel" -> {
                var source = EnergyLookup.find(world,x,y,z,a);
                var target = end.power();
                if (source == null || target == null || !source.canExtract() || !target.canInsert()) yield 0;
                yield (int) target.receive(max, EnergyLookup.payment(source,() -> sender.online() && (out==null || out.online())));
            }
            default -> 0;
        };
    }
}
