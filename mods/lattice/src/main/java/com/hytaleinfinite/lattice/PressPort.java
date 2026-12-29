package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;

/** Sided ports rotate with the model. A pipe may retain its handle when the
 * machine turns, so read the current axis on each transfer. */
record PressPort(Device machine,Direction side) implements ItemPort {
    private boolean ready() { return machine.mode==0 || side==null || machine.grid!=null; }
    @Override public boolean canInsert() { return ready() && machine.stroke==0; }
    @Override public boolean canExtract() {
        if (!ready()) return false;
        int selected=slot();
        return machine.stroke==0 || selected!=0 && selected!=2;
    }

    // In sided mode the two end ports have separate contents and capacity.
    // All lateral ports still lead to one shared input and product tray.
    record End(long position,int index) {
        End opposite() { return new End(position,2-index); }
        boolean compatible(ItemStack a,ItemStack b) {
            String x=a.getItemId(),y=b.getItemId();
            if (Engraving.PLATE.equals(x)) return Engraving.PLATE.equals(y);
            return x.endsWith("_Print") && y.endsWith("_Print")
                && "Lattice_Silicon_Print".equals(x)!="Lattice_Silicon_Print".equals(y);
        }
    }
    @Override public Object storageKey(long base) {
        int index=slot();
        return index==0 || index==2 ? new End(base,index) : base;
    }

    int slot() {
        if (machine.mode==0 || side==null || machine.grid==null) return -1;
        var top=machine.topFace();
        return side==top ? 0 : side==top.opposite() ? 2 : 1;
    }

    // A normal recipe has one workpiece and zero, one or two dies or
    // prints. Either end can hold either tool, but each requirement can
    // occupy only one slot. Test against the projected bays for batch probes.
    static boolean fits(ItemContainer bays,int index,ItemStack candidate) {
        if (ItemStack.isEmpty(candidate)) return false;
        String[] ids=new String[3];
        for (short i=0;i<3;i++) {
            var stack=i==index ? candidate : bays.getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            ids[i]=stack.getItemId();
            if (Engraving.PLATE.equals(ids[i]) && stack.getFromMetadataOrNull(Engraving.LETTERS)==null) return false;
        }
        if (Engraving.PLATE.equals(ids[0]) || Engraving.PLATE.equals(ids[2]))
            return (ids[0]==null || Engraving.PLATE.equals(ids[0])) && (ids[2]==null || Engraving.PLATE.equals(ids[2]))
                && !Engraving.PLATE.equals(ids[1]);
        for (var recipe:MachineRecipes.of("Lattice_Inscriber")) {
            String top=null,center=null,bottom=null;
            for (var q:MachineRecipes.ingredients(recipe)) {
                var id=q.getItemId();
                if (Processing.press(id) || id!=null && id.endsWith("_Print")) {
                    if (top==null) top=id;
                    else bottom=id;
                } else center=id;
            }
            if (ids[1]!=null && !ids[1].equals(center)) continue;
            if (matches(ids[0],top) && matches(ids[2],bottom) || matches(ids[0],bottom) && matches(ids[2],top)) return true;
        }
        return false;
    }

    private static boolean matches(String present,String ingredient) {
        return present==null || present.equals(ingredient);
    }

    static int limit(Device machine,ItemStack stack) {
        if (Processing.press(stack.getItemId()) || Engraving.PLATE.equals(stack.getItemId())) return 1;
        int max=stack.getItem().getMaxStack();
        return machine.setting==0 ? max : Math.min(machine.setting,max);
    }

    // Validate the final three slots. Testing against the untouched source
    // would reject a die moving between the two ends as a duplicate die.
    int rearrange(short from,short to,int count) {
        if (!canInsert() || from==to || from<0 || to<0 || from>=3 || to>=3 || count<1) return 0;
        var bays=machine.bays();
        var held=bays.getItemStack(from);
        if (ItemStack.isEmpty(held)) return 0;
        var other=bays.getItemStack(to);
        var after=bays.clone();
        if (!ItemStack.isEmpty(other) && !held.isStackableWith(other)) {
            if (count<held.getQuantity() || held.getQuantity()>limit(machine,held)
                    || other.getQuantity()>limit(machine,other) || !Containers.swap(after,from,after,to)
                    || !fits(after,to,held)) return 0;
            return Containers.swap(bays,from,bays,to) ? held.getQuantity() : 0;
        }
        int room=limit(machine,held)-(ItemStack.isEmpty(other) ? 0 : other.getQuantity());
        int n=Containers.move(after,from,after,to,Math.min(room,count));
        return n>0 && fits(after,to,held) ? Containers.move(bays,from,bays,to,n) : 0;
    }

    private int put(ItemContainer bays,ItemStack stack,boolean simulate) {
        if (!canInsert() || ItemStack.isEmpty(stack)) return 0;
        int selected=slot();
        int max=limit(machine,stack);
        short target=-1;
        for (short i=0;i<3;i++) {
            if (selected>=0 && selected!=i || !fits(bays,i,stack)) continue;
            var old=bays.getItemStack(i);
            if (ItemStack.isEmpty(old)) {
                if (target<0) target=i;
            } else if (old.isStackableWith(stack)) {
                target=i;
                max-=old.getQuantity();
                break;
            }
        }
        int amount=Math.min(stack.getQuantity(),max);
        if (target<0 || amount<=0 || !bays.canAddItemStackToSlot(target,stack.withQuantity(1),false,true)) return 0;
        if (simulate) return amount;
        var txn=bays.addItemStackToSlot(target,stack.withQuantity(amount),false,true);
        if (!txn.succeeded()) return 0;
        return amount-(ItemStack.isEmpty(txn.getRemainder()) ? 0 : txn.getRemainder().getQuantity());
    }

    @Override public int previewInsertFrom(ItemPort source,ItemStack offer) {
        if (!(source instanceof PressPort other) || other.machine!=machine) return insert(offer,true);
        int from=other.slot(),to=slot();
        if (from!=0 && from!=2) return insert(offer,true);
        if (from==to || !other.canExtract() || !canInsert() || ItemStack.isEmpty(offer)) return 0;
        var bays=machine.bays();
        var held=bays.getItemStack((short)from);
        if (ItemStack.isEmpty(held) || !held.isStackableWith(offer) || held.getQuantity()<offer.getQuantity()) return 0;
        // A partial move still leaves the original ingredient in the recipe.
        // Only a complete move to the opposite end frees its requirement.
        if (to!=2-from || held.getQuantity()!=offer.getQuantity()) return insert(offer,true);
        var after=bays.clone();
        if (!after.removeItemStackFromSlot((short)from,held.getQuantity()).succeeded()) return 0;
        int room=put(after,offer,true);
        return room==offer.getQuantity() ? room : insert(offer,true);
    }

    @Override public boolean canInsertAll(List<ItemStack> stacks) {
        var clone=machine.bays().clone();
        for (var stack:stacks) if (put(clone,stack,false)!=stack.getQuantity()) return false;
        return true;
    }
    @Override public int insert(ItemStack stack,boolean simulate) {
        int n=put(machine.bays(),stack,simulate);
        if (n>0 && !simulate) machine.changed();
        return n;
    }
    @Override public ItemStack extract(int max,Predicate<ItemStack> test,boolean simulate) {
        if (!canExtract()) return null;
        short index=(short)slot();
        ItemStack out;
        if (index==0 || index==2) {
            var held=machine.bays().getItemStack(index);
            if (max<=0 || ItemStack.isEmpty(held) || !test.test(held) || held!=machine.bays().getItemStack(index)) return null;
            int n=Math.min(max,held.getQuantity());
            if (!simulate && !machine.bays().removeItemStackFromSlot(index,n).succeeded()) return null;
            out=held.withQuantity(n);
        } else out=ContainerPort.of(machine.result()).extract(max,test,simulate);
        if (!simulate && !ItemStack.isEmpty(out)) machine.changed();
        return out;
    }

    static void eject(Device d) {
        if (!d.eject || ItemStack.isEmpty(d.result().getItemStack((short)0))) return;
        if (d.grid.nodes.stream().anyMatch(cpu->cpu.cpu() && cpu.usesMachine(d.pos))) return;
        var world=d.grid.world;
        int tooling=d.mode==0 ? -1 : d.topFace().axis();
        for (var face:Direction.ALL) {
            if (face.axis()==tooling) continue;
            long at=BlockPos.offset(d.pos,face);
            var dest=ItemLookup.find(world,BlockPos.x(at),BlockPos.y(at),BlockPos.z(at),face.opposite());
            if (dest==null || !dest.canInsert()) continue;
            if (Machines.move(world,d.pos,ContainerPort.of(d.result()),dest,100,s->true)>0) {
                d.changed();
                break;
            }
        }
    }
}
