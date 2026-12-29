package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Place the output of each batch beside a neutral cable. Harvest through
 * Hytale so a no-drop redraw cannot accidentally mint a second wire. */
record LatticeCableDyeTests(SelfTest test,World world,int x,int y,int z) {
    private static final List<String> CABLES=List.of("Glass","Covered","Smart","Covered_Dense","Smart_Dense");
    private static final List<String> HUES=List.of("White","Orange","Magenta","Light_Blue","Yellow","Lime","Pink",
        "Gray","Light_Gray","Cyan","Purple","Blue","Brown","Green","Red","Black");
    private static String neutral(int i) { return "Lattice_"+CABLES.get(i/16)+"_Cable"; }
    private static String product(int i) { return neutral(i)+"_"+HUES.get(i%16); }
    static boolean dyed(String id) {
        for (String kind:CABLES) if (id.startsWith("Lattice_"+kind+"_Cable_"))
            return HUES.contains(id.substring(("Lattice_"+kind+"_Cable_").length()));
        return false;
    }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice dye • "+label); }
    private int atX(int i) { return x+3*(i%10); }
    private int atZ(int i) { return z+3*(i/10); }
    private boolean bill(String id,String input,int count,String fuel,String output) {
        var r=CraftingRecipe.getAssetMap().getAsset(id);
        if (r==null) return false;
        var inputs=MachineRecipes.ingredients(r);
        return inputs.size()==2 && input.equals(inputs.get(0).getItemId()) && inputs.get(0).getQuantity()==count
            && fuel.equals(inputs.get(1).getItemId()) && inputs.get(1).getQuantity()==1
            && List.of(new ItemStack(output,count)).equals(MachineRecipes.possible(r));
    }

    void run(Runnable done) {
        for (int i=0;i<80;i++) {
            String item=product(i);
            check(bill(item+"_Recipe_Generated_0",neutral(i),8,"Lattice_Paintball_"+HUES.get(i%16),item)
                && bill("Lattice_Wash_"+item.substring(8),item,1,"Lattice_Solvent",neutral(i)),"bills "+item);
            test.place(atX(i),y,atZ(i),item,UP);
            test.place(atX(i)+1,y,atZ(i),neutral(i),UP);
        }
        test.later(26,()->{
            for (int i=0;i<80;i++) {
                int a=atX(i),b=atZ(i);
                var state=Blocks.state(world,a,y,b);
                var host=Device.at(world,a,y,b);
                var peer=Device.at(world,a+1,y,b);
                String prefix="C"+(i%16+1)+"Join";
                check(host!=null && peer!=null && neutral(i).equals("Lattice_"+host.kind())
                    && neutral(i).equals(Blocks.withoutState(Blocks.type(world,a,y,b)).getId())
                    && state.startsWith(prefix) && !state.equals(prefix+"0")
                    && Blocks.state(world,a+1,y,b).startsWith("Join"),"join "+product(i)+" "+state);
                harvest(a,b,product(i));
                if (peer!=null) peer.configure(UP,null,i%16+1,0);
            }
            test.later(24,()->{
                for (int i=0;i<80;i++) harvest(atX(i)+1,atZ(i),product(i));
                done.run();
            });
        });
    }

    private void harvest(int a,int b,String expected) {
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
        check(List.of(new ItemStack(expected)).equals(found) && Device.at(world,a,y,b)==null,
            ((a-x)%3==0 ? "harvest " : "repaint ")+expected+" "+found.stream().map(ItemStack::getItemId).toList());
    }
}
