package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.IndexEntry;
import com.hypixel.hytale.codec.Codec;
import java.util.List;

record LatticeProviderTests(SelfTest test,World world,int x,int y,int z) {
    private Device at(int offset) { return Device.at(world,x+offset,y,z); }
    private void check(boolean ok,String what) { test.expect(ok,"Lattice providers • "+what); }
    private int total() { return Containers.stacks(at(3).bays()).size()+Containers.stacks(at(4).bays()).size(); }
    void build() {
        String[] names={"Creative_Energy_Cell","Pattern_Access_Terminal","Pattern_Terminal","Pattern_Provider","Pattern_Provider"};
        for (int i=0;i<names.length;i++) test.place(x+i,y,z,"Lattice_"+names[i],Direction.UP);
    }
    void prepare(String recipe) {
        var encoder=at(2);
        encoder.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
        check(Crafting.encode(encoder,recipe),"create a physical fibre pattern");
        var marked=new ItemStack("Lattice_Prism").withMetadata("Tag",Codec.INTEGER,47);
        var zero=IndexEntry.item(marked,0);
        var large=IndexEntry.fluid("Water",4_700_000_000L);
        check(zero.amount()==0 && marked.equals(zero.sample()) && zero.icon().getItemId().equals("Lattice_Index_Entry")
            && large.amount()==4_700_000_000L && large.icon().getQuantity()==1,"record zero and long counts without counterfeiting physical stacks");
        check(IndexEntry.fluid("RemovedPack_UnavailableLiquid",91).icon().getItemId().equals("Lattice_Unavailable_Entry")
            && IndexEntry.item(new ItemStack("RemovedPack_UnavailableItem"),31).icon().getItemId().equals("Lattice_Unavailable_Entry"),
            "unknown item and liquid keys use a display marker");
    }
    void visit(PretendPlayer player,Runnable done) {
        player.stand(x+1.5,y+1,z+2.5);
        var actor=player.ref().getReference();
        var inv=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        inv.clear();
        var pattern=at(2).result().getItemStack((short)0);
        check(Containers.move(at(2).result(),(short)0,inv,(short)0,1)==1,"pick up the pattern after a restart");
        at(2).changed();
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
        test.later(4,()->{
            check(player.text("SourceText").equals("Providers") && player.text("Page").startsWith("2 providers")
                && player.slots("Provider1").size()==9,"two separate providers with nine slots apiece");
            player.click("Provider1",8,false);
        });
        test.later(8,()->player.click("Storage",0,false));
        test.later(12,()->{
            check(total()==1 && inv.isEmpty() && player.slots("Provider1").get(8).contains("Lattice_Glass_Fibre"),
                "move one encoded pattern to the distant ninth slot");
            player.click("Provider1",8,false);
        });
        test.later(16,()->player.type("ProviderName","Optics"));
        test.later(20,()->player.click("Set"));
        test.later(24,()->player.type("Search","Optics"));
        test.later(28,()->{
            check(player.text("Page").startsWith("1 providers") && player.text("Provider0Title").contains("Optics"),
                "name and search for a specific provider");
            player.click("Provider0",8,false);
        });
        test.later(32,()->player.click("Mode"));
        test.later(36,()->{
            check(player.text("Page").startsWith("0 providers") && total()==1,"hide one provider without ejecting its recipe");
            player.click("Source");
        });
        test.later(40,()->player.type("Search","Glass_Fibre"));
        test.later(44,()->{
            check(player.slots("Index").stream().anyMatch(s->s.contains("Lattice_Glass_Fibre")),
                "a hidden provider still supplies its recipe");
            player.click("Source");
        });
        for (int i=0;i<4;i++) test.later(48+i*4,()->player.click("Sort"));
        test.later(65,()->{
            check(player.text("SortText").equals("All") && player.text("Page").startsWith("1 providers")
                && player.text("Provider0Title").contains("Optics"),"show hidden machines and search by output");
            player.click("Provider0",8,true);
        });
        test.later(70,()->{
            check(total()==0 && Containers.stacks(inv).equals(List.of(pattern)),"return the actual encoded pattern once");
            player.type("Search","");
        });
        test.later(74,()->player.click("Provider0",3,false));
        test.later(78,()->{
            var deny=MachinePermissions.register(c->c.world()==world && c.y()==y && c.z()==z && c.x()>=x+3 && c.x()<=x+4
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            try { player.click("Storage",0,false); }
            finally { test.later(4,deny::close); }
        });
        String deleted="RemovedPack_Recipe_Iron";
        var absent=new ItemStack("Lattice_Encoded_Pattern").withMetadata("LatticeRecipe",Codec.STRING,deleted)
            .withMetadata("Original",Codec.INTEGER,207);
        test.later(85,()->{
            check(total()==0 && Containers.stacks(inv).equals(List.of(pattern)),"a changed claim rejects remote installation without spending a pattern");
            at(4).bays().setItemStackForSlot((short)5,absent,false);
            at(4).changed();
            player.type("Search",deleted);
        });
        test.later(91,()->{
            check(player.slots("Provider0").contains("1 Lattice_Unavailable_Entry") && Crafting.craftable(at(1)).isEmpty(),
                "find a removed recipe by its original ID without offering it to CPUs");
            player.click("Provider0",5,false);
        });
        test.later(97,()->{
            check(player.text("Cost").equals(deleted) && player.text("Selection").equals("Unknown recipe"),
                "show the missing reference before removal");
            player.click("Action");
        });
        test.later(103,()->{
            check(total()==0 && Containers.stacks(inv).contains(absent) && Containers.stacks(inv).size()==2,
                "recover the exact original encoded pattern and metadata, never the marker");
            player.dismiss();
            test.later(4,done);
        });
    }
}
