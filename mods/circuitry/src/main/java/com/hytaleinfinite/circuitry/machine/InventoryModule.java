package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A selectable pipe endpoint. All inventory and saving stay on the processor, even across a chunk seam. */
public final class InventoryModule {
    private InventoryModule() {}

    static void setup() {
        ItemLookup.registerProvider(InventoryModule::find);
        WrenchInteraction.register((world, buffer, player, block) -> {
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref == null) {
                return false;
            }
            Message result = wrench(world, block.x, block.y, block.z);
            if (result == null) {
                return false;
            }
            ref.sendMessage(result);
            return true;
        });
    }

    /** The crop picker owns filter edits. A wrench only reports the current choice. */
    @Nullable
    public static Message wrench(World world, int x, int y, int z) {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null) {
            return null;
        }
        return switch (MachineModule.kind(block.getId())) {
            case MachineModule.Extra.HARVEST, MachineModule.Extra.CULTIVATION -> {
                String crop = HarvestCrops.selected(world, x, y, z);
                yield crop == null ? Message.translation("circuitry.placement.harvest")
                    : Message.translation("circuitry.module.harvest").param("crop", HarvestCrops.name(crop));
            }
            case MachineModule.Extra.INVENTORY -> cycle(world, x, y, z);
            case null -> null;
            default -> MachineModule.cycle(world, x, y, z);
        };
    }

    @Nullable
    public static Message cycle(World world, int x, int y, int z) {
        var port = find(world, x, y, z, null);
        if (port == null) {
            return null;
        }
        int inputs = port.machine.inputSlots();
        int index = (port.index + 1) % (inputs + port.machine.outputSlots());
        port.mount.slot = index;
        BlockEntities.markChanged(world, x, y, z);
        return index < inputs ? Message.translation("circuitry.module.input").param("slot", index + 1)
            : Message.translation("circuitry.module.output").param("slot", index - inputs + 1);
    }

    @Nullable
    static Port find(World world, int x, int y, int z, @Nullable Direction side) {
        MachineModule mount = MachineModule.at(world, x, y, z);
        Direction toward = mount == null ? null : mount.inventorySide(world, x, y, z);
        if (toward == null || side == toward) {
            return null;
        }
        var machine = ModulePlacement.processor(world, x, y, z, toward);
        if (machine == null) {
            return null;
        }
        long base = Blocks.base(world, x + toward.dx, y + toward.dy, z + toward.dz);
        int index = mount.slot % (machine.inputSlots() + machine.outputSlots());
        return new Port(world, x, y, z, mount, toward, machine, base, index);
    }

    record Port(World world, int x, int y, int z, MachineModule mount, Direction toward,
                PoweredMachine machine, long base, int index) implements ItemPort {
        private boolean input() { return index < machine.inputSlots(); }
        private short slot() { return (short) (input() ? index : index - machine.inputSlots()); }

        String description() {
            return (input() ? "Feed input " : "Collect output ") + (slot() + 1);
        }

        /** A held endpoint must stop working as soon as its mount, target or selection changes. */
        private boolean live() {
            return MachineModule.at(world, x, y, z) == mount && mount.inventorySide(world, x, y, z) == toward
                && mount.slot % (machine.inputSlots() + machine.outputSlots()) == index
                && ModulePlacement.processor(world, x, y, z, toward) == machine;
        }

        private void changed() {
            BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        }

        @Override public boolean canInsert() { return input() && live(); }
        @Override public boolean canExtract() { return !input() && live(); }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (ItemStack.isEmpty(stack) || !canInsert()) {
                return 0;
            }
            var bin = machine.input();
            short slot = slot();
            if (!bin.canAddItemStackToSlot(slot, stack.withQuantity(1), false, true)) {
                return 0;
            }
            ItemStack there = bin.getItemStack(slot);
            int room = stack.getItem().getMaxStack() - (ItemStack.isEmpty(there) ? 0 : there.getQuantity());
            int count = Math.min(stack.getQuantity(), Math.max(0, room));
            if (simulate || count == 0) {
                return count;
            }
            var add = bin.addItemStackToSlot(slot, stack.withQuantity(count), false, true);
            if (!add.succeeded()) {
                return 0;
            }
            changed();
            return count - (ItemStack.isEmpty(add.getRemainder()) ? 0 : add.getRemainder().getQuantity());
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (max <= 0 || !canExtract()) {
                return null;
            }
            var bin = machine.output();
            short slot = slot();
            ItemStack there = bin.getItemStack(slot);
            if (ItemStack.isEmpty(there) || !filter.test(there)) {
                return null;
            }
            int count = Math.min(max, there.getQuantity());
            if (!simulate) {
                if (!bin.removeItemStackFromSlot(slot, count).succeeded()) {
                    return null;
                }
                changed();
            }
            return there.withQuantity(count);
        }
    }
}
