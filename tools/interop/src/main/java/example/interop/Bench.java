package example.interop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** A rotating, single-coupling device. Inserting a stopper in the opposite face shuts all three services. */
public final class Bench implements Component<ChunkStore>, ItemPorts, FluidPorts {
    static final BuilderCodec<Bench> CODEC = BuilderCodec.builder(Bench.class,Bench::new)
        .append(new KeyedCodec<>("Items",SimpleItemContainer.CODEC),(p,v)->p.cargo=v,p->p.cargo).add()
        .append(new KeyedCodec<>("Stopper",SimpleItemContainer.CODEC),(p,v)->p.stopper=v,p->p.stopper).add()
        .append(new KeyedCodec<>("Liquid",FluidStore.CODEC),(p,v)->p.liquid=v,p->p.liquid).add()
        .append(new KeyedCodec<>("Charge",Codec.LONG),(p,v)->p.charge=v,p->p.charge).add()
        .build();
    private SimpleItemContainer cargo = new SimpleItemContainer((short)4);
    private SimpleItemContainer stopper = new SimpleItemContainer((short)1);
    private FluidStore liquid = new FluidStore(1250);
    private long charge;

    boolean open() { return stopper.isEmpty(); }

    private static Direction local(World w, int x, int y, int z, Direction face) {
        return face==null ? null : face.toLocal(Blocks.rotation(w,x,y,z));
    }

    @Override public ItemPort port(Direction face) { return null; }
    @Override public ItemPort port(World w, int x, int y, int z, Direction face) {
        Direction side = local(w,x,y,z,face);
        if (side!=Direction.DOWN && (side!=Direction.UP || !open())) return null;
        boolean control = side==Direction.DOWN;
        var target = ContainerPort.of(control ? stopper : cargo);
        return new ItemPort() {
            private boolean enabled() { return (control || open()) && local(w,x,y,z,face)==side; }
            @Override public boolean canInsert() { return enabled(); }
            @Override public boolean canExtract() { return enabled(); }
            @Override public int insert(ItemStack item, boolean simulate) {
                return enabled() && (!control || item.getItemId().equals("Trial_Stopper"))
                    ? target.insert(item,simulate) : 0;
            }
            @Override public ItemStack extract(int max, Predicate<ItemStack> match, boolean simulate) {
                return enabled() ? target.extract(max,match,simulate) : null;
            }
        };
    }

    @Override public boolean localFluidFaces() { return true; }
    @Override public FluidPort fluidPort(Direction local) {
        return local==Direction.UP && open() ? FluidStore.gated(liquid,this::open) : null;
    }

    EnergyStorage power(World w, int x, int y, int z, Direction face, BooleanSupplier current) {
        if (local(w,x,y,z,face)!=Direction.UP || !open()) return null;
        return new EnergyStorage() {
            private boolean enabled() { return current.getAsBoolean() && open() && local(w,x,y,z,face)==Direction.UP; }
            @Override public boolean canInsert() { return enabled(); }
            @Override public boolean canExtract() { return enabled(); }
            @Override public long getCapacity() { return enabled() ? 1400 : 0; }
            @Override public long getAmount() { return enabled() ? charge : 0; }
            @Override public long insert(long amount,boolean simulate) {
                return enabled() ? change(Math.clamp(amount,0L,1400-charge),simulate) : 0;
            }
            @Override public long extract(long amount,boolean simulate) {
                return enabled() ? -change(-Math.clamp(amount,0L,charge),simulate) : 0;
            }
            private long change(long n,boolean simulate) {
                if (!simulate && n!=0) {
                    charge += n;
                    BlockEntities.markChanged(w,x,y,z);
                }
                return n;
            }
        };
    }

    @Override public Bench clone() {
        var copy = new Bench();
        Containers.copy(cargo,copy.cargo);
        Containers.copy(stopper,copy.stopper);
        copy.liquid = liquid.copy();
        copy.charge = charge;
        return copy;
    }
}
