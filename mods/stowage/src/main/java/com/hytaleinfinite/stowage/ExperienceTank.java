package com.hytaleinfinite.stowage;

import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.stowage.ServiceJob.*;
import static com.hytaleinfinite.stowage.ServiceMode.*;

/** A single chosen reservoir and a single account. No scan, currency fallback or partial player payment. */
final class ExperienceTank {
    private ExperienceTank() {}

    record Target(String fluid, String tank) {}
    private record Ticket(Object host, ExperienceProvider provider, int goal, Target target, FluidPort.Balance before) {}

    private record Tank(PackUnit unit, FluidPort port, FluidPort.Balance balance) {
        boolean allows(boolean deposit) {
            return unit == null ? deposit ? port.canInsert() : port.canExtract()
                : deposit ? unit.input() : unit.output();
        }

        boolean apply(ServiceHost host, String liquid, int next) {
            if (!balance.accepts(liquid, next) || !allows(next > balance.amount()) || !host.live()) return false;
            if (unit != null) {
                unit.stored = next;
                unit.liquid = next > 0 ? liquid : "";
                return unit.save(host.bag) && host.save();
            }
            return port.exchange(host.carry.player().getUuid(), balance, liquid, next);
        }
    }

    private static Tank locate(ServiceHost host) {
        if (host.bag != null && Fitting.TANK.index(host.tray) >= 0) {
            var unit = PackUnit.of(host.bag, Fitting.TANK);
            if (unit == null || !unit.input() && !unit.output()) return null;
            return new Tank(unit, null, new FluidPort.Balance("Pack:" + unit.id, unit.liquid,
                Math.toIntExact(unit.stored), unit.capacity()));
        }
        if (host.carried() || y(host.pos) <= 0 || !host.permitsRepeat()) return null;
        long below = offset(host.pos, Direction.DOWN);
        var actor = host.carry.player().getUuid();
        for (UUID user : new UUID[]{actor, null}) {
            if (!Wall.permitted(host.world, host.pos, Direction.DOWN, user)
                    || !Wall.permitted(host.world, below, Direction.UP, user)) return null;
        }
        var port = FluidLookup.find(host.world, x(below), y(below), z(below), Direction.UP);
        if (port == null) return null;
        var view = port.balance(actor);
        return view == null ? null : new Tank(null, port, view);
    }

    private static ExperienceProvider.Liquid liquid(ExperienceProvider provider) {
        var fluid = provider == null ? null : provider.liquid();
        return fluid != null && fluid.provider().equals(provider.name()) ? fluid : null;
    }

    static Target target(ServiceHost host) {
        var fluid = liquid(ExperienceProvider.current());
        if (fluid == null) return null;
        var tank = locate(host);
        if (tank == null || tank.balance.amount() > 0 && !fluid.id().equals(tank.balance.liquid())) return null;
        return new Target(fluid.id(), tank.balance.identity());
    }

    /** Signed relative to the player. Round down to complete points, including at either capacity boundary. */
    static int delta(ServiceMode mode, int points, int goal, int amount, int capacity, int rate) {
        if (!mode.liquid() || points < 0 || goal < 0 || amount < 0 || capacity < amount || rate < 1 || rate > 1000) return 0;
        int pulse = 1000 / rate;
        if (points > goal && mode != TANK_REFILL)
            return -Math.min(pulse, Math.min(points - goal, (capacity - amount) / rate));
        if (points < goal && mode != TANK_DRAIN)
            return Math.min(pulse, Math.min(goal - points, amount / rate));
        return 0;
    }

    static ServiceJob plan(ServiceHost host, FittingRule rule, ExperienceProvider provider,
                           ServiceMode mode, int level, int points, int goal) {
        var fluid = liquid(provider);
        if (fluid == null) return stop("This provider has no XP liquid.");
        if (rule.mode != FittingRule.Mode.DEFAULT) return stop("Reset the item filter for tank mode.");
        var tank = locate(host);
        if (tank == null) return stop("Fit a reservoir or stand the host on a compatible tank.");
        var before = tank.balance;
        if (before.amount() > 0 && !before.liquid().equals(fluid.id())) return stop("The tank contains a different liquid.");
        int rate = fluid.millibucketsPerPoint();
        int change = delta(mode, points, goal, before.amount(), before.capacity(), rate);
        if (change == 0) return stop("Target reached or no whole point fits.");
        if (!tank.allows(change < 0)) return stop("This tank direction is closed.");
        int next = before.amount() - change * rate;
        var target = new Target(fluid.id(), before.identity());
        var ticket = new Ticket(host.version(), provider, goal, target, before);
        var quote = new Quote(ticket, (short)-1, null, null, List.of(),
            (tank.unit == null ? "Below" : "Reservoir") + " · " + before.amount() + " → " + next + " mB",
            points + " → " + (points + change) + " XP · " + rate + " mB/XP", false);
        var ref = host.carry.player().getReference();
        return new ServiceJob(quote, () -> ExperiencePump.active(host, ref) && ExperienceProvider.current() == provider
            && provider.exchange(ref, points, points + change, () -> {
                if (!ExperiencePump.active(host, ref)) return false;
                var current = locate(host);
                return current != null && current.balance.equals(before)
                    && ExperienceProvider.current() == provider && fluid.equals(liquid(provider))
                    && goal == provider.threshold(level) && current.apply(host, fluid.id(), next);
            }));
    }
}
