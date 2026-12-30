package com.hytaleinfinite.stowage;

import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.fluid.FluidPort;

/** Whole-point exchanges with this cistern only. A different provider, level table or bank voids the quote. */
record TankExperience(ExperienceProvider provider, ExperienceProvider.Liquid liquid, int points,
                      int level, int goal, FluidPort.Balance before, int change) {
    static TankExperience quote(Carry carry, TankOrder order, ServiceMode mode, int level) {
        if (!ServiceState.adventure(carry) || !order.valid(carry, false)) return null;
        var provider = ExperienceProvider.current();
        var liquid = ExperienceTank.liquid(provider);
        var body = order.body();
        var rack = body.owner().gear();
        if (liquid == null || rack == null || !rack.experience()) return null;
        var before = body.balance(carry.player().getUuid());
        if (before == null || before.amount() != 0 && !liquid.id().equals(before.liquid())) return null;
        int points = provider.points(carry.player().getReference());
        int goal = provider.threshold(level);
        int change = ExperienceTank.delta(mode, points, goal, before.amount(), before.capacity(), liquid.millibucketsPerPoint());
        return change == 0 ? null : new TankExperience(provider,liquid,points,level,goal,before,change);
    }

    int after() { return before.amount() - change * liquid.millibucketsPerPoint(); }

    String summary() {
        return points + " → " + (points + change) + " XP    /    " + before.amount() + " → " + after() + " mB";
    }

    boolean pay(Carry carry, TankOrder order) {
        var ref = carry.player().getReference();
        if (ExperienceProvider.current() != provider || !ServiceState.adventure(carry)) return false;
        return provider.exchange(ref,points,points+change, () -> {
            var now = Carry.of(carry.world(), carry.player());
            return now != null && now.player().getReference() == ref && ServiceState.adventure(now)
                && goal == provider.threshold(level) && liquid.equals(ExperienceTank.liquid(provider))
                && order.valid(now,false) && ExperienceProvider.current() == provider
                && order.body().exchange(now.player().getUuid(), before, liquid.id(), after());
        });
    }
}
