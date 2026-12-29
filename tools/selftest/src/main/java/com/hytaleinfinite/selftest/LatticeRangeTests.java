package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Exercise three adjacent south-facing outlets. Keep each cannon and
 * inspect its actual ammo and charge after the buttons have released. */
record LatticeRangeTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String IRON="Ingredient_Bar_Iron",PURPLE="Lattice_Lumen_Paintball_Purple";
    private static final int[] LANES={-2,0,2};
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice range • "+label); }
    private Device rack() { return Device.at(world,x,y,z); }
    private ItemStack cannon(String key) {
        var item=ItemEnergy.with(new ItemStack("Lattice_Matter_Cannon"),200000,200000);
        if (key==null) return item;
        rack().bays().setItemStackForSlot(SLOT,item,false);
        var ammo=new ItemStack(key);
        int size=ammo.getItem().getMaxStack();
        check(rack().port(UP).insert(ammo.withQuantity(size),false)==size,"load a full stack of "+key+" through the chest");
        var loaded=rack().bays().getItemStack(SLOT);
        rack().bays().clear();
        return loaded;
    }

    void run(boolean resume) {
        if (resume) return;
        test.place(x,y,z,"Lattice_Cell_Chest",UP);
        test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x-1,y,z,"Lattice_Charger",UP);
        test.place(x-1,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        for (int i:LANES) {
            if (i!=0) {
                test.place(x+i,y,z,"Rock_Stone",UP);
                test.place(x+i,y,z+5,"Rock_Stone",UP);
                test.place(x+i,y+1,z+5,"Rock_Stone",UP);
            }
            check(Blocks.place(world,x+i,y+1,z+1,Controls.DISPENSER,SignalPlacement.along(0,1))
                && Blocks.place(world,x+i,y+1,z,"Signals_Button",SignalPlacement.along(0,1)),"mount button and outlet "+i);
        }
        for (int k=3;k<=6;k++) {
            test.place(x,y,z+k,"Rock_Stone",UP);
            for (int i:new int[]{-1,1}) test.place(x+i,y+1,z+k,"Rock_Stone",UP);
        }
        test.place(x,y+1,z+6,"Rock_Stone",UP);
        test.when(()->rack()!=null && rack().online() && Device.at(world,x-1,y,z).online(),100,this::fire);
    }

    private void fire() {
        rack().configure(UP,null,0,1);
        for (int i:LANES) {
            long at=BlockPos.pack(x+i,y+1,z+1);
            String mode="";
            for (int n=0;n<6;n++) mode=ControlInteraction.adjust(world,at,true);
            var tool=cannon(i==0 ? IRON : i<0 ? PURPLE : null);
            if (!check(mode.equals("program6") && ItemLookup.find(world,x+i,y+1,z+1,null).insert(tool,false)==1,
                    "seat one charged cannon on lane "+i)) return;
        }
        rack().bays().setItemStackForSlot(SLOT,cannon(IRON),false);
        rack().changed();
        var store=world.getEntityStore().getStore();
        var cow=NPCPlugin.get().spawnNPC(store,"Cow",null,new Vector3d(x+.5,y+1.01,z+5.5),new Rotation3f());
        if (!check(cow!=null,"a live cow between two stone backstops")) return;
        var target=cow.first();
        var hp=store.getComponent(target,EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
        float before=hp.get();
        for (int i:LANES) check(LeverInteraction.use(world,x+i,y+1,z),"press button "+i);
        test.later(28,()->{
            check(target.isValid() && hp.get()<before,"iron hits the animal in the centre lane ("+before+" to "+hp.get()+")");
            check("Lumen_Purple".equals(Blocks.state(world,x-2,y+1,z+4)),"purple luminous round paints the left backstop");
            check(Blocks.type(world,x+2,y+1,z+5).getId().equals("Rock_Stone")
                && Blocks.type(world,x+2,y+1,z+4)==com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY,"the empty cannon leaves the right lane clear");
            check(rack().port(UP).extract(1000,s->true,true).getQuantity()==new ItemStack(IRON).getItem().getMaxStack(),
                "none of the three outlets borrow the spare cannon's ammunition");
            rack().bays().clear();
            for (int i:LANES) inspect(i,i==0 ? IRON : i<0 ? PURPLE : null);
        });
    }

    private void inspect(int i,String key) {
        var saved=ItemLookup.find(world,x+i,y+1,z+1,null).extract(1,s->true,false);
        if (!check(!ItemStack.isEmpty(saved) && ItemEnergy.get(saved)==(key==null ? 200000 : 198400),
                "retain the cannon and debit only a successful shot on lane "+i)) return;
        rack().bays().setItemStackForSlot(SLOT,saved,false);
        var remaining=rack().port(UP).extract(1000,s->true,true);
        check(key==null ? ItemStack.isEmpty(remaining) : !ItemStack.isEmpty(remaining)
            && remaining.getItemId().equals(key) && remaining.getQuantity()==new ItemStack(key).getItem().getMaxStack()-1,
            "exact remaining ammunition on lane "+i);
        rack().bays().clear();
    }
}
