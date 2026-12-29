package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3i;

/** Ten 64K cartridges, each filled with 63 different enchanted tools.
 * Exercise equality, refresh and physical withdrawal through a mounted terminal. */
record LatticeGalleryTests(SelfTest test,World world,int x,int y,int z) {
    private static final String TOOL="Lattice_Phase_Pickaxe";
    private boolean check(boolean ok,String reason) { return test.expect(ok,"Lattice gallery • "+reason); }
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private ItemPort storage() { return node(2).port(Direction.SOUTH); }
    private ItemStack example() { return Glyph.HARVEST.raise(new ItemStack(TOOL),false); }
    void build() {
        test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x,y,z,"Lattice_Smart_Cable",Direction.UP);
        test.place(x+1,y,z,"Lattice_Drive",Direction.UP);
        test.place(x+2,y,z,"Lattice_Interface",Direction.UP);
        test.later(6,()->{
            node(0).bays().setItemStackForSlot((short)Direction.NORTH.ordinal(),new ItemStack("Lattice_Terminal"),false);
            node(0).changed();
            for (short i=0;i<10;i++) node(1).bays().setItemStackForSlot(i,new ItemStack("Lattice_Item_Cell_64K"),false);
            node(1).changed();
            var tool=example();
            if (!check(tool!=null && Glyph.HARVEST.level(tool)==1 && tool.getMaxDurability()>630,"Circuitry enchantment on a Phase pickaxe")) return;
            test.when(()->node(2).online() && node(0).part(Direction.NORTH).online(),100,()->fill(tool,0));
        });
    }
    @SuppressWarnings("deprecation")
    private void fill(ItemStack tool,int start) {
        if (!node(2).online() || !node(1).online() || !node(0).part(Direction.NORTH).online()) {
            check(false,"grid went offline at variant "+(start+1));
            return;
        }
        var port=storage();
        for (int i=start;i<start+15;i++) {
            var item=tool.withDurability(i+1);
            int first=port.insert(item,false),second=port.insert(item,false);
            if (first!=1 || second!=1) {
                check(false,"store two copies of variant "+(i+1)+" got "+first+" and "+second+" on "+node(2).networkStatus());
                return;
            }
        }
        if (start+15<630) {
            test.later(1,()->test.when(()->node(2).online(),100,()->fill(tool,start+15)));
            return;
        }
        check(port.insert(tool.withDurability(631),true)==0 && port.insert(tool.withDurability(631),false)==0
            && port.insert(tool.withDurability(630),true)==1,"all ten type tables full after 1,260 insertions");
        for (var cell:Containers.stacks(node(1).bays())) ItemMetadataValidation.requireValid(cell.getMetadata());
        check(Containers.stacks(node(1).bays()).size()==10,"ten metadata-valid cell items");
    }

    void visit(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        player.stand(x+.5,y+1,z-1.5);
        if (!check(Monitor.use(player.ref(),world,new Vector3i(x,y,z),Direction.NORTH,false),"open mounted terminal")) {
            done.run();
            return;
        }
        test.later(5,()->{
            check(player.text("Page").startsWith("630 results") && player.text("Page").endsWith("1 of 18")
                && player.slots("Index").stream().filter(s->s.equals("2 "+TOOL)).count()==36,
                "all 630 wear levels stay distinct after restart ("+player.text("Page")+")");
            player.type("Search",TOOL);
        });
        test.later(10,()->player.click("Next"));
        test.later(15,()->{
            check(player.text("Page").startsWith("630 results") && player.text("Page").endsWith("2 of 18"),
                "search and page across the drive");
            player.click("Index",27,false);
        });
        test.later(20,()->{
            var first=bag.getItemStack((short)0);
            check(!ItemStack.isEmpty(first) && first.getDurability()==64 && Glyph.HARVEST.level(first)==1
                && player.slots("Index").get(27).equals("1 "+TOOL),"take the exact first tool in bay two");
            player.click("Index",27,true);
        });
        test.later(25,()->{
            var second=bag.getItemStack((short)1);
            check(!ItemStack.isEmpty(second) && second.equals(bag.getItemStack((short)0))
                && player.text("Page").startsWith("629 results") && ItemStack.isEmpty(storage().extract(1,second::isStackableWith,true)),
                "only the selected key disappears when its last copy leaves");
            player.click("Storage",1,false);
        });
        test.later(30,()->{
            check(player.text("Page").startsWith("630 results") && Containers.stacks(bag).size()==1,
                "return one enchanted tool and repopulate the freed type slot");
            player.dismiss();
            test.later(4,done);
        });
    }
}
