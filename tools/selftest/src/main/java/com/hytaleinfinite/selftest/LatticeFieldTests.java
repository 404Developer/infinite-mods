package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;

/** The container network is separate from two powered grids being moved. */
record LatticeFieldTests(SelfTest test,World world,int x,int y,int z) {
    private static final short BAY=0;
    private static final ItemStack LOT=new ItemStack("Ingredient_Bar_Iron",37);
    private void check(boolean ok,String reason) { test.expect(ok,"Lattice field • "+reason); }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,Direction.UP); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device port() { return at(0,0,-1); }
    private Device receiver() { return at(8,5,5); }

    private static String describe(Device d) { return d==null ? "absent" : d.medium()+" "+d.networkStatus(); }
    private String report() {
        return " ("+describe(port())+", "+describe(at(1,0,-1))+", "+describe(at(3,3,3))+", "+describe(receiver())+")";
    }
    void run(boolean resume,Runnable onWorkshopReady) {
        var ready=world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x,y,z);
        test.when(ready::isDone,150,()->{
            var ref=ready.getNow(null);
            if (!test.expect(ref!=null,"Lattice field • load second section")) return;
            ref.getStore().getComponent(ref,ChunkSection.getComponentType()).addKeepLoaded();
            for (int i=0;i<3;i++) new LatticeDemandTests(test,world,x+5+i*5,y+16,z+11).run(resume,i);
            // Keep the north-side press supplies clear of the bucket return wire at (19,22,17).
            new LatticeHopperTests(test,world,x+3,y+22,z+20,"Logic","Ingredient_Bar_Gold").run(resume);
            new LatticeHopperTests(test,world,x+10,y+22,z+20,"Engineering","Ingredient_Bar_Iron").run(resume);
            new LatticeHopperTests(test,world,x+17,y+22,z+20,"Calculation","Lattice_Prism").run(resume);
            new LatticeStandardPowerTests(test,world,x+1,y+28,z+13).run(resume);
            new LatticeTransferCostTests(test,world,x+9,y+28,z+25).run(resume);
            new LatticeDisplayPowerTests(test,world,x+1,y+28,z+1).run(resume);
            new LatticeWallTests(test,world,x+11,y+26,z+3).run(resume);
            new LatticeWorkshopTests(test,world,x+4,y+33,z-1).run(resume,onWorkshopReady);
            new LatticeChargingTests(test,world,x,y+11,z+23).run(resume);
            new LatticeLoopTests(test,world,x+1,y+11,z+18).run(resume);
            new LatticePressTests(test,world,x+1,y+7,z+13).run(resume);
            new LatticeBlendTests(test,world,x+10,y+7,z+18).run(resume);
            new LatticeBucketTests(test,world,x+22,y+22,z+15).run(resume);
            new LatticePipeTests(test,world,x+12,y+22,z+10).run(resume);
            new LatticeSupplyTests(test,world,x+2,y+22,z+9).run(resume);
            new LatticeTunnelLightsTests(test,world,x+1,y+19,z).run(resume);
            new LatticeTunnelPathTests(test,world,x+12,y+19,z+2).run(resume);
            new LatticeCarrierTests(test,world,x+1,y+22,z+1).run(resume);
            new LatticeVesselTests(test,world,x+13,y+16,z+19).run(resume);
            new LatticeSubnetTests(test,world,x+3,y+16,z+19).run(resume);
            new LatticePatternTests(test,world,x,y+16,z).run(resume);
            new LatticePulseTests(test,world,x+3,y,z+15).run(resume);
            if (!resume) build();
            test.when(()->port()!=null && port().online() && (resume || formed()),120,()->{
                if (!test.expect(port()!=null && port().online(),"Lattice field • working outer grid"+report())) return;
                if (resume) restore();
                else capture();
            });
        });
    }

    private void build() {
        new LatticeCoolingTests(test,world,x+3,y+11,z+14).build();
        new LatticeGalleryTests(test,world,x+20,y+16,z+12).build();
        new LatticeBranchTests(test,world,x+14,y+16,z).build();
        new LatticeRuneTests(test,world,x+14,y,z+17).build();
        new LatticeFarmTests(test,world,x+14,y,z+10).build();
        for (int i=0;i<=10;i++) {
            put(0,0,i,"Spatial_Pylon");
            put(10,10,i,"Spatial_Pylon");
            put(10,i,-1,"Glass_Cable");
        }
        put(0,0,-1,"Spatial_IO_Port");
        put(1,0,-1,"Creative_Energy_Cell");
        for (int i=2;i<10;i++) put(i,0,-1,"Glass_Cable");
        put(3,1,3,"Creative_Energy_Cell");
        for (int i=0;i<3;i++) for (int k=0;k<3;k++) {
            put(i+6,4,k+6,"Creative_Energy_Cell");
            for (int j=0;j<3;j++) {
                put(i+2,j+2,k+2,"Crafting_Storage_64K");
                if (Math.abs(i-1)+Math.abs(j-1)+Math.abs(k-1)>=2) put(i+6,j+5,k+6,"Controller");
            }
        }
        put(8,4,5,"Drive");
        put(8,5,5,"Interface");
    }

    private boolean formed() {
        if (receiver()==null || !receiver().online()) return false;
        for (int i=0;i<3;i++) for (int j=0;j<3;j++) for (int k=0;k<3;k++) {
            var cpu=at(i+2,j+2,k+2);
            if (cpu==null || !cpu.online() || cpu.craftingMemory()!=27*65536) return false;
            var frame=at(i+6,j+5,k+6);
            if (Math.abs(i-1)+Math.abs(j-1)+Math.abs(k-1)>=2 && (frame==null || !frame.online())) return false;
        }
        return true;
    }

    private boolean exchange(ItemStack cell) {
        port().bays().setItemStackForSlot(BAY,cell,false);
        port().changed();
        var power=port().networkEnergy();
        long available=power.getAmount();
        long cost=SpatialTransfer.energyCost(port());
        check(cost==64_813_571 && power.getCapacity()<cost && power.extract(Long.MAX_VALUE,true)==available
            && available<=power.getCapacity(),"Creative internal quote exceeds the real socket "+cost+" / "+available);
        var meter=port().network();
        var before=meter.power();
        String result=SpatialTransfer.swap(port(),null);
        var after=meter.power();
        check(before.stored()==after.stored() && after.spent()-before.spent()==cost
            && after.received()-before.received()==cost,"generate and spend exactly the oversized bill "+before+" -> "+after);
        return test.expect(result.equals("Exchanged 729 blocks"),"Lattice field • complete exchange ("+result+")");
    }

    private void capture() {
        if (!test.expect(formed(),"Lattice field • 20 connected controllers and a powered 1728K CPU"+report())) return;
        var drive=at(8,4,5);
        drive.bays().setItemStackForSlot(BAY,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.changed();
        var stock=receiver().port(Direction.UP);
        check(stock.insert(LOT,false)==37,"charge the framed network with a unique lot");
        var old=at(3,3,3);
        if (!exchange(new ItemStack("Lattice_Spatial_Cell_16"))) return;
        check(!old.online() && receiver()==null && at(6,5,6)==null && at(3,3,3)==null
            && ItemStack.isEmpty(stock.extract(37,s->true,false)),"no detached handler or processor remains live");
    }

    private void restore() {
        var saved=port().result().getItemStack(BAY);
        if (!test.expect(!ItemStack.isEmpty(saved) && receiver()==null && at(3,3,3)==null,
                "Lattice field • both networks are still in the spatial cell after restart")) return;
        port().result().clear();
        if (!exchange(saved)) return;
        test.when(this::formed,120,()->{
            if (!test.expect(formed(),"Lattice field • every controller and CPU member rejoined"+report())) return;
            var stock=receiver().port(Direction.UP);
            check(LOT.equals(stock.extract(64,s->true,false)) && ItemStack.isEmpty(stock.extract(1,s->true,true)),
                "the restored bus reaches the original lot once");
        });
    }
}
