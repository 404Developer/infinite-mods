package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** Native chests and Glyph trays expose real slots. A port-only machine exposes its next output. */
final class Inventory {
    private Inventory() {}

    // Pass-through ports may share one tray, while the ends of a sided
    // Inscriber have separate trays at one position. Older API builds only
    // expose the position of the backing inventory.
    private static final boolean HAS_STORAGE_KEY=GlyphPlugin.hasMethod(ItemPort.class,"storageKey",long.class);
    private static final boolean HAS_MOVE_PREVIEW=GlyphPlugin.hasMethod(ItemPort.class,"previewInsertFrom",ItemPort.class,ItemStack.class);
    private static Object storageKey(Devices.Port port) {
        return HAS_STORAGE_KEY ? port.items().storageKey(port.pos()) : port.items().storageBase(port.pos());
    }
    private static ItemContainer slots(World world,Devices.Port port) {
        if (port.items() instanceof FieldCase bag) return bag.slots();
        if (port.glyph()!=null) return port.glyph().slots()>0?port.glyph().inventory():null;
        // Other machines expose sided item ports. Their moving-block snapshot can include private slots.
        long p=Blocks.base(world,x(port.pos()),y(port.pos()),z(port.pos()));
        var bench=BlockEntities.get(com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock.getComponentType(),
            world,x(p),y(p),z(p));
        if (bench!=null) return bench.getItemContainer();
        var chest=BlockEntities.get(ItemContainerBlock.getComponentType(),world,x(p),y(p),z(p));
        if (chest==null || chest.getDroplist()!=null && !chest.getDroplist().isBlank()) return null;
        return chest.getItemContainer();
    }

    static int fuel(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return 0;
        if (stack.getItemId().equals(FluidContainers.LAVA)) return 1000;
        if (Containers.holdsItems(stack)) return 0;
        if (stack.getItemId().equals("Ingredient_Charcoal")) return 80;
        var item=stack.getItem();
        if (item==null || item.getResourceTypes()==null || !(item.getFuelQuality()>0)) return 0;
        for (var type:item.getResourceTypes()) if ("Fuel".equals(type.id))
            return Math.clamp(Math.round(item.getFuelQuality()*80.0/6),1,100000);
        return 0;
    }

    static String[] summary(ItemStack item) {
        if (ItemStack.isEmpty(item)) return result("");
        return result(item.getItemId(),item.getQuantity(),"",ItemVariant.of(item));
    }

    static String[] detail(ItemStack item) {
        if (ItemStack.isEmpty(item)) return result("");
        var kind=item.getItem();
        return result(item.getItemId(),item.getQuantity(),kind.getMaxStack(),ItemVariant.of(item),
            item.getDurability(),item.getMaxDurability(),fuel(item),Inspection.itemTags(item),Details.item(item));
    }

    private static short slot(String[] q,int i,ItemContainer container,String label) {
        int size=container==null?1:container.getCapacity();
        int number=integer(q,i,0,Integer.MIN_VALUE,Integer.MAX_VALUE);
        if (number<1 || number>size) throw new IllegalArgumentException(label+" out of range (between 1 and "+size+")");
        return (short)(number-1);
    }

    private static void changed(World w,Devices.Port port) {
        if (port.items() instanceof FieldCase bag) bag.save();
        long p=Blocks.base(w,x(port.pos()),y(port.pos()),z(port.pos()));
        BlockEntities.markChanged(w,x(p),y(p),z(p));
    }

    static String[] call(World w,Machine machine,Devices.Port port,String[] q) {
        if (q[2].equals("pushItems") || q[2].equals("pullItems")) {
            boolean push=q[2].equals("pushItems");
            boolean local=port.items() instanceof FieldCase && q[3].equals("@cargo");
            var node=machine.node;
            var other=local?new Devices.Port(node.pos,"inventory",node,RoverDrops.receiver(node),null,null,""):
                    Devices.find(w,machine).get(q[3]);
            if (other==null || other.items()==null) throw new IllegalArgumentException(
                (push?"Target":"Source")+" '"+q[3]+"' "+(other==null?"does not exist":"is not an inventory"));
            var src=push?port:other;
            var dst=push?other:port;
            boolean sameCase=src.items() instanceof FieldCase a && dst.items() instanceof FieldCase b && a.same(b);
            if (sameCase) dst=src;
            ItemContainer from=slots(w,src), to=slots(w,dst);
            short slot=local && !push && arg(q,4).isEmpty()?(short)node.selected:slot(q,4,from,"From slot");
            short dest=arg(q,6).isEmpty()?-1:slot(q,6,to,"To slot");
            int limit=integer(q,5,Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MAX_VALUE);
            if (limit<=0) return result(0);
            boolean same=sameCase || !(src.items() instanceof FieldCase || dst.items() instanceof FieldCase)
                    && storageKey(src).equals(storageKey(dst));
            if (same && (from==null || from!=to || dest==slot)) return result(0);
            int n;
            if (from!=null) {
                if (dst.items() instanceof FieldCase && !FieldCase.accepts(from.getItemStack(slot))) return result(0);
                if (dest>=0 && dst.glyph()!=null && !dst.glyph().accepts(dest,from.getItemStack(slot))) return result(0);
                if (same && dest<0) n=redistribute(from,slot,dst,limit);
                else if (dest>=0 && to!=null) n=Containers.move(from,slot,to,dest,limit);
                else n=Containers.move(from,slot,dst.items(),limit);
            } else {
                var output=src.items().outputsOnly();
                var sample=output.extract(limit,s->true,true);
                if (ItemStack.isEmpty(sample)) return result(0);
                if (dst.items() instanceof FieldCase && !FieldCase.accepts(sample)) return result(0);
                if (dest>=0 && dst.glyph()!=null && !dst.glyph().accepts(dest,sample)) return result(0);
                int room=to!=null && dest>=0 ? insert(to,dest,sample,sample.getQuantity(),true)
                    : HAS_MOVE_PREVIEW ? dst.items().previewInsertFrom(output,sample) : dst.items().insert(sample,true);
                if (room<=0) return result(0);
                var taken=output.extract(room,sample::isStackableWith,false);
                if (ItemStack.isEmpty(taken)) return result(0);
                if (to!=null && dest>=0) n=insert(to,dest,taken,taken.getQuantity(),false);
                else n=dst.items().insert(taken,false);
                if (n<taken.getQuantity()) {
                    int rest=taken.getQuantity()-n;
                    rest-=src.items().insert(taken.withQuantity(rest),false);
                    if (rest>0) DroppedItems.drop(w,x(src.pos())+.5,y(src.pos())+1,z(src.pos())+.5,taken.withQuantity(rest));
                }
            }
            if (n>0) { changed(w,src); changed(w,dst); }
            return result(n);
        }
        ItemContainer container=slots(w,port);
        int count=container==null?1:container.getCapacity();
        if (q[2].equals("size")) return result(count);
        int selected=q[2].equals("list")?-1:slot(q,3,container,"Slot")+1;
        var entries=new StringBuilder();
        for (short i=0;i<count;i++) {
            if (!q[2].equals("list") && i+1!=selected) continue;
            ItemStack item=container==null?port.items().outputsOnly().extract(Integer.MAX_VALUE,s->true,true):container.getItemStack(i);
            if (q[2].equals("getItemLimit")) {
                var node=port.glyph();
                if (node!=null && (node.dock() || node.picture() || node.press() && i>=GlyphNode.PRESS_OUTPUT)) return result(1);
                return result(ItemStack.isEmpty(item)?100:item.getItem().getMaxStack());
            }
            if (q[2].equals("getItemDetail")) return detail(item);
            if (!ItemStack.isEmpty(item)) {
                entries.append(i+1).append('\t').append(item.getItemId()).append('\t').append(item.getQuantity())
                    .append('\t').append(item.getItem().getMaxStack()).append('\t').append(ItemVariant.of(item)).append('\n');
                if (entries.length()>Wire.BYTES/4) throw new IllegalArgumentException("Inventory list too large");
            }
        }
        return result(entries);
    }

    /** With no specified destination the original slot must never absorb its own transfer. */
    private static int redistribute(ItemContainer tray,short source,Devices.Port target,int limit) {
        var stack=tray.getItemStack(source);
        if (ItemStack.isEmpty(stack)) return 0;
        int requested=Math.min(limit,stack.getQuantity());
        int moved=0;
        for (short slot=0;slot<tray.getCapacity() && moved<requested;slot++) {
            if (slot==source || target.glyph()!=null && !target.glyph().accepts(slot,stack)) continue;
            var held=tray.getItemStack(slot);
            if (!ItemStack.isEmpty(held) && !held.isStackableWith(stack)) continue;
            moved+=Containers.move(tray,source,tray,slot,requested-moved);
        }
        return moved;
    }

    /** Match the engine's partial-stack transaction, including slot filters and any remainder. */
    static int insert(ItemContainer c,short slot,ItemStack stack,int limit,boolean simulate) {
        if (limit<=0 || ItemStack.isEmpty(stack)) return 0;
        var held=c.getItemStack(slot);
        if (!ItemStack.isEmpty(held) && !held.isStackableWith(stack)) return 0;
        if (!c.canAddItemStackToSlot(slot,stack.withQuantity(1),false,true)) return 0;
        int free=stack.getItem().getMaxStack()-(ItemStack.isEmpty(held)?0:held.getQuantity());
        int amount=Math.min(Math.min(limit,stack.getQuantity()),Math.max(0,free));
        if (simulate || amount==0) return amount;
        var added=c.addItemStackToSlot(slot,stack.withQuantity(amount),false,true);
        if (!added.succeeded()) return 0;
        var rest=added.getRemainder();
        return amount-(ItemStack.isEmpty(rest)?0:rest.getQuantity());
    }

    static String[] tanks(Devices.Port port) {
        // Retain physical indices even when an earlier tank is empty.
        var values=new ArrayList<String>();
        int slot=0;
        for (var tank:port.fluids()) {
            slot++;
            if (tank.amount()<=0 || tank.fluid().isEmpty()) continue;
            values.add(Integer.toString(slot));
            values.add(tank.fluid());
            values.add(Integer.toString(tank.amount()));
            values.add(Integer.toString(tank.capacity()));
        }
        return strings(values);
    }

    static String[] liquid(World world,Devices.Port port,Devices.Port other,String[] q) {
        boolean push=q[2].equals("pushFluid");
        if (other==null || other.fluids().isEmpty())
            throw new IllegalArgumentException("Target '"+q[3]+"' "+(other==null?"does not exist":"is not a tank"));
        int limit=integer(q,4,Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MAX_VALUE);
        if (limit<=0) throw new IllegalArgumentException("Limit must be > 0");
        var from=(push?port:other).fluids();
        var to=(push?other:port).fluids();
        var filter=arg(q,5);
        // Add-ons can store a liquid without defining a portable bucket for it.
        if (!filter.isEmpty() && from.stream().noneMatch(t->filter.equals(t.fluid())) && !FluidContainers.supported(filter))
            throw new IllegalArgumentException("Unknown fluid '"+clipped(filter,128)+"'");
        // Two sockets can expose different faces of one multi-block controller.
        long a=port.pos(),b=other.pos();
        if (a==b || Blocks.base(world,x(a),y(a),z(a))==Blocks.base(world,x(b),y(b),z(b))) return result(0);
        int moved=0;
        String chosen=filter;
        for (var src:from) {
            if (!src.canExtract()) continue;
            String id=chosen.isEmpty()?src.fluid():chosen;
            if (id.isEmpty()) continue;
            // Prefer topping off a matching tank before occupying an empty feed.
            for (int pass=0;pass<2;pass++) for (var dst:to) {
                boolean empty=dst.amount()==0;
                if (pass==0?empty:!empty) continue;
                int sent=moveLiquid(src,dst,id,limit-moved);
                if (sent<=0) continue;
                chosen=id;
                moved+=sent;
                if (moved==limit) return result(moved);
            }
        }
        return result(moved);
    }

    // A powered Interface can supply a named liquid other than its first output.
    // Hold the same ID through every probe and transfer, even as the output changes.
    private static int moveLiquid(FluidPort src,FluidPort dst,String id,int limit) {
        if (!dst.canInsert() || FluidLookup.identity(src)==FluidLookup.identity(dst)) return 0;
        int offered=src.extract(id,limit,true);
        if (offered<=0) return 0;
        int room=dst.insert(id,offered,true);
        if (room<=0) return 0;
        int taken=src.extract(id,room,false);
        if (taken<=0) return 0;
        int sent=dst.insert(id,taken,false);
        if (sent<taken) src.insert(id,taken-sent,false);
        return sent;
    }
}
