package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ProcessRecipe;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.StringJoiner;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The recipe, batch yield and live tank levels of a refinery or industrial chiller. */
public final class ProcessingPage extends EnergyScreen<FluidProcessor> {
    public static final String REFINERY = FluidProcessors.REFINERY;
    public static final String CHILLER = FluidProcessors.CHILLER;
    private static final int STEPS = 12;
    private final int deck;

    private ProcessingPage(PlayerRef player, World world, Vector3i block, boolean chiller, int deck) {
        super(player, world, block, chiller ? CHILLER : REFINERY, 6, (w, x, y, z) -> {
            FluidProcessor processor = FluidProcessors.at(w, x, y, z);
            return processor != null && processor.chiller() == chiller ? processor : null;
        });
        this.deck = deck;
    }

    @Nullable
    public static ProcessingPage refinery(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openProcessor(player, world, block, false);
    }

    @Nullable
    public static ProcessingPage chiller(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openProcessor(player, world, block, true);
    }

    @Nullable
    private static ProcessingPage openProcessor(PlayerRef player, World world, Vector3i block, boolean chiller) {
        // Equipment attached to the tower opens the same controller, including its energy sides.
        Vector3i base = FluidProcessors.controller(world, block.x, block.y, block.z);
        if (base == null) {
            return null;
        }
        // A chamber and its five frames form their own assembly above the two-storey base.
        int height = BlockPos.y(Blocks.base(world, block.x, block.y, block.z)) - base.y;
        ProcessingPage page = new ProcessingPage(player, world, base, chiller, Math.max(0, height - 1));
        return page.isThere() ? page : null;
    }

    @Override
    @Nonnull
    protected List<Slot> slots() {
        FluidProcessor processor = block();
        Slot output = Slot.output("Output", processor.output(), 0);
        return processor.chiller() ? List.of(output)
            : List.of(new Slot("Input", processor.input(), (short) 0, processor::takes), output);
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("Recipe");
        return buttons;
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("Recipe".equals(button)) {
            FluidProcessor processor = block();
            String previous = processor.selection();
            processor.cycleRecipe();
            if (!previous.equals(processor.selection())) {
                BlockEntities.markChanged(world, x, y, z);
            }
        } else {
            super.click(button);
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        if (deck > 0) {
            float quality = deck <= block().chambers()
                ? Assemblies.quality(world, BlockPos.pack(x, y + deck + 1, z)) : 0;
            view.visible("#DeckGauge", quality > 0);
            if (quality > 0) {
                view.text("#DeckQuality", words("core.deck").replace("{deck}", Integer.toString(deck))
                    .replace("{quality}", rating(quality)));
            }
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        FluidProcessor processor = block();
        showTop(view, processor.working() ? driveFrame() : 0);
        showEnergy(view, processor);
        showBatch(view, processor);
        tank(view, "#Feed", processor.inlet(), words("machine.in"), true);
        if (processor.chiller()) {
            view.text("#SpeedFactor", Format.number(processor.speedFactor()) + "×");
            view.text("#Transfer", Format.number(processor.inputLimit()) + " E/t");
            String upgrade = processor.speedModules() > 0 ? "upgrades.speed"
                : processor.efficiencyModules() > 0 ? "upgrades.efficiency"
                : processor.capacitors() > 0 ? "generator.capacitor" : "generator.vacant";
            view.text("#Upgrade", words(upgrade));
            view.visible("#Speed", processor.speedModules() > 0);
            view.visible("#Efficiency", processor.efficiencyModules() > 0);
            view.visible("#Capacitor", processor.capacitors() > 0);
        } else {
            tank(view, "#Base", processor.outlet(0), words("generator.out"), true);
            tank(view, "#Middle", processor.outlet(1), "1", processor.chambers() >= 1);
            tank(view, "#Upper", processor.outlet(2), "2", processor.chambers() >= 2);
        }
    }

    private void showEnergy(View view, FluidProcessor processor) {
        long amount = processor.getAmount();
        boolean fits = amount < 1_000_000;
        view.visible("#Digits", fits);
        view.visible("#Stored", !fits);
        if (fits) {
            super.showLive(view);
        } else {
            view.text("#Stored", Format.number(amount));
        }
        view.text("#Capacity", "/ " + Format.number(processor.fittedCapacity()) + " E");
        view.text("#WorkCost", Format.number(processor.workCost()) + " E/t");
        showRate(view, "#In", processor.inPerTick());
        showRate(view, "#Used", processor.usedPerTick());
    }

    /** A disconnected deck can still hold a fraction from the last run. */
    private void tank(View view, String field, FluidPort port, String label, boolean fitted) {
        int amount = port.amount();
        String fluid = amount == 0 ? words("generator.vacant") : FluidContainers.name(port.fluid());
        view.text(field + "Name", label + " · " + (fitted ? fluid : words("processing.refit")));
        String volume = fitted ? Format.number(amount) + " / " + Format.number(port.capacity()) + " mB"
            : amount > 0 ? Format.number(amount) + " mB " + fluid : fluid;
        view.text(field + "Amount", volume);
        int rows = amount >= port.capacity() ? STEPS : Math.min(STEPS - 1, Math.ceilDiv(amount * STEPS, port.capacity()));
        showLit(view, field, STEPS, rows);
    }

    private String itemName(String id) {
        Item item = Item.getAssetMap().getAsset(id);
        return item == null ? id : Format.name(item, playerRef.getLanguage());
    }

    /** Derive the forecast from this controller's recipe and the attached chambers. */
    private void showBatch(View view, FluidProcessor processor) {
        ProcessRecipe recipe = processor.recipe();
        String mode = ProcessRecipe.AUTO.equals(processor.selection()) ? words("centrifuge.auto") : "";
        String dose = words("machine.in");
        StringJoiner results = new StringJoiner(" + ");
        if (recipe != null) {
            mode = (mode.isEmpty() ? "" : mode + " · ") + FluidContainers.name(recipe.inputFluid());
            if (!recipe.inputItem().isEmpty()) {
                mode += " + " + itemName(recipe.inputItem());
            }
            dose = Format.number(recipe.inputAmount()) + " mB";
            for (ProcessRecipe.Product product : recipe.products(processor.chambers())) {
                results.add(Format.number(product.amount()) + " mB " + FluidContainers.name(product.fluid()));
            }
            if (recipe.outputCount() > 0) {
                results.add(recipe.outputCount() + " " + itemName(recipe.outputItem()));
            }
        }
        view.text("#RecipeText", mode);
        view.text("#Dose", dose);
        view.text("#Batch", recipe == null ? words("processing.choose") : results.toString());
        float progress = processor.progressShare();
        showLit(view, "#Progress", STEPS, (int) Math.ceil(progress * STEPS));
        view.text("#Percent", (int) (100 * progress) + "%");
        view.text("#Status", switch (processor.status()) {
            case IDLE -> words("processing.idle");
            case NEED_FLUID -> words("processing.needFluid").replace("{amount}", dose);
            case NEED_ITEM -> recipe == null || recipe.inputItem().isEmpty() ? words("processing.idle")
                : words("processing.needItem").replace("{item}", itemName(recipe.inputItem()));
            case NO_ENERGY -> words("machine.noEnergy");
            case FULL -> words("processing.full");
            case PAUSED -> words("machine.paused");
            case WORKING -> words("processing.working").replace("{seconds}",
                Format.number((float) Math.ceil(processor.secondsLeft() * 10) / 10));
        });
    }
}
