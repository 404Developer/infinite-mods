package com.hytaleinfinite.lattice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Transportable wiring diagram. No block, inventory or world references survive
 * construction. A network has one root controller group, so the same ordered
 * traversal gives each world the same answer, including contested branches. */
final class ChannelGraph {
    private static final class Node {
        final int width,pass;
        final boolean needs,controller,terminal;
        final List<Node> edges=new ArrayList<>();
        Node cluster;
        int index;

        Node(Device d) {
            width=d.width();
            pass=width==32 ? 0 : d.cable() ? 1 : 2;
            needs=d.takesChannel();
            terminal=d.terminalTap();
            controller=d.controller();
        }
    }
    private static final java.util.concurrent.atomic.AtomicLong counter=new java.util.concurrent.atomic.AtomicLong();
    final long serial=counter.incrementAndGet();
    private final List<Node> nodes;
    private int[][] traffic;
    private int allocated;
    private long channelHops;
    long channelHops() { return channelHops; }
    private boolean overLimit;
    boolean overLimit() { return overLimit; }
    int allocated() { return allocated; }
    private final Map<String,Node> ports=new HashMap<>();
    private final List<Node> controllers=new ArrayList<>();
    private final boolean invalid;
    private final int demand;
    final ChannelMode override;

    ChannelGraph(List<Device> devices,Map<Device,List<Device>> edges,boolean invalid) {
        this.invalid=invalid;
        var index=new HashMap<Device,Node>();
        var order=new ArrayList<>(devices);
        int count=0;
        ChannelMode forced=null;
        for (var d:devices) {
            forced=ChannelMode.wider(forced,d.channelOverride);
            var n=new Node(d);
            index.put(d,n);
            if (n.controller) controllers.add(n);
            if (n.needs) count++;
            if (d.chamber() && d.bridge==d && !d.localPair && !Quantum.key(d.socket).isEmpty())
                ports.put(Quantum.key(d.socket),n);
        }
        // Include virtual tunnel junctions even though they have no machine tick.
        for (int i=0;i<order.size();i++) {
            var from=order.get(i);
            for (var next:edges.get(from)) {
                var other=index.get(next);
                if (other==null) {
                    other=new Node(next);
                    index.put(next,other);
                    order.add(next);
                    for (var key:next.trunkKeys) ports.put(key,other);
                }
                index.get(from).edges.add(other);
            }
        }
        override=forced;
        demand=count;
        nodes=order.stream().map(index::get).toList();
        for (int i=0;i<nodes.size();i++) {
            var d=order.get(i);
            var node=nodes.get(i);
            node.index=i;
            // A multi-block device can receive its single channel at any
            // exposed member. The job ledger need not be at the cable end.
            if (d.processor!=null && d.processor.formed()) node.cluster=index.get(d.processor.owner());
            else if (d.line!=null) node.cluster=index.get(d.line);
        }
    }

    List<Device> neighbors(List<Device> members,Device member) {
        int index=members.indexOf(member);
        if (index<0) return List.of();
        return nodes.get(index).edges.stream().filter(node->node.index<members.size())
            .map(node->members.get(node.index)).toList();
    }

    // A paired endpoint may keep its routing identity only when every
    // channel rule, equipment cluster and keyed port is unchanged.
    boolean sameRouting(ChannelGraph other) {
        if (override!=other.override || invalid!=other.invalid || !ports.keySet().equals(other.ports.keySet()) || !sameLinks(other)) return false;
        for (var port:ports.entrySet()) if (other.ports.get(port.getKey()).index!=port.getValue().index) return false;
        for (int i=0;i<nodes.size();i++) {
            var a=nodes.get(i);
            var b=other.nodes.get(i);
            if (a.width!=b.width || a.pass!=b.pass || a.needs!=b.needs || a.controller!=b.controller || a.terminal!=b.terminal
                || (a.cluster==null ? -1 : a.cluster.index)!=(b.cluster==null ? -1 : b.cluster.index)) return false;
        }
        return true;
    }

    boolean sameLinks(ChannelGraph other) {
        if (nodes.size()!=other.nodes.size()) return false;
        for (int i=0;i<nodes.size();i++) {
            var left=nodes.get(i).edges;
            var right=other.nodes.get(i).edges;
            if (left.size()!=right.size()) return false;
            for (int j=0;j<left.size();j++) if (left.get(j).index!=right.get(j).index) return false;
        }
        return true;
    }

    /** Real device indices come first, followed by any virtual tunnel junctions. */
    int[][] wiring() {
        return nodes.stream().map(n->n.edges.stream().mapToInt(e->e.index).toArray()).toArray(int[][]::new);
    }

    /** Each row corresponds to the same row of wiring(). Reports keep immutable
     * arrays from one routing pass, never paths into another world. */
    int[][] traffic() { return traffic; }
    int load(int node,int slot) { return traffic[node][slot]; }
    int traffic(int a,int b) {
        if (a<0 || b<0 || a>=nodes.size() || b>=nodes.size()) return -1;
        int slot=nodes.get(a).edges.indexOf(nodes.get(b));
        return slot<0 ? -1 : traffic[a][slot];
    }
    private void record(Map<Node,Path> paths,int shared) {
        var load=new int[nodes.size()][];
        channelHops=(long)shared*nodes.size();
        for (var n:nodes) {
            var row=new int[n.edges.size()];
            load[n.index]=row;
            var here=paths.get(n);
            // A routed channel pays once at each node and once on its incoming
            // edge. The child owns the charge, including a link between worlds.
            // Controller interiors and passive members of a CPU add no hops.
            if (here!=null && !n.controller) channelHops+=2L*here.used;
            for (int i=0;i<row.length;i++) {
                var there=paths.get(n.edges.get(i));
                row[i]=here==null || there==null ? shared : here.parent==there ? here.used : there.parent==here ? there.used : 0;
            }
        }
        traffic=load;
    }

    record Plan(Set<ChannelGraph> parts,Set<String> bridges) {
        // Each world publishes an immutable topology. Select the same limit
        // at both ends without ever writing to another world's components.
        ChannelMode override() {
            ChannelMode forced=null;
            for (var part:parts) forced=ChannelMode.wider(forced,part.override);
            return forced;
        }
        ChannelMode mode() {
            var forced=override();
            return forced==null ? LatticeSettings.mode() : forced;
        }
    }
    Plan isolated() { return new Plan(Set.of(this),Set.of()); }

    private static final class Path {
        final Node node;
        final Path parent;
        int used;
        boolean granted;

        Path(Node node,Path parent,ChannelMode mode,Map<Node,Path> groups) {
            this.node=node;
            this.parent=parent;
            granted=node.cluster==null ? !node.needs : groups.containsKey(node.cluster);
            if (granted) return;
            for (var p=this;p!=null;p=p.parent) {
                // A standalone screen has one local tap. Limit the channels it
                // forwards, but still charge upstream cables for the local tap.
                int forwarded=p.used-(p.node.terminal && p.granted && p.node.needs ? 1 : 0);
                if (!p.node.controller && forwarded>=mode.limit(p.node.width)) return;
            }
            granted=true;
            if (node.cluster!=null) groups.put(node.cluster,this);
            for (var p=this;p!=null;p=p.parent) p.used++;
        }
    }

    /** A newly discovered consumer competes immediately. Priority controls when
     * its onward links are followed, never when it can claim its own channel. */
    private static final class Search {
        final Map<Node,Path> paths=new HashMap<>(), groups=new HashMap<>();
        final List<java.util.ArrayDeque<Path>> pending=List.of(
            new java.util.ArrayDeque<>(),new java.util.ArrayDeque<>(),new java.util.ArrayDeque<>());
        final ChannelMode mode;

        Search(ChannelMode mode) { this.mode=mode; }

        void discover(Node node,Path from,int stage) {
            if (paths.containsKey(node)) return;
            var path=new Path(node,from,mode,groups);
            paths.put(node,path);
            pending.get(Math.max(stage,node.pass)).addLast(path);
        }

        void traverse(List<Node> roots,Map<Node,List<Node>> across) {
            for (var root:roots) discover(root,null,0);
            for (int stage=0;stage<pending.size();stage++) {
                var queue=pending.get(stage);
                while (!queue.isEmpty()) {
                    var path=queue.removeFirst();
                    for (var n:path.node.edges) discover(n,path,stage);
                    for (var n:across.getOrDefault(path.node,List.of())) discover(n,path,stage);
                }
            }
        }
    }

    /** Physical arms and fitted endpoints are oriented in world coordinates. */
    void updateIndicators(List<Device> devices) {
        for (int i=0;i<devices.size();i++) {
            var d=devices.get(i);
            if (!d.cable() || !d.kind.startsWith("Smart_")) continue;
            var arms=new int[6];
            java.util.Arrays.fill(arms,-1);
            var links=nodes.get(i).edges;
            for (int j=0;j<links.size();j++) {
                int index=links.get(j).index;
                if (index>=devices.size()) continue;
                var other=devices.get(index);
                if (other.host==d) arms[other.face.ordinal()]=traffic[i][j];
                else for (var side:com.hytaleinfinite.api.world.Direction.ALL) {
                    if (other.pos!=com.hytaleinfinite.api.world.BlockPos.offset(d.pos,side)) continue;
                    arms[side.ordinal()]=traffic[i][j];
                    break;
                }
            }
            d.armLoads=arms;
            d.lampPattern=CableMeters.pattern(d);
        }
    }

    /** Only write back to devices owned by the calling world. */
    String route(Plan plan,List<Device> devices,ChannelMode mode) {
        allocated=0;
        overLimit=false;
        ChannelGraph root=null;
        int count=0;
        for (var g:plan.parts) {
            count+=g.demand;
            if (g.controllers.isEmpty()) continue;
            if (root!=null || g.invalid) {
                for (var d:devices) { d.channel=!d.takesChannel() && !d.controller(); d.used=0; }
                record(Map.of(),0);
                return "Conflicting controller blocks";
            }
            root=g;
        }
        if (root==null) {
            int max=mode.limit(8);
            for (var d:devices) { d.used=count; d.channel=count<=max || !d.takesChannel(); }
            if (count<=max) allocated=count;
            overLimit=count>max;
            record(Map.of(),allocated);
            return count>max ? "More than "+max+" devices. Add a controller" : "";
        }
        var across=new HashMap<Node,List<Node>>();
        if (!plan.bridges.isEmpty()) {
            var singles=new HashMap<String,Node>();
            for (var g:plan.parts) g.ports.forEach((key,port)->{
                if (!plan.bridges.contains(key)) return;
                var first=singles.putIfAbsent(key,port);
                if (first!=null) {
                    across.computeIfAbsent(first,k->new ArrayList<>()).add(port);
                    across.computeIfAbsent(port,k->new ArrayList<>()).add(first);
                }
            });
        }
        var search=new Search(mode);
        search.traverse(root.controllers,across);
        var paths=search.paths;
        var groups=search.groups;
        for (var controller:root.controllers) allocated+=paths.get(controller).used;
        record(paths,0);
        for (int i=0;i<devices.size();i++) {
            var node=nodes.get(i);
            var path=paths.get(node);
            var d=devices.get(i);
            var entry=node.cluster==null ? null : groups.get(node.cluster);
            d.channel=path!=null && (node.cluster==null ? path.granted : entry!=null);
            d.used=path==null ? 0 : path.used;
            if (entry!=null && path!=entry) d.used++;
        }
        return "";
    }
}
