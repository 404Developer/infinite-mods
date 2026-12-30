package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** Only the draft and socket selection live on the page. Fitting settings travel on the item. */
final class GearPanel {
    static final List<String> BUTTONS = List.of("Rig", "RigExit", "RigPause", "RigPrev", "RigNext", "RigMode",
        "RigDeny", "RigClear", "RigSave", "RigOrder", "RigDye", "RigTrim", "RigApply", "RigUnitFlow", "RigUnitSide", "RigUnitAuto", "ParentPack",
        "RigConfig", "RigOption0", "RigOption1", "RigOption2", "RigOption3", "RigOption4", "RigOption5",
        "SupplyOne", "SupplyStack", "SupplyReturn", "SupplyVend",
        "ReelPlay", "ReelStop", "ReelReplay", "ReelShuffle", "ReelRepeat", "ReelNext");
    short selected;
    Finish.Shade swatch = Finish.Shade.Natural, trim = Finish.Shade.Natural;
    String draft = "";
    boolean open, refresh;
    private boolean dirty, options;
    private boolean pumpHost, pumpSources;
    private final Disposal.Review disposal = new Disposal.Review();
    private Direction face = Direction.UP;

    void enter(String label) {
        pumpSources = false;
        selected = 0;
        options = false;
        disposal.clear();
        face = Direction.UP;
        draft = label;
        open = refresh = true;
    }

    void show(BlockScreen.View view, SimpleItemContainer tray, boolean pack, String language) {
        if (selected >= tray.getCapacity()) selected = 0;
        var module = tray.getItemStack(selected);
        var type = Fitting.type(module);
        var rule = FittingRule.read(module);
        boolean filter = rule != null && type.filter;
        view.text("#SideTitle", "Fittings    /    " + (selected + 1) + " of " + tray.getCapacity());
        view.text("#Modules", rule == null ? "Empty socket" : Fitting.label(module, language)
            + (rule.paused ? "    /    Paused" : rule.bin == null ? "    /    On"
                : rule.bin.armed() ? "    /    Armed" : "    /    Disarmed"));
        if (rule != null && type == Fitting.PLAYER && !rule.paused)
            view.text("#Modules", "Click a reel in cargo, then press Play.");
        if (rule != null && type == Fitting.COMPRESSION && !rule.paused)
            view.text("#Modules", "Click cargo to link forms or release an empty group.");
        if (rule != null && type == Fitting.STACK) view.text("#Modules", StackScale.type(module).label() + (rule.paused ? "   /   Paused" : ""));
        StorePage.row(view, "#RigSockets", 7, Cargo.grid(tray, 0, tray.getCapacity()));
        view.visible("#RigEmpty", rule == null);
        view.visible("#RigPause", rule != null);
        view.visible("#RigPrev", rule != null && selected > 0);
        view.visible("#RigNext", rule != null && selected + 1 < tray.getCapacity());
        boolean settings = rule != null && (rule.pipe != null || rule.bin != null || rule.press != null);
        pumpHost = pack && type == Fitting.PUMP;
        if (!pumpHost || !options) pumpSources = false;
        view.visible("#RigReview", false);
        if (!options || rule == null || rule.bin == null) disposal.clear();
        if (!settings) options = false;
        view.visible("#RigConfig", settings);
        view.visible("#RigOptions", options);
        view.visible("#RigFilters", filter && !options);
        if (settings) {
            view.text("#RigConfigText", options ? "Common filters" : rule.bin != null ? "Deletion settings"
                : rule.press != null ? "Compaction settings" : "Transfer settings");
            if (options && rule.press != null) rule.press.show(view,type.advanced(module));
            if (options && rule.bin != null) disposal.show(view, module, rule, selected);
            if (options && rule.pipe != null) showPipeline(view, rule.pipe, type, type.advanced(module));
        }
        view.visible("#RigUnit", rule != null && rule.unit != null);
        if (rule != null && rule.unit != null) {
            var unit = rule.unit;
            view.text("#RigGauge", unit.amount());
            view.text("#RigUnitFlowText", "Flow   /   " + unit.mode());
            view.text("#RigUnitSideText", unit.face());
            view.text("#RigUnitAutoText", "Cargo slot " + (unit.slot + 1) + (unit.automatic ? "    /    Automatic" : "    /    Manual"));
            view.text("#RigUnitHint", unit.automatic && unit.flow == 3 ? "Flow is off. Auto service is paused."
                : unit.tank() && unit.automatic && unit.flow != 1 && unit.flow != 2 ? "Pick Input or Output for auto service."
                : "Click an item. Right-click cargo to set slot.");
        }
        view.visible("#RigOrder", type == Fitting.NEST);
        view.visible("#RigName", pack && !settings);
        view.visible("#RigSave", pack && !settings);
        if (refresh && pack) {
            view.inputValue("#RigName", draft);
            refresh = false;
        }
        if (rule == null) return;
        view.text("#RigPauseText", rule.paused ? "Enable" : "Pause");
        if (type == Fitting.NEST) view.text("#RigOrderText", rule.childFirst ? "Child packs first" : "Parent pack first");
        if (!filter || options) return;
        view.text("#RigModeText", "Match    /    " + rule.mode.title);
        view.text("#RigDenyText", rule.deny ? "Deny" : "Allow");
        StorePage.row(view, "#RigSamples", FittingRule.MAX_SAMPLES, Cargo.grid(rule.samples, 0, rule.visibleSamples(module)));
        String effect;
        if (rule.mode == FittingRule.Mode.DEFAULT) effect = type == Fitting.PICKUP
            ? "Only matching stock or packing list." : "No extra filter.";
        else if (rule.mode == FittingRule.Mode.STOCK) effect = rule.deny ? "Exclude existing stock." : "Only existing stock.";
        else if (rule.samples.isEmpty()) effect = rule.deny ? "Empty deny list allows all." : "Empty allow list blocks all.";
        else effect = "Click a sample to clear it.";
        view.text("#RigHint", rule.visibleSamples(module) > FittingRule.limit(module)
            ? "Old ninth sample stays until cleared." : type == Fitting.TOOL ? "Right-click cargo to swap tools."
            : type == Fitting.REFILL && type.advanced(module) ? Refill.hint(rule) : effect);
    }

    void canvas(BlockScreen.View view, boolean carried) {
        view.visible("#RigDye", carried);
        view.visible("#RigTrim", carried);
        view.visible("#RigApply", carried);
        if (carried) {
            view.text("#RigDyeText", "Body  " + swatch.label);
            view.text("#RigTrimText", "Trim  " + trim.label);
            view.background("#RigDyeInk", swatch == Finish.Shade.Natural ? "#a35677" : swatch.mid);
            view.background("#RigTrimInk", trim == Finish.Shade.Natural ? "#df883f" : trim.mid);
            view.text("#RigApplyText", swatch == Finish.Shade.Natural && trim == Finish.Shade.Natural ? "Wash" : "Apply");
        }
    }

    private void showPipeline(BlockScreen.View view, Pipeline pipe, Fitting kind, boolean advanced) {
        if (pumpSources) {
            for (int i=0; i<5; i++) view.visible("#RigOption"+i, i!=4);
            view.text("#RigOption0Text", switch (pipe.hand) {
                case 1 -> "Drain hand"; case 2 -> "Fill hand"; default -> "Hand off";
            });
            view.text("#RigOption1Text", switch (pipe.area) {
                case 1 -> "Take sources"; case 2 -> "Pour nearby"; default -> "World off";
            });
            view.text("#RigOption2Text", "Radius   /   " + pipe.radius);
            view.text("#RigOption3Text", "Stop all pumping");
            view.text("#RigOption5Text", "Back to faces");
            view.text("#RigOptionHint", pipe.area == 0 ? "Carried, or crouch and aim when placed."
                : pipe.area == 1 ? "Removes nearby sources, 1,000 mB each." : "Places liquid beside you or the pack.");
            return;
        }
        boolean pump = kind == Fitting.PUMP;
        var gate = pipe.sample(face);
        for (int i = 0; i < 4; i++) view.visible("#RigOption" + i, true);
        view.text("#RigOption0Text", face.name());
        view.text("#RigOption1Text", pipe.mode(face));
        view.text("#RigOption2Text", pipe.period() + " ticks");
        view.text("#RigOption3Text", pipe.limit(pump) + (pump ? " mB" : " items"));
        view.visible("#RigOption4", advanced);
        view.text("#RigOption4Text", "Clear face filter");
        view.text("#RigOption5Text", pumpHost ? "Hand and world" : "Close all sides");
        String hint = !advanced ? "Choose a face and direction."
            : ItemStack.isEmpty(gate) ? (pump ? "Click a filled container for this face." : "Click an item to limit this face.")
            : "Only " + gate.getItemId().replace('_',' ');
        view.text("#RigOptionHint", hint.length() > 43 ? hint.substring(0, 40) + "..." : hint);
    }

    /** Run a local operation only from its visible configuration page. */
    String operate(SimpleItemContainer tray, String button, SimpleItemContainer stock, java.util.function.IntPredicate blocked) {
        return operate(tray, button, stock, blocked, null);
    }

    String operate(SimpleItemContainer tray, String button, SimpleItemContainer stock,
                   java.util.function.IntPredicate blocked, StackSpace space) {
        return operate(tray, button, stock, blocked, space, null);
    }

    String operate(SimpleItemContainer tray, String button, SimpleItemContainer stock,
                   java.util.function.IntPredicate blocked, StackSpace space, Cabinet limited) {
        dirty = false;
        if (!options || selected < 0 || selected >= tray.getCapacity()) return null;
        var module = tray.getItemStack(selected);
        if (Fitting.type(module) != Fitting.COMPACTOR
                || !("RigOption2".equals(button) || "RigOption3".equals(button))) return null;
        boolean unpack = "RigOption3".equals(button);
        int n = Compactor.operate(module, stock, blocked, unpack, space, limited);
        dirty = n > 0;
        return dirty ? (unpack ? "Unpacked one form." : "Compacted " + n + " batches.")
            : "Nothing changed. Check the filter, fitting and free space.";
    }

    boolean changed() {
        boolean save = dirty;
        dirty = false;
        return save;
    }

    String select(SimpleItemContainer tray, int index) {
        if (index < 0 || index >= tray.getCapacity()) return "";
        selected = (short) index;
        disposal.clear();
        face = Direction.UP;
        options = false;
        return "";
    }

    String edit(SimpleItemContainer tray, String button, ItemStack sample, int index, boolean removable) {
        dirty = false;
        if (selected < 0 || selected >= tray.getCapacity()) return "Check the sockets again.";
        var module = tray.getItemStack(selected);
        var kind = Fitting.type(module);
        var rule = FittingRule.read(module);
        if (rule == null) return "Select an installed fitting first.";
        if (!"RigOption5".equals(button) && !"RigOption4".equals(button)) disposal.clear();
        if ("RigPrev".equals(button) || "RigNext".equals(button)) {
            short target = (short) (selected + ("RigPrev".equals(button) ? -1 : 1));
            if (!Fitting.swap(tray, selected, target)) return "No socket in that direction.";
            selected = target;
            dirty = true;
            return "Socket order saved.";
        }
        if ((rule.pipe != null || rule.bin != null || rule.press != null) && "RigConfig".equals(button)) {
            pumpSources = false;
            options = !options;
            if (rule.press != null) return options ? "Compact items on deposit or now." : "Filter the ingredients.";
            if (rule.bin != null) return options ? "Choose a source and review the deletion rule." : "Use an explicit allow list.";
            return options ? "Configure each world face separately." : "Common filters apply to every face.";
        }
        if (rule.bin != null && !button.startsWith("RigOption") && !"RigPause".equals(button)) rule.bin.disarm();
        if (options && rule.press != null && (button.startsWith("RigOption") || "Sample".equals(button))) {
            if (!rule.press.edit(button,kind.advanced(module))) return "Use Common filters to choose a sample.";
        } else if (options && rule.bin != null && (button.startsWith("RigOption") || "Sample".equals(button))) {
            String note = disposal.edit(button, module, rule, selected);
            if (note != null) return note;
        } else if (options && rule.pipe != null && (button.startsWith("RigOption") || "Sample".equals(button))) {
            boolean advanced = kind.advanced(module);
            if (pumpHost && kind == Fitting.PUMP && "RigOption5".equals(button)) {
                pumpSources = !pumpSources;
                return pumpSources ? "Hand and world transfers use your common liquid filter." : "Choose a face.";
            }
            if (pumpSources && kind == Fitting.PUMP) switch (button) {
                case "RigOption0" -> rule.pipe.hand = (rule.pipe.hand+1)%3;
                case "RigOption1" -> rule.pipe.area = (rule.pipe.area+1)%3;
                case "RigOption2" -> rule.pipe.radius = rule.pipe.radius%4+1;
                case "RigOption3" -> {
                    rule.pipe.hand = rule.pipe.area = 0;
                    rule.pipe.close();
                }
                default -> { return "Use Common filters to choose a liquid."; }
            } else switch (button) {
                case "RigOption0" -> {
                    int count = kind == Fitting.HOPPER && !advanced ? 2 : 6;
                    face = Direction.ALL[(face.ordinal() + 1) % count];
                    return "";
                }
                case "RigOption1" -> rule.pipe.turn(face);
                case "RigOption2" -> rule.pipe.speed(advanced);
                case "RigOption3" -> rule.pipe.batch(advanced);
                case "RigOption4" -> rule.pipe.clear(face);
                case "RigOption5" -> rule.pipe.close();
                case "Sample" -> {
                    if (!advanced) return "An advanced fitting can filter a single face.";
                    if (!rule.pipe.sample(kind, face, sample)) return "Choose a valid sample for this fitting.";
                }
                default -> { return ""; }
            }
        } else switch (button) {
            case "RigPause" -> {
                if (!rule.paused && !removable) return "Empty the fitting before pausing it.";
                rule.paused = !rule.paused;
                rule.vending = null;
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
                    case "RigMode" -> rule.mode = kind == Fitting.PUMP
                        ? (rule.mode == FittingRule.Mode.DEFAULT ? FittingRule.Mode.EXACT : FittingRule.Mode.DEFAULT)
                        : FittingRule.Mode.values()[(rule.mode.ordinal() + 1) % FittingRule.modes(module)];
                    case "RigDeny" -> {
                        if (rule.mode == FittingRule.Mode.DEFAULT) rule.mode = FittingRule.Mode.EXACT;
                        rule.deny = !rule.deny;
                    }
                    case "RigClear" -> {
                        rule.clearSamples();
                        rule.mode = FittingRule.Mode.DEFAULT;
                        rule.deny = false;
                    }
                    case "RigSamples" -> {
                        if (index < 0 || index >= rule.visibleSamples(module)) return "";
                        rule.clearSample(index);
                    }
                    case "RefillSlot" -> {
                        if (kind != Fitting.REFILL || !kind.advanced(module) || index < 0 || index >= 12
                            || !rule.aim(index, (rule.refillSlot(index) + 1) % (Refill.HAND + 1)))
                            return "Choose a filled Advanced Refill sample.";
                    }
                    case "Sample" -> {
                        if (kind == Fitting.PUMP && com.hytaleinfinite.api.fluid.LiquidMeasure.drain(sample) == null) return "Choose a filled container.";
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
        if (pumpSources && "RigOption1".equals(button))
            return switch (rule.pipe.area) {
                case 1 -> "Automatic collection removes liquid sources within the selected radius.";
                case 2 -> "Automatic pouring places liquid beside the pack or its carrier.";
                default -> "World pumping off.";
            };
        if ("RefillSlot".equals(button)) return "Refill sample " + (index + 1) + "    /    " + Refill.destination(rule.refillSlot(index));
        if (rule.bin != null) return rule.bin.armed() ? "Rule armed. Discarded items cannot be recovered." : "Disarmed. Review the rule to enable it.";
        return "Fitting saved.";
    }
}
