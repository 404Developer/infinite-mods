package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.List;
import java.util.UUID;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Inventory and save boundaries, including in-flight channels, independent of a world or player. */
final class ProcessingChecks {
    static void run(String ore) {
        int roles = 0;
        for (var id : Fitting.ITEMS.keySet()) {
            var kind = Fitting.ITEMS.get(id);
            if (!WorkOrder.role(kind)) continue;
            roles++;
            var item = new ItemStack(id);
            var rule = FittingRule.read(item);
            check(rule != null && rule.work != null && !rule.work.running(), "Idle " + id);
            var order = rule.work;
            order.select("Recipe");
            order.grid[8] = ore;
            if (kind.filter) check(rule.sample(new ItemStack(ore), FittingRule.limit(item)), "Processing ingredient filter");
            var player = UUID.randomUUID();
            for (var tier : StoreKind.TIERS) {
                var shell = new ItemStack("Stowage_" + tier + "_Pack");
                var bag = Pack.read(shell);
                order.start(player, bag.id(), kind.advanced(item), "Bill 1");
                order.elapsed = 1500;
                if (WorkOrder.fire(kind)) { order.heat = 3200; order.ash = 1; }
                var written = rule.write(item);
                check(written != null && bag.fit(written) && !bag.fit(item), "Unique job role for " + id);
                var loaded = Pack.read(bag.write(shell));
                var job = kind.active(loaded.sockets()).work;
                check(job.owner.equals(player) && job.host.equals(loaded.id()) && job.repeat == kind.advanced(item)
                    && job.grid[8].equals(ore) && job.elapsed == 1500 && job.heat == order.heat && job.ash == order.ash,
                    "In-flight order on " + tier);
                check(loaded.items().isEmpty(), "Ghost samples never become stock");
                var tray = new SimpleItemContainer((short) 2);
                check(StoreGear.install(tray, written) && !StoreGear.install(tray, item), "Unique local station");
                check(!StoreGear.install(tray, new ItemStack(kind.id)), "No second version of the same role");
                job.paid(0, 0);
                check(job.elapsed == 0 && job.running() == kind.advanced(item), "One batch or repeat");
                job.select("OtherRecipe");
                check(!job.running() && job.grid[8].isEmpty(), "Recipe change clears old pins and progress");
            }
            order.elapsed = -2;
            check(rule.write(item) == null, "Reject invalid elapsed");
            order.elapsed = 0;
            order.host = null;
            check(rule.write(item) == null, "Reject missing host");
            order.stop();
            order.repeat = true;
            check(rule.write(item) == null, "Reject orphan automation");
            order.stop();
            order.heat = 600001;
            check(rule.write(item) == null, "Reject fabricated burn time");
            order.heat = 0;
            order.grid = new String[10];
            check(rule.write(item) == null, "Reject extra cells");
        }
        check(roles == 8, "All U07 fittings");
        for (var key : List.of("Fixture_Saw", Pack.IRON, Fitting.GRID.id))
            check(!ProcessRecipe.plain(new ItemStack(key)), "Reject tool, nested pack or fitting as material");
    }
}
