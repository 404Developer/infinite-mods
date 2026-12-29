package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The reserve is shared by the slotted item and equipment on the standing pad. */
public final class ChargeStationPage extends ServicePage<ChargeStation> {
    public static final String ID = ChargeStations.ID;

    // First four positions are native ItemArmorSlot indices. The last follows the selected utility.
    private static final List<String> GEAR = List.of("HeadGear", "ChestGear", "HandGear", "LegGear", "Offhand");
    private static final int OFFHAND = 4;
    private final Worn[] displayedGear = new Worn[GEAR.size()];
    private boolean dressing;
    private boolean displayed;
    private ItemPort displayedSocket;
    private boolean editingSocket;

    private ChargeStationPage(PlayerRef player, World world, Vector3i pos) {
        super(player, world, pos, ID, connected(world, pos, ChargeStations::at));
    }

    public static void register() {
        register(ID, (player, world, pos) -> ChargeStations.at(world, pos.x, pos.y, pos.z) == null
            ? null : new ChargeStationPage(player, world, pos));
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

    @Override @Nonnull protected Collection<String> buttons() {
        var names = new ArrayList<>(super.buttons());
        names.add("Wear");
        names.add("PassSingles");
        return names;
    }

    @Override @Nonnull protected Collection<String> previewGrids() { return GEAR; }
    @Override protected boolean requiresCurrentView(@Nonnull String button) { return true; }

    @Override protected void click(@Nonnull String button) {
        if (displayed != dressing) return;
        if ("Wear".equals(button)) {
            if (nearby() != null) dressing = !dressing;
        } else if ("PassSingles".equals(button)) {
            changeSocket(block());
        } else if (!dressing) super.click(button);
    }

    private void changeSocket(ChargeStation station) {
        var player = nearby();
        var shown = displayedSocket;
        if (editingSocket || player == null || shown != station.port(null) || !station.input().isEmpty()) return;
        editingSocket = true;
        try {
            if (FieldImpact.use(world, BlockPos.pack(x, y, z), playerRef.getUuid(), ID, "PassSingles")
                    && player.equals(nearby()) && isThere() && block() == station && shown == displayedSocket
                    && station.changeSocket(shown)) BlockEntities.markChanged(world, x, y, z);
        } finally {
            editingSocket = false;
        }
    }

    @Nullable private Ref<EntityStore> nearby() {
        var player = ChargeStations.live(world, playerRef);
        if (player == null || !stillViewing()) return null;
        var body = player.getStore().getComponent(player, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64 ? player : null;
    }

    /** A player may change utility selection while the station is open. Never follow a stale click
     * to another stack or implicitly swap something out of an occupied armor position. */
    private record Worn(ItemContainer items, short slot, byte active, ItemStack stack) {
        boolean same(@Nullable Worn other) {
            return other != null && items == other.items && slot == other.slot && active == other.active && stack == other.stack;
        }
    }

    @Nullable private static Worn worn(Ref<EntityStore> player, int index) {
        var store = player.getStore();
        var utility = store.getComponent(player, InventoryComponent.Utility.getComponentType());
        var armor = store.getComponent(player, InventoryComponent.Armor.getComponentType());
        if (armor == null || utility == null) return null;
        var items = index == OFFHAND ? utility.getInventory() : armor.getInventory();
        byte active = index == OFFHAND ? utility.getActiveSlot() : -1;
        short slot = (short) (index == OFFHAND ? Math.max(0, active) : index);
        return slot < items.getCapacity() ? new Worn(items, slot, active, items.getItemStack(slot)) : null;
    }

    @Override protected boolean carriedClick(@Nonnull ItemContainer items, short slot, boolean right, boolean current) {
        if (dressing != displayed || !current) return true;
        if (!dressing) return false;
        var player = nearby();
        var stack = items.getItemStack(slot);
        if (player == null || ItemStack.isEmpty(stack) || !stack.isValid()) return true;
        var armor = stack.getItem().getArmor();
        var utility = stack.getItem().getUtility();
        int index = armor != null ? armor.getArmorSlot().getValue()
            : utility != null && utility.isCompatible() ? OFFHAND : -1;
        if (index < 0 || index >= GEAR.size()) return true;
        var target = worn(player, index);
        if (target == null || !target.same(displayedGear[index]) || !ItemStack.isEmpty(target.stack)) return true;
        int amount = right || index != OFFHAND ? 1 : stack.getQuantity();
        if (items.moveItemStackFromSlotToSlot(slot, amount, target.items, target.slot, true).succeeded()
                && index == OFFHAND && target.active < 0) {
            var store = player.getStore();
            var hand = store.getComponent(player, InventoryComponent.Utility.getComponentType());
            if (hand != null && hand.getInventory() == target.items && hand.getActiveSlot() == target.active) {
                hand.setActiveSlot((byte) target.slot, player, store);
            }
        }
        return true;
    }

    @Override protected void previewClick(@Nonnull String grid, int slot, boolean right) {
        int index = GEAR.indexOf(grid);
        if (!dressing || !displayed || slot != 0 || index < 0) return;
        var player = nearby();
        if (player == null) return;
        var source = worn(player, index);
        if (source == null || !source.same(displayedGear[index]) || ItemStack.isEmpty(source.stack)) return;
        var pockets = InventoryComponent.getCombined(player.getStore(), player, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        source.items.moveItemStackFromSlot(source.slot, right ? 1 : source.stack.getQuantity(), pockets, false, true);
    }

    @Override protected void show(@Nonnull View view) {
        super.show(view);
        displayed = dressing;
        view.text("#Wear #Caption", words(dressing ? "charger.charge" : "charger.wear"));
        view.visible("#Equipment", dressing);
        for (var id : super.buttons()) view.visible("#" + id, !dressing);
    }

    private String contents(ChargeStation station) {
        ItemStack stack = station.input().getItemStack((short) 0);
        if (ItemStack.isEmpty(stack)) {
            stack = station.output().getItemStack((short) 0);
        }
        var gear = Equipment.of(stack);
        if (gear != null) {
            if (gear.jetpack()) {
                return Format.number(station.itemEnergy()) + "/" + Format.number(gear.capacity()) + " E · "
                    + Format.number(Equipment.fuel(stack)) + "/" + Format.number(gear.fuelCapacity()) + " mB";
            }
            return Format.number(station.itemEnergy()) + " / " + Format.number(gear.capacity()) + " E";
        }
        if (station.itemCapacity() > 0)
            return Format.number(station.itemEnergy()) + " / " + Format.number(station.itemCapacity()) + " E";
        var vessel = TankExchange.unpack(stack);
        if (vessel != null) {
            var tank = vessel.contents();
            return Format.number(tank.amount()) + " / " + Format.number(tank.capacity()) + " mB";
        }
        if (FluidContainers.empty(stack) || !FluidContainers.fluid(stack).isEmpty()) {
            return words("charger.canister").replace("{amount}", Format.number(FluidContainers.VOLUME));
        }
        var measure = LiquidMeasure.empty(stack) ? LiquidMeasure.fill(stack, station.inlet().fluid()) : LiquidMeasure.drain(stack);
        if (measure != null) return words("charger.measure").replace("{amount}", Format.number(measure.amount()));
        return words(station.passSingles() ? "charger.any" : "charger.compatible");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        ChargeStation station = block();
        displayedSocket = station.port(null);
        view.text("#PassSingles #Caption", words(!station.input().isEmpty() ? "charger.busy"
            : station.passSingles() ? "charger.pass" : "charger.service"));
        cycle(view, station.working(), station.progressShare(), station.inPerTick(), station.usedPerTick());
        view.text("#ItemEnergy", contents(station));
        FluidPort supply = station.inlet();
        String fluid = supply.amount() > 0 ? FluidContainers.name(supply.fluid()) : words("charger.port");
        view.text("#Fluid", fluid + "  " + Format.number(supply.amount()) + " / " + Format.number(supply.capacity()) + " mB");
        view.text("#Limit", words("charger.limit").replace("{rate}", Format.number(station.transferLimit())));
        view.visible("#Occupied", station.occupied());
        view.text("#Pad", words(station.occupied() ? "charger.occupied" : "charger.pad"));
        if (dressing) {
            var player = ChargeStations.live(world, playerRef);
            for (int i = 0; i < GEAR.size(); i++) {
                var item = displayedGear[i] = player == null ? null : worn(player, i);
                view.slots("#" + GEAR.get(i), List.of(item == null || ItemStack.isEmpty(item.stack) ? ItemStack.EMPTY : item.stack));
            }
            view.text("#Status", words("charger.dress"));
            return;
        }
        view.text("#Status", words(switch (station.status()) {
            case IDLE -> station.passSingles() ? "charger.relay" : "charger.idle";
            case NO_ENERGY -> "machine.noEnergy";
            case PAUSED -> "machine.paused";
            case NEED_FLUID -> "charger.needFluid";
            case BLOCKED -> "charger.blocked";
            case CHARGING -> "charger.charging";
            case FILLING -> "charger.filling";
        }));
    }
}
