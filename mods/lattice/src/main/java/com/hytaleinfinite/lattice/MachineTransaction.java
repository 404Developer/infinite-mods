package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;

/** Stage sided item transfers on the owning world thread. A caller may edit
 * several physical machines at once, for example both ends of a quantum link.
 * A chest's contents use the cell bank transaction and cannot be combined
 * with a physical media swap. Results belong to the caller only on commit. */
public final class MachineTransaction implements AutoCloseable {
    private final List<Port> ports=new ArrayList<>();
    private World world;
    private CellTransaction cells;
    private TransferPower inlet;
    private int inserted;
    private boolean closed;

    private void active() {
        if (closed || world!=null && !world.isInThread())
            throw new IllegalStateException("Closed transaction or wrong world thread");
    }

    public Port open(Device device,Direction side) {
        active();
        var grid=device.grid;
        if (grid==null || !grid.world.isInThread() || world!=null && grid.world!=world
            || !grid.current() || !device.attached()) throw new IllegalStateException("Detached machine or wrong world");
        boolean contents=device.chest() && !RackPort.front(device,side);
        if (cells!=null || contents && !ports.isEmpty())
            throw new IllegalStateException("Use a separate transaction for cell contents");
        if (!device.rack() && !device.inscriber() && !device.condenser() && !device.chamber())
            throw new IllegalArgumentException(device.kind());
        if ((device.condenser() || contents) && !device.online())
            throw new IllegalStateException("Offline machine");
        for (var p:ports) if (p.source==device) throw new IllegalArgumentException("Port already open");
        world=grid.world;
        var port=new Port(device,side,contents);
        ports.add(port);
        return port;
    }

    public final class Port {
        private final Device source,copy;
        private final Direction face;
        private final Grid grid;
        private final long revision;
        private final SlotEdit inputs,outputs;
        private final ItemPort delegate;
        private final int progress,stroke;
        private boolean wrote;

        private Port(Device device,Direction side,boolean contents) {
            source=device;
            face=side;
            grid=device.grid;
            revision=device.inventoryRevision;
            progress=device.progress;
            stroke=device.stroke;
            if (contents) {
                cells=device.beginCellTransaction();
                inlet=new TransferPower(device);
                copy=null;
                inputs=outputs=null;
                delegate=null;
                return;
            }
            // Read both the expected and the working image under the same
            // lock. A linked world can change a full cartridge between reads.
            var slots=device.rack() ? device.cells() : null;
            if (slots!=null && !slots.acquire()) throw new IllegalStateException("Cartridge store busy");
            try {
                inputs=new SlotEdit(device.bays());
                outputs=device.inscriber() || device.condenser() ? new SlotEdit(device.result()) : null;
                copy=device.clone();
                copy.discard=device.discard;
                delegate=device.rack() ? ContainerPort.of(copy.bays())
                    : device.condenser() ? Condenser.preview(copy) : copy.port(side);
            } finally {
                if (slots!=null) slots.release();
            }
        }

        public int insert(ItemStack stack) {
            active();
            if (!IndexEntry.known(stack) || source.rack() && copy!=null && !source.accepts(stack)) return 0;
            if (copy==null) {
                if (!source.result().isEmpty()) return 0;
                int wanted=inserted+Math.min(stack.getQuantity(),Integer.MAX_VALUE-inserted);
                int room=inlet.preview(wanted,false)-inserted;
                if (room<=0) return 0;
                int n=cells.insert(stack,room);
                inserted+=n;
                return n;
            }
            int n=delegate.insert(stack,false);
            wrote|=n>0;
            return n;
        }

        public ItemStack extract(ItemStack key,int count) {
            active();
            if (!IndexEntry.known(key) || count<=0) return null;
            count=Math.min(count,key.getItem().getMaxStack());
            if (copy==null) {
                int n=cells.extract(key,count);
                return n>0 ? key.withQuantity(n) : null;
            }
            var stack=delegate.extract(count,key::isStackableWith,false);
            wrote|=!ItemStack.isEmpty(stack);
            return stack;
        }

        /** View the pending physical bay, or count an item on the contents side. */
        public ItemStack bay(int index) {
            active();
            if (copy==null) throw new IllegalStateException("Use count on the contents side");
            return copy.bays().getItemStack((short)java.util.Objects.checkIndex(index,inputs.size()));
        }

        public long count(ItemStack key) {
            active();
            if (copy!=null) throw new IllegalStateException("Use bay on a physical port");
            return cells.count(key);
        }

        private boolean current() {
            if (grid!=source.grid || !grid.current() || !source.attached() || source.inventoryRevision!=revision
                || source.progress!=progress || source.stroke!=stroke) return false;
            if (source.chest() && RackPort.front(source,face)!=(copy!=null)) return false;
            if (copy==null) return source.online();
            return (!source.condenser() || source.online()) && inputs.unchanged() && (outputs==null || outputs.unchanged());
        }
    }

    /** Consume the transaction. Recheck every observed bay and configuration
     * before the first write. Only completed groups invalidate live routes. */
    public boolean commit() {
        active();
        var locked=new ArrayList<DriveSlots>();
        try {
            for (var p:ports) if (p.source.rack() && p.copy!=null) {
                var slots=p.source.cells();
                if (!slots.acquire()) return false;
                locked.add(slots);
            }
            for (var p:ports) if (!p.current()) return false;
            if (cells!=null) {
                if (inserted==0) return cells.commit();
                return inlet.move(inserted,false,n->n==inserted && cells.commit() ? n : 0)==inserted;
            }
            var edits=new ArrayList<SlotEdit>();
            for (var p:ports) if (p.wrote) {
                p.inputs.copyFrom(p.copy.bays());
                edits.add(p.inputs);
                if (p.outputs!=null) {
                    p.outputs.copyFrom(p.copy.result());
                    edits.add(p.outputs);
                }
            }
            if (!SlotEdit.commit(edits.toArray(SlotEdit[]::new))) return false;
            for (var p:ports) if (p.wrote && p.source.condenser()) p.source.progress=p.copy.progress;
        } finally {
            for (var slots:locked) slots.release();
            close();
        }
        for (var p:ports) if (p.wrote) p.source.changed();
        return true;
    }

    @Override public void close() {
        if (closed) return;
        active();
        if (cells!=null) cells.close();
        closed=true;
    }
}
