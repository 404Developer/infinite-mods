package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.MachineSlots;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Read-only tray previews. Every button names an absolute mode, including the exact tray slot. */
public final class ModuleControlPage extends CorePage {
    // isThere() verifies both the mount and its live host through MachineModule.slots.
    @Override protected boolean permitInput() { return true; }

    public static final String ID = "Circuitry_Control_Module";
    private final MachineModule module;
    private final MachineSlots host;
    private final boolean inventory;
    private final boolean classic;
    private final List<String> choices;

    private ModuleControlPage(PlayerRef player, World world, Vector3i pos, MachineModule module,
                              MachineSlots host, boolean inventory) {
        super(player, world, pos, "Pages/Infinite/" + (!inventory && host.acceptsPulse() ? ID : "Circuitry_Slot_Selector") + ".ui");
        this.module = module;
        this.host = host;
        this.inventory = inventory;
        classic = !inventory && host.acceptsPulse();
        var buttons = new ArrayList<String>();
        for (var mode : ControlMode.MODES) {
            if ((!inventory || mode.individual()) && mode.available(host)) buttons.add(mode.button());
        }
        if (!inventory && host.drone()) buttons.add("Liquid");
        if (inventory && host.exchangeable()) {
            buttons.add("Standard");
            buttons.add("Exchange");
        }
        choices = List.copyOf(buttons);
    }

    @Nullable
    public static ModuleControlPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, MachineModule::at, (world, pos) -> {
            var module = MachineModule.at(world, pos.x, pos.y, pos.z);
            if (module == null) return null;
            var host = module.slots(world, pos.x, pos.y, pos.z, false, player.getUuid());
            boolean inventory = host == null;
            if (inventory) host = module.slots(world, pos.x, pos.y, pos.z, true, player.getUuid());
            if (host == null) {
                return null;
            }
            var page = new ModuleControlPage(player, world, pos, module, host, inventory);
            return page.isThere() ? page : null;
        });
    }

    @Override
    protected boolean isThere() {
        var ref = world.isInThread() ? ChargeStations.live(world, playerRef) : null;
        if (ref == null || !host.equals(module.slots(world, x, y, z, inventory, playerRef.getUuid()))) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    @Override @Nonnull
    protected List<String> buttons() { return choices; }

    @Override
    protected void click(@Nonnull String button) {
        if (!choices.contains(button)) return;
        if (button.equals("Liquid")) {
            module.toggleLiquid(world, x, y, z);
        } else if (button.equals("Exchange") || button.equals("Standard")) {
            module.route(world, x, y, z, module.selection(), button.equals("Exchange"));
        } else {
            for (ControlMode mode : ControlMode.MODES) {
                if (!mode.button().equals(button)) continue;
                if (inventory) module.route(world, x, y, z, mode.index(host), host.exchangeable() && module.exchange());
                else module.select(world, x, y, z, mode);
                return;
            }
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        for (ControlMode mode : ControlMode.MODES) {
            if (mode.individual() && mode.available(host)) view.visible("#Card" + mode.button(), true);
        }
        if (classic) return;
        view.text("#Title", words(inventory ? "slotPanel.inventory" : "controlPanel.title"));
        view.visible("#ControlBar", !inventory);
        view.visible("#Liquid", !inventory && host.drone());
        view.visible("#InventoryBar", inventory && host.exchangeable());
        view.visible("#Locked", inventory && !host.exchangeable());
        view.text("#InputTitle", words(host.drone() ? "slotPanel.queue" : host.inputs() == 0 ? "slotPanel.noInputs" : "slotPanel.inputs"));
        view.text("#OutputTitle", words(host.drone() ? "slotPanel.arrivals" : host.outputs() == 0 ? "slotPanel.noOutputs" : "slotPanel.outputs"));
        view.visible("#Summary", !host.drone());
        if (!host.drone()) {
            view.text("#Access", words(inventory ? "slotPanel.pipeHelp" : "slotPanel.controlHelp"));
        }
    }

    private String name(int index) {
        if (!host.valid(index)) return words("controlPanel.missing");
        return words(host.input(index) ? host.drone() ? "slotPanel.outbound" : "slotPanel.input"
                : host.drone() ? "slotPanel.delivered" : "slotPanel.output")
            .replace("{slot}", Integer.toString(host.slot(index) + 1));
    }

    @Override
    protected void showLive(@Nonnull View view) {
        ControlMode selected = module.mode();
        int index = inventory ? module.selection() : selected.available(host) ? selected.index(host) : -1;
        int level = inventory ? 0 : selected.meter() ? host.level(world, selected, module.includeLiquid())
            : SignalInputs.level(world, x, y, z);
        for (ControlMode mode : ControlMode.MODES) {
            if (!mode.available(host) || inventory && !mode.individual()) continue;
            boolean chosen = inventory ? mode.index(host) == index : mode == selected;
            view.visible("#Chosen" + mode.button(), chosen);
            if (mode.individual()) {
                view.slots("#Preview" + mode.button(), List.of(host.sample(mode.index(host))));
                if (inventory && chosen) level = host.level(world, mode, false);
            }
        }
        var processor = host.device() instanceof PoweredMachine p ? p : null;
        String label = inventory || selected.individual() ? name(index) : words("controlPanel." + selected.button());
        view.text("#Mode", label);
        view.text("#Direction", words(inventory ? "slotPanel.connection"
            : selected.meter() ? "controlPanel.sending" : "controlPanel.receiving"));
        view.text("#Level", level + " / " + SignalInputs.MAX);
        view.text("#Used", words("core.slots")
            .replace("{used}", Integer.toString(processor != null ? processor.slotsUsed() : module.used()))
            .replace("{limit}", Integer.toString(processor != null ? processor.moduleLimit() : module.limit())));
        showLit(view, "#Bar", SignalInputs.MAX, level);
        if (!classic && !host.drone()) {
            view.text("#Reading", label + "   ·   " + level + " / " + SignalInputs.MAX);
        }
        if (inventory) {
            boolean both = host.exchangeable() && module.exchange();
            view.visible("#ChosenStandard", !both);
            view.visible("#ChosenExchange", both);
            view.text("#Detail", words(host.drone() ? host.input(index) ? "slotPanel.queuedAccess" : "slotPanel.deliveryAccess"
                : !host.exchangeable() ? "slotPanel.socket" : both ? "slotPanel.exchangeAccess"
                : host.input(index) ? "slotPanel.feed" : "slotPanel.collect"));
            view.text("#Hint", words("slotPanel.wrench"));
            return;
        }
        if (!classic) {
            view.visible("#ChosenLiquid", host.drone() && module.includeLiquid());
            view.text("#Hint", words(host.drone() && module.includeLiquid() ? "slotPanel.withTank" : "controlPanel.hint"));
        }
        String detail;
        if (processor != null ? processor.pausedBySignal() : SignalInputs.level(world,
                BlockPos.x(host.base()), BlockPos.y(host.base()),
                BlockPos.z(host.base())) > 0) {
            detail = words("machine.control.direct");
        } else if (!selected.available(host)) {
            detail = words("controlPanel.missing");
        } else if (selected == ControlMode.PULSE && module.pulses() > 0) {
            detail = words("controlPanel.queue").replace("{count}", Integer.toString(module.pulses()))
                .replace("{limit}", Integer.toString(MachineModule.MAX_PULSES));
        } else {
            detail = switch (selected) {
                case HIGH -> words("machine.control.high");
                case LOW -> words("machine.control.low");
                case PULSE -> words(level == 0 ? "machine.control.pulseOff" : "machine.control.pulseOn");
                default -> words("controlPanel.outward");
            };
        }
        view.text("#Detail", detail);
    }
}
