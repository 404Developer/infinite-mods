package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.RollerGuard;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Circuitry_Pulverizer": the screen a pulverizer opens when used. Between its slots are its
 * rollers, which draw down a lump of ore as something's ground.
 */
public final class PulverizerPage extends MachinePage {
    public static final String ID = "Circuitry_Pulverizer";
    /** How many pictures there are of its rollers at work on one thing. */
    private static final int GRINDS = 24;
    private static final int ROWS = 6;
    private record Entry(CraftingRecipe recipe, ItemStack sample, String source, String yield, String terms) {}
    private record Pick(short slot, ItemStack original, int count) {}
    private List<CraftingRecipe> registered = List.of();
    private List<CraftingRecipe> powders = List.of();
    private List<CraftingRecipe> dealloying = List.of();
    private List<Entry> catalogue = List.of();
    private List<Entry> results = List.of();
    private int page;
    private int presentedPage = -1;
    private boolean browsing;
    private String search = "";
    private String notice = "";
    private final RollerGuard.Control rollers = new RollerGuard.Control();

    private PulverizerPage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, "pulverizer", false);
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no powered machine. */
    @Nullable
    public static PulverizerPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, PoweredMachines::at, (world, pos) -> new PulverizerPage(player, world, pos));
    }

    private String name(ItemStack stack) {
        return stack.getQuantity() + " " + Format.name(stack.getItem(), playerRef.getLanguage());
    }

    /** Rebuild on asset reload, using the same winning single-input recipes as the powered machine. */
    private void index() {
        List<CraftingRecipe> recipes = MachineRecipes.of(ID);
        List<CraftingRecipe> extra = block().powderAlloys() ? MachineRecipes.of(PoweredMachine.POWDERING) : List.of();
        List<CraftingRecipe> plain = block().dealloying() ? MachineRecipes.of(PoweredMachine.DEALLOYING) : List.of();
        if (registered == recipes && powders == extra && dealloying == plain) {
            return;
        }
        registered = recipes;
        powders = extra;
        dealloying = plain;
        List<CraftingRecipe> plans = new ArrayList<>(recipes);
        plans.addAll(extra);
        plans.addAll(plain);
        var entries = new ArrayList<Entry>();
        for (var recipe : plans) {
            var input = recipe.getInput();
            if (input == null || input.length != 1 || input[0].getItemId() == null) {
                continue;
            }
            ItemStack sample = input[0].toItemStack();
            if (ItemStack.isEmpty(sample) || sample.getItem() == null || block().singleRecipe(sample) != recipe) {
                continue;
            }
            var made = CraftingManager.getOutputItemStacks(recipe);
            String source = name(sample);
            String products = made.stream().map(this::name).collect(Collectors.joining(" + "));
            String terms = (source + " " + products + " " + sample.getItemId() + " " + recipe.getId())
                .toLowerCase(Locale.ROOT);
            entries.add(new Entry(recipe, sample, source, products, terms));
        }
        // The renewable crystal route doubles as an introduction to the refinery.
        entries.sort(Comparator.comparing((Entry e) -> !e.sample().getItemId().equals("Ingredient_Crystal_Green"))
            .thenComparing(Entry::source, String.CASE_INSENSITIVE_ORDER));
        catalogue = entries;
        filter();
    }

    private void filter() {
        results = search.isEmpty() ? catalogue : catalogue.stream().filter(e -> e.terms().contains(search)).toList();
        page = 0;
        presentedPage = -1;
        notice = "";
    }

    private int pages() { return Math.max(1, Math.ceilDiv(results.size(), ROWS)); }

    @Override @Nonnull
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.addAll(List.of("Plans", "Earlier", "Later", "Alloys", "Rollers"));
        for (int i = 0; i < ROWS; i++) {
            buttons.add("Plan" + i);
        }
        return buttons;
    }

    @Override @Nonnull
    protected Collection<String> textFields() { return List.of("Search"); }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        if (browsing && field.equals("Search") && value.length() <= 64) {
            search = value.strip().toLowerCase(Locale.ROOT);
            filter();
        }
    }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        return button.startsWith("Plan") && !button.equals("Plans");
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("Rollers".equals(button)) {
            String result = rollers.click(world, BlockPos.pack(x, y, z), block(), playerRef, this::stillViewing);
            playerRef.sendMessage(Message.translation("circuitry.pulverizer." + result));
        } else if ("Alloys".equals(button)) {
            if (block().cycleAlloys()) {
                BlockEntities.markChanged(world, x, y, z);
                notice = "";
            } else {
                notice = "pulverizer.clear";
            }
        } else if ("Plans".equals(button)) {
            browsing = !browsing;
            notice = "";
        } else if (browsing && "Earlier".equals(button)) {
            page = Math.floorMod(page - 1, pages());
            notice = "";
        } else if (browsing && "Later".equals(button)) {
            page = (page + 1) % pages();
            notice = "";
        } else {
            for (int i = 0; browsing && page == presentedPage && i < ROWS; i++) {
                int index = page * ROWS + i;
                if (button.equals("Plan" + i) && index < results.size()) {
                    load(results.get(index));
                    return;
                }
            }
            super.click(button);
        }
    }

    /** Reserve one batch across compatible real stacks, keeping any material already queued. */
    private void load(Entry entry) {
        var player = playerRef.getReference();
        if (player == null || !player.isValid() || block().singleRecipe(entry.sample()) != entry.recipe()) {
            return;
        }
        var input = block().input();
        ItemStack current = input.getItemStack((short) 0);
        int needed = entry.sample().getQuantity();
        if (!ItemStack.isEmpty(current)) {
            if (block().singleRecipe(current) != entry.recipe()) {
                notice = "pulverizer.clear";
                return;
            }
            needed -= current.getQuantity() % needed;
            if (current.getQuantity() + needed > current.getItem().getMaxStack()) {
                notice = "pulverizer.clear";
                return;
            }
        }
        var items = InventoryComponent.getCombined(player.getStore(), player, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var picks = new ArrayList<Pick>();
        ItemStack material = current;
        for (short i = 0; needed > 0 && i < items.getCapacity(); i++) {
            ItemStack stack = items.getItemStack(i);
            if (ItemStack.isEmpty(stack) || block().singleRecipe(stack) != entry.recipe() || !block().takes(stack)
                    || !ItemStack.isEmpty(material) && !ItemStack.isStackableWith(stack, material)) {
                continue;
            }
            material = stack;
            int take = Math.min(needed, stack.getQuantity());
            picks.add(new Pick(i, stack, take));
            needed -= take;
        }
        if (needed > 0) {
            notice = "pulverizer.insufficient";
            return;
        }
        for (int i = 0; i < picks.size(); i++) {
            Pick pick = picks.get(i);
            if (Containers.move(items, pick.slot(), input, (short) 0, pick.count()) != pick.count()) {
                input.setItemStackForSlot((short) 0, current, false);
                for (int j = 0; j <= i; j++) {
                    var moved = picks.get(j);
                    items.setItemStackForSlot(moved.slot(), moved.original(), false);
                }
                notice = "pulverizer.clear";
                return;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
        browsing = false;
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        view.visible("#Inventory", !browsing);
        view.visible("#Catalogue", browsing);
        view.text("#AlloysText", words(block().dealloying() ? "pulverizer.steel"
            : block().powderAlloys() ? "pulverizer.powder" : "pulverizer.recycle"));
        view.text("#PlansText", words(browsing ? "processing.inventory" : "processing.recipes"));
        if (!browsing) {
            return;
        }
        index();
        presentedPage = page;
        view.visible("#Pager", pages() > 1);
        view.text("#PageCount", (page + 1) + " / " + pages());
        view.text("#Matches", Format.number(results.size()));
        view.text("#Notes", words(!notice.isEmpty() ? notice :
            results.isEmpty() ? "pulverizer.noMatches" : "pulverizer.loadHint"));
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            view.visible("#Line" + i, index < results.size());
            if (index < results.size()) {
                Entry entry = results.get(index);
                view.slots("#Sample" + i, List.of(entry.sample()));
                view.text("#Source" + i, entry.source());
                view.text("#Yield" + i, entry.yield());
                view.text("#Detail" + i, Format.number(
                    Math.max(1f, entry.recipe().getTimeSeconds()) / block().speedFactor()) + " s");
                view.text("#Plan" + i + "Text", words("pulverizer.load"));
            }
        }
    }

    @Override
    protected String statusText(PoweredMachine machine) {
        return "confirm".equals(rollers.label(world, BlockPos.pack(x, y, z), machine))
            ? words("pulverizer.danger") : super.statusText(machine);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        PoweredMachine pulverizer = block();
        view.text("#RollersText", words("pulverizer." + rollers.label(world, BlockPos.pack(x, y, z), pulverizer)));
        showOne(view, "#Grind", GRINDS, (int) Math.ceil(pulverizer.progressShare() * GRINDS));
        view.visible("#Lamps", pulverizer.isLit());
    }
}
