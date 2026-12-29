package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.List;

record LatticeLiquidTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack CRYSTAL=new ItemStack("Lattice_Prism",2);
    private static final KeyedCodec<String> RECIPE=new KeyedCodec<>("LatticeRecipe",Codec.STRING);
    private void check(boolean ok,String label) { test.expect(ok,"Lattice fluids • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device machine() { return Device.at(world,x+4,y,z+1); }
    private FluidPort supply() { return at(2).fluidPort(Direction.UP); }
    private FluidPort tank() { return machine().fluidPort(Direction.UP); }
    private FluidPort inlet() { return at(4).fluidPort(Direction.UP); }
    private int stored(String id) { return supply().extract(id,100000,true); }
    private static ItemStack water(int n) { return Crafting.fluidSample("Water",n); }
    private static ItemStack lava(int n) { return Crafting.fluidSample("Lava",n); }

    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal",
            "Pattern_Provider","Crafting_Storage_1K","Crafting_Terminal"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.place(x+4,y,z+1,"Lattice_Interface",Direction.UP);
        // Let the selected outlet split the network before the encoder and
        // source Interface are used. The target only needs its local buffer.
        test.later(8,()->{
            machine().configure(Direction.NORTH,null,0,1);
            at(4).configure(Direction.SOUTH,null,4,0);
        });
    }

    private String encode(List<ItemStack> inputs,List<ItemStack> outputs) {
        var encoder=at(3);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        if (!Crafting.encodeProcess(encoder,inputs,outputs)) return "";
        var written=encoder.result().getItemStack(ZERO);
        at(4).bays().setItemStackForSlot(ZERO,written,false);
        encoder.result().removeItemStackFromSlot(ZERO);
        at(4).changed();
        encoder.changed();
        return written.getFromMetadataOrNull(RECIPE);
    }

    void issue() {
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        at(1).changed();
        var id=encode(List.of(BAR,water(625),water(875)),List.of(lava(450),CRYSTAL));
        check(!id.isEmpty() && supply().insert("Water",1499,false)==1499
            && at(2).port(Direction.UP).insert(BAR,false)==1,"encode 1,500 mB plus copper for two different products");
        check(Crafting.request(at(6),id,1).startsWith("Queued") && stored("Water")==1499
            && at(5).reserved(BAR)==0,"even one missing mB leaves every ingredient available");
        supply().insert("Water",1,false);
        test.when(()->tank().amount()>0,70,()->{
            check(tank().amount()==1500 && stored("Water")==0 && machine().port(Direction.UP).extract(1,BAR::isStackableWith,false)!=null
                && tank().extract("Water",1500,false)==1500,"a shared nine-slot machine receives one item and two combined fluid measures");
            check(inlet().insert("Lava",200,true)==200 && at(5).reserved(lava(1))==0 && inlet().insert("Lava",200,false)==200
                && at(5).reserved(lava(1))==200 && stored("Lava")==0 && at(5).pending()==1,"only an actual delivery reduces a fluid receipt");
        });
    }

    void restart() {
        check(at(5).pending()==1 && at(5).reserved(lava(1))==200 && tank().amount()==0 && stored("Water")==0,
            "outstanding fluid survives restart without resending either input");
        check(at(4).port(Direction.UP).insert(CRYSTAL,false)==2 && at(5).pending()==1
            && inlet().insert("Lava",250,false)==250,"an item and the last measured liquid complete the same receipt");
        test.later(25,()->{
            var s=at(2).port(Direction.UP).extract(9,CRYSTAL::isStackableWith,true);
            check(stored("Lava")==450 && CRYSTAL.equals(s) && at(5).pending()==0,"release exactly the real 450 mB and two crystals (online "+at(5).online()+", "+stored("Lava")+" mB, "+s+", "+at(5).pending()+" batches)");
            at(4).configure(Direction.SOUTH,null,0,0);
            var id=encode(List.of(lava(300)),List.of(water(750)));
            var result=Crafting.request(at(6),id,1);
            check(result.startsWith("Queued"),"queue a fluid-only pattern ("+result+")");
        });
        test.later(55,()->{
            check(tank().extract("Lava",400,false)==300 && stored("Lava")==150
                && tank().insert("Water",950,false)==950,"a real machine can expose more product than requested");
        });
        test.later(90,()->check(at(5).pending()==0 && stored("Water")==750 && tank().amount()==200,
            "automatic receipt leaves the unrequested 200 mB in the machine"));
    }

    void visit(PretendPlayer player,Runnable done) {
        var drops=new ArrayList<ItemStack>();
        ScatterOnBreak.collect(world,BlockPos.pack(x+4,y,z+1),()->Blocks.place(world,x+4,y,z+1,"air",Direction.UP),drops::add);
        check(drops.size()==1 && drops.getFirst().getItemId().equals("Lattice_Fluid_Parcel"),"breaking a buffered Interface recovers one sealed parcel");
        if (drops.isEmpty()) { done.run(); return; }
        player.stand(x+6.5,y+1,z+2.5);
        var ref=player.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        bag.setItemStackForSlot(ZERO,drops.getFirst(),false);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+6,y,z)));
        test.later(5,()->player.click("Source"));
        test.later(10,()->player.click("Storage",0,false));
        test.later(15,()->{
            check(stored("Water")==950 && bag.isEmpty(),"terminal unseals a partial measure once");
            player.dismiss();
            test.later(4,()->editor(player,done));
        });
    }

    private void editor(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        var water=new ItemStack(FluidContainers.WATER);
        var lava=new ItemStack(FluidContainers.LAVA);
        bag.setItemStackForSlot(ZERO,water,false);
        bag.setItemStackForSlot((short)1,lava,false);
        bag.setItemStackForSlot((short)2,new ItemStack("Lattice_Blank_Pattern"),false);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(8,()->player.click("Tab4"));
        test.later(20,()->player.click("Storage",2,false));
        test.later(23,()->player.click("Storage",1,true));
        test.later(26,()->{
            check(player.text("Value").equals("1000 mB per batch"),"right-click a filled canister in item mode to use its liquid");
            player.click("Traffic");
        });
        test.later(29,()->player.click("Storage",1,false));
        test.later(32,()->player.type("ProcessCount","300"));
        test.later(36,()->player.click("Set"));
        test.later(40,()->player.click("OnHand",0,false));
        test.later(44,()->player.click("Storage",0,true));
        test.later(48,()->{
            check(player.text("Value").equals("1 mB per batch"),"right-click samples one millibucket");
            player.type("ProcessCount","0.75k");
        });
        test.later(52,()->player.click("Set"));
        test.later(56,()->player.click("Action"));
        test.later(60,()->{
            var result=at(3).result().getItemStack(ZERO);
            check(at(4).bays().getItemStack(ZERO).equals(result) && Containers.stacks(bag).equals(List.of(water,lava)),
                "the terminal encodes the measured recipe and leaves both canisters in inventory");
            player.dismiss();
            test.later(4,done);
        });
    }
}
