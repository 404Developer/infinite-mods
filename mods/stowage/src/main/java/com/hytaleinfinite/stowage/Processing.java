package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.CraftRecipeEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Loaded world pulses only. A job never owns the items it has quoted. */
public final class Processing {
    private Processing() {}

    static void register(StowagePlugin plugin, BlockTracker cabinets) {
        var packs = new BlockTracker(PlacedPack.type) {};
        plugin.getChunkStoreRegistry().registerSystem(packs);
        WorldTicks.register(world -> {
            if (WorldTicks.steps(world.getTick(), world.getTps(), 2) == 0) return;
            var online = new HashMap<UUID, Carry>();
            for (var player : world.getPlayerRefs()) {
                var carry = Carry.of(world, player);
                if (carry == null) continue;
                online.put(player.getUuid(), carry);
                var slot = carry.pack();
                if (slot != null && busy(slot.get()) && !Channels.bound(slot.get())) {
                    var bag = Pack.read(slot.get());
                    if (bag != null) pulse(world, 0, null, carry, bag.sockets(), online);
                }
            }
            for (long pos : cabinets.positions(world)) {
                var store = Cabinet.at(world, pos);
                if (store != null && store.fitted()) pulse(world, pos, null, null, store.gear(), online);
            }
            for (long pos : packs.positions(world)) {
                var placed = BlockEntities.get(PlacedPack.type, world, x(pos), y(pos), z(pos));
                if (placed == null || !busy(placed.slot().get())) continue;
                var bag = Pack.read(placed.slot().get());
                if (bag != null) pulse(world, pos, placed, null, bag.sockets(), online);
            }
        });
    }

    // Only a prefilter. The full bag, rule and exact socket are validated again before work.
    @SuppressWarnings("deprecation")
    private static boolean busy(ItemStack shell) {
        if (ItemStack.isEmpty(shell)) return false;
        var meta = shell.getMetadata();
        if (meta == null || !meta.isDocument("StowagePack")) return false;
        var bag = meta.getDocument("StowagePack");
        if (!bag.isDocument("Sockets") || !bag.getDocument("Sockets").isDocument("Items")) return false;
        for (var entry : bag.getDocument("Sockets").getDocument("Items").values()) {
            if (!entry.isDocument() || !entry.asDocument().isDocument("Metadata")) continue;
            var data = entry.asDocument().getDocument("Metadata");
            if (!data.isDocument(FittingRule.KEY)) continue;
            var rule = data.getDocument(FittingRule.KEY);
            if (rule.isDocument("Work") && rule.getDocument("Work").containsKey("Owner")) return true;
        }
        return false;
    }

    private static void pulse(World world, long pos, PlacedPack placed, Carry carried, SimpleItemContainer tray,
                              Map<UUID, Carry> online) {
        for (short i = 0; i < tray.getCapacity(); i++) {
            var item = tray.getItemStack(i);
            var kind = Fitting.type(item);
            if (!WorkOrder.role(kind)) continue;
            var rule = FittingRule.read(item);
            if (rule == null || rule.paused || !rule.work.running()) continue;
            var order = rule.work;
            var actor = online.get(order.owner);
            if (carried != null && carried != actor) continue;
            if (!order.repeat && (actor == null || carried == null && actor.at().distanceSquared(
                    x(pos) + .5, y(pos) + .5, z(pos) + .5) > 64)) continue;
            var host = carried == null ? ServiceHost.station(world, pos, placed, order, actor)
                : ServiceHost.open(carried, null, null, 0, carried.pack());
            if (host == null || !host.id.equals(order.host) || !item.equals(host.module(i))) continue;
            var recipe = ProcessRecipe.book(kind).stream().filter(r -> r.id().equals(order.recipe)).findFirst().orElse(null);
            if (recipe == null || !recipe.eligible(order.repeat ? null : actor)) continue;
            var bill = new ProcessBill(recipe, rule, host, false);
            if (!bill.error.isEmpty() || !bill.signature.equals(order.bill)) continue;
            order.elapsed = order.elapsed < 0 ? 0 : order.elapsed + 500;
            if (order.elapsed >= recipe.time()) {
                deliver(host, i, item, rule, bill);
            } else {
                var fresh = host.fresh();
                if (fresh != null) fresh.saveFitting(i, rule.write(item));
            }
        }
    }

    static boolean deliver(ServiceHost host, short socket, ItemStack item, FittingRule rule, ProcessBill bill) {
        var order = rule.work;
        if (!bill.error.isEmpty() || !host.live()) return false;
        var ref = order.repeat || host.carry == null ? null : host.carry.player().getReference();
        if (!order.repeat) {
            if (ref == null || !ref.isValid()) return false;
            var event = new CraftRecipeEvent.Pre(bill.recipe.source(), 1);
            ref.getStore().invoke(ref, event);
            if (event.isCancelled() || !ref.isValid() || !bill.recipe.eligible(host.carry)
                    || !ProcessRecipe.book(Fitting.type(item)).contains(bill.recipe)) {
                var fresh = host.fresh();
                order.stop();
                if (fresh != null) fresh.saveFitting(socket, rule.write(item));
                return false;
            }
        }
        order.paid(bill.heat, bill.ash);
        if (!host.saveFitting(socket, rule.write(item))) return false;
        if (ref != null && ref.isValid()) ref.getStore().invoke(ref, new CraftRecipeEvent.Post(bill.recipe.source(), 1));
        return true;
    }

    static void refresh(Carry carry, ReturnTrip.Slot slot, ItemStack before) {
        var ref = carry.player().getReference();
        if (ref == null || !ref.isValid()) return;
        var body = ref.getStore().getComponent(ref, Player.getComponentType());
        if (body != null && body.getPageManager().getCustomPage() instanceof StorePage page)
            page.workChanged(slot, before);
    }

    /** Read-only in-flight status for a local station. A missing or stopped job returns -1. */
    public static int elapsed(World world, long pos, short socket) {
        var store = Cabinet.at(world, pos);
        SimpleItemContainer tray;
        if (store != null && store.fitted()) tray = store.gear();
        else {
            var placed = BlockEntities.get(PlacedPack.type, world, x(pos), y(pos), z(pos));
            var bag = placed == null ? null : Pack.read(placed.slot().get());
            if (bag == null) return -1;
            tray = bag.sockets();
        }
        if (socket < 0 || socket >= tray.getCapacity()) return -1;
        var rule = FittingRule.read(tray.getItemStack(socket));
        return rule == null || rule.work == null || !rule.work.running() ? -1 : Math.max(0, rule.work.elapsed);
    }
}
