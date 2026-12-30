package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** An edit pays for the exact live sections and rack shown to this player. */
record TankOrder(Cistern.Body body, List<Long> versions, ItemStack held, long policy) {
    static TankOrder capture(Cistern.Body body, ItemStack held) {
        return new TankOrder(body, body.members().stream().map(Cistern::revision).toList(), held, FittingProviders.revision());
    }

    boolean valid(Carry carry, boolean reskin) {
        if (carry == null || !body.endsLoaded()) return false;
        for (var member : body.members()) {
            if (!Linking.allowed(carry, member.position())
                    || reskin && !Workshop.editable(carry, member.position())) return false;
        }
        if (!body.permitted(carry.player().getUuid(), null)) return false;
        for (int i = 0; i < versions.size(); i++) {
            var section = body.members().get(i);
            if (section.busy || section.revision() != versions.get(i)
                    || Cistern.at(carry.world(), section.position()) != section) return false;
        }
        return policy == FittingProviders.revision() && body.endsLoaded() && body.owner().body(0) == body;
    }

    private static boolean saves(Cistern copy) {
        if (!copy.intact()) return false;
        var item = new ItemStack(copy.id()).withMetadata(Cistern.DATA, copy);
        return RecoveryShell.fits(item) && Cistern.read(item) != null;
    }

    String equip(Carry carry, TankGear next, boolean install, ItemStack remove) {
        return equip(carry,next,install,remove,() -> Refit.current(carry));
    }

    String equip(Carry carry, TankGear next, boolean install, ItemStack remove,
                 java.util.function.BooleanSupplier accessible) {
        if (next == null) return "Use a compatible stack fitting, Pump or Disposal.";
        var owner = body.owner();
        if (!body.canFit(next)) return "Drain the excess before reducing capacity.";
        var copy = owner.clone();
        copy.gear(next);
        if (!saves(copy) || !valid(carry,false) || carry.hand().get() != held) return "Check access, levels and your hand.";
        if (install) {
            if (ItemStack.isEmpty(held) || !Workshop.pay(carry.hand(), held, 1)) return "Hold one fitting.";
            if (!valid(carry,false) || !accessible.getAsBoolean()) {
                carry.recover(held.withQuantity(1));
                return "Bank changed. Fitting returned.";
            }
        }
        owner.gear(next);
        if (!ItemStack.isEmpty(remove)) carry.recover(remove);
        return next.armed() ? "Armed. Matching excess will be destroyed." : "Cistern fittings saved.";
    }

    Cistern.Impact preview(Carry carry, int grade) {
        String target = "Stowage_" + StoreKind.TIERS.get(grade) + "_Cistern";
        var scope=Cistern.impact(body,target);
        return allowsUpgrade(carry,target,scope) ? scope : null;
    }

    private boolean allowsUpgrade(Carry carry,String target,Cistern.Impact scope) {
        return scope!=null && scope.permitted(carry) && valid(carry,true)
            && scope.equals(Cistern.impact(body,target));
    }

    String upgrade(Carry carry, Cistern.Impact scope) {
        var first = body.members().getFirst();
        int grade = Refit.grade(held);
        int count = body.members().size();
        if (grade <= first.spec().tier() || held.getQuantity() < count)
            return "Hold one higher-tier kit per section.";
        String target = "Stowage_" + StoreKind.TIERS.get(grade) + "_Cistern";
        var owner = body.owner();
        var rack = owner.gear();
        var resized = rack == null ? null : rack.resized(Cistern.TYPES.get(target).sockets());
        if (rack != null && resized == null) return "Check the installed fittings.";
        for (var part : body.members()) {
            var trial = part.clone();
            trial.upgrade(target, part == owner ? resized : null);
            if (!saves(trial)) return "Check stored fittings and liquid.";
        }
        if (!allowsUpgrade(carry,target,scope) || !Workshop.pay(carry.hand(),held,count))
            return "Bank, neighbour or access changed. Check the upgrade again.";
        int changed = 0;
        boolean reserved = false;
        boolean done = false;
        try {
            if (!allowsUpgrade(carry,target,scope)) return "Bank changed. Kits returned.";
            reserved = true;
            for (var c : body.members()) c.busy = true;
            for (var c : body.members()) {
                if (!Workshop.reface(carry.world(),c.position(),target)) return "Cannot change this section. Kits returned.";
                changed++;
                if (!finish(carry.world(), c)) return "Cannot keep the finish. Kits returned.";
            }
            for (var c : body.members()) c.upgrade(target, c == owner ? resized : null);
            done = true;
            return "Upgraded " + count + " section" + (count == 1 ? "." : "s.");
        } finally {
            if (!done) for (int i = 0; i < changed; i++) {
                var c = body.members().get(i);
                if (Cistern.at(carry.world(),c.position()) == c && Workshop.reface(carry.world(),c.position(),c.id()))
                    finish(carry.world(), c);
            }
            if (reserved) for (var c : body.members()) c.busy = false;
            if (!done) carry.recover(held.withQuantity(count));
        }
    }

    private static boolean finish(World world, Cistern part) {
        long p = part.position();
        return Cistern.at(world,p) == part && (part.finish().isEmpty()
            || Blocks.setFinish(world,x(p),y(p),z(p),part.finish()) && Cistern.at(world,p) == part
                && part.finish().equals(Blocks.finish(world,x(p),y(p),z(p))));
    }
}
