package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Engraving;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeProviderNameTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SIDE=(short)UP.ordinal();
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Lattice provider labels • "+msg);}
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private ItemStack named(String label) {
        return new ItemStack("Lattice_Pattern_Provider").withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw(label),null));
    }
    void visit(PretendPlayer player,Runnable done) {
        test.place(x+5,y,z,"Lattice_Inscriber",UP);
        test.place(x+6,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.when(()->at(5)!=null && at(5).online(),150,()->{
            var press=at(5);
            LatticePressTests.speed(press,4);
            var top=Engraving.press("Alloys");
            var bottom=Engraving.press("/ A");
            press.bays().setItemStackForSlot((short)0,top,false);
            press.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Pattern_Provider"),false);
            press.bays().setItemStackForSlot((short)2,bottom,false);
            press.changed();
            test.when(()->!press.result().isEmpty() && press.pressStroke()==0,180,()->{
                var physical=press.result().getItemStack((short)0);
                if (!check(named("Alloys / A").equals(physical) && top.equals(press.bays().getItemStack((short)0))
                        && bottom.equals(press.bays().getItemStack((short)2)) && ItemStack.isEmpty(press.bays().getItemStack((short)1)),
                        "two reusable plates label the provider "+physical)) { done.run(); return; }
                press.result().removeItemStackFromSlot((short)0);
                press.changed();
                place(player,physical,done);
            });
        });
    }
    private void place(PretendPlayer player,ItemStack physical,Runnable done) {
        test.place(x,y-1,z,"Rock_Stone",UP);
        if (!check(MachineActor.consult(world,java.util.UUID.randomUUID(),"Lattice installer",p->
                PretendPlayer.place(p,physical,new Vector3i(x,y,z),RotationTuple.NONE)),"native named placement")) {done.run();return;}
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Pattern_Access_Terminal",UP);
        test.place(x+3,y,z,"Lattice_Glass_Cable",UP);
        var cpu=new ItemStack("Lattice_Crafting_Storage_1K").withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Optical line"),null));
        test.place(x+4,y-1,z,"Rock_Stone",UP);
        check(MachineActor.consult(world,java.util.UUID.randomUUID(),"CPU installer",p->
            PretendPlayer.place(p,cpu,new Vector3i(x+4,y,z),RotationTuple.NONE)),"native named CPU placement");
        at(3).bays().setItemStackForSlot(SIDE,named("Wood / B"),false);
        at(3).changed();
        player.stand(x+2.5,y+1,z+2.5);
        test.when(()->at(2)!=null && at(2).online() && at(3).part(UP)!=null && at(3).part(UP).online(),120,()->{
            player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
            test.later(6,()->{
                check(player.text("Provider0Title").contains("Alloys / A") && player.text("Provider1Title").contains("Wood / B"),
                    "both placed and fitted names in the terminal "+player.text("Provider0Title")+" / "+player.text("Provider1Title"));
                player.click("Provider1",0,false);
            });
            test.later(11,()->player.type("ProviderName","Timber"));
            test.later(16,()->player.click("Set"));
            test.later(21,()->{
                check(named("Timber").equals(at(3).bays().getItemStack(SIDE)),"copy the edited name to its fitting");
                player.click("Provider1",0,false);
            });
            test.later(26,()->player.click("Reset"));
            test.later(31,()->{
                check(new ItemStack("Lattice_Pattern_Provider").equals(at(3).bays().getItemStack(SIDE)),"clear the label on the physical item");
                player.type("Search","Alloys");
            });
            test.later(37,()->player.click("Provider0",1,false));
            test.later(42,()->player.type("ProviderName","Metal Works"));
            test.later(47,()->player.click("Set"));
            test.later(54,()->{
                player.dismiss();
                harvest(x,z,named("Metal Works"));
                harvest(x+4,z,cpu);
                done.run();
            });
        });
    }

    private void harvest(int a,int b,ItemStack expected) {
        var block=Blocks.type(world,a,y,b);
        if (block==null || block.getGathering()==null || block.getGathering().getBreaking()==null) {
            check(false,"missing "+expected);
            return;
        }
        var drops=block.getGathering().getBreaking();
        var store=world.getEntityStore().getStore();
        BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(a,y,b),block,0,drops.getQuantity(),drops.getItemId(),
            drops.getDropListId(),0,Blocks.sectionRef(world,a,y,b),store,world.getChunkStore().getStore());
        var found=new ArrayList<ItemStack>();
        var items=ItemComponent.getComponentType();
        var transforms=TransformComponent.getComponentType();
        store.forEachChunk(Query.and(items,transforms),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++)
                if (chunk.getComponent(i,transforms).getPosition().equals(a+.5,y,b+.5))
                    found.add(chunk.getComponent(i,items).getItemStack());
        });
        check(List.of(expected).equals(found) && Device.at(world,a,y,b)==null,
            "one named component from native harvest "+found);
    }
}
