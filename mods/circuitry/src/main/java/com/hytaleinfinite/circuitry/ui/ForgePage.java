package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.forge.AtomicForge;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.forge.ForgeRecipe;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Keep the forecast, heat, water and batch progress tied to the forge's selected recipe. */
public final class ForgePage extends EnergyScreen<AtomicForge> {
    public static final String ID = AtomicForges.ID;
    private final AtomicForge forge;
    private final List<Slot> trays;
    private int displayed = -1;
    private int confirm = -1;
    private String tip = "";
    private long until;

    private ForgePage(PlayerRef player, World world, Vector3i pos, AtomicForge forge) {
        super(player, world, pos, ID, 6,
            (w, x, y, z) -> AtomicForges.at(w, x, y, z) == forge ? forge : null);
        this.forge = forge;
        var inputs = forge.input();
        trays = List.of(
            new Slot("Input1", inputs, (short) 0, stack -> forge.takes(0, stack)),
            new Slot("Input2", inputs, (short) 1, stack -> forge.takes(1, stack)
                && (!forge.takes(2, stack) || count(1) <= count(2))),
            new Slot("Input3", inputs, (short) 2, stack -> forge.takes(2, stack)),
            Slot.output("Output", forge.output(), 0));
    }

    private int count(int index) {
        var item = forge.input().getItemStack((short) index);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }

    public static void setup() {
        BlockScreen.register(ID, ForgePage::open);
    }

    @Nullable
    public static ForgePage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        var pos = AtomicForges.controller(world, block.x, block.y, block.z);
        var forge = pos == null ? null : AtomicForges.at(world, pos.x, pos.y, pos.z);
        if (forge == null) {
            return null;
        }
        var page = new ForgePage(player, world, pos, forge);
        return page.isThere() ? page : null;
    }

    @Override
    @Nonnull
    protected List<Slot> slots() {
        return trays;
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        var keys = new ArrayList<>(super.buttons());
        keys.addAll(List.of("Previous", "Next", "Cancel"));
        return keys;
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("Cancel".equals(button)) {
            if (!forge.canCancel()) {
                notice(forge.busy() ? "ventHelp" : "idle");
            } else if (confirm != forge.selected() || world.getTick() >= until) {
                notice("confirm");
                confirm = forge.selected();
            } else if (forge.cancel()) {
                notice("vented");
                BlockEntities.markChanged(world, x, y, z);
            }
        } else if ("Previous".equals(button) || "Next".equals(button)) {
            int next = Math.floorMod(forge.selected() + ("Next".equals(button) ? 1 : -1), ForgeRecipe.ALL.size());
            if (forge.select(next)) {
                until = 0;
                confirm = -1;
                BlockEntities.markChanged(world, x, y, z);
            } else {
                notice(forge.busy() ? "locked" : "unload");
            }
        } else {
            super.click(button);
        }
    }

    private void notice(String key) {
        confirm = -1;
        tip = words("atomic." + key);
        until = world.getTick() + 3L * world.getTps();
    }

    private String name(String id) {
        Item item = Item.getAssetMap().getAsset(id);
        return item == null ? id : Format.name(item, playerRef.getLanguage());
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        forecast(view);
    }

    private void forecast(View view) {
        if (displayed != forge.selected()) {
            displayed = forge.selected();
            confirm = -1;
            until = 0;
        }
        ForgeRecipe recipe = forge.recipe();
        view.text("#Recipe", (displayed + 1) + "/" + ForgeRecipe.ALL.size() + "   ·   "
            + recipe.count() + "× " + name(recipe.product()));
        for (int i = 0; i < 3; i++) {
            view.text("#Need" + (i + 1), recipe.quantity(i) + "× " + name(recipe.ingredient(i)));
        }
        view.text("#Dose", words("atomic.batch") + " " + Format.number(forge.cost()) + " E  ·  "
            + Format.number(forge.requiredWater()) + " mB");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        if (displayed != forge.selected()) {
            forecast(view);
        }
        int frame = forge.working() ? driveFrame() : 0;
        showTop(view, frame);
        showOne(view, "#Quench", 8, forge.status() == AtomicForge.Status.COOLING ? (frame + 1) / 2 : 0);
        view.text("#In", Format.number(forge.inPerTick()) + " E/t");
        view.text("#Used", Format.number(forge.usedPerTick()) + " E/t");
        view.text("#Water", words("atomic.water") + " " + Format.number(forge.water()) + " / "
            + Format.number(forge.waterCapacity()) + " mB");
        int level = forge.water() == forge.waterCapacity() ? 12
            : Math.min(11, Math.ceilDiv(forge.water() * 12, forge.waterCapacity()));
        showLit(view, "#Tank", 12, level);
        showLit(view, "#Heat", 12, (int) Math.ceil(forge.heatShare() * 12));
        showLit(view, "#Progress", 12, (int) Math.ceil(forge.progressShare() * 12));
        view.text("#Temperature", words("atomic.heat") + " " + (int) (100 * forge.heatShare()) + "%");
        view.text("#Percent", (int) (100 * forge.progressShare()) + "%");
        if (confirm >= 0 && (!forge.canCancel() || world.getTick() >= until)) {
            confirm = -1;
            until = 0;
        }
        view.text("#Vent", words(confirm >= 0 ? "atomic.accept" : "atomic.vent"));
        String status = switch (forge.status()) {
            case IDLE -> words("atomic.idle");
            case NEED_ITEMS -> words("atomic.ingredients");
            case NEED_WATER -> words("atomic.dry");
            case FULL -> words("machine.full");
            case NO_ENERGY -> words("machine.noEnergy");
            case PAUSED -> words("machine.paused");
            case HEATING -> words("atomic.heating");
            case COOLING -> words("atomic.cooling");
            case READY -> words("atomic.ready");
        };
        view.text("#Status", world.getTick() < until ? tip : status + "   ·   " + Format.number(forge.speedFactor()) + "×");
    }
}
