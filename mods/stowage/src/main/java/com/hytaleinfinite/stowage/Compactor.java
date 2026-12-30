package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.LinkedHashSet;
import java.util.function.IntPredicate;

/** Pay for complete, deterministic batches only. Every output is ordinary, independently withdrawable cargo. */
final class Compactor {
    static final String FIBRE = "Ingredient_Fibre", BALE = "Stowage_Fibre_Bale", FELT = "Stowage_Pressed_Felt";
    static final BuilderCodec<Compactor> CODEC = BuilderCodec.builder(Compactor.class, Compactor::new)
        .append(new KeyedCodec<>("Hand", Codec.BOOLEAN), (p,v) -> p.hand = v, p -> p.hand).add()
        .append(new KeyedCodec<>("Automatic", Codec.BOOLEAN), (p,v) -> p.automatic = v, p -> p.automatic).add()
        .append(new KeyedCodec<>("Felt", Codec.BOOLEAN), (p,v) -> p.felt = v, p -> p.felt).add()
        .build();

    private boolean hand = true, automatic = true, felt;

    boolean valid(ItemStack module) { return !felt || Fitting.COMPACTOR.advanced(module); }

    void show(BlockScreen.View view, boolean advanced) {
        for (int i=0; i<4; i++) view.visible("#RigOption" + i, true);
        view.text("#RigOption0Text", hand ? "On hand deposit" : "Skip hand deposit");
        view.text("#RigOption1Text", automatic ? "On automation" : "Skip automation");
        view.text("#RigOption2Text", "Compact now");
        view.text("#RigOption3Text", "Unpack one");
        view.visible("#RigOption4", advanced);
        view.text("#RigOption4Text", felt ? "Disable felt" : "Allow 4 bales to felt");
        view.text("#RigOption5Text", "Manual only");
        view.text("#RigOptionHint", advanced ? (felt ? "Felt enabled. This is irreversible." : "Exact reversible recipes only.")
            : "Reversible batches of four only.");
    }

    boolean edit(String button, boolean advanced) {
        switch (button) {
            case "RigOption0" -> hand = !hand;
            case "RigOption1" -> automatic = !automatic;
            case "RigOption4" -> {
                if (!advanced) return false;
                felt = !felt;
            }
            case "RigOption5" -> hand = automatic = false;
            default -> { return false; }
        }
        return true;
    }

    /** Only unmodified material can be exchanged. A role never processes its own result twice. */
    private record Batch(ItemStack input, int need, ItemStack output, int produced) {}

    private Batch exchange(ItemStack sample, boolean advanced, boolean unpack) {
        var chain = ItemStack.isEmpty(sample) ? null : Compaction.lookup(sample.getItemId());
        if (chain == null || Compaction.eligible(sample,chain.items().size()) != chain) return null;
        int here = chain.items().indexOf(sample.getItemId());
        int next = here + (unpack ? -1 : 1);
        if (next < 0) return null;
        if (next >= chain.items().size()) {
            if (!advanced || !felt || !BALE.equals(sample.getItemId())) return null;
            var target = new ItemStack(FELT);
            return Cargo.automatic(target) ? new Batch(sample,4,target,1) : null;
        }
        int ratio = chain.ratios().get(Math.min(here,next));
        if (ratio != 4 && !advanced) return null;
        return new Batch(sample,unpack ? 1 : ratio,new ItemStack(chain.items().get(next)),unpack ? ratio : 1);
    }

    private static int pay(SimpleItemContainer items, IntPredicate blocked, Batch batch, boolean unpack,
                           StackSpace space, Cabinet limited) {
        long amount = 0;
        for (short i = 0; i < items.getCapacity(); i++) {
            var s = items.getItemStack(i);
            if (!blocked.test(i) && Cargo.same(s,batch.input)) amount += StackSpace.units(space,items,i);
        }
        int groups = (int)Math.min(unpack ? 1 : Integer.MAX_VALUE / batch.need, amount / batch.need);
        if (groups == 0) return 0;
        int remaining = groups * batch.need;
        // A limited barrel has one variant per front. Re-evaluate each front
        // after paying the ingredients, including locks on newly empty fronts.
        var barrel = limited == null ? null : limited.clone();
        var trial = barrel == null ? items.clone() : barrel.items();
        var reserve = barrel != null ? barrel.space() : space == null ? null : space.copy();
        for (short i = (short)(trial.getCapacity()-1); i>=0 && remaining>0; i--) {
            var s = trial.getItemStack(i);
            if (blocked.test(i) || !Cargo.same(s,batch.input)) continue;
            int n = Math.min(remaining,StackSpace.units(reserve,trial,i));
            StackSpace.take(reserve,trial,i,n);
            remaining -= n;
        }
        if (remaining != 0) return 0;
        int left = groups * batch.produced;
        if (barrel != null) {
            for (int rank = 0; rank <= 2 && left > 0; rank++) {
                for (int part = 0; part < barrel.spec().compartments() && left > 0; part++) {
                    if (barrel.priority(part, batch.output) == rank)
                        left -= barrel.receive(part, batch.output, left);
                }
            }
            if (left != 0 || !barrel.intact()) return 0;
        } else if (reserve != null) {
            if (reserve.offer(trial, batch.output, left, blocked, false) != left) return 0;
            left = 0;
        }
        while (left>0) {
            int n = Math.min(left,batch.output.getItem().getMaxStack());
            if (n <= 0 || Cargo.insert(trial,batch.output.withQuantity(n),blocked,false) != n) return 0;
            left -= n;
        }
        if (space != null) space.adopt(reserve);
        for (short i=0; i<trial.getCapacity(); i++) {
            if (!blocked.test(i) && trial.getItemStack(i) != items.getItemStack(i))
                items.setItemStackForSlot(i,trial.getItemStack(i),false);
        }
        return groups;
    }

    /** Operate on the incoming chain, never unrelated contents. */
    static void after(FittingRule rule, boolean advanced, SimpleItemContainer stock, IntPredicate blocked,
                      ItemStack sample, boolean byHand, StackSpace space) {
        after(rule, advanced, stock, blocked, sample, byHand, space, null);
    }

    static void after(FittingRule rule, boolean advanced, SimpleItemContainer stock, IntPredicate blocked,
                      ItemStack sample, boolean byHand, StackSpace space, Cabinet limited) {
        if (rule == null || rule.paused || rule.press == null || !(byHand ? rule.press.hand : rule.press.automatic)) return;
        rule.press.run(rule,advanced,stock,blocked,sample,false,space,limited);
    }

    private int run(FittingRule rule, boolean advanced, SimpleItemContainer stock, IntPredicate blocked,
                    ItemStack sample, boolean unpack, StackSpace space, Cabinet limited) {
        if (!rule.matches(sample,stock)) return 0;
        int total = 0;
        for (int step = 0; step < 3; step++) {
            var batch = exchange(sample,advanced,unpack);
            if (batch == null) break;
            int groups = pay(stock,blocked,batch,unpack,space,limited);
            if (groups == 0) break;
            total = (int)Math.min(Integer.MAX_VALUE, (long)total + groups);
            if (unpack) break;
            sample = batch.output;
        }
        return total;
    }

    static int operate(ItemStack module, SimpleItemContainer items, IntPredicate blocked, boolean unpack) {
        return operate(module,items,blocked,unpack,null);
    }

    static int operate(ItemStack module, SimpleItemContainer items, IntPredicate blocked, boolean unpack, StackSpace space) {
        return operate(module, items, blocked, unpack, space, null);
    }

    static int operate(ItemStack module, SimpleItemContainer items, IntPredicate blocked, boolean unpack,
                       StackSpace space, Cabinet limited) {
        var rule = FittingRule.read(module);
        if (rule == null || rule.press == null || rule.paused) return 0;
        boolean advanced = Fitting.COMPACTOR.advanced(module);
        var names = new LinkedHashSet<String>();
        int total = 0;
        for (var sample : Containers.stacks(items)) {
            if (!new ItemStack(sample.getItemId(),sample.getQuantity()).equals(sample) || !names.add(sample.getItemId())) continue;
            total = (int)Math.min(Integer.MAX_VALUE, (long)total + rule.press.run(rule,advanced,items,blocked,sample,unpack,space,limited));
            if (unpack && total > 0) break;
        }
        return total;
    }
}
