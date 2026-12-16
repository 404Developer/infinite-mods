package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.reactor.CellReclaimer;
import com.hytaleinfinite.circuitry.reactor.CellReclaimer.Mode;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Select a specific treatment and check its whole bill before loading the trays. */
public final class ReclaimerPage extends AdvancedPage<CellReclaimer> {
    public static final String ID = Reactors.RECLAIMER;
    private static final Map<String, Mode> MODES = Map.of("Strip", Mode.STRIP, "Recharge", Mode.RECHARGE,
        "Resonate", Mode.RESONATE, "Phase", Mode.PHASE);
    private Mode displayed;

    private ReclaimerPage(PlayerRef player, World world, Vector3i pos, CellReclaimer press) {
        super(player, world, pos, ID, press, Reactors::reclaimer, List.copyOf(MODES.keySet()), List.of(
            new Slot("Input", press.input(), (short) 0, CellReclaimer::acceptsInput),
            new Slot("Additive", press.additive(), (short) 0,
                stack -> CellReclaimer.acceptsAdditive(stack) && press.mode().ingredient().equals(stack.getItemId())),
            Slot.output("Output", press.output(), 0)));
    }

    @Nullable
    public static ReclaimerPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, Reactors::reclaimer, (world, pos) -> open(player, world, pos));
    }

    @Nullable
    public static ReclaimerPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        CellReclaimer press = Reactors.reclaimer(world, pos.x, pos.y, pos.z);
        return press == null ? null : new ReclaimerPage(player, world, pos, press);
    }

    @Override
    protected void click(@Nonnull String button) {
        Mode requested = MODES.get(button);
        CellReclaimer press = block();
        if (requested == null) {
            super.click(button);
        } else if (displayed != press.mode()) {
            tell("panel.updated");
        } else if (requested != displayed && restart(button, press.progress())) {
            press.setMode(requested);
        }
    }

    private String name(String id) {
        Item item = Item.getAssetMap().getAsset(id);
        return item == null ? id : Format.name(item, playerRef.getLanguage());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        CellReclaimer press = block();
        Mode mode = press.mode();
        if (mode != displayed || press.progress() == 0) cancelRestart();
        displayed = mode;
        String ingredient = mode.ingredient().isEmpty() ? words("reclaim.none") : name(mode.ingredient());
        String status = switch (press.status()) {
            case IDLE, NO_CELL -> words("reclaim.load");
            case NO_ADDITIVE -> words("reclaim.additive").replace("{item}", ingredient);
            case NO_POWER -> words("machine.noEnergy");
            case WORKING -> words("reclaim.working");
            case FULL -> words("reclaim.full");
            case PAUSED -> words("machine.paused");
        };
        String cells = mode.faded() + " × " + name(Reactors.FADED);
        String product = mode.quantity() + " × " + name(mode.product());
        String recipe = cells + (mode.ingredient().isEmpty() ? "" : " + " + ingredient) + " → " + product;
        instruments(view, press.working(), press.status() == CellReclaimer.Status.FULL, status, recipe);
        MODES.forEach((key, value) -> view.visible("#" + key + "Lit", value == mode));
        view.text("#InputLabel", cells);
        view.text("#AdditiveLabel", ingredient);
        view.text("#OutputLabel", product);
        view.text("#In", Format.number(press.inPerTick()) + " E/t");
        view.text("#Used", Format.number(press.working() ? press.cost() : 0) + " E/t");
        view.text("#Time", Format.number((float) mode.ticks() / Math.max(1, world.getTps())) + " s");
        view.text("#Cost", Format.number(mode.cost()) + " E/t");
        view.text("#Batch", Format.number(mode.ticks() * mode.cost()) + " E");
        showLit(view, "#Yield", 3, mode.quantity());
        progress(view, press.progress());
    }
}
