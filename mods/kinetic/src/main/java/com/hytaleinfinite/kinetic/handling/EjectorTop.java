package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.item.Treated;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.IDLE;

/** Only the real stack on the spring is exposed to overhead work. Flights own their own cargo. */
record EjectorTop(Station at) implements Worktop, OpenItems, OpenItems.Lying {
    @Nullable
    static EjectorTop find(World world, int x, int y, int z) {
        var at = Handling.station(world, x, y, z);
        return at != null && Handling.EJECTOR.equals(at.id()) ? new EjectorTop(at) : null;
    }

    private boolean live() {
        return at.world().isInThread() && HandlingUnit.at(at.world(), at.x(), at.y(), at.z()) == at.unit();
    }

    static boolean busy(Station at) {
        var h = at.unit();
        long now = at.world().getTick();
        return h.claimUntil > now || h.airUntil > now && h.treated.isUnderway();
    }

    @Override @Nullable public ItemStack held() {
        return live() && !at.unit().finished ? at.unit().cargo : null;
    }

    @Override public void claim(boolean starting) {
        if (live()) at.unit().claimUntil = at.world().getTick() + 3;
    }

    @Override public boolean make(int count, @Nonnull List<ItemStack> made, boolean simulate) {
        var h = at.unit();
        var input = held();
        if (input == null || count <= 0 || count > input.getQuantity() || !Containers.fits(h.made, made)) return false;
        if (!simulate) {
            h.cargo = input.getQuantity() == count ? null : input.withQuantity(input.getQuantity() - count);
            if (!made.isEmpty()) h.made.addItemStacks(made);
            h.treated = new Treated();
            h.begin(IDLE);
            next(h);
            at.save();
        }
        return true;
    }

    /** Move the next finished stack onto the spring when all of the input has been worked. */
    static void next(HandlingUnit h) {
        if (h.cargo != null) return;
        h.cargo = h.made.isEmpty() ? null : ContainerPort.of(h.made).extract(
            h.launchSize() == 0 ? Integer.MAX_VALUE : h.launchSize(), s -> true, false);
        h.finished = h.cargo != null;
        h.treated = new Treated();
    }

    @Override @Nonnull public List<OpenItems.Lying> lying() {
        return held() == null || at.unit().claimUntil > at.world().getTick() ? List.of() : List.of(this);
    }

    @Override @Nonnull public ItemStack stack() {
        var stack = held();
        return stack == null ? ItemStack.EMPTY : stack;
    }

    @Override @Nonnull public Treated treated() {
        var h = at.unit();
        h.airUntil = at.world().getTick() + 2;
        return h.treated;
    }

    @Override @Nonnull public Vector3d where() { return Ejector.position(at, null); }

    @Override public void become(@Nonnull List<ItemStack> made) {
        var stack = held();
        if (stack == null) return;
        if (make(stack.getQuantity(), made, false)) return;
        // Air recipes may have more byproducts than fit next to the finished stack.
        if (make(stack.getQuantity(), List.of(), false))
            for (var extra : made) DroppedItems.fling(at.world(), where(), new Vector3d(0, 3, 0), extra);
    }
}
