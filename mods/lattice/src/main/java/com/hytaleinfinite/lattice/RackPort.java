package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;

/** Physical media, distinct from the contents of a cartridge. The front of a
 * chest follows the model rotation. Recheck it even for cached automation ports. */
record RackPort(Device rack,Direction side) implements ItemPort {
    static boolean front(Device chest,Direction side) {
        if (side==null || chest.grid==null) return false;
        var rot=Blocks.rotation(chest.grid.world,BlockPos.x(chest.pos),BlockPos.y(chest.pos),BlockPos.z(chest.pos));
        return Direction.of(Blocks.rotate(rot,0,0,1))==side;
    }

    private boolean current() {
        return rack.attached() && (!rack.chest() || front(rack,side));
    }

    @Override public boolean canInsertAll(List<ItemStack> stacks) {
        return current() && stacks.stream().allMatch(rack::accepts)
            && ContainerPort.of(rack.cells().snapshot()).canInsertAll(stacks);
    }

    @Override public int insert(ItemStack stack,boolean simulate) {
        if (!current() || !rack.accepts(stack)) return 0;
        var slots=rack.cells();
        if (!slots.acquire()) return 0;
        int moved;
        try { moved=ContainerPort.of(slots).insert(stack,simulate); }
        finally { slots.release(); }
        if (!simulate && moved>0) rack.changed();
        return moved;
    }

    @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
        if (max<=0 || !current()) return null;
        var slots=rack.cells();
        for (short i=0;i<slots.getCapacity();i++) {
            var stack=slots.read(i);
            if (ItemStack.isEmpty(stack) || !filter.test(stack) || !current()) continue;
            if (!slots.acquire()) return null;
            try {
                // A peer can replace an entire cell image, including its contents,
                // between the caller's filter and the removal.
                if (stack!=slots.read(i)) return null;
                int n=Math.min(max,stack.getQuantity());
                if (simulate) return stack.withQuantity(n);
                if (!slots.removeItemStackFromSlot(i,n).succeeded()) return null;
            } finally { slots.release(); }
            rack.changed();
            return stack.withQuantity(Math.min(max,stack.getQuantity()));
        }
        return null;
    }

    // The physical input of a single-cell chest holds the part of a
    // stack that did not fit. It is separate from the mounted stock.
    static void retry(Device chest) {
        var waiting=chest.result().getItemStack((short)0);
        if (ItemStack.isEmpty(waiting)) return;
        int moved=TerminalTransfer.deposit(Storage.cartridge(chest),new TransferPower(chest),waiting,false);
        if (moved>0) {
            chest.result().removeItemStackFromSlot((short)0,moved);
            chest.changed();
        }
    }

    record Contents(Device chest,Direction side) implements ItemPort {
        private boolean online() { return chest.attached() && chest.online() && !front(chest,side); }
        @Override public boolean canInsert() { return online(); }
        @Override public boolean canExtract() { return online() && !chest.inletOnly(); }
        @Override public boolean canInsertAll(List<ItemStack> stacks) {
            if (!online() || stacks.isEmpty() || !chest.result().isEmpty()) return false;
            if (stacks.size()==1) return ItemPort.super.canInsertAll(stacks);
            long total=0;
            for (var stack:stacks) {
                if (ItemStack.isEmpty(stack)) return false;
                total+=stack.getQuantity();
                if (total>Integer.MAX_VALUE) return false;
            }
            return new TransferPower(chest).preview((int)total,false)==total && chest.storage().canInsertAll(stacks);
        }
        @Override public int insert(ItemStack stack,boolean simulate) {
            if (!online() || !chest.result().isEmpty()) return 0;
            int moved=new TerminalTransfer(chest,null).insert(stack,simulate);
            if (moved==0 || !chest.localCell() || moved==stack.getQuantity()) return moved;
            // Only admit one ordinary stack. A bulk API offer cannot turn
            // into an oversized physical stack. Never queue a rejected key.
            int accepted=Math.min(stack.getQuantity(),stack.getItem().getMaxStack());
            if (accepted<=moved) return moved;
            if (!simulate) {
                chest.result().setItemStackForSlot((short)0,stack.withQuantity(accepted-moved),false);
                chest.changed();
            }
            return accepted;
        }
        @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
            return canExtract() ? chest.storage().extract(max,filter,simulate) : null;
        }
        @Override public long storageBase(long base) { return online() && !chest.localCell() ? chest.grid.id() : base; }
    }
}
