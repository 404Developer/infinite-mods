package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import java.util.List;
import javax.annotation.Nullable;

/** A rear-driven tree saw, or a through-driven table carrying one job past the blade. */
public final class Saw implements Component<ChunkStore> {
    public static final String ID = "KineticSaw";
    static final String RECIPES = "Kinetic_Mechanical_Saw";
    static final int EXIT = 20;
    public static final BuilderCodec<Saw> CODEC = BuilderCodec.builder(Saw.class, Saw::new)
        .append(new KeyedCodec<>("Load", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.load), s -> s.load)
        .documentation("The incoming item, or the products travelling off the table.").add()
        .append(new KeyedCodec<>("Cut", Codec.BOOLEAN), (s, v) -> s.cut = v, s -> s.cut)
        .documentation("Whether the blade has already processed the item.").add()
        .append(new KeyedCodec<>("KeepSealed", Codec.BOOLEAN), (s, v) -> s.keepSealed = v, s -> s.keepSealed)
        .documentation("The package did not match the address at intake.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (s, v) -> s.remaining = v, s -> s.remaining)
        .documentation("Steps to the blade or the discharge edge.").add()
        .append(new KeyedCodec<>("FeedRemainder", Codec.DOUBLE), (s, v) ->
            s.remainder = v >= 0 && v < 24 ? v : 0, s -> s.remainder)
        .documentation("Feed already paid toward the next whole step, in RPM steps.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), Saw::setSampleId, Saw::filter)
        .documentation("Desired product. An empty filter cycles through all matching cuts.").add()
        .append(new KeyedCodec<>("ProductRule", HandlingFilter.CODEC), (s, v) -> s.rule = v, s -> s.rule)
        .documentation("An installed list or attribute filter tests the primary product.").add()
        .append(new KeyedCodec<>("Selection", Codec.INTEGER), (s, v) -> s.selection = v, s -> s.selection)
        .documentation("Last choice in the ordered list of matching recipes.").add()
        .append(new KeyedCodec<>("Job", Codec.STRING), (s, v) -> s.job = v, s -> s.job)
        .documentation("Recipe chosen at entry. Empty means pass through unchanged.").add()
        .append(new KeyedCodec<>("Jobs", Codec.INTEGER), (s, v) -> s.jobs = Math.clamp(v, 1, 999), s -> s.jobs)
        .documentation("Whole batches chosen at intake. A changed recipe never spends a different cost.").add()
        .append(new KeyedCodec<>("Duration", Codec.INTEGER), (s, v) -> s.duration = v, s -> s.duration)
        .documentation("Length of the current trip to the blade in steps.").add()
        .append(new KeyedCodec<>("Timber", Drill.CODEC), (s, v) -> s.drive = v, s -> s.drive)
        .documentation("Progress through the trunk at the blade.").add()
        .build();

    Drill drive = new Drill();
    final SimpleItemContainer load = new SimpleItemContainer((short) Parcel.SLOTS);
    private final ContainerPort products = new ContainerPort(List.of(), List.of(load));
    @Nullable ItemStack sample;
    @Nullable private HandlingFilter rule;
    int selection;
    @Nullable private String job;
    private int jobs = 1;
    private int duration;
    boolean cut;
    boolean keepSealed;
    int remaining;
    private double remainder;

    public Saw() {}

    @Override
    public Saw clone() {
        Saw copy = new Saw();
        copy.drive = drive.clone();
        Containers.copy(load, copy.load);
        copy.sample = sample;
        copy.rule = rule;
        copy.selection = selection;
        copy.job = job;
        copy.duration = duration;
        copy.jobs = jobs;
        copy.cut = cut;
        copy.keepSealed = keepSealed;
        copy.remaining = remaining;
        copy.remainder = remainder;
        return copy;
    }

    void restoreSettings(Saw saved) {
        drive.reset();
        drive.head = saved.drive.head.clone();
        sample = saved.sample;
        rule = saved.rule;
        selection = saved.selection;
    }

    public List<ItemStack> contents() {
        return Containers.stacks(load);
    }

    @Nullable
    ItemStack first() {
        for (short i = 0; i < load.getCapacity(); i++) {
            ItemStack item = load.getItemStack(i);
            if (!ItemStack.isEmpty(item)) {
                return item;
            }
        }
        return null;
    }

    /** The filter saves only the product id, never an item to extract or drop. */
    public String filter() {
        return sample == null ? "" : sample.getItemId();
    }

    private void setSampleId(String id) {
        sample = id.isEmpty() ? null : new ItemStack(id, 1);
    }

    @Nullable public HandlingFilter rule() { return rule; }

    boolean mailFilter() { return Parcel.TAG.equals(filter()); }

    List<CraftingRecipe> choices(@Nullable ItemStack stock) {
        if (mailFilter()) return List.of();
        return rule == null ? SawCuts.matching(stock, filter()) : SawCuts.matching(stock, "", rule);
    }

    boolean setFilter(@Nullable ItemStack held) {
        String next = ItemStack.isEmpty(held) ? "" : held.getItemId();
        HandlingFilter card = null;
        if (RoutingTools.card(held)) {
            card = HandlingFilter.read(held);
            if (!card.ready() || !Parcel.TAG.equals(next) && SawCuts.matching(null, "", card).isEmpty()) return false;
        } else if (!next.isEmpty() && SawCuts.making(next).isEmpty()) {
            return false;
        }
        rule = card;
        setSampleId(next);
        return true;
    }

    private static int stepsToBlade(@Nullable CraftingRecipe recipe) {
        return recipe == null ? 10 : recipe.getTimeSeconds() <= 0 ? 50
            : Math.max(1, Math.round(recipe.getTimeSeconds() * 20));
    }

    /** The output that's due at the blade. Looking never advances the next selection or rolls a yield. */
    @Nullable
    public ItemStack planned() {
        CraftingRecipe recipe = cut ? null : SawCuts.resume(first(), job, jobs);
        if (recipe == null) return null;
        var output = MachineRecipes.product(SawCuts.product(recipe));
        return output.withQuantity(Math.multiplyExact(output.getQuantity(), jobs));
    }

    int insert(@Nullable ItemStack stack, boolean simulate) {
        if (!load.isEmpty() || ItemStack.isEmpty(stack)) {
            return 0;
        }
        List<CraftingRecipe> choices = Parcel.box(stack) ? List.of() : choices(stack);
        int next = selection < 0 || selection >= choices.size() - 1 ? 0 : selection + 1;
        CraftingRecipe recipe = null;
        if (!choices.isEmpty()) {
            // Keep the cursor in the full recipe list so a larger load can still pay for
            // a cut skipped on the previous pass. Probing must never advance the cursor.
            for (int tried = 0; tried < choices.size(); tried++) {
                var candidate = choices.get(next);
                if (SawCuts.needed(candidate) <= stack.getQuantity()) {
                    recipe = candidate;
                    break;
                }
                next = (next + 1) % choices.size();
            }
            if (recipe == null) return 0;
        }
        int cost = recipe == null ? 1 : SawCuts.needed(recipe);
        int batches = recipe == null || !KineticSettings.current().bulkCutting() ? 1
            : ProcessingBatch.jobs(recipe, stack, cost, load.getCapacity());
        if (batches < 1) return 0;
        int count = cost * batches;
        if (!simulate) {
            keepSealed = Parcel.box(stack) && mailFilter() && (rule == null || !rule.accepts(stack));
            if (recipe != null) selection = next;
            jobs = batches;
            load.setItemStackForSlot((short) 0, stack.withQuantity(count), false);
            job = recipe == null ? "" : recipe.getId();
            duration = stepsToBlade(recipe);
            remaining = duration;
            remainder = 0;
            cut = false;
        }
        return count;
    }

    void clear() {
        load.clear();
        job = null;
        jobs = 1;
        cut = keepSealed = false;
        duration = remaining = 0;
        remainder = 0;
    }

    ContainerPort products() {
        return products;
    }

    /** From half a block before the centre to half a block beyond it. */
    double offset(ItemStack stack) {
        if (cut) {
            return .5 * (1 - (remaining - remainder / 24) / EXIT);
        }
        int steps = duration > 0 ? duration : stepsToBlade(SawCuts.resume(stack, job, jobs));
        return -.5 * (remaining - remainder / 24) / steps;
    }

    /** One twentieth of a second. Carry fractional travel through speed changes and saves. */
    boolean advance(float rpm) {
        remainder += Math.clamp(rpm, 24, 128 * 24);
        int travelled = (int) (remainder / 24);
        remaining = Math.max(0, remaining - travelled);
        remainder = remaining == 0 ? 0 : remainder - travelled * 24;
        if (cut || remaining >= 5) {
            return false;
        }
        CraftingRecipe recipe = SawCuts.resume(first(), job, jobs);
        boolean processed = false;
        if (Parcel.box(first()) && !keepSealed) {
            // Each validated manifest line already fits one slot. Preserve order and metadata.
            var shipment = Parcel.contents(first());
            if (!shipment.isEmpty()) {
                load.clear();
                for (short i = 0; i < shipment.size(); i++) load.setItemStackForSlot(i, shipment.get(i), false);
                processed = true;
            }
        } else if (recipe != null) {
            List<ItemStack> result = AssemblySteps.label(ProcessingBatch.cut(recipe, jobs));
            if (Containers.fits(new SimpleItemContainer(load.getCapacity()), result)) {
                load.clear();
                if (!result.isEmpty()) load.addItemStacks(result);
                processed = true;
            }
        }
        cut = true;
        job = null;
        remaining = EXIT;
        return processed;
    }
}
