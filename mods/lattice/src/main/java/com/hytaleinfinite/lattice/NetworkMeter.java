package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A per-view sample of all local and bridged supplies. Replacing the set
 * starts a new window so historic receipts never count as fresh generation. */
final class NetworkMeter extends EnergyDisplay {
    private ChannelGraph.Plan observedPlan;

    NetworkMeter(PlayerRef user) { super(user); }

    private String selection="";
    void select(String id) { selection=id.equals(selection) ? "" : id; }
    String selection() { return selection; }

    boolean canExport() { return user.hasPermission(LatticeCommand.INSPECT); }

    String export(Grid grid) {
        if (!canExport()) return "Grid export requires inspection permission";
        // Use the inspected contact. A rebuild or a different set of links
        // invalidates the sample, even when the channel count is unchanged.
        if (grid==null || observed==null || grid.segment!=observed.segment || grid.plan!=observedPlan
                || !grid.attached() || grid.segment.serial<=0)
            return "Network changed. Check the new reading and try again.";
        CommandManager.get().handleCommand(user,"lattice grids export "+grid.segment.serial);
        return "";
    }

    private List<Power.Reserve> previous;
    private Power.Reading initial,total;
    private long start,firstStep;
    private double input,usage;

    private Grid observed;
    private String fault;
    private boolean live;
    private int allocated;

    boolean stale(Grid g) {
        return observed!=g || observedPlan!=g.plan || live!=g.live() || !g.fault.equals(fault) || allocated!=g.segment.allocated();
    }

    /** Never send live devices to another world. One report per physical
     * segment, even when two pairs of Quantum Links connect the same grids. */
    record Group(int count,int missing,double idle,double capacity) {
        Group plus(Group other) {
            return new Group(count+other.count,missing+other.missing,idle+other.idle,capacity+other.capacity);
        }
    }
    record Parts(long serial,int online,int size,int channels,int demand,double draw,Map<String,Group> groups,
                 String world,java.util.Set<Long> columns) {
        String status() { return online+" of "+size+" online"; }
    }
    static Parts local(Grid g) {
        int online=0,channels=0,demand=0;
        var groups=new HashMap<String,Group>();
        for (var node:g.nodes) {
            if (node.online()) online++;
            boolean uses=node.takesChannel();
            if (uses) {
                demand++;
                if (node.channel) channels++;
            }
            var single=new Group(1,uses && !node.channel ? 1 : 0,g.idleRate(node),g.generationCapacity(node));
            groups.merge(node.medium(),single,Group::plus);
        }
        return new Parts(g.segment.serial,online,g.nodes.size(),channels,demand,g.channelPower(),Map.copyOf(groups),
            g.world.getName(),NetworkAnchors.columns(g));
    }

    boolean linked;
    String channels;
    Parts sample(Grid g) {
        observed=g;
        observedPlan=g.plan;
        fault=g.fault;
        live=g.live();
        allocated=g.segment.allocated();
        var reports=new ArrayList<Parts>();
        var sources=g.measuredSupply(reports);
        linked=!reports.isEmpty();
        reports.add(local(g));
        long now=g.world.getTick();
        int tps=Math.max(1,g.world.getTps());
        long step=Networks.local(g.world).powerSteps;
        total=Power.read(sources);
        if (!sources.equals(previous) || start>now || firstStep>step) {
            previous=sources;
            initial=total;
            start=now;
            firstStep=step;
            input=usage=0;
        } else if (now-start>=tps && step>firstStep) {
            // The initial page can open after billing and repaint just before
            // billing. Normalize receipts by the actual completed 4-tick steps.
            double scale=5.0/(step-firstStep);
            input=(total.received()-initial.received())*scale;
            usage=(total.spent()-initial.spent())*scale;
            initial=total;
            start=now;
            firstStep=step;
        }
        long serial=g.segment.serial;
        int online=0,size=0,assigned=0,demand=0;
        double draw=0;
        var groups=new TreeMap<String,Group>();
        for (var part:reports) {
            serial=Math.min(serial,part.serial);
            online+=part.online;
            size+=part.size;
            assigned+=part.channels;
            demand+=part.demand;
            draw+=part.draw;
            part.groups.forEach((id,entry)->groups.merge(id,entry,Group::plus));
        }
        if (!groups.containsKey(selection)) selection="";
        channels=g.channelSummary(assigned,demand,linked);
        return new Parts(serial,online,size,assigned,demand,draw,java.util.Collections.unmodifiableMap(groups),"",java.util.Set.of());
    }

    String describe(String kind,Group group) {
        if (kind.equals("Resonance_Generator") || kind.equals("Vibration_Chamber"))
            return "Max output   "+rate(group.capacity);
        if (kind.equals("Creative_Energy_Cell")) return "Creative supply";
        return "Idle   "+rate(group.idle)+(group.missing==0 ? "" : "   /   "+group.missing+" unassigned");
    }

    String capacity() { return capacity(total); }
    String supply() { return "Incoming     "+rate(input); }
    String draw() { return "Use              "+rate(usage); }
}
