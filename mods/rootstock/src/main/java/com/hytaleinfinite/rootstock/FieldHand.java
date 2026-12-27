package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.item.DispensedItems.Result;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.interaction.MachineUse.Cost;
import com.hytaleinfinite.api.interaction.MachineUse.Offer;
import com.hytaleinfinite.api.interaction.MachineUse.Site;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.TreeGrowth;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3d;

/** Stationary and travelling hands use the same growth rules as players. The hand owns payment. */
final class FieldHand implements MachineUse.Handler {
    static Runnable register() {
        var items=new HashSet<>(Set.of("Rootstock_Mystical_Fertilizer","Rootstock_Fertilized_Essence","Rootstock_Watering_Can"));
        for(String tier:Catalog.TIERS) items.add("Rootstock_"+tier+"_Watering_Can");
        var hand=new FieldHand();
        var machine=MachineUse.register("rootstock:growing",MachineUse.Trigger.ITEM,items,hand);
        var use=DispensedItems.registerUse((w,pos,face,inventory,slot,stack)->items.contains(stack.getItemId())?
            hand.dispense(w,pos,face,inventory,slot,stack):Result.PASS);
        var drop=DispensedItems.register((w,pos,face,inventory,slot,stack)->switch(stack.getItemId()) {
            case "Rootstock_Fertilized_Essence","Rootstock_Mystical_Fertilizer" -> hand.dispense(w,pos,face,inventory,slot,stack);
            default -> Result.PASS;
        });
        return ()->{ machine.run(); use.run(); drop.run(); };
    }

    // A dispenser owns its supply slot. Reserve one unit after checking the target, and
    // restore that same unit on a failed commit (for example a sapling that became blocked).
    private Result dispense(World w,long pos,Direction face,ItemContainer inventory,short slot,ItemStack stack) {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var unit=stack.withQuantity(1);
        var target=Blocks.type(w,x,y,z);
        var site=new Site(w,x,y,z,face,target,unit);
        var offer=preview(site);
        if(offer==null || MachinePermissions.check(new MachinePermissions.Contact(w,null,x,y,z,face,
                MachinePermissions.Kind.USE,"rootstock:growing/"+offer.key(),target,unit,""))==MachinePermissions.Decision.DENY
                || !stack.equals(inventory.getItemStack(slot))) return Result.BLOCKED;
        boolean pay=offer.cost()==Cost.CONSUME;
        if(pay && !inventory.removeItemStackFromSlot(slot,1).succeeded()) return Result.BLOCKED;
        if(use(site,offer,null)) return Result.USED;
        if(pay && ContainerPort.of(inventory).insert(unit,false)==0) DroppedItems.drop(w,x+.5,y+.5,z+.5,unit);
        return Result.BLOCKED;
    }

    @Override public Offer preview(Site site) {
        var w=site.world();
        int x=site.x(),y=site.y(),z=site.z();
        var target=site.target();
        var rules=w.getGameplayConfig().getWorldConfig();
        if(target==null || target!=Blocks.type(w,x,y,z) || !rules.isBlockGatheringAllowed() ||
                !rules.isBlockPlacementAllowed() || !rules.isBlockBreakingAllowed(target) ||
                BlockMotion.occupied(w,site.position())) return null;
        String id=site.supply().getItemId();
        boolean water=id.endsWith("_Watering_Can");
        boolean full=id.equals("Rootstock_Mystical_Fertilizer");
        if(water && (!Settings.live.fakePlayerWatering || WateringCan.mode(site.supply())==0 || site.supply().isBroken())) return null;
        if(water && (WateringCan.bed(target) || WateringCan.plant(target)))
            return new Offer("water","Water growing crops",Cost.KEEP,null);
        if(water) return null;
        if(TreeGrowth.ready(w,x,y,z)) return new Offer(full?"tree":"feed","Grow this sapling",Cost.CONSUME,null);
        if(!Fields.ready(w,x,y,z,full)) return null;
        return new Offer(full?"ripen":"feed",full?"Ripen this crop":"Feed this crop",Cost.CONSUME,null);
    }

    @Override public boolean use(Site site,Offer offer,UUID builder) {
        if(!offer.equals(preview(site))) return false;
        var w=site.world();
        int x=site.x(),y=site.y(),z=site.z();
        boolean water=offer.cost()==Cost.KEEP;
        if(water) {
            // The hand approved the centre only. Recheck every affected bed and plant.
            var rules=w.getGameplayConfig().getWorldConfig();
            if(!WateringCan.pulse(w,site.position(),true,site.supply(),new org.joml.Vector3i(x,y,z),false,
                    (a,b,c,block)->rules.isBlockBreakingAllowed(block) && !BlockMotion.occupied(w,BlockPos.pack(a,b,c)) &&
                        MachinePermissions.check(new MachinePermissions.Contact(w,builder,a,b,c,site.direction(),
                            MachinePermissions.Kind.USE,"rootstock:growing/water",block,site.supply(),""))!=MachinePermissions.Decision.DENY))
                return false;
        } else if(!Fields.fertilize(w,x,y,z,site.supply())) return false;
        ParticleUtil.spawnParticleEffect(water?"Water_Can_Splash":"Dust_Sparkles_Fine",
            new Vector3d(x+.5,y+1.02,z+.5),w.getEntityStore().getStore());
        return true;
    }
}
