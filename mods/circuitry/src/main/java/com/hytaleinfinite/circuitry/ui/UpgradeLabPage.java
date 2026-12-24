package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Augmentations.Operation;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import com.hytaleinfinite.circuitry.augmentation.StudyMaterials;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each viewer browses a private catalogue. Only the controller owns an active job. */
public final class UpgradeLabPage extends CorePage {
    private static final Augment[] CHIPS = Augment.values();
    private static final List<Implant> DESIGNS = List.of(Implant.values());
    private static final List<Implant> ARCANE = DESIGNS.stream().filter(d -> d.discipline == Implant.Discipline.ARCANE).toList();
    private final Lab lab;
    private final List<Slot> trays;
    private final List<String> keys;
    private Augment choice;
    private int page, selected;
    private int example, examples = 1;
    private long paidUntil;
    private Operation offer;
    private Augment shownJob;
    private String hint = "";
    private String reply = "";
    private long until;

    private UpgradeLabPage(PlayerRef player, World world, Vector3i pos, Lab lab) {
        super(player, world, pos, "Pages/Infinite/" + (lab.arcane() ? Augmentations.ARCANE
            : lab.research() ? Augmentations.RESEARCH : Augmentations.AUGMENTATION) + ".ui");
        this.lab = lab;
        if (lab.arcane()) page = 1;
        choice = lab.job() == null ? CHIPS[0] : lab.job();
        var slots = new ArrayList<Slot>();
        for (short i = 0; i < (lab.research() ? 3 : 1); i++) {
            int index = i;
            slots.add(new Slot("Input" + (i + 1), lab.input(), i, stack -> page == 0 && lab.takes(index, stack)));
        }
        slots.add(Slot.output("Output", lab.output(), 0));
        if (lab.supportsStock()) {
            for (short i = 0; i < lab.stock().getCapacity(); i++) {
                slots.add(new Slot("Stock" + (i + 1), lab.stock(), i, stack -> page > 0 && lab.acceptsStock(stack)));
            }
        }
        trays = List.copyOf(slots);
        var buttons = new ArrayList<>(List.of("Previous", "Next", "ItemFaces"));
        buttons.addAll(lab.research() ? List.of("Research") : List.of("Fit", "Remove", "Combine"));
        for (int i = 1; i <= CHIPS.length; i++) {
            buttons.add("Pick" + i);
        }
        keys = List.copyOf(buttons);
    }

    public static void setup() {
        BlockScreen.register(Augmentations.RESEARCH, (p, w, pos) -> open(p, w, pos, true));
        BlockScreen.register(Augmentations.ARCANE, (p, w, pos) -> open(p, w, pos, true));
        BlockScreen.register(Augmentations.AUGMENTATION, (p, w, pos) -> open(p, w, pos, false));
    }

    @Nullable
    public static UpgradeLabPage open(PlayerRef player, World world, Vector3i pos, boolean research) {
        long base = Blocks.base(world, pos.x, pos.y, pos.z);
        var at = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        // A fitting visit can share patterns before the first page packet.
        if (!research && !permitted(player, world, at.x, at.y, at.z)) return null;
        Lab lab = Augmentations.at(world, at.x, at.y, at.z);
        if (lab == null || lab.research() != research || !Assemblies.isReady(world, at.x, at.y, at.z)) return null;
        if (!research) Augmentations.shareFitted(world, at.x, at.y, at.z, player);
        return new UpgradeLabPage(player, world, at, lab);
    }

    @Override
    protected boolean isThere() {
        return Augmentations.at(world, x, y, z) == lab && Assemblies.isReady(world, x, y, z);
    }

    @Override
    @Nonnull
    protected List<Slot> slots() {
        return trays;
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        // A delayed grid click must not take items from a hidden page.
        return slot != null && (slot.items() == lab.stock()) != (page > 0);
    }

    @Override
    @Nonnull
    protected List<String> buttons() {
        return keys;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!keys.contains(button)) {
            return;
        }
        if ("ItemFaces".equals(button)) {
            changeItemFaces(lab);
            return;
        }
        until = 0;
        if ((!lab.research() || lab.arcane()) && (button.equals("Next") || button.equals("Previous"))) {
            int pages = Math.ceilDiv(designs().size(), 6) + 1;
            page = Math.floorMod(page + (button.equals("Next") ? 1 : -1), pages);
            selected = 0;
            example = 0;
            return;
        }
        if (page > 0) {
            if (button.startsWith("Pick")) {
                int index = Integer.parseInt(button.substring(4)) - 1;
                if (index >= 0 && index < group().size()) {
                    example = selected == index ? (example + 1) % examples : 0;
                    selected = index;
                }
                return;
            }
            if (world.getTick() < paidUntil) return;
            var design = group().get(selected);
            if (button.equals("Combine") && (offer != Operation.SWITCH || !AugmentProfile.size(design)
                    || Augmentations.active(playerRef, design))) return;
            var op = button.equals("Remove") ? Operation.REMOVE : button.equals("Combine") ? Operation.COMBINE : offer;
            if (op == null) return;
            reply = Augmentations.operate(world, x, y, z, playerRef, design, op);
            example = 0;
            until = world.getTick() + 3L * world.getTps();
            paidUntil = world.getTick() + Math.max(1, world.getTps() / 3);
            return;
        }
        if (button.equals("Combine")) return;
        switch (button) {
            case "Previous" -> choice = CHIPS[Math.floorMod(choice.ordinal() - 1, CHIPS.length)];
            case "Next" -> choice = CHIPS[(choice.ordinal() + 1) % CHIPS.length];
            case "Research", "Fit", "Remove" -> {
                reply = switch (button) {
                    case "Research" -> Augmentations.research(world, x, y, z, playerRef, choice);
                    case "Fit" -> Augmentations.fit(world, x, y, z, playerRef, choice);
                    default -> Augmentations.remove(world, x, y, z, playerRef, choice);
                };
                until = world.getTick() + 3L * world.getTps();
            }
            default -> choice = CHIPS[Integer.parseInt(button.substring(4)) - 1];
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        catalogue(view);
    }

    private void catalogue(View view) {
        shownJob = lab.job();
        view.visible("#ChipTrays", page == 0);
        if (lab.supportsStock()) view.visible("#StockPanel", page > 0);
        if (page > 0) {
            advanced(view);
            return;
        }
        var profile = Augmentations.profile(playerRef);
        for (Augment chip : CHIPS) {
            int i = chip.ordinal() + 1;
            view.visible("#Pick" + i, true);
            view.text("#Name" + i, chip.title());
            view.visible("#Chosen" + i, choice == chip);
            view.visible("#Learned" + i, profile != null && profile.unlocked(chip));
            view.visible("#Mounted" + i, profile != null && profile.fitted(chip));
        }
        String state = profile != null && profile.fitted(choice) ? "fitted"
            : profile != null && profile.unlocked(choice) ? "learned" : "new";
        String count = String.valueOf(profile == null ? 0 : profile.count());
        view.text("#Selection", choice.title());
        view.text("#Personal", words("lab." + state) + "  ·  " + count + " fitted" + (lab.research() && !lab.arcane() ? "" : "  ·  1/" + pages()));
        view.text("#Effect", choice.effect());
        var prior = choice.prerequisite();
        boolean locked = prior != null && (profile == null || !profile.unlocked(prior));
        hint = locked ? words("lab.requires").replace("{chip}", prior.title())
            : words(lab.research() ? "lab.make" : "lab.near");
        if (lab.research()) {
            view.text("#StartText", words("lab.research"));
            view.text("#Out", words("lab.output"));
            var inputs = choice.ingredients();
            for (int i = 0; i < inputs.length; i++) {
                var item = inputs[i];
                view.text("#Need" + (i + 1), item.getQuantity() + "× " + Format.name(item.getItem(), playerRef.getLanguage()));
            }
        } else {
            view.text("#FitText", words("lab.fit"));
            view.text("#RemoveText", words("lab.remove"));
            view.text("#Lesson", words("lab.lesson"));
            view.text("#Out", words("lab.output"));
            view.text("#Socket", choice.title());
            view.text("#Unlock", locked ? hint : words("lab.returns"));
        }
        long cost = lab.research() ? choice.cost() : Augmentations.FIT_COST;
        view.text("#Cost", words("lab.cost") + " " + Format.number(cost) + " E");
    }

    private List<Implant> designs() { return lab.arcane() ? ARCANE : DESIGNS; }

    private int pages() { return Math.ceilDiv(designs().size(), 6) + 1; }

    private List<Implant> group() {
        // Distribute the designs evenly so the last page never has just one design.
        int n = designs().size(), groups = pages() - 1;
        return designs().subList((page - 1) * n / groups, page * n / groups);
    }

    private void advanced(View view) {
        var profile = Augmentations.profile(playerRef);
        var group = group();
        for (int i = 1; i <= CHIPS.length; i++) {
            view.visible("#Pick" + i, i <= group.size());
            if (i > group.size()) continue;
            var option = group.get(i - 1);
            view.text("#Name" + i, option.title);
            view.visible("#Chosen" + i, i == selected + 1);
            view.visible("#Learned" + i, Augmentations.known(lab, profile, option));
            view.visible("#Mounted" + i, profile != null && profile.has(option));
        }
        var design = group.get(selected);
        boolean unlocked = Augmentations.known(lab, profile, design);
        boolean fitted = profile != null && profile.has(design);
        boolean active = fitted && profile.active(design);
        boolean free = creative();
        String status = fitted ? active ? "Active" : "Off" : unlocked ? "Learned" : "New";
        view.text("#Selection", design.title);
        view.text("#Personal", status + "  ·  " + (profile == null ? 0 : profile.count()) + " fitted  ·  " + (page + 1) + "/" + pages());
        view.text("#Effect", design.effect);
        view.text("#Cost", free ? "Creative · no cost" : unlocked ? "Research saved" : Format.number(design.energy) + " E");
        offer = lab.arcane() && unlocked ? null : !unlocked ? Operation.DISCOVER : !fitted ? Operation.INSTALL
            : design.switchable ? Operation.SWITCH : null;
        String action = switch (offer) {
            case DISCOVER -> "Research";
            case INSTALL -> "Fit";
            case SWITCH -> design == Implant.GATE ? "Open gate" : active ? "Turn off" : "Turn on";
            case null -> lab.arcane() ? "Learned" : "Fitted";
            default -> "";
        };
        var missing = design.requires.stream().filter(p -> !Augmentations.known(lab, profile, p)).map(p -> p.title).toList();
        hint = fitted && AugmentProfile.size(design) ? "/augment combine-" + design.key()
            : fitted ? design.switchable ? "/augment " + design.key() : "Remove to disable this design"
            : unlocked ? lab.arcane() ? "Fit at an Augmentation Station" : "Fit this design to your character"
            : !missing.isEmpty() ? "Learn " + String.join(" and ", missing) + " first"
            : lab.arcane() ? "Save research at this station" : design.discipline.label + " within 8 blocks on this level";
        String[] lines = {"", "", "", ""};
        var parts = unlocked ? design.fitting : design.research;
        examples = 1;
        for (int i = 0; !fitted && !free && i < parts.size(); i++) {
            var part = parts.get(i);
            var choices = StudyMaterials.options(design, part);
            examples = Math.max(examples, choices.size());
            String item = choices.get(Math.min(example, choices.size() - 1));
            String name = switch (item) {
                case "Plant_Crop_Wheat_Item" -> "Food or plants";
                case "Ingredient_Life_Essence_Concentrated" -> "Life concentrate";
                default -> Format.name(new ItemStack(item).getItem(), playerRef.getLanguage());
            };
            lines[i] = part.quantity() + "× " + name;
        }
        for (int i = 0; i < lines.length; i++) view.text("#Material" + (i + 1), lines[i]);
        if (lab.arcane()) {
            view.text("#StartText", action);
        } else {
            view.visible("#Combine", fitted && !active && AugmentProfile.size(design));
            view.text("#FitText", action);
            view.text("#RemoveText", fitted ? "Remove" : "—");
        }
    }

    private boolean creative() {
        var ref = playerRef.getReference();
        return ref != null && ref.isValid() && Creatures.isCreative(ref.getStore(), ref);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        showItemFaces(view, lab);
        if (shownJob != lab.job()) {
            catalogue(view);
            until = 0;
        }
        EnergyScreen.showTop(view, lab.working() ? (int) (world.getTick() / 2 % EnergyScreen.TOP_FRAMES) + 1 : 0);
        view.text("#Capacity", Format.number(lab.getAmount()) + " / " + Format.number(lab.getCapacity()) + " E");
        view.text("#In", "+" + Format.number(lab.inPerTick()) + " E/t");
        view.text("#Used", "−" + Format.number(lab.usedPerTick()) + " E/t");
        showLit(view, "#Progress", 12, (int) Math.ceil(lab.progressShare() * 12));
        view.text("#Percent", (int) (lab.progressShare() * 100) + "%");
        String status = switch (lab.status()) {
            case IDLE -> words(lab.output().isEmpty() ? "lab.idle" : "lab.collect");
            case WORKING -> words(lab.research() ? "lab.printing" : "lab.fitting");
            case PAUSED -> words("machine.paused");
            case NO_ENERGY -> words("machine.noEnergy");
            case FULL -> words("lab.full");
            case MISSING -> words("lab.missing");
        };
        view.text("#Status", lab.job() == null ? status : lab.job().title() + "  ·  " + status);
        if (page > 0 && !lab.busy()) {
            view.text("#Status", creative() ? "Creative · no power or supplies needed"
                : examples > 1 ? "Stock first · mix materials · select again for options " + (example + 1) + "/" + examples
                : "Shared stock first, then your inventory");
        }
        String advice = hint;
        if (lab.busy() && lab.research()) {
            long reserved = Math.round((double) lab.progressShare() * lab.cost());
            advice = words("lab.reserved").replace("{energy}", Format.number(reserved) + " / " + Format.number(lab.cost()));
        }
        view.text("#Advice", world.getTick() < until ? reply : advice);
    }
}
