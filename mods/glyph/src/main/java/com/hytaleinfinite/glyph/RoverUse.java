package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.*;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.interaction.MachineUse.Cost;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.*;
import java.util.UUID;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.result;

/** Selected-slot payments and returns for physical actions. Plan both before changing a cell. */
final class RoverUse {
    private RoverUse() {}

    static SimpleItemContainer plan(GlyphNode node,Cost cost,int count,ItemStack change) {
        var trial=node.inventory().clone();
        short slot=(short)node.selected;
        if (cost==Cost.CONSUME && !trial.removeItemStackFromSlot(slot,count).succeeded()) return null;
        if (cost==Cost.WEAR) {
            var tool=trial.getItemStack(slot);
            if (ItemStack.isEmpty(tool) || tool.getQuantity()!=1 || tool.isBroken() || tool.getMaxDurability()<=0) return null;
            trial.setItemStackForSlot(slot,tool.withDurability(Math.max(0,tool.getDurability()-1)),false);
        }
        if (!ItemStack.isEmpty(change) && (!change.isValid() ||
                RoverDrops.insert(trial,slot,change,false)!=change.getQuantity())) return null;
        return trial;
    }

    static void commit(World w,GlyphNode node,SimpleItemContainer trial) {
        var bag=node.inventory();
        for (short i=0;i<bag.getCapacity();i++) {
            var item=trial.getItemStack(i);
            if (!java.util.Objects.equals(bag.getItemStack(i),item)) bag.setItemStackForSlot(i,item,false);
        }
        node.changed(w);
    }

    static boolean burn(World w,GlyphNode rover,int n) {
        var trial=plan(rover,Cost.CONSUME,n,new ItemStack(FluidContainers.EMPTY,n));
        if (trial==null) return false;
        commit(w,rover,trial);
        return true;
    }

    private static boolean bucket(ItemStack held) {
        if (ItemStack.isEmpty(held)) return false;
        String id=held.getItemId();
        return id.equals(LiquidMeasure.BUCKET) || id.equals(LiquidMeasure.WOODEN_BUCKET) ||
            id.equals(LiquidMeasure.WATER) || id.equals(LiquidMeasure.WATER.replace(LiquidMeasure.BUCKET,LiquidMeasure.WOODEN_BUCKET)) ||
            FluidContainers.empty(held) || !FluidContainers.fluid(held).isEmpty();
    }

    private static boolean available(World w,long p) {
        return !BlockMotion.partOfLoad(w,p) && !BlockMotion.occupied(w,p)
            && !KineticPlacement.isInWheel(w,new Vector3i(x(p),y(p),z(p)));
    }

    /** Honour sided tank access and reserve space for the returned bottle, bucket or canister. */
    private static String[] vessel(World w,Machine m,long p,Direction face,BlockType block,ItemStack held) {
        if (ItemStack.isEmpty(held) || Blocks.isClear(block)) return null;
        boolean take=LiquidMeasure.empty(held);
        var measure=take?null:LiquidMeasure.drain(held);
        if (!take && measure==null) return null;
        int x=x(p), y=y(p), z=z(p);
        long base=Blocks.base(w,x,y,z);
        if (p!=base && !m.accessible(w,base,face)) return result(false,"Protected");
        var port=FluidLookup.find(w,x,y,z,face.opposite());
        if (port==null) return null;
        if (take) measure=LiquidMeasure.fill(held,port.fluid());
        if (measure==null) return result(false,"Cannot fill container");
        String id=measure.liquid();
        int amount=measure.amount();
        String operation=(take?"glyph.fill/":"glyph.drain/")+id;
        if (!m.allows(w,p,face,Kind.USE,held,operation) ||
                p!=base && !m.allows(w,base,face,Kind.USE,held,operation)) return result(false,"Protected");
        if (Blocks.type(w,x,y,z)!=block || Blocks.base(w,x,y,z)!=base || !available(w,p) ||
                !held.equals(m.node.inventory().getItemStack((short)m.node.selected))) return result(false,"Action changed");
        var trial=plan(m.node,Cost.CONSUME,1,measure.result());
        if (trial==null) return result(false,"No space for container");
        if ((take?port.extract(id,amount,true):port.insert(id,amount,true))!=amount)
            return result(false,take?"Not enough liquid":"Cannot pour here");
        if ((take?port.extract(id,amount,false):port.insert(id,amount,false))!=amount)
            return result(false,"Liquid changed");
        commit(w,m.node,trial);
        return result(true);
    }

    /** A source costs one complete measure. Leave flowing liquid, partial measures and solid blocks alone. */
    private static String[] liquid(World w,Machine m,long p,Direction face,BlockType block,ItemStack held) {
        int x=x(p),y=y(p),z=z(p);
        boolean take=LiquidMeasure.empty(held);
        var current=Fluids.fluid(w,x,y,z);
        var rules=w.getGameplayConfig().getWorldConfig();
        if (!WorldLiquids.permeable(block) || (take ?
                !rules.isBlockGatheringAllowed() || !WorldLiquids.source(current) :
                !rules.isBlockPlacementAllowed() || current!=null))
            return result(false,take?"No liquid source":"Cannot pour here");
        var measure=take?LiquidMeasure.fill(held,WorldLiquids.liquid(current)):LiquidMeasure.drain(held);
        if (measure==null || measure.amount()!=FluidContainers.VOLUME || !take && !WorldLiquids.hasSource(measure.liquid()))
            return result(false,"Unsupported liquid");
        String source=take?null:WorldLiquids.sourceId(measure.liquid());
        if (!m.allows(w,p,face,Kind.USE,held,measure.liquid()) ||
            !m.allows(w,p,face,take?Kind.BREAK:Kind.PLACE,held,measure.liquid())) return result(false,"Protected");
        if (!held.equals(m.node.inventory().getItemStack((short)m.node.selected)) || !available(w,p) ||
            block!=Blocks.type(w,x,y,z) || current!=Fluids.fluid(w,x,y,z) || !Fluids.writeReady(w,x,y,z,source))
            return result(false,"Liquid transfer blocked");
        var trial=plan(m.node,Cost.CONSUME,1,measure.result());
        if (trial==null) return result(false,"No space for container");
        if (!Fluids.set(w,x,y,z,source,take?0:1)) return result(false,"Liquid changed");
        commit(w,m.node,trial);
        return result(true);
    }

    /** Circuitry lets a hand add feed or collect a dose from any adjacent face.
     * Use its port to check the actual ingredient, stage, yield and ripening time. */
    private static String[] compost(World w,Machine m,long p,Direction face,BlockType block,ItemStack held) {
        if (!"Circuitry_Compost_Bin".equals(Blocks.withoutState(block).getId())) return null;
        boolean take=ItemStack.isEmpty(held);
        int x=x(p), y=y(p), z=z(p);
        if (!m.allows(w,p,face,Kind.USE,held,take?"glyph.compost/collect":"glyph.compost/feed"))
            return result(false,"Protected");
        if (!available(w,p) || block!=Blocks.type(w,x,y,z) ||
            !java.util.Objects.equals(held,m.node.inventory().getItemStack((short)m.node.selected)))
            return result(false,"Action changed");
        var port=ItemLookup.find(w,x,y,z,null);
        if (port==null) return result(false,"Cannot place item here");
        if (take) {
            var dose=port.extract(1,s->true,true);
            if (ItemStack.isEmpty(dose)) return result(false,"No fertilizer ready");
            var trial=plan(m.node,Cost.KEEP,0,dose);
            if (trial==null) return result(false,"No space for items");
            if (ItemStack.isEmpty(port.extract(1,dose::equals,false))) return result(false,"Action changed");
            commit(w,m.node,trial);
        } else {
            var item=held.withQuantity(1);
            if (port.insert(item,true)!=1) return result(false,"Cannot place item here");
            var trial=plan(m.node,Cost.CONSUME,1,null);
            if (trial==null || port.insert(item,false)!=1) return result(false,"Action changed");
            commit(w,m.node,trial);
        }
        return result(true);
    }

    /** Only explicit automation handlers can perform an interaction on a player's behalf. */
    static String[] place(World w,Machine m,long p,Direction face,BlockType block,ItemStack held) {
        if (RoverBoat.accepts(held)) return RoverBoat.launch(w,m,p,face,held);
        var coat=RoverCoat.use(w,m,p,face,block,held);
        if (coat!=null) return coat;
        var tank=vessel(w,m,p,face,block,held);
        if (tank!=null) return tank;
        if (Blocks.isClear(block)) {
            var livestock=RoverLivestock.use(w,m,p,face,held);
            if (livestock!=null) return livestock;
        }
        if (bucket(held)) return liquid(w,m,p,face,block,held);
        if (Containers.holdsItems(held)) return null;
        int x=x(p),y=y(p),z=z(p);
        var match=MachineUse.find(w,x,y,z,face,block,held);
        if (match==null) return compost(w,m,p,face,block,held);
        if (!m.allows(w,p,face,Kind.USE,held,match.key())) return result(false,"Protected");
        if (!available(w,p) || block!=Blocks.type(w,x,y,z) ||
            !java.util.Objects.equals(held,m.node.inventory().getItemStack((short)m.node.selected)) ||
            !match.equals(MachineUse.find(w,x,y,z,face,block,held))) return result(false,"Action changed");
        var trial=plan(m.node,match.offer().cost(),1,match.offer().result());
        if (trial==null) return result(false,"No room for result");
        UUID builder=m.node.operator.isBlank()?null:UUID.fromString(m.node.operator);
        if (!match.use(w,x,y,z,face,block,builder)) return result(false,"Cannot use item here");
        commit(w,m.node,trial);
        return result(true);
    }
}
