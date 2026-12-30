package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Bounded transfers between loaded, authorised faces. Only new offers may use armed overflow. */
final class MachineFeed {
    private MachineFeed() {}

    static void run(World world, long pos, Cabinet store) {
        if (!store.fitted()) return;
        var hopper = store.rule(Fitting.HOPPER);
        if (hopper != null && hopper.pipe.due(world.getTick())) items(world, pos, store, hopper);
        var pump = store.rule(Fitting.PUMP);
        if (pump != null && pump.pipe.due(world.getTick())) bridge(world, pos, store, pump);
    }

    static void run(World world, long pos, PlacedPack owner) {
        if (!owner.live(world, pos, null, null)) return;
        var shell = owner.slot().get();
        var bag = Pack.read(shell);
        if (bag == null || PackUnit.of(bag, Fitting.TANK) == null) return;
        var rule = Fitting.PUMP.active(bag.sockets());
        if (rule == null || !rule.pipe.due(world.getTick())) return;
        for (var face : Direction.ALL) {
            int flow = rule.pipe.flow(face);
            if (flow == 0 || !open(world,pos,face)) continue;
            var home = owner.fluidPort(face);
            if (home == null) continue;
            long next = offset(pos,face);
            for (var other : liquids(world, next, face.opposite())) {
                var from = flow == 1 ? other : home;
                var to = flow == 1 ? home : other;
                if (owner.slot().get() != shell || !owner.live(world,pos,face,null)) return;
                if (!rule.pipe.fluid(rule, face, from.fluid())) continue;
                if (pump(from, flow == 1 ? next : pos, to, flow == 1 ? pos : next, rule.pipe.limit(true),
                        () -> owner.slot().get() == shell && open(world,pos,face)) > 0) return;
            }
        }
    }

    /** The section carrying the pump is the only one with physical connections. */
    static void run(World world, long pos, Cistern owner) {
        var rack = owner.gear();
        if (rack == null || !owner.intact()) return;
        var rule = rack.pump();
        if (rule == null || !rule.pipe.due(world.getTick())) return;
        var body = owner.body(0);
        if (body == null || body.owner() != owner || body.paused() || !body.endsLoaded()) return;
        for (var face : Direction.ALL) {
            int flow = rule.pipe.flow(face);
            if (flow == 0 || !open(world,pos,face)) continue;
            var home = owner.fluidPort(face);
            if (home == null) continue;
            long next = offset(pos,face);
            for (var other : liquids(world, next, face.opposite())) {
                var from = flow == 1 ? other : home;
                var to = flow == 1 ? home : other;
                if (owner.gear() != rack || owner.body(0) != body || body.paused()) return;
                if (!rule.pipe.fluid(rule, face, from.fluid())) continue;
                if (pump(from, flow == 1 ? next : pos, to, flow == 1 ? pos : next, rule.pipe.limit(true),
                        () -> owner.gear() == rack && owner.body(0) == body && !body.paused()
                            && body.endsLoaded() && open(world,pos,face)) > 0) return;
            }
        }
    }

    private static boolean open(World world, long pos, Direction side) {
        long other = offset(pos,side);
        return y(other) == y(pos) + side.dy && Wall.permitted(world, pos, side, null)
            && Wall.permitted(world, other, side.opposite(), null);
    }

    private static List<FluidPort> liquids(World world, long pos, Direction side) {
        return FluidLookup.findAll(world,x(pos),y(pos),z(pos),side);
    }

    /** A store without a built-in tank can relay liquid between two real neighbouring reservoirs. */
    private static void bridge(World world, long pos, Cabinet store, FittingRule rule) {
        var pipe = rule.pipe;
        long before = store.revision();
        for (var input : Direction.ALL) {
            if (pipe.flow(input) != 1 || (store.closed(input) & 1) != 0 || !open(world,pos,input)) continue;
            long a = offset(pos,input);
            for (var from : liquids(world,a,input.opposite())) {
                if (!pipe.fluid(rule,input,from.fluid())) continue;
                for (var output : Direction.ALL) {
                    if (pipe.flow(output) != 2 || (store.closed(output) & 2) != 0 || !open(world,pos,output)
                            || !pipe.fluid(rule,output,from.fluid())) continue;
                    long b = offset(pos,output);
                    for (var to : liquids(world,b,output.opposite())) {
                        if (pump(from,a,to,b,pipe.limit(true), () -> Cabinet.at(world,pos) == store
                                && store.revision() == before && open(world,pos,input) && open(world,pos,output)) > 0) return;
                    }
                }
            }
        }
    }

    static int pump(FluidPort from, long a, FluidPort to, long b, int limit, BooleanSupplier active) {
        if (limit <= 0 || !from.canExtract() || !to.canInsert() || !active.getAsBoolean()
                || FluidLookup.storageKey(from,a).equals(FluidLookup.storageKey(to,b))) return 0;
        String id = from.fluid();
        if (!PackUnit.fluid(id)) return 0;
        return deliver(from,to,id,limit,active);
    }

    static int deliver(FluidPort from, FluidPort to, String id, int limit, BooleanSupplier active) {
        return FluidLookup.move(from, to, limit, () -> id.equals(from.fluid()) && active.getAsBoolean());
    }

    private static void items(World world, long pos, Cabinet store, FittingRule rule) {
        var pipe = rule.pipe;
        // Send first so a full tray can make room for the incoming batch in the same pulse.
        for (int flow = 2; flow >= 1; flow--) {
            for (var face : Direction.ALL) {
                if (pipe.flow(face) != flow || !open(world,pos,face) || (store.closed(face) & flow) != 0) continue;
                long next = offset(pos,face);
                var home = ItemLookup.find(world,x(pos),y(pos),z(pos),face);
                var other = ItemLookup.find(world,x(next),y(next),z(next),face.opposite());
                if (home == null || other == null) continue;
                boolean push = flow == 2;
                long before = store.revision();
                var from = push ? home : other;
                var to = push ? other : home;
                long a = push ? pos : next;
                int n = transfer(world, from, a, to, push ? next : pos, pipe.limit(false),
                    item -> pipe.item(rule,face,item,store.items()),
                    () -> store.revision() == before && Cabinet.at(world,pos) == store && open(world,pos,face));
                if (n > 0) break;
            }
        }
    }

    static int transfer(World world, ItemPort from, long a, ItemPort to, long b, int limit,
                        Predicate<ItemStack> allow, BooleanSupplier active) {
        if (limit <= 0 || !from.canExtract() || !to.canInsert() || !active.getAsBoolean()) return 0;
        var keys = new HashSet<>();
        for (var source : from.stockSources()) keys.add(source.storageKey(a));
        if (keys.isEmpty()) return 0;
        var sample = from.extract(limit, item -> allow.test(item) && to.insert(item.withQuantity(1),true) > 0, true);
        if (ItemStack.isEmpty(sample)) return 0;
        for (var destination : to.stockInputs(sample)) if (keys.contains(destination.storageKey(b))) return 0;
        int n = Math.min(sample.getQuantity(), Math.min(limit, to.insert(sample,true)));
        if (n <= 0 || !active.getAsBoolean()) return 0;
        var paid = from.extract(n, item -> Cargo.same(sample,item), false);
        if (ItemStack.isEmpty(paid)) return 0;
        int accepted = Cargo.same(paid,sample) ? to.insert(paid,false) : 0;
        int left = paid.getQuantity() - accepted;
        if (left > 0) refund(world, a, from, paid.withQuantity(left));
        return accepted;
    }

    /** An input may have been refilled during another machine's callback. This is a
     * reversal of a failed delivery, never a new offer to an armed disposal fitting. */
    static void refund(World world, long pos, ItemPort from, ItemStack remainder) {
        int left = remainder.getQuantity() - Disposal.preserve(() -> from.insert(remainder,false));
        if (left > 0) DroppedItems.drop(world,x(pos)+.5,y(pos)+.5,z(pos)+.5,remainder.withQuantity(left));
    }
}
