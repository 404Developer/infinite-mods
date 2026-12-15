package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The reserve is shared by the slotted item and equipment on the standing pad. */
public final class ChargeStationPage extends ServicePage<ChargeStation> {
    public static final String ID = ChargeStations.ID;

    private ChargeStationPage(PlayerRef player, World world, Vector3i pos) {
        super(player, world, pos, ID, ChargeStations::at);
    }

    @Nullable
    public static ChargeStationPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, ChargeStations::at, (world, pos) -> new ChargeStationPage(player, world, pos));
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        ChargeStation station = block();
        return List.of(new Slot("Input", station.input(), (short) 0, station::takes),
            Slot.output("Output", station.output(), 0));
    }

    private String contents(ChargeStation station) {
        long capacity = station.itemCapacity();
        if (capacity > 0) {
            return Format.number(station.itemEnergy()) + " / " + Format.number(capacity) + " E";
        }
        ItemStack stack = station.input().getItemStack((short) 0);
        if (ItemStack.isEmpty(stack)) {
            stack = station.output().getItemStack((short) 0);
        }
        if (FluidContainers.empty(stack) || !FluidContainers.fluid(stack).isEmpty()) {
            return words("charger.canister").replace("{amount}", Format.number(FluidContainers.VOLUME));
        }
        if (!ItemStack.isEmpty(stack) && "Circuitry_Fluid_Tank".equals(stack.getItemId())) {
            var tank = TankItems.contents(stack);
            return Format.number(tank == null ? 0 : tank.amount()) + " / " + Format.number(FluidTank.CAPACITY) + " mB";
        }
        return words("charger.compatible");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        ChargeStation station = block();
        cycle(view, station.working(), station.progressShare(), station.inPerTick(), station.usedPerTick());
        view.text("#ItemEnergy", contents(station));
        FluidPort supply = station.inlet();
        String fluid = supply.amount() > 0 ? FluidContainers.name(supply.fluid()) : words("charger.port");
        view.text("#Fluid", fluid + "  " + Format.number(supply.amount()) + " / " + Format.number(supply.capacity()) + " mB");
        view.text("#Limit", words("charger.limit").replace("{rate}", Format.number(station.transferLimit())));
        view.visible("#Occupied", station.occupied());
        view.text("#Pad", words(station.occupied() ? "charger.occupied" : "charger.pad"));
        view.text("#Status", words(switch (station.status()) {
            case IDLE -> "charger.idle";
            case NO_ENERGY -> "machine.noEnergy";
            case PAUSED -> "machine.paused";
            case NEED_FLUID -> "charger.needFluid";
            case BLOCKED -> "charger.blocked";
            case CHARGING -> "charger.charging";
            case FILLING -> "charger.filling";
        }));
    }
}
