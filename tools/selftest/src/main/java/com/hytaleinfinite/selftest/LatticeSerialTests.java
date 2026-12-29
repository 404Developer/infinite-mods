package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import java.util.UUID;

/** Identical empty fields must be distinguishable. Axis lengths are fixed by first use. */
record LatticeSerialTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String CELL="Lattice_Spatial_Cell_16";
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Lattice serial • "+msg);}
    private Device port(int dx) {return Device.at(world,x+dx-1,y,z);}
    private void place(int i,int j,int k,String block) {test.place(x+i,y+j,z+k,"Lattice_"+block,Direction.UP);}
    void resume(Runnable done) {
        test.when(()->port(0)!=null && port(0).online() && port(8)!=null && port(8).online(),120,()->{
            var wrong=port(8);
            var cell=wrong.bays().getItemStack(SLOT);
            UUID saved=serial(cell);
            if (check(saved!=null && "Cell dimensions differ".equals(SpatialTransfer.swap(wrong,null)),
                "a used empty cell is still bound after restart")) {
                wrong.bays().removeItemStackFromSlot(SLOT);
                var again=exchange(cell);
                var display=again.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
                check(saved.equals(serial(again)) && display!=null && "Studio".equals(display.getName().getRawText()),
                    "machine-supplied serial and custom label both return from disk");
            }
            done.run();
        });
    }

    void visit(Runnable done) {
        for(int dx:new int[]{0,8}) {
            place(dx,0,0,"Creative_Energy_Cell");
            place(dx-1,0,0,"Spatial_IO_Port");
            for (int i=1;i<=2;i++) {
                place(dx+i,0,0,"Spatial_Pylon");
                place(dx,i,0,"Spatial_Pylon");
                place(dx,0,i,"Spatial_Pylon");
            }
            if (dx==0) place(dx+3,0,0,"Spatial_Pylon");
            else place(dx,0,3,"Spatial_Pylon");
        }
        test.when(()->port(0)!=null && port(8)!=null && port(0).online() && port(8).online(),100,()->{
            run();
            done.run();
        });
    }
    private UUID serial(ItemStack item) {return item==null ? null : item.getFromMetadataOrNull("LatticeSpaceId",Codec.UUID_STRING);}
    private ItemStack exchange(ItemStack cell) {
        var input=ItemLookup.find(world,x-1,y,z,Direction.DOWN);
        var output=ItemLookup.find(world,x-1,y,z,Direction.UP);
        if (!check(input!=null && output!=null && input.insert(cell,true)==1 && input.insert(cell,false)==1
                && ItemStack.isEmpty(output.extract(1,s->true,true)) && input.insert(cell,true)==0,
                "automated input is separate from the output")) return null;
        String result=SpatialTransfer.swap(port(0),null);
        if (!check(result.equals("Exchanged 2 blocks"),"exchange "+result)) return null;
        var actual=output.extract(1,s->true,false);
        check(!ItemStack.isEmpty(actual) && ItemStack.isEmpty(output.extract(1,s->true,false)),"one cell reaches the pipe");
        return actual;
    }
    private void run() {
        check(SpatialTransfer.field(port(0)).contains("2 × 1 × 1") && SpatialTransfer.field(port(8)).contains("1 × 1 × 2"),
            "matching volume on different axes "+SpatialTransfer.field(port(0))+" vs "+SpatialTransfer.field(port(8)));
        var unused=new ItemStack(CELL);
        var a=exchange(unused);
        var b=exchange(unused);
        UUID first=serial(a),second=serial(b);
        if (!check(first!=null && second!=null && !first.equals(second) && !a.isStackableWith(b),
            "two empty fields have independent serial numbers")) return;
        var older=b.withMetadata(new com.hypixel.hytale.codec.KeyedCodec<UUID>("LatticeSpaceId",Codec.UUID_STRING),null)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC,null);
        var migrated=exchange(older);
        check(serial(older)==null && serial(migrated)!=null && !second.equals(serial(migrated)),
            "a legacy cell receives a serial on its next successful transfer");
        var named=a.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Studio"),null));
        test.place(x+1,y+1,z+1,"Rock_Stone",Direction.UP);
        var filled=exchange(named);
        var empty=exchange(filled);
        var display=empty.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        ItemMetadataValidation.requireValid(empty.getMetadata());
        String prefix=first.toString().substring(0,13).toUpperCase(java.util.Locale.ROOT);
        check(first.equals(serial(filled)) && first.equals(serial(empty)) && display.getName().getRawText().equals("Studio")
            && display.getDescription().getRawText().contains(prefix) && display.getDescription().getRawText().contains("0 blocks")
            && Blocks.type(world,x+1,y+1,z+1).getId().equals("Rock_Stone"),"return stone and keep name and serial across emptying");
        var wrong=port(8);
        var inlet=ItemLookup.find(world,x+7,y,z,Direction.NORTH);
        check(inlet.insert(empty,false)==1,"deliver the used cell to a different field");
        var energy=wrong.networkEnergy();
        long before=energy.getAmount();
        String result=SpatialTransfer.swap(wrong,null);
        check(result.equals("Cell dimensions differ") && before==energy.getAmount()
            && empty.equals(wrong.bays().getItemStack(SLOT)) && ItemStack.isEmpty(wrong.result().getItemStack(SLOT)),
            "axis mismatch preserves energy and input "+result);
    }
}
