package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** A review names physical placements, never the shared inventory behind a shell.
 * Bit zero selects sample locks. Other bits select one of the six display masks. */
record NetworkGroup(Linking.Target hub, Routes.Watch path, List<Linking.Target> targets,
                    int bit, boolean set, int edits, int unavailable, long policy) {
    static NetworkGroup review(Carry carry, Linking.Target hub, int bit) {
        var world = carry.world();
        if (!hub.hub() || !Linking.allowed(carry, hub.pos()) || !hub.current(world)) return null;
        var wall = Wall.open(world, hub.pos(), null, carry.player().getUuid());
        if (wall == null) return null;
        var positions = new LinkedHashSet<Long>();
        var route = Routes.physical(wall, positions);
        for (var m : route.items()) positions.add(m.pos());
        for (var t : route.tanks()) positions.add(t.pos());
        var targets = new ArrayList<Linking.Target>();
        int clear = 0, marked = 0, skipped = route.missing();
        for (long pos : positions) {
            var t = Linking.Target.at(world, pos);
            if (t == null || !t.eligible()) return null;
            if (bit == 0) {
                if (!t.drawer()) continue;
                // Shared locks must pass the ledger's own access and receipt protocol.
                if (t.store() != null && t.store().channel()) { skipped++; continue; }
            }
            if (!Linking.allowed(carry, pos)) return null;
            targets.add(t);
            if (bit != 0) {
                if (t.links().hidden(bit)) marked++;
                else clear++;
            } else {
                for (int cell = 0; cell < fronts(t); cell++) {
                    if (locked(t, cell)) marked++;
                    else if (sampled(t, cell)) clear++;
                }
            }
        }
        if (!Routes.current(wall, route.path()) || !hub.current(world)
                || targets.stream().anyMatch(t -> !t.current(world))) return null;
        return new NetworkGroup(hub, route.path(), List.copyOf(targets), bit, clear != 0,
            clear != 0 ? clear : marked, skipped, FittingProviders.revision());
    }

    private static int fronts(Linking.Target t) {
        if (t.tank() != null) return t.tank().spec().cells();
        return t.store().spec().compact() ? 1 : t.store().spec().compartments();
    }

    private static boolean locked(Linking.Target t, int cell) {
        return t.tank() != null ? t.tank().locked(cell) : t.store().locked(cell);
    }

    private static boolean sampled(Linking.Target t, int cell) {
        return t.tank() != null ? !t.tank().sample(cell).isEmpty() : t.store().sample(cell) != null;
    }

    private boolean change(Linking.Target t, int cell) {
        return locked(t, cell) != set && (!set || sampled(t, cell));
    }

    String preview(String label) {
        String action = bit == 0 ? set ? "lock" : "unlock" : (set ? "hide " : "show ") + label + " on";
        String scope = bit == 0 ? " fronts" : " stores";
        return (edits == 0 ? "No eligible changes." : "Press again to " + action + " " + edits + scope + ".")
            + (unavailable == 0 ? "" : "   " + unavailable + " unavailable or skipped.");
    }

    String commit(Carry carry, ItemStack tool) {
        // Validate every item lock on a private copy. Invalid samples and oversized
        // plans must fail before touching any store or disarming an overflow fitting.
        if (!hub.current(carry.world()) || targets.stream().anyMatch(t -> !t.current(carry.world()))) {
            return "Stores or access changed. Review again.";
        }
        var copies = new ArrayList<Cabinet>(targets.size());
        for (var t : targets) {
            Cabinet copy = null;
            if (bit == 0 && t.store() != null) {
                for (int i = 0; i < fronts(t); i++) if (change(t, i)) {
                    if (copy == null) copy = t.store().clone();
                    if (!copy.toggleLock(i, null)) return "A sample cannot be changed. Nothing saved.";
                }
            }
            copies.add(copy);
        }
        // Rebuild the review after all callbacks and require the very same members,
        // authority, stock, tool, route generation and operation.
        if (!equals(review(carry, hub, bit)) || carry.hand().get() != tool) {
            return "Stores or access changed. Review again.";
        }
        var world = carry.world();
        for (int n = 0; n < targets.size(); n++) {
            var t = targets.get(n);
            if (bit != 0) {
                if (t.links().hidden(bit) != set) t.apply(world, t.links().visibility(bit));
            } else if (t.tank() != null) {
                for (int i = 0; i < fronts(t); i++) if (change(t, i)) t.tank().toggle(i);
            } else if (copies.get(n) != null) {
                t.store().adopt(copies.get(n));
                Linking.dirty(world, t.pos());
            }
        }
        return "Saved " + edits + (bit == 0 ? " sample lock changes." : " display changes.");
    }
}
