package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DispensedItems.Result;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.List;
import java.util.function.IntSupplier;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A single explicit Use pulse. The item at the bottom of a dispenser is
 * always the result. A source block is indivisible, a tank is measured in mB. */
final class VesselUse {
    private VesselUse() {}

    static Result exchange(World world,long pos,Direction front,ItemContainer supply,short slot,
                           ItemStack held,ItemContainer output) {
        boolean fill=LiquidMeasure.empty(held);
        var contents=fill ? null : LiquidMeasure.drain(held);
        if (!fill && contents==null) return Result.PASS;
        String empty=fill ? held.getItemId() : contents.result().getItemId();
        boolean canister=empty.equals(FluidContainers.EMPTY);
        if (!canister && !empty.equals(LiquidMeasure.BUCKET) && !empty.equals(LiquidMeasure.WOODEN_BUCKET)
                && !empty.equals(LiquidMeasure.TANKARD)) return Result.PASS;
        int x=x(pos),y=y(pos),z=z(pos);
        var block=Blocks.type(world,x,y,z);
        if (block==null || block.isUnknown()) return Result.BLOCKED;
        var tanks=FluidLookup.findAll(world,x,y,z,front.opposite());
        // Keep the dispenser's own canister program for existing machines.
        if (canister && !tanks.isEmpty()) return Result.PASS;
        var plain=canister && !fill ? FluidContainers.fill(contents.result(),contents.liquid()) : new ItemStack(held.getItemId());
        if (!held.withQuantity(1).equals(plain)) return Result.BLOCKED;
        var tray=ContainerPort.of(output);
        LiquidMeasure transfer=null;
        IntSupplier commit=null;
        for (var tank:tanks) {
            if (fill ? !tank.canExtract() : !tank.canInsert()) continue;
            var move=fill ? LiquidMeasure.fill(held,tank.fluid()) : contents;
            if (move==null || !move.result().isValid()) continue;
            int volume=move.amount();
            var id=move.liquid();
            if ((fill ? tank.extract(id,volume,true) : tank.insert(id,volume,true))!=volume
                    || tray.insert(move.result(),true)!=1) continue;
            transfer=move;
            commit=()->fill ? tank.extract(id,volume,false) : tank.insert(id,volume,false);
            break;
        }
        var kind=MachinePermissions.Kind.USE;
        if (tanks.isEmpty()) {
            if (y<=0 || block!=BlockType.EMPTY || BlockMotion.partOfLoad(world,pos)
                    || KineticPlacement.isInWheel(world,new Vector3i(x,y,z))) return Result.BLOCKED;
            var rules=world.getGameplayConfig().getWorldConfig();
            var source=Fluids.fluid(world,x,y,z);
            if (fill) {
                if (!rules.isBlockGatheringAllowed() || !Fluids.isSource(source)) return Result.BLOCKED;
                transfer=LiquidMeasure.fill(held,WorldLiquids.liquid(source));
                kind=MachinePermissions.Kind.BREAK;
            } else {
                if (!rules.isBlockPlacementAllowed() || source!=null || !WorldLiquids.hasSource(contents.liquid())
                        || !BlockMotion.clear(world,pos)) return Result.BLOCKED;
                transfer=contents;
                kind=MachinePermissions.Kind.PLACE;
            }
            if (transfer==null || transfer.amount()!=FluidContainers.VOLUME || !transfer.result().isValid()
                    || tray.insert(transfer.result(),true)!=1) return Result.BLOCKED;
            String id=fill ? null : WorldLiquids.sourceId(transfer.liquid());
            if (!Fluids.writeReady(world,x,y,z,id)) return Result.BLOCKED;
            commit=()->Fluids.fluid(world,x,y,z)==source && Fluids.set(world,x,y,z,id,fill ? 0 : 9)
                ? FluidContainers.VOLUME : 0;
        }
        if (transfer==null || commit==null) return Result.BLOCKED;
        var contact=new MachinePermissions.Contact(world,null,x,y,z,front,kind,"Lattice_Dispenser",block,
            held,fill ? transfer.result().getItemId() : transfer.liquid());
        if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY || Blocks.type(world,x,y,z)!=block
                || !held.equals(supply.getItemStack(slot)) || !supply.removeItemStackFromSlot(slot,1).succeeded()) return Result.BLOCKED;
        // The active program holds both inventories for this pulse. Tank
        // previews guarantee the exact amount until that port changes.
        int moved=commit.getAsInt();
        if (moved<=0) {
            supply.setItemStackForSlot(slot,held,false);
            return Result.BLOCKED;
        }
        if (moved<transfer.amount()) {
            // A third-party port broke its preview guarantee. Preserve only
            // the real volume outside that port and the empty container.
            var parcel=FluidParcel.seal(transfer.liquid(),fill ? moved : transfer.amount()-moved);
            if (fill) supply.setItemStackForSlot(slot,held,false);
            DroppedItems.scatter(world,x-front.dx,y-front.dy,z-front.dz,List.of(parcel));
            if (fill) return Result.USED;
        }
        if (tray.insert(transfer.result(),false)!=1)
            DroppedItems.scatter(world,x-front.dx,y-front.dy,z-front.dz,List.of(transfer.result()));
        return Result.USED;
    }
}
