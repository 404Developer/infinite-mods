package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each viewer browses a private catalogue. Only the controller owns an active job. */
public final class UpgradeLabPage extends CorePage {
    private static final Augment[] CHIPS = Augment.values();
    private final Lab lab;
    private final List<Slot> trays;
    private final List<String> keys;
    private Augment choice;
    private Augment shownJob;
    private String hint = "";
    private String reply = "";
    private long until;

    private UpgradeLabPage(PlayerRef player, World world, Vector3i pos, Lab lab) {
        super(player, world, pos, "Pages/Infinite/" + (lab.research() ? Augmentations.RESEARCH : Augmentations.AUGMENTATION) + ".ui");
        this.lab = lab;
        choice = lab.job() == null ? CHIPS[0] : lab.job();
        var slots = new ArrayList<Slot>();
        for (short i = 0; i < (lab.research() ? 3 : 1); i++) {
            int index = i;
            slots.add(new Slot("Input" + (i + 1), lab.input(), i, stack -> lab.takes(index, stack)));
        }
        slots.add(Slot.output("Output", lab.output(), 0));
        trays = List.copyOf(slots);
        var buttons = new ArrayList<>(List.of("Previous", "Next"));
        buttons.addAll(lab.research() ? List.of("Research") : List.of("Fit", "Remove"));
        for (int i = 1; i <= CHIPS.length; i++) {
            buttons.add("Pick" + i);
        }
        keys = List.copyOf(buttons);
    }

    public static void setup() {
        BlockScreen.register(Augmentations.RESEARCH, (p, w, pos) -> open(p, w, pos, true));
        BlockScreen.register(Augmentations.AUGMENTATION, (p, w, pos) -> open(p, w, pos, false));
    }

    @Nullable
    public static UpgradeLabPage open(PlayerRef player, World world, Vector3i pos, boolean research) {
        long base = Blocks.base(world, pos.x, pos.y, pos.z);
        var at = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        Lab lab = Augmentations.at(world, at.x, at.y, at.z);
        return lab != null && lab.research() == research && Assemblies.isReady(world, at.x, at.y, at.z)
            ? new UpgradeLabPage(player, world, at, lab) : null;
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
    @Nonnull
    protected List<String> buttons() {
        return keys;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!keys.contains(button)) {
            return;
        }
        until = 0;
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
        var profile = Augmentations.profile(playerRef);
        for (Augment chip : CHIPS) {
            int i = chip.ordinal() + 1;
            view.text("#Name" + i, chip.title());
            view.visible("#Chosen" + i, choice == chip);
            view.visible("#Learned" + i, profile != null && profile.unlocked(chip));
            view.visible("#Mounted" + i, profile != null && profile.fitted(chip));
        }
        String state = profile != null && profile.fitted(choice) ? "fitted"
            : profile != null && profile.unlocked(choice) ? "learned" : "new";
        String count = (profile == null ? 0 : profile.count()) + "/" + Augmentations.MAX_FITTED;
        view.text("#Selection", choice.title());
        view.text("#Personal", words("lab." + state) + "  ·  " + words("lab.slots").replace("{count}", count));
        view.text("#Effect", choice.effect());
        var prior = choice.prerequisite();
        boolean locked = prior != null && (profile == null || !profile.unlocked(prior));
        hint = locked ? words("lab.requires").replace("{chip}", prior.title())
            : words(lab.research() ? "lab.make" : "lab.near");
        if (lab.research()) {
            var inputs = choice.ingredients();
            for (int i = 0; i < inputs.length; i++) {
                var item = inputs[i];
                view.text("#Need" + (i + 1), item.getQuantity() + "× " + Format.name(item.getItem(), playerRef.getLanguage()));
            }
        } else {
            view.text("#Socket", choice.title());
            view.text("#Unlock", locked ? hint : words("lab.returns"));
        }
        long cost = lab.research() ? choice.cost() : Augmentations.FIT_COST;
        view.text("#Cost", words("lab.cost") + " " + Format.number(cost) + " E");
    }

    @Override
    protected void showLive(@Nonnull View view) {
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
        String advice = hint;
        if (lab.busy() && lab.research()) {
            long reserved = Math.round((double) lab.progressShare() * lab.cost());
            advice = words("lab.reserved").replace("{energy}", Format.number(reserved) + " / " + Format.number(lab.cost()));
        }
        view.text("#Advice", world.getTick() < until ? reply : advice);
    }
}
