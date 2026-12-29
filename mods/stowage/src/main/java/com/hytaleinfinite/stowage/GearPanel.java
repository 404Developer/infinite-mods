package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;

/** Only the draft and socket selection live on the page. Fitting settings travel on the item. */
final class GearPanel {
    static final List<String> BUTTONS = List.of("Rig", "RigExit", "RigPause", "RigPrev", "RigNext", "RigMode",
        "RigDeny", "RigClear", "RigSave", "RigOrder", "RigDye", "RigApply", "RigUnitFlow", "RigUnitSide", "RigUnitAuto", "ParentPack");
    short selected;
    Finish.Shade swatch = Finish.Shade.Natural;
    String draft = "";
    boolean open, refresh;
    private boolean dirty;

    void enter(String label) {
        selected = 0;
        draft = label;
        open = refresh = true;
    }

    void show(BlockScreen.View view, SimpleItemContainer tray, boolean pack) {
        if (selected >= tray.getCapacity()) selected = 0;
        var module = tray.getItemStack(selected);
        var type = Fitting.type(module);
        var rule = FittingRule.read(module);
        boolean filter = rule != null && type.filter;
        view.text("#SideTitle", "Fittings    /    " + (selected + 1) + " of " + tray.getCapacity());
        view.text("#Modules", rule == null ? "Choose a fitted socket" : module.getItemId().substring(8).replace('_', ' ')
            + (rule.paused ? "    /    Paused" : "    /    On"));
        view.slots("#RigSockets", Cargo.grid(tray, 0, tray.getCapacity()));
        view.visible("#RigPause", rule != null);
        view.visible("#RigPrev", rule != null && selected > 0);
        view.visible("#RigNext", rule != null && selected + 1 < tray.getCapacity());
        view.visible("#RigFilters", filter);
        view.visible("#RigUnit", rule != null && rule.unit != null);
        if (rule != null && rule.unit != null) {
            var unit = rule.unit;
            view.text("#RigGauge", unit.amount());
            view.text("#RigUnitFlowText", "Flow   /   " + unit.mode());
            view.text("#RigUnitSideText", unit.face());
            view.text("#RigUnitAutoText", unit.automatic ? "Cargo slot 1    /    Automatic" : "Cargo slot 1    /    Manual");
            view.text("#RigUnitHint", !unit.tank() ? "Click cargo to charge an item."
                : unit.automatic && unit.flow != 1 && unit.flow != 2 ? "Pick Input or Output for auto service." : "Click a bucket or canister in cargo.");
        }
        view.visible("#RigOrder", type == Fitting.NEST);
        view.visible("#RigName", pack);
        view.visible("#RigSave", pack);
        if (refresh && pack) {
            view.inputValue("#RigName", draft);
            refresh = false;
        }
        if (rule == null) return;
        view.text("#RigPauseText", rule.paused ? "Enable" : "Pause");
        if (type == Fitting.NEST) view.text("#RigOrderText", rule.childFirst ? "Pick up in child first" : "Pick up in parent first");
        if (!filter) return;
        view.text("#RigModeText", "Match    /    " + rule.mode.title);
        view.text("#RigDenyText", rule.deny ? "Deny" : "Allow");
        view.slots("#RigSamples", Cargo.grid(rule.samples, 0, FittingRule.limit(module)));
        String effect;
        if (rule.mode == FittingRule.Mode.DEFAULT) effect = type == Fitting.PICKUP
            ? "Only matching stock or packing list." : "No extra filter.";
        else if (rule.mode == FittingRule.Mode.STOCK) effect = rule.deny ? "Exclude existing stock." : "Only existing stock.";
        else if (rule.samples.isEmpty()) effect = rule.deny ? "Empty deny list allows all." : "Empty allow list blocks all.";
        else effect = "Click a sample to clear it.";
        view.text("#RigHint", type == Fitting.TOOL ? "Right-click cargo to swap tools." : effect);
    }

    void canvas(BlockScreen.View view, boolean carried) {
        view.visible("#RigDye", carried);
        view.visible("#RigApply", carried);
        if (carried) {
            view.text("#RigDyeText", "Canvas    /    " + swatch.label);
            view.text("#RigApplyText", swatch == Finish.Shade.Natural ? "Wash" : "Dye");
        }
    }

    boolean changed() {
        boolean save = dirty;
        dirty = false;
        return save;
    }

    String select(SimpleItemContainer tray, int index) {
        if (index < 0 || index >= tray.getCapacity()) return "";
        selected = (short) index;
        return "";
    }

    String edit(SimpleItemContainer tray, String button, ItemStack sample, int index, boolean removable) {
        dirty = false;
        if (selected < 0 || selected >= tray.getCapacity()) return "Check the sockets again.";
        var module = tray.getItemStack(selected);
        var kind = Fitting.type(module);
        var rule = FittingRule.read(module);
        if (rule == null) return "Select an installed fitting first.";
        if ("RigPrev".equals(button) || "RigNext".equals(button)) {
            short target = (short) (selected + ("RigPrev".equals(button) ? -1 : 1));
            if (!Fitting.swap(tray, selected, target)) return "No socket in that direction.";
            selected = target;
            dirty = true;
            return "Socket order saved.";
        }
        switch (button) {
            case "RigPause" -> {
                if (!rule.paused && !removable) return "Empty the fitting before pausing it.";
                rule.paused = !rule.paused;
            }
            case "RigUnitFlow", "RigUnitSide", "RigUnitAuto" -> {
                if (rule.unit == null) return "";
                if ("RigUnitFlow".equals(button)) rule.unit.flow = (rule.unit.flow + 1) % 4;
                if ("RigUnitSide".equals(button)) rule.unit.side = (rule.unit.side + 2) % 7 - 1;
                if ("RigUnitAuto".equals(button)) rule.unit.automatic = !rule.unit.automatic;
            }
            case "RigOrder" -> {
                if (kind != Fitting.NEST) return "";
                rule.childFirst = !rule.childFirst;
            }
            default -> {
                if (!kind.filter) return "This fitting has no item filter.";
                switch (button) {
                    case "RigMode" -> rule.mode = FittingRule.Mode.values()[(rule.mode.ordinal() + 1) % FittingRule.modes(module)];
                    case "RigDeny" -> {
                        if (rule.mode == FittingRule.Mode.DEFAULT) rule.mode = FittingRule.Mode.EXACT;
                        rule.deny = !rule.deny;
                    }
                    case "RigClear" -> {
                        rule.samples = new SimpleItemContainer((short) 9);
                        rule.mode = FittingRule.Mode.DEFAULT;
                        rule.deny = false;
                    }
                    case "RigSamples" -> {
                        if (index < 0 || index >= FittingRule.limit(module)) return "";
                        rule.samples.setItemStackForSlot((short) index, ItemStack.EMPTY, false);
                    }
                    case "Sample" -> {
                        if (!rule.sample(sample, FittingRule.limit(module))) return "Check the sample or clear an existing one.";
                    }
                    default -> { return ""; }
                }
            }
        }
        var changed = rule.write(module);
        if (changed == null) return "Could not save this setting safely.";
        tray.setItemStackForSlot(selected, changed, false);
        dirty = true;
        return "Fitting saved.";
    }
}
