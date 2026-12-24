package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.accelerator.FieldDevice;
import com.hytaleinfinite.circuitry.accelerator.QuantumResearch;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Shared recipe deck for the field controller and its research station. */
abstract class FieldProcessPage<T extends FieldDevice> extends AdvancedPage<T> {
    private int displayed = -1;
    private int shownTier = -1;

    FieldProcessPage(PlayerRef player, World world, Vector3i pos, String id, T device, Finder<T> finder,
                     List<String> actions) {
        super(player, world, pos, id, device, finder, controls(device, actions), trays(device));
    }

    private static List<String> controls(FieldDevice device, List<String> actions) {
        var keys = new ArrayList<>(actions);
        keys.add("ItemFaces");
        if (device instanceof QuantumResearch) keys.add("Prerequisite");
        return keys;
    }

    private static List<Slot> trays(FieldDevice device) {
        List<Slot> trays = new ArrayList<>();
        for (short i = 0; i < device.input().getCapacity(); i++) {
            int slot = i;
            trays.add(new Slot("Input" + (i + 1), device.input(), i, stack -> device.takes(slot, stack)));
        }
        trays.add(Slot.output("Output", device.output(), 0));
        return trays;
    }

    @Override
    protected void click(@Nonnull String button) {
        T device = block();
        switch (button) {
            case "ItemFaces" -> {
                changeItemFaces(device);
                return;
            }
            case "Prerequisite" -> {
                // A delayed click must never select another viewer's recipe or reset their paid work.
                if (!(device instanceof QuantumResearch lab) || displayed != lab.recipe()
                        || shownTier != lab.tier() || !lab.selectPrerequisite()) {
                    tell("panel.updated");
                    return;
                }
                clearNotice();
            }
            case "Next" -> {
                if (displayed != device.recipe()) {
                    tell("panel.updated");
                    return;
                }
                if (!restart(button, device.progressShare())) return;
                device.cycleRecipe();
            }
            case "Run", "Stop" -> {
                clearNotice();
                if ("Run".equals(button) && (device.locked() || displayed != device.recipe())) {
                    tell("panel.updated");
                    return;
                }
                // Two operators pressing Stop must leave the station stopped.
                if (button.equals("Run") == device.enabled()) return;
                device.toggle();
            }
            default -> {
                super.click(button);
                return;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    protected final void process(View view, T device, boolean warning, String detail) {
        showItemFaces(view, device);
        if (displayed != device.recipe() || device.progressShare() == 0) cancelRestart();
        displayed = device.recipe();
        if (device instanceof QuantumResearch lab) {
            shownTier = lab.tier();
            view.visible("#Run", !lab.locked());
            view.visible("#Prerequisite", lab.locked());
            if (lab.locked()) {
                view.text("#PrerequisiteText", words("fieldLab.selectRequired")
                    .replace("{project}", lab.prerequisiteName()));
            }
        }
        if (!warning && !device.enabled()) {
            String hint = device.loadingHint();
            if (!hint.isEmpty()) detail = hint;
        }
        // A discovery lock hides Run without changing whether the shared controller is armed.
        view.visible("#RunLit", device.enabled() && !device.locked());
        view.visible("#StopLit", !device.enabled());
        instruments(view, device.working(), warning, device.statusText(), detail);
        progress(view, device.progressShare());
        view.text("#Recipe", device.recipeName());
        view.text("#Index", words("fieldLoop.selected")
            .replace("{index}", Integer.toString(displayed + 1))
            .replace("{count}", Integer.toString(device.recipeCount())));
        view.text("#Ingredients", device.ingredients());
        view.text("#Product", device.product());
        view.text("#In", Format.number(device.inPerTick()) + " E/t");
        view.text("#Used", Format.number(device.usedPerTick()) + " E/t");
        view.text("#Cost", words("fieldLoop.rate").replace("{rate}", Format.number((float) device.costPerTick(world.getTps()))));
    }
}
