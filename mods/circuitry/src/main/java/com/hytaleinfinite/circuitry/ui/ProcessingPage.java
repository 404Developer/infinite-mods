package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ProcessRecipe;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.StringJoiner;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The recipe, batch yield and live tank levels of a refinery or industrial chiller. */
public final class ProcessingPage extends EnergyScreen<FluidProcessor> {
    public static final String REFINERY = FluidProcessors.REFINERY;
    public static final String CHILLER = FluidProcessors.CHILLER;
    private static final int STEPS = 12;
    private static final int ROWS = 6;
    private final int deck;
    private final Vector3i entry;
    private boolean browsing;
    private int page;
    private String message = "";
    private boolean canisterBlocked;
    private FluidPort shownDeck;
    private boolean editingDeck;

    private static String layout(World world, Vector3i pos) {
        var p = FluidProcessors.at(world, pos.x, pos.y, pos.z);
        return p != null && p.tainted() ? FluidProcessors.TAINTED : REFINERY;
    }

    private ProcessingPage(PlayerRef player, World world, Vector3i block, Vector3i entry, boolean chiller, int deck,
                           Supplier<FluidProcessor> connection) {
        super(player, world, block, chiller ? CHILLER : layout(world, block), 6, (w, x, y, z) -> {
            FluidProcessor processor = connection.get();
            return processor != null && processor.chiller() == chiller ? processor : null;
        });
        this.deck = deck;
        this.entry = new Vector3i(entry);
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
        int deck = Math.max(0, height - 1);
        ProcessingPage page = new ProcessingPage(player, world, base, block, chiller, deck,
            FluidProcessors.connection(world, base.x, base.y, base.z, deck));
        return page.isThere() ? page : null;
    }

    @Override
    protected boolean permitInput() {
        if (!super.permitInput()) return false;
        boolean covered = entry.equals(x, y, z);
        for (int level = 2; level <= deck + 1; level++) {
            if (!permitted(playerRef, world, x, y + level, z)) return false;
            covered |= entry.equals(x, y + level, z);
        }
        return covered || permitted(playerRef, world, entry.x, entry.y, entry.z);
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
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        canisterBlocked = false;
        if (slot != null || ItemStack.isEmpty(carried) || block().takes(carried)
                || !LiquidMeasure.empty(carried) && !TankExchange.reservoir(carried) && LiquidMeasure.drain(carried) == null) {
            return false;
        }
        var player = playerRef.getReference();
        if (browsing || player == null || !player.isValid() || !Assemblies.isReady(world, x, y, z)
                || deck > 0 && FluidProcessors.at(world, x, y + deck + 1, z) != block()) {
            return true;
        }
        var items = InventoryComponent.getCombined(player.getStore(), player, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        for (short i = 0; i < items.getCapacity(); i++) {
            if (items.getItemStack(i) == carried) {
                canisterBlocked = !block().exchange(items, i, deck);
                if (!canisterBlocked) {
                    BlockEntities.markChanged(world, x, y, z);
                }
                break;
            }
        }
        return true;
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.addAll(List.of("Recipe", "Plans", "Earlier", "Later", "Auto", "Advanced", "Recover", "Pipes"));
        buttons.add("CollectFeed");
        if (block().chiller()) {
            buttons.add("CollectFeedLevel");
        } else {
            buttons.add("CollectBase");
            if (!block().tainted()) buttons.addAll(List.of("CollectMiddle", "CollectUpper"));
        }
        if (deck > 0) buttons.add("DeckFlow");
        if (block().tainted()) buttons.add("Solids");
        for (int i = 0; i < ROWS; i++) {
            buttons.add("Plan" + i);
        }
        return buttons;
    }

    private int pages() { return Math.ceilDiv(block().recipes().size(), ROWS); }

    private void choose(String id) {
        if (block().select(id)) {
            BlockEntities.markChanged(world, x, y, z);
            browsing = false;
        } else {
            message = "processing.incompatible";
        }
    }

    @Override
    protected void click(@Nonnull String button) {
        FluidProcessor processor = block();
        message = "";
        canisterBlocked = false;
        if (button.startsWith("Collect")) {
            if (browsing || !fitted(processor, deck)) return;
            FluidPort source = switch (button) {
                case "CollectFeed" -> processor.feedReturn();
                case "CollectFeedLevel" -> processor.chiller() ? processor.feedReturn() : null;
                case "CollectBase" -> processor.chiller() ? null : processor.outlet(0);
                case "CollectMiddle" -> fitted(processor, 1) ? processor.outlet(1) : null;
                case "CollectUpper" -> fitted(processor, 2) ? processor.outlet(2) : null;
                default -> null;
            };
            boolean here = deck == 1 && button.equals("CollectMiddle") || deck == 2 && button.equals("CollectUpper");
            if (here) {
                var shown = shownDeck;
                canisterBlocked = source == null || shown == null || shown != deckPort()
                    || !exchangeGauge(button, shown, () -> permitInput() && shown == deckPort() ? shown : null);
            } else if ("CollectBase".equals(button)) {
                canisterBlocked = source == null || !exchangeGauge(button, source, processor::handProduct);
            } else {
                canisterBlocked = source == null || !(button.startsWith("CollectFeed")
                    ? exchangeGauge(button, source, processor::inlet) : GaugeTransfer.collect(playerRef, source));
            }
            if (!canisterBlocked) BlockEntities.markChanged(world, x, y, z);
        } else if ("Plans".equals(button)) {
            browsing = !browsing;
            if (browsing) {
                var recipe = processor.recipe();
                page = recipe == null ? 0 : Math.max(0, processor.recipes().indexOf(recipe)) / ROWS;
            }
        } else if ("Recipe".equals(button)) {
            processor.cycleRecipe();
            BlockEntities.markChanged(world, x, y, z);
        } else if ("DeckFlow".equals(button)) {
            changeDeck();
        } else if (browsing && "Pipes".equals(button)) {
            processor.togglePipes();
            BlockEntities.markChanged(world, x, y, z);
            FluidProcessors.refreshPipes(world, x, y, z);
        } else if (browsing && processor.tainted() && "Solids".equals(button)) {
            if (processor.toggleSolidsOnly()) BlockEntities.markChanged(world, x, y, z);
            else message = "processing.finishFirst";
        } else if (browsing && processor.tainted() && "Advanced".equals(button)) {
            processor.cycleFraction();
            BlockEntities.markChanged(world, x, y, z);
        } else if (browsing) {
            switch (button) {
                case "Earlier" -> page = Math.floorMod(page - 1, pages());
                case "Later" -> page = (page + 1) % pages();
                case "Advanced" -> page = processor.recipes().indexOf(ProcessRecipe.REFINERY.stream()
                    .filter(r -> r.id().equals("suspend")).findFirst().orElseThrow()) / ROWS;
                case "Auto" -> choose(ProcessRecipe.AUTO);
                case "Recover" -> {
                    if (processor.recover()) {
                        BlockEntities.markChanged(world, x, y, z);
                        browsing = false;
                    } else {
                        message = "processing.full";
                    }
                }
                default -> {
                    for (int i = 0; i < ROWS; i++) {
                        int index = page * ROWS + i;
                        if (button.equals("Plan" + i) && index < processor.recipes().size()) {
                            choose(processor.recipes().get(index).id());
                            return;
                        }
                    }
                    super.click(button);
                }
            }
        } else {
            super.click(button);
        }
    }

    @Nullable private FluidPort deckPort() {
        if (deck == 0 || !isThere() || !fitted(block(), deck)) return null;
        var chamber = FluidProcessors.chamber(world, x, y + deck + 1, z);
        return chamber == null ? null : chamber.fluidPort(null);
    }

    private boolean editing(FluidPort shown) {
        if (!world.isInThread() || !browsing || !stillViewing() || shown != shownDeck || shown != deckPort()) return false;
        var player = ChargeStations.live(world, playerRef);
        var body = player == null ? null : player.getStore().getComponent(player, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + deck + 1.5, z + .5) <= 64;
    }

    private void changeDeck() {
        var shown = shownDeck;
        if (editingDeck || shown == null || !editing(shown)) return;
        int height = y + deck + 1;
        var chamber = FluidProcessors.chamber(world, x, height, z);
        editingDeck = true;
        try {
            if (chamber != null && FieldImpact.use(world, BlockPos.pack(x, height, z), playerRef.getUuid(),
                    FluidProcessors.CHAMBER, "DeckFlow") && permitInput() && editing(shown)) chamber.toggle(shown);
        } finally {
            editingDeck = false;
        }
    }

    private boolean fitted(FluidProcessor processor, int index) {
        return index == 0 || !processor.tainted() && index <= processor.chambers()
            && FluidProcessors.at(world, x, y + index + 1, z) == processor;
    }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        return button.startsWith("Collect") || button.startsWith("Plan") && !button.equals("Plans")
            || button.equals("Recover") || button.equals("Solids") || button.equals("DeckFlow");
    }

    private void showPlans(View view, FluidProcessor p) {
        view.visible("#Inventory", !browsing);
        view.visible("#Catalogue", browsing);
        view.text("#PlansText", words(browsing ? "processing.inventory" : "processing.recipes"));
        if (!browsing) {
            return;
        }
        view.visible("#Recover", p.hasIntermediate());
        view.text("#PipesText", words(p.chiller()
            ? p.sharedPipes() ? "processing.drainOn" : "processing.drainOff"
            : p.sharedPipes() ? "processing.shared" : "processing.split"));
        if (p.tainted()) {
            view.text("#AdvancedText", "Liquid " + (p.fraction() + 1) + " / 3");
            view.text("#SolidsText", words(p.solidsOnly() ? "processing.solidsOn" : "processing.solidsOff"));
        }
        view.visible("#Advanced", !p.chiller() && !p.hasIntermediate());
        view.visible("#Pager", pages() > 1);
        view.text("#PageCount", (page + 1) + " / " + pages());
        view.text("#Notes", words(!message.isEmpty() ? message : p.hasIntermediate()
            ? "processing.recoverHint" : p.chiller() ? "processing.chillerHint" : p.solidsOnly() ? "processing.discardHint"
            : p.tainted() ? "processing.taintedHint" : "processing.towerHint"));
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            boolean available = index < p.recipes().size();
            view.visible("#Line" + i, available);
            if (available) {
                ProcessRecipe r = p.recipes().get(index);
                String feed = Format.number(r.inputAmount()) + " mB " + FluidContainers.name(r.inputFluid());
                String input = r.inputItem().isEmpty() ? feed : feed + " + " + itemName(r.inputItem());
                if ("Soil_Clay".equals(r.inputItem())) input += " / " + itemName("Circuitry_Catalyst_Bead");
                String time = Format.number((float) r.seconds() / p.speedFactor()) + " s";
                String label = time;
                if (p.tainted()) label = "×" + p.multiplier() + " · " + time;
                else if (r.requiredChambers() > 0) label = words("processing." + r.id()) + " · "
                    + r.requiredChambers() + " " + words(r.requiredChambers() == 1 ? "processing.deck" : "processing.decks");
                else if (switch (r.id()) {
                    case "fire", "strange", "exotic", "fractionate", "acid", "acidCrack" -> true;
                    default -> false;
                }) label = words("processing." + r.id()) + " · " + time;
                String result = products(r, p.chambers());
                view.text("#Source" + i, input);
                view.text("#Yield" + i, result);
                view.text("#Detail" + i, label);
                String key = r.id().equals(p.selection()) ? "processing.chosen" :
                    p.canSelect(r) ? "processing.use" : "processing.locked";
                view.text("#Plan" + i + "Text", words(key));
                String icon = r.outputItem().isEmpty() ? r.inputItem() : r.outputItem();
                if (icon.isEmpty()) {
                    var filled = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), r.inputFluid());
                    icon = filled == null ? FluidContainers.EMPTY : filled.getItemId();
                }
                view.slots("#Sample" + i, List.of(new ItemStack(icon, Math.max(1, r.outputCount()))));
            }
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        showPlans(view, block());
        String hint = canisterBlocked ? "processing.exchangeBlocked" : block().chiller()
            ? "processing.pour" : "processing.exchange";
        view.text("#CanisterHint", words(hint).replace("{deck}", Integer.toString(deck)));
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
        showGauge();
        if (deck > 0) {
            shownDeck = deckPort();
            view.visible("#Select", shownDeck == null);
            view.visible("#DeckFlow", shownDeck != null && browsing);
            if (shownDeck != null) {
                boolean fill = shownDeck.canInsert();
                view.text("#DeckFlowText", words(fill ? "processing.deckBoth" : "processing.deckOut")
                    .replace("{deck}", Integer.toString(deck)));
                if (!browsing && !canisterBlocked) view.text("#CanisterHint",
                    words(fill ? "processing.deckPour" : "processing.deckHint").replace("{deck}", Integer.toString(deck)));
            }
        }
        FluidProcessor processor = block();
        showTop(view, processor.working() ? driveFrame() : 0);
        showEnergy(view, processor);
        showBatch(view, processor);
        tank(view, "#Feed", processor.inlet(), words("machine.in"), true);
        if (processor.chiller()) {
            view.text("#SpeedFactor", Format.number(processor.speedFactor()) + "×");
            view.text("#Transfer", Format.number(processor.inputLimit()) + " E/t");
            boolean speed = processor.speedModules() > 0;
            boolean efficient = processor.efficiencyModules() > 0;
            boolean capacity = processor.capacitors() > 0;
            String upgrade = speed && efficient ? (capacity ? "processing.dynamo" : "upgrades.spliced")
                : speed ? (capacity ? "processing.drive" : "upgrades.speed")
                : efficient ? (capacity ? "processing.reserve" : "upgrades.efficiency")
                : capacity ? "generator.capacitor" : "generator.vacant";
            int extra = processor.processingModules();
            String drive = extra > 0 && !speed && !efficient && !capacity ? words("upgrades.extra") : words(upgrade);
            view.text("#Upgrade", extra > 0 ? drive + " +" + extra : drive);
            view.visible("#Speed", speed);
            view.visible("#Efficiency", efficient && !speed);
            view.visible("#Capacitor", capacity && !speed && !efficient);
        } else {
            tank(view, "#Base", processor.outlet(0), words("generator.out"), true);
            if (processor.tainted()) {
                view.text("#MiddleName", processor.solidsOnly() ? words("processing.solids")
                    : "Liquid " + (processor.fraction() + 1) + " / 3");
                view.text("#MiddleAmount", "Yield ×" + processor.multiplier());
                view.text("#UpperName", "Crystal bonus");
                view.text("#UpperAmount", "Power ×" + Format.number(processor.arcane()));
                return;
            }
            tank(view, "#Middle", processor.outlet(1), "1", processor.chambers() >= 1);
            tank(view, "#Upper", processor.outlet(2), "2", processor.chambers() >= 2);
            view.visible("#CollectMiddle", processor.chambers() >= 1);
            view.visible("#CollectUpper", processor.chambers() >= 2);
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
        view.text("#WorkCost", processor.tainted() ? Format.number(processor.workCost()) + " E/pulse"
            : Format.number(PowerClock.average(processor.workCost(), world.getTps())) + " E/t");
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

    private String products(ProcessRecipe recipe, int chambers) {
        StringJoiner results = new StringJoiner(" + ");
        if (recipe.outputCount() > 0) {
            results.add((recipe.outputCount() * block().multiplier()) + " " + itemName(recipe.outputItem()));
        }
        for (var product : block().yields(recipe)) {
            results.add(Format.number(product.amount()) + " mB " + FluidContainers.name(product.fluid()));
        }
        return block().discardsLiquid(recipe) ? results + " · " + words("processing.solids") : results.toString();
    }

    /** Derive the forecast from this controller's recipe and the attached chambers. */
    private void showBatch(View view, FluidProcessor processor) {
        ProcessRecipe recipe = processor.recipe();
        ProcessRecipe pass = recipe == null ? null : processor.stage(recipe);
        String mode = ProcessRecipe.AUTO.equals(processor.selection()) ? words("centrifuge.auto") : "";
        String dose = words("machine.in");
        String results = words("processing.choose");
        if (pass != null) {
            mode = (mode.isEmpty() ? "" : mode + " · ") + FluidContainers.name(pass.inputFluid());
            if (!pass.inputItem().isEmpty()) {
                mode += " + " + itemName(pass.inputItem());
            }
            dose = Format.number(pass.inputAmount()) + " mB";
            results = products(pass, processor.chambers());
            if (!recipe.stages().isEmpty()) {
                mode = words("processing." + recipe.id()) + " · " + (1 + processor.stageIndex(recipe))
                    + "/" + recipe.stages().size();
                results = itemName(pass.inputItem()) + " → " + results;
            }
        }
        view.text("#RecipeText", mode);
        view.text("#Dose", dose);
        view.text("#Batch", results);
        float progress = processor.progressShare();
        showLit(view, "#Progress", STEPS, (int) Math.ceil(progress * STEPS));
        view.text("#Percent", (int) (100 * progress) + "%");
        view.text("#Status", switch (processor.status()) {
            case IDLE -> words("processing.idle");
            case NEED_CHAMBER -> recipe == null ? words("processing.idle") : words("processing.needDecks")
                .replace("{count}", Integer.toString(recipe.requiredChambers()));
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
