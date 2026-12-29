package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Use the pack's actual crop pigments, charged tools, casing and dispenser path. */
record LatticePigmentTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String CELL="Lattice_Portable_Item_Cell_1K";
    private static final String INK="Rootstock_Red_Pigment";
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice pigment • "+label); }
    private Device chest() { return Device.at(world,x,y,z); }
    private Device bench() { return Device.at(world,x+1,y,z); }

    void run(boolean resume) {
        if (resume) return;
        test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x,y,z,"Lattice_Cell_Chest",UP);
        test.place(x+1,y,z,"Lattice_Cell_Workbench",UP);
        test.when(()->chest()!=null && chest().online() && bench()!=null,100,this::trial);
    }

    private void trial() {
        chest().configure(UP,null,0,1);
        var c=chest();
        var b=bench();
        var cell=ItemEnergy.with(new ItemStack(CELL),805,200000);
        b.bays().setItemStackForSlot(SLOT,cell,false);
        int shades=0;
        for (var pair:("Red:Red Black:Black Green:Green Orange:Orange Beige:Brown Blue:Blue Cyan:Cyan Grey:Gray "+
                "GreyLight:Light_Gray Lime:Lime Ocean:Light_Blue Pink:Pink Purple:Purple Scarlet:Magenta White:White Yellow:Yellow").split(" ")) {
            var names=pair.split(":");
            var dye=new ItemStack("Rootstock_"+names[0]+"_Pigment");
            if (!check(dye.isValid(),"registered "+names[0])) continue;
            b.card().setItemStackForSlot(SLOT,dye,false);
            String result=CellWorkbench.apply(b);
            var item=b.bays().getItemStack(SLOT);
            if (check(result.startsWith("Casing painted") && item.getItemId().equals("*"+CELL+"_State_"+names[1])
                    && ItemEnergy.get(item)==805 && b.card().isEmpty(),pair+" casing, charge retained ("+result+")")) shades++;
            paint(dye.getItemId(),"Soil_Clay_"+(names[0].equals("White") ? "Blue" : "White"),"Soil_Clay_"+names[0]);
        }
        check(shades==16,"all pigment variants reached portable cells");
        b.bays().clear();
        c.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Matter_Cannon"),false);
        check(c.port(UP).insert(new ItemStack(INK),false)==0,"loose pigment cannot serve as a cannon round");
        c.bays().clear();
        paint(INK,"Soil_Clay_Smooth_Blue_Stairs","Soil_Clay_Smooth_Red2_Stairs");
        paint("Lattice_Lumen_Paintball_Orange","Soil_Clay_Smooth_Grey_Half","Soil_Clay_Smooth_Yellow2_Half");
        paint("Lattice_Paintball_Brown","Soil_Clay_Smooth_Black","Soil_Clay_Smooth_Orange");
        paint(INK,"Cloth_Block_Wool_Blue_Stairs","Cloth_Block_Wool_Red_Stairs");
        paint(INK,"Soil_Clay_Red",null);
        paint(INK,"Soil_Clay_Brick",null);
        paint("Rootstock_Ocean_Pigment","Soil_Clay_Smooth_Blue",null);
        paint("Lattice_Paintball_Brown","Cloth_Block_Wool_White",null);
        try (var deny=MachinePermissions.register(ctx->ctx.world()==world && ctx.x()==x+3 && ctx.kind()==MachinePermissions.Kind.PLACE
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            paint(INK,"Soil_Clay_Black",null);
        }
    }

    private void paint(String input,String from,String to) {
        var c=chest();
        c.bays().setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack("Lattice_Colour_Applicator"),400,200000),false);
        var pigment=new ItemStack(input,2);
        var port=c.port(UP);
        boolean loaded=port.insert(pigment,true)==2 && port.insert(pigment,false)==2;
        var full=c.bays().getItemStack(SLOT);
        c.bays().clear();
        var slot=new SimpleItemContainer((short)1);
        slot.setItemStackForSlot(SLOT,full,false);
        if (!from.equals(Blocks.type(world,x+3,y,z).getId())) test.place(x+3,y,z,from,WEST);
        var before=Blocks.rotation(world,x+3,y,z);
        var result=DispensedItems.use(world,BlockPos.pack(x+3,y,z),EAST,slot,SLOT);
        var after=slot.getItemStack(SLOT);
        var id=Blocks.type(world,x+3,y,z).getId();
        boolean ok=loaded && before.equals(Blocks.rotation(world,x+3,y,z));
        if (to==null) ok &= result==DispensedItems.Result.BLOCKED && full.equals(after) && from.equals(id);
        else {
            c.bays().setItemStackForSlot(SLOT,after,false);
            ok &= result==DispensedItems.Result.USED && to.equals(id) && ItemEnergy.get(after)==300
                && new ItemStack(input).equals(c.port(UP).extract(10,s->true,true));
            c.bays().clear();
        }
        check(ok,input+" on "+from+" -> "+id+" "+result);
    }
}
