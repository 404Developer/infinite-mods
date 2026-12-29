package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;

/**
 * A supply owns one paid sample, outside every stock surface. Making a copy is an
 * explicit player action. No virtual quantities, synthetic ports or automatic output.
 */
final class Supply {
    static final String CREATIVE = "Stowage_Creative_Supply";
    static final String ADVENTURE = "stowage.supply.survival";
    static final String OPERATOR = "stowage.supply.creative";
    private static final String LOCKED = "Check your mode and server permissions.";
    private ItemStack shown;
    private Object version;
    private java.util.UUID origin;

    static boolean accepts(ItemStack module, ItemStack item) {
        if (Fitting.type(module) != Fitting.SUPPLY || !Cargo.automatic(item) || item.getQuantity()!=1
                || item.getItem().getMaxStack()<2 || DrawerFittings.isFitting(item.getItemId())
                || item.getMaxDurability()>0) return false;
        return item.equals(new ItemStack(item.getItemId()));
    }

    static boolean occupied(ItemStack module) {
        if (Fitting.type(module) != Fitting.SUPPLY) return false;
        var rule = FittingRule.read(module);
        return rule == null || rule.seed != null;
    }

    static boolean permitted(ItemStack module, PlayerRef player) {
        if (Fitting.type(module) != Fitting.SUPPLY) return true;
        if (player == null) return false;
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || !ref.getStore().getExternalData().getWorld().isInThread()) return false;
        var actor = ref.getStore().getComponent(ref, Player.getComponentType());
        if (actor == null) return false;
        if (CREATIVE.equals(module.getItemId()))
            return actor.getGameMode()==GameMode.Creative && player.hasPermission(PermissionsModule.ROOT,false)
                && player.hasPermission(OPERATOR,false);
        return actor.getGameMode()==GameMode.Adventure && player.hasPermission(ADVENTURE,false);
    }

    void show(BlockScreen.View view, ServiceHost host, short socket) {
        var module = host == null ? null : host.module(socket);
        var rule = Fitting.type(module)==Fitting.SUPPLY ? FittingRule.read(module) : null;
        shown = rule == null ? null : module;
        view.visible("#RigSupply",shown!=null);
        if (rule == null) return;
        version = host.version();
        origin = host.id;
        boolean allowed = permitted(module,host.carry.player());
        boolean enabled = !rule.paused && allowed;
        var seed = rule.seed;
        view.text("#SupplyMode",CREATIVE.equals(module.getItemId()) ? "Creative   /   Operator" : "Adventure   /   Server grant");
        view.text("#SupplyHint",!allowed ? LOCKED : rule.paused ? "Enable this fitting first."
            : seed == null ? "Click a plain stack in cargo to store one." : "Copies go straight to your inventory.");
        view.slots("#SupplyItem",List.of(seed==null ? ItemStack.EMPTY : seed));
        view.visible("#SupplyStack",enabled && seed!=null);
        view.visible("#SupplyOne",enabled && seed!=null);
        view.visible("#SupplyReturn",allowed && seed!=null);
    }

    String handle(ServiceHost host, short socket, String action, int slot) {
        if (host == null || !host.live() || !host.id.equals(origin) || !host.version().equals(version)) return "Reopen this fitting.";
        var module = host.module(socket);
        if (Fitting.type(module)!=Fitting.SUPPLY || !module.equals(shown)) return "Select the supply fitting again.";
        if (!permitted(module,host.carry.player())) return LOCKED;
        var rule = FittingRule.read(module);
        if (rule == null) return "Check the supply fitting.";
        if ("SupplyReturn".equals(action)) {
            if (rule.seed==null || !host.give(rule.seed)) return "Check the seed, filters and free cargo space.";
            rule.seed = null;
        } else if (rule.paused) return "Enable this fitting first.";
        else if ("Cargo".equals(action)) {
            if (rule.seed!=null) return "Return the current seed first.";
            if (slot<0 || slot>=host.stock.getCapacity()) return "Select a cargo slot.";
            var item = host.usable((short)slot);
            if (ItemStack.isEmpty(item) || !accepts(module,item.withQuantity(1)))
                return "Choose an unprotected, plain stackable item.";
            host.debit((short)slot,1);
            rule.seed = item.withQuantity(1);
        } else {
            if (rule.seed==null || !accepts(module,rule.seed)) return "Supply needs a seed.";
            int n = switch (action) {
                case "SupplyOne" -> 1;
                case "SupplyStack" -> rule.seed.getItem().getMaxStack();
                default -> 0;
            };
            if (n<=0) return "Select a supply action.";
            var receiver = host.carry.receiver();
            int room = receiver.insert(rule.seed.withQuantity(n),true);
            if (room<=0) return "Make room in your inventory.";
            if (!host.live() || !permitted(module,host.carry.player())) return LOCKED;
            int delivered = receiver.insert(rule.seed.withQuantity(Math.min(n,room)),false);
            return "Supplied " + delivered + " to your inventory.";
        }
        var changed = rule.write(module);
        if (changed==null || !permitted(module,host.carry.player()) || !host.saveFitting(socket,changed))
            return "No changes. Check the fitting and cargo.";
        return rule.seed==null ? "Seed returned to cargo." : "Set aside one item as the seed.";
    }
}
