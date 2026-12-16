package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Read-only tray previews. Every button names an absolute mode, including the exact tray slot. */
public final class ModuleControlPage extends CorePage {
    public static final String ID = "Circuitry_Control_Module";
    private final MachineModule module;
    private final PoweredMachine host;
    private final List<String> choices;

    private ModuleControlPage(PlayerRef player, World world, Vector3i pos, MachineModule module, PoweredMachine host) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.module = module;
        this.host = host;
        choices = ControlMode.MODES.stream().filter(mode -> mode.available(host)).map(ControlMode::button).toList();
    }

    @Nullable
    public static ModuleControlPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, MachineModule::at, (world, pos) -> {
            var module = MachineModule.at(world, pos.x, pos.y, pos.z);
            var host = module == null ? null : module.controller(world, pos.x, pos.y, pos.z);
            if (host == null) {
                return null;
            }
            var page = new ModuleControlPage(player, world, pos, module, host);
            return page.isThere() ? page : null;
        });
    }

    @Override
    protected boolean isThere() {
        var ref = world.isInThread() ? ChargeStations.live(world, playerRef) : null;
        if (ref == null || module.controller(world, x, y, z) != host) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    @Override @Nonnull
    protected List<String> buttons() { return choices; }

    @Override
    protected void click(@Nonnull String button) {
        for (ControlMode mode : ControlMode.MODES) {
            if (mode.button().equals(button)) {
                module.select(world, x, y, z, mode);
                return;
            }
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        for (ControlMode mode : ControlMode.MODES) {
            if (mode.individual()) {
                view.visible("#Card" + mode.button(), mode.available(host));
            }
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        ControlMode selected = module.mode();
        int level = selected.meter() ? selected.level(host) : SignalInputs.level(world, x, y, z);
        view.text("#Mode", words("controlPanel." + selected.button()));
        view.text("#Direction", words(selected.meter() ? "controlPanel.sending" : "controlPanel.receiving"));
        view.text("#Level", level + " / " + SignalInputs.MAX);
        view.text("#Used", words("core.slots").replace("{used}", Integer.toString(host.slotsUsed()))
            .replace("{limit}", Integer.toString(host.moduleLimit())));
        showLit(view, "#Bar", SignalInputs.MAX, level);
        for (ControlMode mode : ControlMode.MODES) {
            if (!mode.available(host)) {
                continue;
            }
            view.visible("#Chosen" + mode.button(), mode == selected);
            if (mode.individual()) {
                view.slots("#Preview" + mode.button(), List.of(mode.sample(host)));
            }
        }
        String detail;
        if (host.pausedBySignal()) {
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
