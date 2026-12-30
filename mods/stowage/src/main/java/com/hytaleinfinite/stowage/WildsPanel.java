package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.pack;

final class WildsPanel {
    static final List<String> BUTTONS = List.of("Wilds", "WildCamp", "WildCarrier", "WildPrev", "WildNext",
        "WildSave", "WildApply", "WildRecover", "WildRetire", "WildExit");
    boolean open;
    private int index;
    private boolean refresh;
    private String confirm = "";
    String draft = "";

    void show(BlockScreen.View view, Carry carry, Pack bag, boolean placed) {
        var player = carry.player();
        var mark = WildsMark.on(bag, Fitting.CARRIER);
        var roll = WildsMark.on(bag, Fitting.BEDROLL);
        view.text("#SideTitle", "Field kit    /    Click a socket to toggle");
        view.text("#Modules", "Inspect    /    " + bag.id().toString().substring(0, 8));
        StorePage.row(view, "#WildSockets", 7, Cargo.grid(bag.sockets(), 0, bag.sockets().getCapacity()));
        int total = WildsLoad.count(carry);
        var policy = StowageSettings.current();
        String limit = policy.limit() == 0 ? "No limit" : "Limit " + policy.limit();
        view.text("#WildLoad", total + " packs    /    " + limit + "    /    Walking speed " + policy.speed(total) + "%");
        view.text("#WildCampText", roll != null ? "Fold bedroll" : placed ? "Deploy bedroll" : "Bedroll");
        view.text("#WildCarrierText", mark == null ? "Catch creature" : "Release");
        view.text("#WildStatus", mark != null ? "Keeper " + mark.owner().toString().substring(0,8) + "   /   " + mark.occupant().replace('_',' ')
            : roll != null ? "Use the mat at night. Fold before lifting." : placed ? "Leave dry ground for your bedroll." : "Aim before opening a fitted pack.");
        var plans = WildsPlans.of(player, false);
        String label = plans == null ? "" : plans.label(index);
        view.text("#WildSlot", (index+1) + "    /    " + (label.isBlank() ? "Empty template" : label));
        if (refresh) {
            view.inputValue("#WildName", draft = label);
            refresh = false;
        }
        view.text("#WildID", "Pack   " + bag.id());
        view.visible("#WildRecover", Wilds.operator(player));
        view.visible("#WildRetire", Wilds.operator(player) && mark != null && !placed);
    }

    String toggle(Slot slot, ItemStack shell, Pack bag, int i, String language) {
        confirm = "";
        if (i < 0 || i >= bag.sockets().getCapacity()) return "Select an installed fitting.";
        var module = bag.sockets().getItemStack((short)i);
        var rule = FittingRule.read(module);
        if (rule == null) return "Empty socket.";
        rule.paused = !rule.paused;
        if (!bag.configure((short)i, rule) || !slot.replace(shell, bag.write(shell))) return "That fitting needs to stay active.";
        return Fitting.label(module, language) + (rule.paused ? " paused." : " enabled.");
    }

    String click(Carry carry, PlacedPack placed, long host, Slot slot, ItemStack shell, String button) {
        if (carry == null || !BUTTONS.contains(button) || slot.get() != shell || slot.parent() != null) return "Open the outer pack first.";
        var bag = Pack.read(shell);
        if (bag == null) return "Pack changed. Reopen it.";
        boolean confirmed = button.equals(confirm);
        confirm = "";
        if ("Wilds".equals(button)) {
            open = refresh = true;
            return "Set a template name to save list quantities and protected slots.";
        }
        if (!open) return "";
        switch (button) {
            case "WildExit" -> open = false;
            case "WildCamp" -> { return WildsCamp.toggle(carry, placed, host, shell, bag); }
            case "WildRetire", "WildCarrier" -> {
                if (placed != null) return "Lift the pack and aim before opening Field kit.";
                boolean rescue = button.equals("WildRetire");
                if (rescue && !Wilds.operator(carry.player())) return "Recovery permission required.";
                if (rescue && !confirmed) {
                    confirm = button;
                    return "Select Rescue again to release for the keeper or clear a retired receipt.";
                }
                return WildsCarrier.act(carry, slot, shell, bag, rescue);
            }
            case "WildPrev", "WildNext" -> {
                index = Math.floorMod(index + (button.equals("WildPrev") ? -1 : 1), WildsPlans.COUNT);
                refresh = true;
            }
            case "WildSave" -> {
                var plans = WildsPlans.of(carry.player(), true);
                if (!plans.label(index).isBlank() && !confirmed) {
                    confirm = button;
                    return "Save again to overwrite " + plans.label(index) + ".";
                }
                return plans.save(index, draft, bag) ? "Packing list and guards saved." : "Enter a name of 1 to 20 characters.";
            }
            case "WildApply" -> {
                var plans = WildsPlans.of(carry.player(), false);
                if (plans == null || !plans.apply(index, bag)) return "Empty template or insufficient slots.";
                if (!confirmed) {
                    confirm = button;
                    return "Apply again to replace the packing list and protected slots.";
                }
                return slot.replace(shell, bag.write(shell)) ? "Applied " + plans.label(index) + "." : "Pack changed.";
            }
            case "WildRecover" -> { return recover(carry); }
            default -> { }
        }
        return "";
    }

    /** Move an actual loaded drop. No historical shell, nested cargo or cached page can mint a new pack. */
    private static String recover(Carry carry) {
        if (!Wilds.operator(carry.player())) return "Recovery permission required.";
        var w = carry.world();
        var min = new Vector3d(carry.at()).sub(5,5,5);
        var max = new Vector3d(carry.at()).add(5,5,5);
        var store = w.getEntityStore().getStore();
        for (var ref : DroppedItems.within(w, min, max)) {
            if (!ref.isValid()) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || body == null || !Pack.isPack(item.getItemStack())) continue;
            var original = item.getItemStack();
            var pos = new Vector3d(body.getPosition());
            long p = pack((int)Math.floor(pos.x), (int)Math.floor(pos.y), (int)Math.floor(pos.z));
            if (pos.distanceSquared(carry.at()) > 25 || !WildsSite.permits(carry, p, Kind.USE, original, "")
                    || !Wilds.operator(carry.player()) || !ref.isValid() || store.getComponent(ref, ItemComponent.getComponentType()) != item
                    || item.getItemStack() != original || !body.getPosition().equals(pos)) continue;
            if (!WildsLoad.accepts(carry, original, 0)) return "Put down a pack first.";
            if (DroppedItems.collect(w, ref, carry.receiver()) == 1) {
                System.getLogger(WildsPanel.class.getName()).log(System.Logger.Level.INFO,
                    "Operator " + carry.player().getUuid() + " recovered " + original.getItemId() + " at " + pos);
                return "Recovered one dropped pack.";
            }
        }
        return "No accessible loose pack within five blocks, or inventory full.";
    }
}
