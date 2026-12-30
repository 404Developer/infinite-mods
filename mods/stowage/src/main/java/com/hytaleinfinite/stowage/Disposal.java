package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.function.IntSupplier;

/** Opt-in destruction on local intake only. Never expose these rules to ordinary storage ports. */
final class Disposal {
    static final BuilderCodec<Disposal> CODEC = BuilderCodec.builder(Disposal.class, Disposal::new)
        .append(new KeyedCodec<>("Manual", Codec.BOOLEAN), (p,v) -> p.manual = v, p -> p.manual).add()
        .append(new KeyedCodec<>("Collector", Codec.BOOLEAN), (p,v) -> p.collector = v, p -> p.collector).add()
        .append(new KeyedCodec<>("Whole", Codec.BOOLEAN), (p,v) -> p.whole = v, p -> p.whole).add()
        .append(new KeyedCodec<>("Armed", Codec.BOOLEAN), (p,v) -> p.armed = v, p -> p.armed).add()
        .build();

    private boolean manual, collector, whole, armed;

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
        return (manual || collector) && !rule.deny && rule.mode != FittingRule.Mode.DEFAULT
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

    static int admit(FittingRule rule, ItemStack stack, boolean byHand, IntSupplier insert, Receipt receipt) {
        if (rule == null || rule.bin == null || rule.paused || !rule.bin.armed
                || !(byHand ? rule.bin.manual : rule.bin.collector) || !eligible(stack)
                || !rule.bin.ready(rule) || !rule.matches(stack, null)
                || !Cargo.same(stack, new ItemStack(stack.getItemId()))
                    && Containers.stacks(rule.samples).stream().noneMatch(s -> Cargo.same(s, stack))) return insert.getAsInt();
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
            view.text("#RigOption3Text", "Disable both");
            view.text("#RigOption4Text", review ? "Confirm deletion" : "Disarm");
            view.text("#RigOption5Text", review ? "Cancel" : "Review rule");
            String scope = bin.manual && bin.collector ? "manual + collector" : bin.manual ? "manual" : "collector";
            if (review) {
                view.text("#RigReviewRule", rule.mode.title + "    /    " + scope);
                StorePage.row(view, "#RigReviewSamples", 9, Cargo.grid(rule.samples, 0, FittingRule.limit(module)));
            }
            view.text("#RigOptionHint", review ? (bin.whole ? "DESTROY all matching arrivals" : "DESTROY matching overflow only")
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
                return "Check the rule. Permanent deletion. Custom stacks need an identical sample.";
            }
            if ("RigOption4".equals(button) && review && bin.ready(rule)) {
                bin.armed = true;
                return null;
            }
            switch (button) {
                case "RigOption0" -> bin.manual = !bin.manual;
                case "RigOption1" -> bin.collector = !bin.collector;
                case "RigOption2" -> bin.whole = !bin.whole;
                case "RigOption3" -> bin.manual = bin.collector = false;
                case "RigOption4" -> { }
                default -> { return "Set a filter on the sample page first."; }
            }
            bin.disarm();
            return null;
        }
    }
}
