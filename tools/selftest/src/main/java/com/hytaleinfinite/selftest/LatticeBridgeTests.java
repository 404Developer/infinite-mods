package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import org.joml.Vector3d;

record LatticeBridgeTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String what) { test.expect(ok,"Lattice • "+what); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private ItemPort socket(int i) { return ItemLookup.find(world,x+i,y,z,Direction.NORTH); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,id,Direction.UP); }
    private boolean both(int i,String core,String rim) {
        int j=i==0 ? 1 : 0;
        return core.equals(Blocks.state(world,x+i,y,z)) && rim.equals(Blocks.state(world,x+i+j,y+1,z+1-j));
    }
    void build() {
        for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++) {
            String id=i==0 && j==0 ? "Lattice_Quantum_Link" : "Lattice_Quantum_Ring";
            put(i,j,0,id);
            put(13,j,i,id);
        }
        put(-2,0,0,"Lattice_Creative_Energy_Cell");
        put(-3,0,0,"Lattice_Drive");
        put(13,0,2,"Lattice_Interface");
        put(14,1,1,"Lattice_Interface");
        put(13,0,-2,"Lattice_Glass_Cable");
        put(13,0,-3,"Lattice_Bright_Panel");
        put(12,0,-2,"Lattice_Illuminated_Panel");
        put(14,0,-2,"Lattice_Dark_Panel");
        for (int i=3;i<10;i++) for (int k=-3;k<=3;k++) put(i,-1,k,"Rock_Bedrock");
        put(6,0,0,"Lattice_Pulse_Charge");
        put(6,0,1,"Signals_Constant");
        test.later(4,()->{
            at(-3,0,0).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"));
            at(-3,0,0).changed();
            at(13,0,-2).configure(Direction.UP,null,10,0);
            for (String s:new String[]{"Lattice_Singularity","Lattice_Rift_Dust"})
                DroppedItems.spawn(world,new Vector3d(x+5.5,y+.45,z+.5),new Vector3d(),new ItemStack(s));
        });
        test.later(world.getTps()*4+28,()->{
            check(Blocks.type(world,x+6,y,z)==BlockType.EMPTY && Blocks.type(world,x+6,y-1,z).getId().equals("Rock_Bedrock"),
                "signal consumes one Pulse Charge but leaves the bedrock platform intact");
            check(both(0,"Powered","Powered") && both(13,Blocks.DEFAULT_STATE,Blocks.DEFAULT_STATE),
                "only the powered empty frame lights up");
            var a=socket(0);
            var b=socket(13);
            check(!at(13,0,2).online() && a.insert(new ItemStack("Lattice_Entangled_Singularity"),true)==0,
                "blank singularities cannot connect a bridge");
            var min=new Vector3d(x+2,y-1,z-4);
            var max=new Vector3d(x+11,y+3,z+4);
            int n=DroppedItems.collect(world,min,max,a)+DroppedItems.collect(world,min,max,b);
            var first=a.extract(1,s->true,true);
            var second=b.extract(1,s->true,true);
            check(n==2 && !ItemStack.isEmpty(first) && first.equals(second) && DroppedItems.within(world,min,max).stream().noneMatch(ref->{
                    var item=ref.getStore().getComponent(ref,com.hypixel.hytale.server.core.modules.entity.item.ItemComponent.getComponentType());
                    return item!=null && item.getItemStack().getItemId().startsWith("Lattice_");
                }),
                "one singularity and Rift Dust create precisely two matching keys ("+n+")");
        });
    }
    void restart() {
        check(both(0,"Linked","Linked") && both(13,"Linked","Linked"),
            "matching paired keys restore the orbit on both faces");
        var target=at(13,0,2);
        var port=target.port(Direction.UP);
        check(target.online() && port.insert(new ItemStack("Ingredient_Bar_Iron",6),false)==6
            && !at(14,1,1).online(),"orthogonal paired rings transfer to a drive after restart and exclude corners ("+
            at(0,0,0).status()+", "+at(13,0,0).status()+", target "+target.online()+", corner "+at(14,1,1).online()
                +", drive "+at(-3,0,0).bays().getItemStack((short)0)+")");
        check(Blocks.state(world,x+13,y,z-3).equals("Lit10")
            && Blocks.state(world,x+12,y,z-2).equals("Lit10") && Blocks.state(world,x+14,y,z-2).equals("Lit10"),
            "all three powered panels inherit cyan from the cable ("+Blocks.state(world,x+13,y,z-3)+", "
            +Blocks.state(world,x+12,y,z-2)+", "+Blocks.state(world,x+14,y,z-2)+")");
        test.later(23,()->{
            var trial=socket(0).extract(1,s->true,true);
            check(!ItemStack.isEmpty(trial) && target.online() && trial.equals(socket(0).extract(1,s->true,true))
                && port.extract(9,s->true,true).getQuantity()==6,"a removal preview leaves the live bridge and its stock alone");
            var item=socket(0).extract(1,s->true,false);
            check(!ItemStack.isEmpty(item) && !target.online(),"ejecting a key immediately invalidates the bridge");
            test.later(14,()->{
                check(both(0,"Powered","Powered") && both(13,Blocks.DEFAULT_STATE,Blocks.DEFAULT_STATE),
                    "key ejection empties the source and the remote core goes dark");
                check(!target.online() && Blocks.state(world,x+13,y,z-3).equals(Blocks.DEFAULT_STATE),
                    "the isolated panels go dark");
                check(!ItemStack.isEmpty(item) && socket(0).insert(item,true)==1 && ItemStack.isEmpty(socket(0).extract(1,s->true,true))
                    && !target.online(),"previewing the matching key does not relink the grids");
                if (!ItemStack.isEmpty(item)) socket(0).insert(item,false);
            });
        });
        test.later(102,()->{
            check(both(0,"Linked","Linked") && both(13,"Linked","Linked"),"resume the orbits after re-pairing");
            var stock=port.extract(9,s->true,false);
            check(!ItemStack.isEmpty(stock) && stock.getQuantity()==6,"reinserted key restores the same remote stock");
            put(1,1,0,"air");
        });
        test.later(120,()->check(!target.online(),"removing a corner breaks the bridge"));
    }
}
