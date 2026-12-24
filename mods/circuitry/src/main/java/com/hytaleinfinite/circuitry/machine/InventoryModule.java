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
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A selectable pipe endpoint. The original machine owns all contents and saving across chunk seams. */
public final class InventoryModule {
    public static final String ID = "Circuitry_Inventory_Module";
    private InventoryModule() {}

    static void setup() {
        ItemLookup.registerProvider(InventoryModule::find);
        WrenchInteraction.register((world, buffer, player, block) -> {
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref == null) {
                return false;
            }
            var fitting = MachineModule.at(world, block.x, block.y, block.z);
            var asset = Blocks.withoutState(Blocks.type(world, block.x, block.y, block.z));
            if (fitting != null && asset != null && (ID.equals(asset.getId()) || "Circuitry_Control_Module".equals(asset.getId()))
                    && fitting.slots(world, block.x, block.y, block.z, ID.equals(asset.getId()), ref.getUuid()) == null) return false;
            if (fitting != null && !fitting.canAdjustPump(ref.getUuid())) return false;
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
        var mount = MachineModule.at(world, x, y, z);
        var host = mount == null ? null : mount.slots(world, x, y, z, true, null);
        if (host == null || host.size() == 0) return null;
        // A smaller replacement host may lack the saved slot. Only an explicit edit may remap it.
        int inputs = host.inputs();
        int index = host.valid(mount.slot) ? (mount.slot + 1) % host.size() : 0;
        if (!mount.route(world, x, y, z, index, mount.exchange() && host.exchangeable())) return null;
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
        var host = mount.slots(world, x, y, z, true, null);
        if (host == null || !host.valid(mount.slot)) return null;
        return new Port(world, x, y, z, mount, toward, host, mount.slot, mount.revision(), host.restricted(mount.slot));
    }

    record Port(World world, int x, int y, int z, MachineModule mount, Direction toward,
                MachineSlots host, int index, long revision, @Nullable ItemPort restricted) implements ItemPort {
        private boolean input() { return host.input(index); }
        private short slot() { return host.slot(index); }
        private boolean exchange() { return mount.exchange() && host.exchangeable(); }

        String description() {
            if (host.drone()) return (input() ? "Queued cargo " : "Received cargo ") + (slot() + 1);
            return (exchange() ? "Exchange " : input() ? "Feed " : "Collect ")
                + (input() ? "input " : "output ") + (slot() + 1);
        }

        @Override public long storageBase(long adjacentBase) { return host.base(); }

        private boolean live() {
            return mount.revision() == revision && mount.slot == index && mount.inventorySide(world, x, y, z) == toward
                && host.equals(mount.slots(world, x, y, z, true, null));
        }

        private void changed() {
            long base = host.base();
            BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        }

        @Override public boolean canInsert() {
            return (restricted == null ? input() || exchange() : restricted.canInsert()) && live();
        }

        @Override public boolean canExtract() {
            return (restricted == null ? !input() || exchange() : restricted.canExtract()) && live();
        }

        @Override @Nonnull
        public ItemPort outputsOnly() {
            // A battery can release finished tools while holding on to a crystal or a partial charge.
            if (restricted == null) return this;
            var products = restricted.outputsOnly();
            return products == restricted ? this : new Port(world, x, y, z, mount, toward, host, index, revision, products);
        }

        @Override
        public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
            if (restricted != null) return canInsert() && restricted.canInsertAll(stacks);
            if (stacks.size() < 2) return ItemPort.super.canInsertAll(stacks);
            var first = stacks.getFirst();
            int total = 0;
            for (var stack : stacks) {
                if (ItemStack.isEmpty(stack) || !stack.isValid() || !first.isStackableWith(stack)
                        || stack.getQuantity() > first.getItem().getMaxStack() - total) return false;
                total += stack.getQuantity();
            }
            // Preview the combined stack once. Every piece competes for the same selected slot.
            return insert(first.withQuantity(total), true) == total;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (ItemStack.isEmpty(stack) || !stack.isValid() || !canInsert()) return 0;
            if (restricted != null) {
                int count = restricted.insert(stack, simulate);
                if (!simulate && count > 0) changed();
                return count;
            }
            var bin = host.tray(index);
            short slot = slot();
            if (!bin.canAddItemStackToSlot(slot, stack.withQuantity(1), false, true)) return 0;
            ItemStack there = bin.getItemStack(slot);
            int room = stack.getItem().getMaxStack() - (ItemStack.isEmpty(there) ? 0 : there.getQuantity());
            int count = Math.min(stack.getQuantity(), Math.max(0, room));
            if (simulate || count == 0) return count;
            var add = bin.addItemStackToSlot(slot, stack.withQuantity(count), false, true);
            if (!add.succeeded()) return 0;
            changed();
            return count - (ItemStack.isEmpty(add.getRemainder()) ? 0 : add.getRemainder().getQuantity());
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (max <= 0 || !canExtract()) return null;
            // A predicate can re-enter automation, change a selection or even replace a block.
            if (restricted != null) {
                var result = restricted.extract(max, held -> filter.test(held) && canExtract()
                    && held.equals(host.sample(index)), simulate);
                if (!simulate && !ItemStack.isEmpty(result)) changed();
                return result;
            }
            ItemStack there = host.sample(index);
            if (ItemStack.isEmpty(there) || !filter.test(there) || !canExtract() || !there.equals(host.sample(index))) {
                return null;
            }
            int count = Math.min(max, there.getQuantity());
            if (!simulate) {
                if (!host.tray(index).removeItemStackFromSlot(slot(), count).succeeded()) return null;
                changed();
            }
            return there.withQuantity(count);
        }
    }
}
