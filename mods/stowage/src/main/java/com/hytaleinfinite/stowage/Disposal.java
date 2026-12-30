package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.function.IntSupplier;

/** Local disposal and separately authorised overflow on ports. No port may void a whole stack unconditionally. */
final class Disposal {
    static final BuilderCodec<Disposal> CODEC = BuilderCodec.builder(Disposal.class, Disposal::new)
        .append(new KeyedCodec<>("Manual", Codec.BOOLEAN), (p,v) -> p.manual = v, p -> p.manual).add()
        .append(new KeyedCodec<>("Collector", Codec.BOOLEAN), (p,v) -> p.collector = v, p -> p.collector).add()
        .append(new KeyedCodec<>("Whole", Codec.BOOLEAN), (p,v) -> p.whole = v, p -> p.whole).add()
        .append(new KeyedCodec<>("Armed", Codec.BOOLEAN), (p,v) -> p.armed = v, p -> p.armed).add()
        .append(new KeyedCodec<>("PortOverflow", Codec.BOOLEAN), (p,v) -> p.ports = v, p -> p.ports ? true : null).add()
        .build();

    private boolean manual, collector, whole, armed, ports;

    // A Return Tag can reach our port indirectly through another mod's adapter.
    // The preview and its payment must both count only physically stored items.
    static int preserve(IntSupplier transfer) { return StockTransfer.preserve(transfer); }
    static boolean preserving() { return StockTransfer.preserving(); }

    static final class Receipt {
        private int discarded;
        String message(int n, String verb) {
            return discarded > 0 && discarded <= n ? "Discarded " + discarded + "    /    Stored " + (n - discarded) : verb + n;
        }
    }

    /** Durable gear, tools, packs, filled fluid containers and unique non-stackables are never candidates. */
    static boolean eligible(ItemStack sample) {
        return Cargo.automatic(sample) && sample.getItem().getMaxStack() > 1 && LiquidMeasure.drain(sample) == null;
    }

    private boolean ready(FittingRule rule) { return ready(rule, false); }

    private boolean ready(FittingRule rule, boolean load) {
        return (manual || collector || ports) && !(ports && whole) && !rule.deny && rule.mode != FittingRule.Mode.DEFAULT
            && rule.mode != FittingRule.Mode.STOCK && !rule.samples.isEmpty()
            && Containers.stacks(rule.samples).stream().allMatch(item -> eligible(item)
                || load && DrawerFittings.isFitting(item.getItemId()) && Cargo.stackCandidate(item)
                    && item.getItem().getMaxStack() > 1 && LiquidMeasure.drain(item) == null);
    }

    boolean restore(FittingRule rule) {
        if (!armed || ready(rule)) return true;
        // An old rule naming a fitting must not strand the entire pack or destroy another item.
        if (!ready(rule, true)) return false;
        disarm();
        return true;
    }
    void disarm() { armed = false; }
    boolean armed() { return armed; }

    /** A fitting taken from someone else's tray must be reviewed in its new home. */
    static ItemStack mount(ItemStack module) {
        if (Fitting.type(module) != Fitting.DISPOSAL) return module;
        var rule = FittingRule.read(module);
        if (rule == null) return null;
        if (!rule.bin.armed) return module;
        rule.bin.disarm();
        return rule.write(module);
    }

    private static boolean matches(FittingRule rule, ItemStack stack) {
        return rule != null && rule.bin != null && !rule.paused && rule.bin.armed
            && eligible(stack) && rule.bin.ready(rule) && rule.matches(stack, null)
            && (Cargo.same(stack, new ItemStack(stack.getItemId()))
                || Containers.stacks(rule.samples).stream().anyMatch(s -> Cargo.same(s, stack)));
    }

    /** Even an existing armed manual rule cannot consume a pipe transfer without a new review. */
    static boolean portOverflow(FittingRule rule, ItemStack stack) {
        return !preserving() && rule != null && rule.bin != null && rule.bin.ports && !rule.bin.whole && matches(rule, stack);
    }

    static int admit(FittingRule rule, ItemStack stack, boolean byHand, IntSupplier insert, Receipt receipt) {
        if (!matches(rule, stack) || !(byHand ? rule.bin.manual : rule.bin.collector)) return insert.getAsInt();
        int n = rule.bin.whole ? 0 : insert.getAsInt();
        if (receipt != null) receipt.discarded = stack.getQuantity() - n;
        return stack.getQuantity();
    }

    /** This page-local review is tied to a specific socket, including its complete encoded filter. */
    static final class Review {
        private ItemStack pending;
        private short socket;

        void clear() { pending = null; }

        private boolean matches(ItemStack module, short index) {
            return index == socket && pending != null && pending.equals(module);
        }

        void show(BlockScreen.View view, ItemStack module, FittingRule rule, short index) {
            var bin = rule.bin;
            boolean review = matches(module, index);
            if (!review) clear();
            view.visible("#RigReview", review);
            for (int i = 0; i < 4; i++) view.visible("#RigOption" + i, !review);
            view.visible("#RigOption4", true);
            view.text("#RigOption0Text", bin.manual ? "Manual on" : "Manual off");
            view.text("#RigOption1Text", bin.collector ? "Collector on" : "Collector off");
            view.text("#RigOption2Text", bin.whole ? "Discard all matches" : "Overflow only");
            view.text("#RigOption3Text", bin.ports ? "Ports on" : "Ports off");
            view.text("#RigOption4Text", review ? "Confirm deletion" : "Disarm");
            view.text("#RigOption5Text", review ? "Cancel" : "Review rule");
            var scope = new java.util.StringJoiner(" + ");
            if (bin.manual) scope.add("manual");
            if (bin.collector) scope.add("collector");
            if (bin.ports) scope.add("ports");
            if (review) {
                view.text("#RigReviewRule", rule.mode.title + "    /    " + scope);
                StorePage.row(view, "#RigReviewSamples", FittingRule.MAX_SAMPLES, Cargo.grid(rule.samples, 0, rule.visibleSamples(module)));
            }
            view.text("#RigOptionHint", review ? (bin.whole ? "DESTROY all matching arrivals" : "DESTROY matching overflow only")
                : bin.armed && bin.ports ? "Armed. Port overflow is destroyed."
                : bin.armed ? "Armed. Settings changes disarm it." : "Disarmed. Review before enabling.");
        }

        String edit(String button, ItemStack module, FittingRule rule, short index) {
            var bin = rule.bin;
            boolean review = matches(module, index);
            clear();
            if ("RigOption5".equals(button)) {
                if (!bin.ready(rule)) return "Select a source and an allow list of ordinary stackable items.";
                if (review) return "Review cancelled.";
                pending = module;
                socket = index;
                if (bin.ports) return "PERMANENT LOSS. Pipes and controllers will destroy matching overflow.";
                return "Check the rule. Permanent deletion. Custom stacks need an identical sample.";
            }
            if ("RigOption4".equals(button) && review && bin.ready(rule)) {
                bin.armed = true;
                return null;
            }
            switch (button) {
                case "RigOption0" -> bin.manual = !bin.manual;
                case "RigOption1" -> bin.collector = !bin.collector;
                case "RigOption2" -> {
                    bin.whole = !bin.whole;
                    if (bin.whole) bin.ports = false;
                }
                case "RigOption3" -> {
                    bin.ports = !bin.ports;
                    if (bin.ports) bin.whole = false;
                }
                case "RigOption4" -> { }
                default -> { return "Set a filter on the sample page first."; }
            }
            bin.disarm();
            return null;
        }
    }
}
