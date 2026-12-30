package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Both trays are shared by all viewers and automation. Lid state is local to this placement. */
public final class CarryCase extends StorageBlock<CarryCase> implements ItemPorts, ItemPort {
    public static final String ID = "CircuitryCarryCase";
    public static final String ITEM = "Circuitry_Carry_Case";
    public static final short SLOTS = 18;
    public static final BuilderCodec<CarryCase> CODEC = BuilderCodec.builder(CarryCase.class, CarryCase::new)
        .documentation("Portable twin-tray case.")
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), CarryCase::readTray, CarryCase::items)
        .documentation("Both trays, nine slots per row.").add()
        .append(new KeyedCodec<>("Automation", FLOW), (c, mode) -> c.mode = mode, CarryCase::automation)
        .documentation("Direction of automatic transfers.").add()
        .build();

    private final SimpleItemContainer items = new SimpleItemContainer(SLOTS);
    private final ContainerPort access = ContainerPort.of(items);
    private boolean validTray = true;

    private final Map<UUID, Long> viewers = new ConcurrentHashMap<>();
    private volatile long clock;
    private boolean opening;
    private long finish;

    public CarryCase() {
        for (short slot = 0; slot < SLOTS; slot++) {
            items.setSlotFilter(FilterActionType.ADD, slot, (action, container, index, stack) -> takes(stack));
        }
    }

    @Nullable
    public static CarryCase at(World world, int x, int y, int z) {
        return IndustrialStorage.get(IndustrialStorage.cases, world, x, y, z);
    }

    @Override public CarryCase clone() {
        var copy = new CarryCase();
        copy.copyFrom(this);
        return copy;
    }

    @Override void copyFrom(CarryCase source) {
        Containers.copy(source.items, items);
        mode = source.mode;
    }

    public SimpleItemContainer items() { return items; }
    public boolean takes(@Nullable ItemStack stack) {
        return !detached && packable(stack) && !Containers.holdsItems(stack);
    }
    public SideMode automation() { return mode; }
    @Override boolean needsTick() { return dirty || opening || clock < finish || !viewers.isEmpty(); }

    public int used() {
        int used = 0;
        for (short slot = 0; slot < SLOTS; slot++) {
            if (!ItemStack.isEmpty(items.getItemStack(slot))) used++;
        }
        return used;
    }

    private void readTray(SimpleItemContainer tray) {
        validTray = tray.getCapacity() == SLOTS;
        Containers.copy(tray, items);
    }

    @Override boolean validContents() {
        if (!validTray) return false;
        for (short slot = 0; slot < SLOTS; slot++) {
            var stack = items.getItemStack(slot);
            // Retain previously accepted cargo for withdrawal, even if new deposits are forbidden.
            if (!ItemStack.isEmpty(stack) && !packable(stack)) return false;
        }
        return true;
    }

    @Override String item() { return ITEM; }
    @Override boolean pristine() { return mode == SideMode.BOTH && used() == 0; }
    @Override ItemStack write(ItemStack shell) { return label(shell, CODEC, this); }
    @Override String describe() {
        var list = Containers.stacks(items);
        String text = list.size() + " / " + SLOTS + " slots · Automation " + flowText();
        if (!list.isEmpty()) text += "\n" + Format.items(list.getFirst());
        if (list.size() > 1) text += " · " + Format.items(list.get(1));
        if (list.size() > 2) text += " · +" + (list.size() - 2) + " stacks";
        return text;
    }

    @Override @Nullable public ItemPort port(@Nullable Direction side) {
        return detached || mode == SideMode.OFF ? null : this;
    }

    @Override public boolean canInsert() { return !detached && mode.in(); }
    @Override public boolean canExtract() { return !detached && mode.out(); }
    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
        return canInsert() && takes(stack) ? access.insert(stack, simulate) : 0;
    }

    @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return canExtract() ? access.extract(max, item -> canExtract() && filter.test(item) && canExtract(), simulate) : null;
    }

    /** Refresh on live menu updates. Leases cover disconnects and abrupt page changes. */
    boolean viewed() { return !viewers.isEmpty(); }

    public void view(PlayerRef viewer) {
        if (viewer != null && viewer.getUuid() != null && !detached) {
            viewers.put(viewer.getUuid(), clock + 45);
        }
    }

    public void closed(PlayerRef viewer) {
        if (viewer != null && viewer.getUuid() != null) viewers.remove(viewer.getUuid());
    }

    @Override String appearance(World world, int x, int y, int z) {
        clock++;
        if (!viewers.isEmpty()) viewers.values().removeIf(expiry -> expiry <= clock);
        // Finish each stroke before reversing to avoid snapping a half-open lid across the hinge.
        boolean wanted = !viewers.isEmpty();
        if (clock >= finish && opening != wanted) {
            opening = wanted;
            finish = clock + Math.max(1, (long) Math.ceil(world.getTps() * (opening ? .4 : 1.0 / 3)));
            IndustrialStorage.sound(world, x, y, z, opening ? "Case_Open" : "Case_Close");
        }
        if (opening) return clock < finish ? "Opening" : "Open";
        return clock < finish ? "Closing" : Blocks.DEFAULT_STATE;
    }
}
